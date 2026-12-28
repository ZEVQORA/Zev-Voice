import { NextRequest, NextResponse } from "next/server";
import { KEY } from "@/lib/auth";
import { MARKER } from "@/lib/entry";

const PRIVATE = "__Host-zev-refresh", lifetime = 30 * 86400;
const flags = { path: "/", secure: true, sameSite: "strict" as const };
const reply = (status: number, data: object = {}) =>
  NextResponse.json(data, { status, headers: { "Cache-Control": "private, no-store" } });

/** The marker only identifies a login. A stale tab must never renew or end a different login.
 * Only Firebase issues identity tokens, and the API still verifies each one. */
export async function POST(request: NextRequest) {
  const h = request.headers;
  if (h.get("origin") !== "https://" + h.get("host") || h.get("x-zev-session") !== "1" ||
      (h.has("sec-fetch-site") && h.get("sec-fetch-site") !== "same-origin")) return reply(403);
  if (Number(h.get("content-length")) > 8192) return reply(413);
  const body = await request.json().catch(() => null);
  const start = body?.action === "start", end = body?.action === "end";
  if (!start && !end && body?.action !== "resume") return reply(400);

  const id = start ? crypto.randomUUID() : body.id;
  const saved = request.cookies.get(PRIVATE)?.value ?? "";
  if (!start && (typeof id !== "string" || !/^[a-f0-9-]{36}$/.test(id) || !saved.startsWith(id + "."))) return reply(401);
  if (end) {
    const out = reply(200);
    out.cookies.set(PRIVATE, "", { ...flags, httpOnly: true, maxAge: 0 });
    out.cookies.set(MARKER, "", { ...flags, maxAge: 0 });
    return out;
  }
  if (!start && request.cookies.get(MARKER)?.value !== id) return reply(401);
  const refresh = start ? body.refresh : saved.slice(id.length + 1);
  if (typeof refresh !== "string" || !refresh || refresh.length > 3000) return reply(400);
  try {
    const result = await fetch(`https://securetoken.googleapis.com/v1/token?key=${KEY}`, {
      method: "POST", cache: "no-store", redirect: "error", signal: AbortSignal.timeout(10000),
      body: new URLSearchParams({ grant_type: "refresh_token", refresh_token: refresh }),
    });
    const data = await result.json();
    if (!result.ok) {
      const invalid = /^(TOKEN_EXPIRED|USER_DISABLED|USER_NOT_FOUND|INVALID_REFRESH_TOKEN|PROJECT_NUMBER_MISMATCH)$/.test(data?.error?.message);
      return reply(invalid ? 401 : 503);
    }
    if (!data?.id_token) return reply(503);
    const out = reply(200, { token: data.id_token, id });
    if (start || (data.refresh_token && data.refresh_token !== refresh)) {
      out.cookies.set(PRIVATE, id + "." + (data.refresh_token || refresh), { ...flags, httpOnly: true, maxAge: lifetime });
    }
    // Only a deliberate sign-in creates a marker. A late refresh cannot undo sign-out.
    if (start) out.cookies.set(MARKER, id, { ...flags, maxAge: lifetime });
    return out;
  } catch { return reply(503); }
}
