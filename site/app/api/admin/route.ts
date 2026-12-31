import { API } from "@/lib/auth";
import { dayOf } from "@/lib/counts";
import { ask, DOCS, plain, type Doc, type Value } from "@/lib/firestore";
import { CEILING, LISTS, MOST, type Code, type Codes, type Grant, type Listed, type Person, type Refused, type Report, type Security, type System } from "@/lib/people";

/**
 * The founders' controls. Everything is asked with the visitor's own sign-in, so firebase/firestore.rules decide who may see
 * or change what; this route has no rights of its own. It never sees anything that was said or written: that is not kept.
 */
export const runtime = "nodejs";
export const maxDuration = 15;
const PAGE = 50, UID = /^[A-Za-z0-9]{1,128}$/, CODE = /^[A-Z0-9]{6,20}$/;
const quiet = { "Cache-Control": "no-store" };
const no = (status: number) => new Response(null, { status, headers: quiet });
const yes = (body: unknown) => Response.json(body, { headers: quiet });
const refused = (r: Response) => no(r.status === 401 || r.status === 403 ? 403 : 503);
const int = (n: number): Value => ({ integerValue: String(Math.round(n)) }), str = (stringValue: string): Value => ({ stringValue });

function bearerOf(request: Request): { bearer: string; email: string } | null {
  const bearer = request.headers.get("authorization") ?? "";
  if (!/^Bearer [\w-]+\.[\w-]+\.[\w-]*$/.test(bearer) || bearer.length > 4096) return null;
  try { return { bearer, email: String(JSON.parse(Buffer.from(bearer.split(".")[1], "base64url").toString()).email ?? "") }; } catch { return null; }
}
const idOf = (d: Doc) => d.name.split("/").pop()!;
const field = (fieldPath: string) => ({ fieldPath });
const where = (name: string, op: string, value: Value) => ({ fieldFilter: { field: field(name), op, value } });

async function query(bearer: string, structuredQuery: object): Promise<Doc[]> {
  const r = await ask("runQuery", bearer, { structuredQuery }); if (!r.ok) throw r;
  return ((await r.json()) as { document?: Doc }[]).flatMap((x) => x.document ?? []);
}
async function count(bearer: string, filter?: object, collectionId = "voice_users"): Promise<number | null> {
  const r = await ask("runAggregationQuery", bearer, { structuredAggregationQuery: { structuredQuery: { from: [{ collectionId }], ...(filter ? { where: filter } : {}) }, aggregations: [{ alias: "n", count: {} }] } });
  return r.ok ? Number((await r.json())[0]?.result?.aggregateFields?.n?.integerValue ?? 0) : null;
}
async function read(bearer: string, paths: string[]): Promise<Map<string, Record<string, unknown>>> {
  if (!paths.length) return new Map();
  const r = await ask("batchGet", bearer, { documents: paths.map((p) => `${DOCS}/${p}`) }); if (!r.ok) throw r;
  return new Map(((await r.json()) as { found?: Doc }[]).flatMap(({ found: d }) => (d ? [[d.name.slice(DOCS.length + 1), plain(d)] as const] : [])));
}
async function withGrants(bearer: string, docs: Doc[]): Promise<Person[]> {
  const given = await read(bearer, docs.map((d) => `voice_grants/${idOf(d)}`));
  return docs.map((d) => ({ email: "", plan: "free", until: 0, paid: 0, since: 0, last: 0, apps: {}, ...plain(d), uid: idOf(d), grant: (given.get(`voice_grants/${idOf(d)}`) as Grant | undefined) ?? null }) as Person);
}

