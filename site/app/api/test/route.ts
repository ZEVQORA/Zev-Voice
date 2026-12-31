import { createHmac } from "node:crypto";
import { ask, counter, DOCS } from "@/lib/firestore";

/**
 * Who tests on Android. The site's small account may add an address and take one off, and never read the list
 * (firebase/firestore.rules, voice_testers). An address stands under a name made with a secret of this server, so signing
 * up twice is one place, and only who got our email knows the way out. No address is logged.
 */
export const runtime = "nodejs";
export const maxDuration = 15;
const TEN = 6e5, EACH = 20, ALL = 300; // per address of a network, and for one server instance, in ten minutes
const DAY = 300; // new testers for one server instance in a day: a script must not fill the list or the database's free day
const seen = new Map<string, number>();
let slot = 0, taken = 0, today = 0, joined = 0;
const say = (status: number) => new Response(null, { status, headers: { "Cache-Control": "no-store" } });
const secret = process.env.ZEV_COUNTER_PASSWORD;

async function body(request: Request): Promise<Record<string, unknown> | number> {
  const origin = request.headers.get("origin");
  try { if (!origin || new URL(origin).host !== request.headers.get("host")) return 403; } catch { return 403; }
  const now = Math.floor(Date.now() / TEN), who = request.headers.get("x-vercel-forwarded-for") ?? "local";
  if (now !== slot) { slot = now; taken = 0; seen.clear(); }
  if (++taken > ALL || (seen.get(who) ?? 0) >= EACH) return 429;
  seen.set(who, (seen.get(who) ?? 0) + 1);
  const raw = await request.text(); if (raw.length > 2000) return 400;
  try { const b = JSON.parse(raw); return b && typeof b === "object" ? b : 400; } catch { return 400; }
}

export async function POST(request: Request) {
  const b = await body(request); if (typeof b === "number") return say(b);
  const email = String(b.email ?? "").trim().toLowerCase(), phone = String(b.phone ?? "").replace(/\s+/g, " ").trim().slice(0, 60);
  if (b.website) return say(204); // filled in by a machine
  if (email.length > 254 || !/^[^\s@<>"]{1,64}@[^\s@<>"]+\.[^\s@<>"]+$/.test(email) || phone.length < 2) return say(400);
  try {
    const bearer = await counter(); if (!bearer || !secret) return say(503);
    const name = `${DOCS}/voice_testers/${createHmac("sha256", secret).update("tester:" + email).digest("hex")}`;
    const had = await ask("batchGet", bearer, { documents: [name] }); if (!had.ok) return say(503);
    if (((await had.json()) as { found?: object }[]).some((x) => x.found)) return say(204);
    const day = Math.floor(Date.now() / 864e5); if (day !== today) { today = day; joined = 0; }
    if (++joined > DAY) return say(429);
    const r = await ask("commit", bearer, { writes: [{
      update: { name, fields: { email: { stringValue: email }, phone: { stringValue: phone }, mail: { stringValue: "" }, mailed_utc: { nullValue: null } } },
      currentDocument: { exists: false }, updateTransforms: [{ fieldPath: "joined_utc", setToServerValue: "REQUEST_TIME" }],
    }] });
    return say(r.ok || r.status === 409 ? 204 : 503);
  } catch { return say(503); }
}

export async function DELETE(request: Request) {
  const b = await body(request); if (typeof b === "number") return say(b);
  if (typeof b.id !== "string" || !/^[a-f0-9]{64}$/.test(b.id)) return say(400);
  try {
    const bearer = await counter(); if (!bearer) return say(503);
    return say((await ask("commit", bearer, { writes: [{ delete: `${DOCS}/voice_testers/${b.id}` }] })).ok ? 204 : 503);
  } catch { return say(503); }
}
