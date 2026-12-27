import { amounts, dayOf } from "@/lib/counts";
import { ask, counter, DOCS } from "@/lib/firestore";

/** Adds one page's counts to today. It always answers 204: a visitor never waits for this and never sees it fail. */
export const runtime = "nodejs";
export const maxDuration = 10;

const MINUTE = 20, INSTANCE = 5000; // messages per address, and per day for one server instance
const seen = new Map<string, number[]>();
let today = 0, taken = 0, sleepUntil = 0;
function allowed(who: string, now: number) {
  const day = dayOf(now);
  if (day !== today) { today = day; taken = 0; seen.clear(); }
  if (seen.size > 5000) seen.clear();
  const times = (seen.get(who) ?? []).filter((t) => now - t < 6e4);
  if (times.length >= MINUTE || taken >= INSTANCE) return false;
  seen.set(who, [...times, now]); taken++; // kept in memory for a minute, never written down
  return true;
}
const done = () => new Response(null, { status: 204, headers: { "Cache-Control": "no-store" } });

export async function POST(request: Request) {
  const now = Date.now(), origin = request.headers.get("origin");
  try { if (!origin || new URL(origin).host !== request.headers.get("host")) return done(); } catch { return done(); }
  if (now < sleepUntil || !allowed(request.headers.get("x-vercel-forwarded-for") ?? "local", now)) return done();
  const raw = await request.text();
  let add: Record<string, number> | null = null;
  try { if (raw.length < 4000) add = amounts(JSON.parse(raw)); } catch {}
  if (!add) return done();
  try {
    const bearer = await counter();
    if (!bearer) { sleepUntil = now + 6e5; return done(); }
    const write = { update: { name: `${DOCS}/site_stats/${dayOf(now)}`, fields: {} }, updateMask: { fieldPaths: [] },
      updateTransforms: Object.entries({ ...add, n: 1 }).map(([fieldPath, v]) => ({ fieldPath, increment: { integerValue: String(v) } })) };
    let status = 409;
    for (let i = 0; i < 3 && status === 409; i++) status = (await ask("commit", bearer, { writes: [write] })).status; // 409: two at once
    if (status !== 200) throw new Error(`counter ${status}`);
  } catch (e) {
    console.warn("site counter off for a minute:", e instanceof Error ? e.message : "error");
    sleepUntil = now + 6e4;
  }
  return done();
}