export async function GET(request: Request) {
  const who = bearerOf(request); if (!who) return no(401);
  const { bearer } = who, q = new URL(request.url).searchParams, what = q.get("what"), users = { from: [{ collectionId: "voice_users" }] }, today = dayOf(Date.now());
  try {
    if (what === "people") {
      const email = (q.get("email") ?? "").trim().toLowerCase().slice(0, 200), after = /^(\d{1,6})\.([A-Za-z0-9]{1,128})$/.exec(q.get("after") ?? "");
      const docs = await query(bearer, email
        ? { ...users, where: { compositeFilter: { op: "AND", filters: [where("email", "GREATER_THAN_OR_EQUAL", str(email)), where("email", "LESS_THAN", str(email + "\uf8ff"))] } }, orderBy: [{ field: field("email") }], limit: PAGE }
        : { ...users, orderBy: [{ field: field("last"), direction: "DESCENDING" }, { field: field("__name__"), direction: "DESCENDING" }], limit: PAGE + 1,
            ...(after ? { startAt: { before: false, values: [int(Number(after[1])), { referenceValue: `${DOCS}/voice_users/${after[2]}` }] } } : {}) });
      const [people, all, week] = await Promise.all([withGrants(bearer, docs.slice(0, PAGE)), after || email ? null : count(bearer), after || email ? null : count(bearer, where("last", "GREATER_THAN", int(today - 7)))]), end = people.at(-1);
      return yes({ people, all, week, next: docs.length > PAGE && end ? `${end.last}.${end.uid}` : null });
    }
    if (what === "person") {
      const uid = q.get("uid") ?? "", month = new Date(Date.now() + 8 * 36e5).toISOString().slice(0, 7).replace("-", ""); if (!UID.test(uid)) return no(400);
      return yes((await read(bearer, [`voice_usage/${uid}/months/${month}`])).get(`voice_usage/${uid}/months/${month}`) ?? { requests: 0, ms: 0 });
    }
    if (what === "plans") {
      const now = int(Date.now() / 1000), [bought, given] = await Promise.all([
        query(bearer, { ...users, where: where("until", "GREATER_THAN", now), orderBy: [{ field: field("until") }], limit: 300 }),
        query(bearer, { from: [{ collectionId: "voice_grants" }], limit: 300 }),
      ]);
      const seen = new Set(bought.map(idOf)), rest = given.map(idOf).filter((id) => !seen.has(id)), more = await read(bearer, rest.map((id) => `voice_users/${id}`));
      return yes({ people: [...await withGrants(bearer, bought), ...given.filter((g) => !seen.has(idOf(g))).map((g) => ({ email: "", plan: "free", until: 0, paid: 0, since: 0, last: 0, apps: {}, ...more.get(`voice_users/${idOf(g)}`), uid: idOf(g), grant: plain(g) as Grant }))] });
    }
    if (what === "codes") {
      const [docs, got, config] = await Promise.all([
        query(bearer, { from: [{ collectionId: "voice_codes" }], orderBy: [{ field: field("at"), direction: "DESCENDING" }], limit: 200 }), read(bearer, ["voice_settings/sale"]),
        fetch(API + "/v1/config", { cache: "no-store", signal: AbortSignal.timeout(6000) }).then((r) => r.json(), () => null),
      ]);
      return yes({ codes: docs.map((d) => ({ ...plain(d), code: idOf(d) }) as Code), sale: got.get("voice_settings/sale") ?? null, selling: !!config?.prices } as Codes);
    }
    if (what === "list") { // the waiting list or the testers, the newest first
      const of = q.get("of") as keyof typeof LISTS; if (!Object.hasOwn(LISTS, of)) return no(400);
      const from = { from: [{ collectionId: LISTS[of] }] };
      const [docs, all] = await Promise.all([query(bearer, { ...from, orderBy: [{ field: field("joined_utc"), direction: "DESCENDING" }], limit: 500 }), count(bearer, undefined, LISTS[of])]);
      const people = docs.map((d) => ({ email: "", language: "mn", phone: "", notified_utc: null, mailed_utc: null, ...plain(d), id: idOf(d), last: null }) as unknown as Listed);
      if (of === "testers") for (let i = 0; i < Math.min(people.length, 300); i += 30) { // who of them has used the app, and when
        const some = await query(bearer, { ...users, where: { fieldFilter: { field: field("email"), op: "IN", value: { arrayValue: { values: people.slice(i, i + 30).map((p) => str(p.email)) } } } } });
        for (const u of some.map(plain)) for (const p of people) if (p.email === u.email) p.last = Number(u.last);
      }
      return yes({ people, all });
    }
    if (what === "used") { // of these accounts, who has used the app
      const ids = (q.get("ids") ?? "").split(",").filter((id) => UID.test(id)).slice(0, 200);
      return yes([...(await read(bearer, ids.map((id) => `voice_users/${id}`))).keys()].map((k) => k.split("/")[1]));
    }
    if (what === "security") {
      const limit = (await read(bearer, ["voice_settings/limits"])).get("voice_settings/limits") as { requests: number; ms: number } | undefined; // refused here: not an admin
      const last = Array.from({ length: 30 }, (_, i) => today - 29 + i), names = last.map((d) => `voice_guard/${d}`);
      const days: Refused[] | null = await read(bearer, names).then((got) => last.map((day) => ({ day, all: (got.get(`voice_guard/${day}`) ?? {}) as Record<string, number> })), () => null); // the rules are not published yet
      // Tried now, as a stranger would. Null: no answer, so nobody knows.
      const stranger = (url: string, good: (r: Response) => boolean, init?: RequestInit) => fetch(url, { cache: "no-store", redirect: "manual", signal: AbortSignal.timeout(6000), ...init }).then((r) => (r.status >= 500 ? null : good(r)), () => null);
      const shut = (r: Response) => r.status === 401 || r.status === 403, has = (r: Response, ...names: string[]) => names.every((k) => r.headers.has(k));
      const [api, chief, data, page] = await Promise.all([
        stranger(API + "/v1/account", shut), stranger(API + "/v1/people", shut),
        stranger(`https://firestore.googleapis.com/v1/${DOCS}/voice_users?pageSize=1`, shut),
        stranger(new URL("/admin", request.url).href, (r) => has(r, "content-security-policy", "x-frame-options", "x-content-type-options", "referrer-policy") && /no-store/.test(r.headers.get("cache-control") ?? "")),
      ]);
      return yes({ days, stopped: limit?.requests === 0 || limit?.ms === 0, checks: [
        { name: "Нэвтрээгүй хүн серверийг ашиглаж чадахгүй", ok: api }, { name: "Админы мэдээлэл хаалттай", ok: chief },
        { name: "Хэрэглэгчдийн мэдээллийн сан хаалттай", ok: data }, { name: "Хуудас өөр сайт дотор нээгдэхгүй, хөтчид хадгалагдахгүй", ok: page },
      ] } as Security);
    }
    if (what === "system") {
      const got = await read(bearer, [`voice_totals/${today}`, `voice_people/${today}`, "voice_settings/limits"]), t = got.get(`voice_totals/${today}`), limit = got.get("voice_settings/limits") as { requests: number; ms: number; by: string } | undefined;
      const reports = await query(bearer, { from: [{ collectionId: "voice_reports" }], orderBy: [{ field: field("at"), direction: "DESCENDING" }], limit: 30 }).then((all) => all.map((d) => ({ ...plain(d), id: idOf(d) }) as Report), () => []);
      const start = Date.now(), get = (path: string) => fetch(API + path, { cache: "no-store", signal: AbortSignal.timeout(6000) });
      const api: System["api"] = await get("/healthz").then(async (h) => {
        const ms = Date.now() - start, [ready, config] = await Promise.all([get("/readyz").then((r) => r.ok, () => false), get("/v1/config").then((r) => r.json(), () => null)]);
        return { up: h.ok, ready, ms, version: String((await h.json()).version ?? ""), selling: !!config?.prices };
      }).catch(() => null);
      return yes({ api, today: { requests: t?.requests ?? 0, ms: t?.ms ?? 0, people: got.get(`voice_people/${today}`)?.n ?? 0 }, limit: { ...CEILING, by: null, ...limit }, reports } as System);
    }
    return no(400);
  } catch (e) { return e instanceof Response ? refused(e) : no(503); }
}

