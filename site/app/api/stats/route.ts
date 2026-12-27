import { dayOf, type Day } from "@/lib/counts";
import { ask, DOCS, plain, type Doc } from "@/lib/firestore";

/** The dashboard's numbers, read with the visitor's own sign-in. Only an account the rules call admin gets an answer. */
export const runtime = "nodejs";
export const maxDuration = 10;
const DAYS = 60; // thirty to show and the thirty before them to compare with
const no = (status: number) => new Response(null, { status, headers: { "Cache-Control": "no-store" } });

export async function GET(request: Request) {
  const bearer = request.headers.get("authorization") ?? "";
  if (!/^Bearer [\w-]+\.[\w-]+\.[\w-]*$/.test(bearer) || bearer.length > 4096) return no(401);
  const last = dayOf(Date.now()), days = Array.from({ length: DAYS }, (_, i) => last - DAYS + 1 + i), kinds = ["site_stats", "voice_totals", "voice_people"];
  try {
    const r = await ask("batchGet", bearer, { documents: days.flatMap((d) => kinds.map((k) => `${DOCS}/${k}/${d}`)) });
    if (!r.ok) return no(r.status === 401 || r.status === 403 ? 403 : 503);
    const found = new Map<string, Record<string, number>>(), uses = new Map<string, Record<string, number>>();
    for (const { found: f } of (await r.json()) as { found?: Doc }[]) if (f) {
      const { use, ...rest } = plain(f), at = f.name.split("/").slice(-2).join("/");
      found.set(at, rest as Record<string, number>); uses.set(at, (use ?? {}) as Record<string, number>);
    }
    const out: Day[] = days.map((day) => {
      const t = found.get(`voice_totals/${day}`);
      return { day, site: found.get(`site_stats/${day}`) ?? {}, app: { requests: t?.requests ?? 0, ms: t?.ms ?? 0, people: found.get(`voice_people/${day}`)?.n ?? 0, use: uses.get(`voice_totals/${day}`) ?? {} } };
    });
    return Response.json(out, { headers: { "Cache-Control": "no-store" } });
  } catch { return no(503); }
}