/** One change: a plan until a day, stopping an account, a promo code, the sale, or the ceiling for everybody. The first two and the last are signed with the admin's address. */
export async function POST(request: Request) {
  const who = bearerOf(request); if (!who) return no(401);
  if (request.headers.get("sec-fetch-site") && request.headers.get("sec-fetch-site") !== "same-origin") return no(403);
  const b = (await request.json().catch(() => null)) as { uid?: string; plan?: string; until?: number; blocked?: boolean; requests?: number; ms?: number; code?: string; days?: number; percent?: number; uses?: number; report?: string; list?: string; id?: string } | null;
  if (b && typeof b.report === "string") { // it was read: it goes
    if (!/^[A-Za-z0-9]{1,128}_\d{1,9}$/.test(b.report)) return no(400);
    try { const r = await ask("commit", who.bearer, { writes: [{ delete: `${DOCS}/voice_reports/${b.report}` }] }); return r.ok ? no(204) : refused(r); } catch { return no(503); }
  }
  if (b && typeof b.list === "string") { // somebody is taken off a list
    if (!Object.hasOwn(LISTS, b.list) || !/^[a-f0-9]{64}$/.test(b.id ?? "")) return no(400);
    try { const r = await ask("commit", who.bearer, { writes: [{ delete: `${DOCS}/${LISTS[b.list as keyof typeof LISTS]}/${b.id}` }] }); return r.ok ? no(204) : refused(r); } catch { return no(503); }
  }
  let path = "", fields: Record<string, Value> = {}, more: object = {}; const whole = (...v: unknown[]) => v.every((x) => Number.isSafeInteger(x) && (x as number) >= 0);
  if (b && typeof b.uid === "string" && UID.test(b.uid) && ["free", "plus", "pro"].includes(b.plan ?? "") && Number.isSafeInteger(b.until) && b.until! >= 0 && typeof b.blocked === "boolean") {
    path = `voice_grants/${b.uid}`; fields = { plan: str(b.plan!), until: int(b.until!), blocked: { booleanValue: b.blocked } };
  } else if (b && typeof b.code === "string" && CODE.test(b.code) && whole(b.until)) {
    path = `voice_codes/${b.code}`;
    if (b.plan === undefined) { fields = { until: int(b.until!) }; more = { updateMask: { fieldPaths: ["until"] }, currentDocument: { exists: true } }; } // it ends
    else if (["plus", "pro", "any"].includes(b.plan) && whole(b.days, b.percent, b.uses)) { fields = { plan: str(b.plan), days: int(b.days!), percent: int(b.percent!), uses: int(b.uses!), used: int(0), until: int(b.until!) }; more = { currentDocument: { exists: false } }; }
    else return no(400);
  } else if (b && !b.uid && !b.code && whole(b.percent, b.until)) {
    path = "voice_settings/sale"; fields = { percent: int(b.percent!), until: int(b.until!) };
  } else if (b && !b.uid && Number.isSafeInteger(b.requests) && Number.isSafeInteger(b.ms) && b.requests! >= 0 && b.requests! <= MOST.requests && b.ms! >= 0 && b.ms! <= MOST.ms) {
    path = "voice_settings/limits"; fields = { requests: int(b.requests!), ms: int(b.ms!) };
  } else return no(400);
  try {
    const r = await ask("commit", who.bearer, { writes: [{ update: { name: `${DOCS}/${path}`, fields: /^voice_(codes|settings\/sale)/.test(path) ? fields : { ...fields, by: str(who.email) } }, ...more, updateTransforms: [{ fieldPath: "at", setToServerValue: "REQUEST_TIME" }] }] });
    return r.ok ? no(204) : r.status === 409 ? no(409) : refused(r); // 409: there is such a code
  } catch { return no(503); }
}
