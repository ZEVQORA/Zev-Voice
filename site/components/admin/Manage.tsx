"use client";
import { useCallback, useEffect, useRef, useState, type FormEvent } from "react";
import type { Day } from "@/lib/counts";
import { API } from "@/lib/auth";
import { FEATURES, MINUTE, MOST, PLAN, PLATFORMS, planOf, type Accounts, type Grant, type Month, type People as Found, paying, type Person, type System as State } from "@/lib/people";
import { PLANS } from "@/lib/plans";
import { n } from "./Admin";

export type Props = { token: string; onLeave: (why?: string) => void };
export const OUT = "Нэвтрэх хугацаа дууслаа. Дахин нэвтэрнэ үү.", BAD = "Болсонгүй. Дахин оролдоно уу.";
export const day = (d: number) => new Date(d * 864e5).toISOString().slice(0, 10).replace(/-/g, "."), dayAt = (s: number) => day(Math.floor((s + 8 * 3600) / 86400));
export const ago = (d: number) => { const k = Math.floor((Date.now() + 288e5) / 864e5) - d; return k <= 0 ? "өнөөдөр" : k === 1 ? "өчигдөр" : k < 30 ? `${k} хоногийн өмнө` : day(d); };
const mins = (ms: number) => (ms < 6e4 && ms ? "<1" : n(ms / 6e4));

/** Asks the site's own route as this admin. Null: it did not work, and the page says so. */
export function useAsk({ token, onLeave }: Props) {
  return useCallback(async <V,>(q: string, body?: object): Promise<V | null> => {
    try {
      const r = await fetch("/api/admin" + q, { method: body ? "POST" : "GET", headers: { Authorization: "Bearer " + token, ...(body ? { "Content-Type": "application/json" } : {}) }, body: body && JSON.stringify(body) });
      if (r.status === 401 || r.status === 403) { onLeave(OUT); return null; }
      if (r.status === 409) return "taken" as V;
      return r.ok ? (r.status === 204 ? (true as V) : await r.json()) : null;
    } catch { return null; }
  }, [token, onLeave]);
}

export const Again = ({ on, busy }: { on: () => void; busy: boolean }) => <button type="button" className="tl" onClick={on} disabled={busy}>{busy ? "Уншиж байна…" : "Шинэчлэх"}</button>;
export const Card = ({ name, value, note }: { name: string; value: string; note?: string }) => <div className="ad-card ad-tile"><span>{name}</span><b data-word={/^[^\d–]/.test(value) ? "" : undefined}>{value}</b>{note && <small>{note}</small>}</div>;
export const Bars = ({ title, rows, unit = "" }: { title: string; rows: [string, number][]; unit?: string }) => {
  const shown = rows.filter(([, v]) => v).sort((a, b) => b[1] - a[1]), top = shown[0]?.[1] ?? 1;
  return <section className="ad-card"><h3>{title}</h3>{shown.length ? <ul className="ad-rows">{shown.map(([k, v]) => <li key={k}><span>{k}</span><b>{n(v)}{unit}</b><i style={{ width: `${(v / top) * 100}%` }} /></li>)}</ul> : <p className="ad-none">Одоогоор тоо алга</p>}</section>;
};
/** Asks our own server as this admin. The status when it did not work. */
export async function server<V>(token: string, path: string, body?: object): Promise<V | number> {
  try {
    const r = await fetch(API + path, { method: body ? "POST" : "GET", headers: { Authorization: "Bearer " + token, ...(body ? { "Content-Type": "application/json" } : {}) }, body: body && JSON.stringify(body), signal: AbortSignal.timeout(58000) });
    return r.ok ? await r.json() : r.status;
  } catch { return 0; }
}
/** Who made an account, from Google's sign-in service, and who of them never used the app: our own list starts with the first use. */
function Registered({ token, ask }: { token: string; ask: ReturnType<typeof useAsk> }) {
  const [a, setA] = useState<Accounts | null>(null), [used, setUsed] = useState<Set<string> | null>(null), [bad, setBad] = useState(false);
  useEffect(() => { void (async () => {
    const r = await server<Accounts>(token, "/v1/people"); if (typeof r === "number") return setBad(true);
    setA(r); const u = await ask<string[]>(`?what=used&ids=${r.people.map((p) => p.uid).join(",")}`); if (Array.isArray(u)) setUsed(new Set(u));
  })(); }, [token, ask]);
  const idle = a && used ? a.people.filter((p) => !used.has(p.uid)) : [];
  return <>
    <div className="ad-tiles"><Card name="Бүртгүүлсэн" value={a ? n(a.all) : "–"} /><Card name="Имэйлээ баталгаажуулсан" value={a ? n(a.confirmed) : "–"} /><Card name="Хараахан ашиглаагүй" value={a && used ? n(idle.length) : "–"} /></div>
    {bad && <p className="ad-bad" role="alert">Бүртгэлийн тоог уншиж чадсангүй. Доорх жагсаалт хэвийн.</p>}
    {idle.length > 0 && <details className="ad-idle"><summary>Бүртгүүлсэн ч аппаа ашиглаагүй {n(idle.length)} хүн</summary><ul className="ad-folk">{idle.map((p) => <li key={p.uid} className="ad-card ad-line"><span className="ad-who">{p.email}</span><span className="ad-tag">{p.confirmed ? "Баталгаажсан" : "Баталгаажаагүй"}</span><small>Бүртгүүлсэн {dayAt(p.since)}</small></li>)}</ul></details>}
  </>;
}
/** "android_speech" amounts, added up by the device or by the function. */
const by = (use: Record<string, number>, names: Record<string, string>, part: 0 | 1): [string, number][] =>
  Object.entries(names).map(([k, name]) => [name, Object.entries(use).reduce((a, [u, v]) => a + (u.split("_")[part] === k ? v : 0), 0)]);

export function People(props: Props) {
  const ask = useAsk(props), [found, setFound] = useState<Found | null>(null), [busy, setBusy] = useState(true), [bad, setBad] = useState(""), [open, setOpen] = useState<string | null>(null);
  const email = useRef("");
  const load = useCallback(async (after?: string) => {
    setBusy(true); setBad("");
    const r = await ask<Found>(`?what=people${email.current ? `&email=${encodeURIComponent(email.current)}` : ""}${after ? `&after=${after}` : ""}`);
    if (r) setFound((old) => (after && old ? { ...old, people: [...old.people, ...r.people], next: r.next } : { ...r, all: r.all ?? old?.all ?? null, week: r.week ?? old?.week ?? null })); else setBad(BAD);
    setBusy(false);
  }, [ask]);
  useEffect(() => { void load(); }, [load]);
  const look = (e: FormEvent<HTMLFormElement>) => { e.preventDefault(); email.current = String(new FormData(e.currentTarget).get("q")).trim(); setOpen(null); void load(); };
  const change = (uid: string, grant: Grant) => setFound((f) => f && { ...f, people: f.people.map((p) => (p.uid === uid ? { ...p, grant } : p)) });
  return (
    <main className="ad-main" aria-busy={busy}>
      <div className="ad-head"><h1>Хэрэглэгчид</h1><Again on={() => void load()} busy={busy} /></div>
      {bad && <p className="ad-bad" role="alert">{bad}</p>}
      <div style={{ marginTop: 18 }}><Registered token={props.token} ask={ask} /></div>
      <h2>Апп ашигласан хүмүүс</h2>
      <div className="ad-tiles"><Card name="Нийт" value={found?.all == null ? "–" : n(found.all)} /><Card name="Сүүлийн 7 хоногт ашигласан" value={found?.week == null ? "–" : n(found.week)} /></div>
      <form className="ad-find" onSubmit={look} role="search"><input name="q" type="search" placeholder="Имэйлээр хайх" aria-label="Имэйлээр хайх" autoCapitalize="none" /><button>Хайх</button></form>
      <Folk people={found?.people ?? []} open={open} onOpen={setOpen} ask={ask} onChange={change} empty={busy ? "Уншиж байна…" : "Хүн олдсонгүй"} />
      {found?.next && <button type="button" className="ad-more" disabled={busy} onClick={() => void load(found.next!)}>{busy ? "Уншиж байна…" : "Дараагийн 50"}</button>}
      <p className="ad-note">Шинэ сервер ажилласнаас хойш аппаа ашигласан хүмүүс харагдана. Ярьсан, бичсэн зүйлийг хадгалдаггүй тул энд байхгүй.</p>
    </main>
  );
}

export function Plans(props: Props) {
  const ask = useAsk(props), [people, setPeople] = useState<Person[] | null>(null), [busy, setBusy] = useState(true), [bad, setBad] = useState(""), [open, setOpen] = useState<string | null>(null);
  const load = useCallback(async () => { setBusy(true); setBad(""); 
    const [r, a] = await Promise.all([ask<{ people: Person[] }>("?what=plans"), server<Accounts>(props.token, "/v1/people")]);
    if (r) setPeople(paying(r.people, typeof a === "number" ? [] : a.plans ?? [])); if (!r || typeof a === "number") setBad(r ? "Дөнгөж төлсөн хүн харагдахгүй байж магадгүй. Дахин шинэчилнэ үү." : BAD); setBusy(false);
  }, [ask, props.token]);
  useEffect(() => { void load(); }, [load]);
  const all = (people ?? []).map((p) => ({ p, now: planOf(p) })), bought = all.filter((x) => x.now.plan !== "free" && !x.now.given), given = all.filter((x) => x.now.given), stopped = all.filter((x) => x.p.grant?.blocked);
  const part = (title: string, list: typeof all, empty: string) => <><h2>{title}</h2><Folk people={list.map((x) => x.p)} open={open} onOpen={setOpen} ask={ask} empty={busy ? "Уншиж байна…" : empty}
    onChange={(uid, grant) => setPeople((o) => o && o.map((p) => (p.uid === uid ? { ...p, grant } : p)))} /></>;
  return (
    <main className="ad-main" aria-busy={busy}>
      <div className="ad-head"><h1>Багц</h1><Again on={() => void load()} busy={busy} /></div>
      {bad && <p className="ad-bad" role="alert">{bad}</p>}
      <div className="ad-tiles" style={{ marginTop: 18 }}>
        {PLANS.filter((x) => x.price).map((x) => <Card key={x.id} name={`${x.name} авсан`} value={n(bought.filter((b) => b.now.plan === x.id).length)} note={`${n(x.price!)}₮ / 30 хоног`} />)}
        <Card name="Админ өгсөн" value={n(given.length)} note="үнэгүй" />
      </div>
      {part("Худалдаж авсан", bought, "Одоогоор алга")}
      {part("Админ өгсөн", given, "Одоогоор алга")}
      {stopped.length > 0 && part("Зогсоосон бүртгэл", stopped, "")}
      <p className="ad-note">Орсон мөнгийг qpay.asuu.app-ийн самбараас харна. Багцын эрхийг төлбөрөөс гадна скриптээр өгсөн бол тэр нь «Худалдаж авсан»-д орно.</p>
    </main>
  );
}

function Folk({ people, open, onOpen, ask, onChange, empty }: { people: Person[]; open: string | null; onOpen: (uid: string | null) => void; ask: ReturnType<typeof useAsk>; onChange: (uid: string, g: Grant) => void; empty: string }) {
  if (!people.length) return <p className="ad-none">{empty}</p>;
  return (
    <ul className="ad-folk">
      {people.map((p) => {
        const now = planOf(p), on = open === p.uid;
        return (
          <li key={p.uid} className="ad-card">
            <button type="button" aria-expanded={on} onClick={() => onOpen(on ? null : p.uid)}>
              <span className="ad-who">{p.email || "Устсан бүртгэл"}</span>
              <span className="ad-tag" data-plan={now.plan}>{p.grant?.blocked ? "Зогссон" : PLAN[now.plan]}</span>
              <small>{[...Object.keys(p.apps).map((k) => PLATFORMS[k]), p.last ? ago(p.last) : p.email ? "Багцаар хараахан яриагүй" : ""].filter(Boolean).join(" · ")}</small>
            </button>
            {on && <One p={p} ask={ask} onChange={(g) => onChange(p.uid, g)} />}
          </li>
        );
      })}
    </ul>
  );
}

/** One person: what they use, and what an admin can do about it. */
function One({ p, ask, onChange }: { p: Person; ask: ReturnType<typeof useAsk>; onChange: (g: Grant) => void }) {
  const [month, setMonth] = useState<Month | null>(null), [plan, setPlan] = useState<"plus" | "pro">("plus"), [days, setDays] = useState(30), [busy, setBusy] = useState(false), [note, setNote] = useState("");
  useEffect(() => { let on = true; void ask<Month>(`?what=person&uid=${p.uid}`).then((m) => { if (on) setMonth(m); }); return () => { on = false; }; }, [ask, p.uid]);
  const now = planOf(p), use = month?.use ?? {}, blocked = !!p.grant?.blocked;
  const save = async (g: { plan: Grant["plan"]; until: number; blocked: boolean }, said: string) => {
    if (busy) return; setBusy(true); setNote("");
    const ok = await ask<true>("", { uid: p.uid, ...g });
    setNote(ok ? said : BAD); if (ok) onChange({ ...g, by: "", at: new Date().toISOString() }); setBusy(false);
  };
  return (
    <div className="ad-one">
      <dl>
        <div><dt>Багц</dt><dd>{PLAN[now.plan]}{now.until ? `, ${dayAt(now.until)} хүртэл` : ""}{now.given ? " (админ өгсөн)" : ""}</dd></div>
        <div><dt>Төлсөн</dt><dd>{p.paid ? `${n(p.paid)}${p.paid > 9 ? "+" : ""} удаа` : "Үгүй"}</dd></div>
        <div><dt>Энэ сард</dt><dd>{month ? `${mins(month.ms)} минут, ${n(month.requests)} хүсэлт` : "…"}</dd></div>
        <div><dt>Анх, сүүлд</dt><dd>{p.since ? `${day(p.since)}, ${ago(p.last)}` : "–"}</dd></div>
        <div><dt>Төхөөрөмж</dt><dd>{Object.entries(p.apps).map(([k, v]) => `${PLATFORMS[k]}${v ? ` ${v}` : ""}`).join(", ") || "–"}</dd></div>
        <div><dt>Юу хийсэн</dt><dd>{by(use, FEATURES, 1).filter(([, v]) => v).map(([k, v]) => `${k} ${n(v)}`).join(", ") || "–"}</dd></div>
      </dl>
      <div className="ad-give">
        <select value={plan} onChange={(e) => setPlan(e.target.value as "plus")} aria-label="Багц"><option value="plus">Plus</option><option value="pro">Pro</option></select>
        <select value={days} onChange={(e) => setDays(Number(e.target.value))} aria-label="Хугацаа">{[7, 30, 90, 365].map((d) => <option key={d} value={d}>{d} хоног</option>)}</select>
        <button type="button" disabled={busy} onClick={() => void save({ plan, until: Math.floor(Date.now() / 1000) + days * 86400, blocked }, `${PLAN[plan]} өглөө. Аппад нь 2 минутын дотор нээгдэнэ.`)}>Багц өгөх</button>
      </div>
      <div className="ad-acts">
        {!!p.grant && p.grant.plan !== "free" && p.grant.until > Date.now() / 1000 && <button type="button" className="tl" disabled={busy} onClick={() => void save({ plan: "free", until: 0, blocked }, "Өгсөн багцыг буцаалаа.")}>Өгсөн багцыг буцаах</button>}
        <button type="button" className="tl" disabled={busy} onClick={() => { if (blocked || confirm(`${p.email} дуу, Зэв ашиглаж чадахгүй болно. Зогсоох уу?`)) void save({ plan: p.grant?.plan ?? "free", until: p.grant?.until ?? 0, blocked: !blocked }, blocked ? "Дахин нээлээ." : "Зогсоолоо."); }}>{blocked ? "Дахин нээх" : "Бүртгэлийг зогсоох"}</button>
      </div>
      <p className="ad-said" role="status">{note}</p>
    </div>
  );
}

export function Devices({ days }: { days: Day[] }) {
  const use = days.slice(-30).reduce<Record<string, number>>((a, d) => { for (const [k, v] of Object.entries(d.app.use)) a[k] = (a[k] ?? 0) + v; return a; }, {});
  return (
    <main className="ad-main">
      <div className="ad-head"><h1>Төхөөрөмж</h1></div>
      <p className="ad-note">Сүүлийн 30 хоногт юунаас, юу хийсэн бэ. Тоо нь хүсэлтийн тоо.</p>
      <div className="ad-lists"><Bars title="Юунаас" rows={by(use, PLATFORMS, 0)} /><Bars title="Юу хийсэн" rows={by(use, FEATURES, 1)} /></div>
      <section className="ad-card" style={{ marginTop: 12, overflowX: "auto" }}><h3>Хоёуланг нь хамт</h3>
        <table className="ad-grid"><thead><tr><th scope="col" />{Object.values(FEATURES).map((f) => <th key={f} scope="col">{f}</th>)}</tr></thead>
          <tbody>{Object.entries(PLATFORMS).filter(([k]) => Object.keys(use).some((u) => u.startsWith(k + "_"))).map(([k, name]) => <tr key={k}><th scope="row">{name}</th>{Object.keys(FEATURES).map((f) => <td key={f}>{n(use[`${k}_${f}`] ?? 0)}</td>)}</tr>)}</tbody></table></section>
    </main>
  );
}

const FREE_WRITES = 20000; // what Google's database gives a day without billing; each request writes three times
export function System(props: Props) {
  const ask = useAsk(props), [s, setS] = useState<State | null>(null), [busy, setBusy] = useState(true), [note, setNote] = useState(""), [bad, setBad] = useState("");
  const load = useCallback(async () => { setBusy(true); setBad(""); const r = await ask<State>("?what=system"); if (r) setS(r); else setBad(BAD); setBusy(false); }, [ask]);
  useEffect(() => { void load(); }, [load]);
  const save = async (requests: number, minutes: number, said: string) => {
    setBusy(true); setNote(""); const ok = await ask<true>("", { requests, ms: minutes * 6e4 }); setNote(ok ? said : BAD); setBusy(false); if (ok) await load();
  };
  const submit = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault(); const f = new FormData(e.currentTarget), minutes = Number(f.get("minutes")), requests = Number(f.get("requests"));
    if (confirm(`Өдөрт ${n(minutes)} минут, ${n(requests)} хүсэлт. Бүгдийг нь ашиглавал өдөрт $${(minutes * MINUTE).toFixed(1)} орчим. Хадгалах уу?`)) void save(requests, minutes, "Хадгаллаа.");
  };
  const off = s?.limit.requests === 0 || s?.limit.ms === 0, writes = (s?.today.requests ?? 0) * 3;
  const meter = (name: string, value: number, of: number, note: string) => <div className="ad-meter"><div className="ad-line"><span>{name}</span><span><b>{n(value)}</b> / {n(of)}</span></div><div><i data-near={of && value / of > 0.8 ? "" : undefined} style={{ width: `${of ? Math.min(100, (value / of) * 100) : 100}%` }} /></div><small>{note}</small></div>;
  return (
    <main className="ad-main" aria-busy={busy}>
      <div className="ad-head"><h1>Систем</h1><Again on={() => void load()} busy={busy} /></div>
      {bad && <p className="ad-bad" role="alert">{bad}</p>}
      {s && <>
        <div className="ad-tiles" style={{ marginTop: 18 }}>
          <Card name="Сервер" value={!s.api ? "Унтарсан" : s.api.up && s.api.ready ? "Ажиллаж байна" : "Доголдолтой"} note={s.api ? `${n(s.api.ms)} мс · ${s.api.version}` : "хариу өгсөнгүй"} />
          <Card name="Дуу таних" value={off ? "Зогсоосон" : "Нээлттэй"} />
          <Card name="Худалдаа" value={s.api?.selling ? "Нээлттэй" : "Хаалттай"} note={s.api?.selling ? undefined : "төлбөрийн данс холбоогүй"} />
        </div>
        <section className="ad-card"><h3>Өнөөдөр</h3>
          {meter("Ярьсан минут", s.today.ms / 6e4, s.limit.ms / 6e4, `Үнэгүй хэрэглэгчид 70%-ийг нь л эзэлж чадна, үлдсэн нь Plus, Pro-д. Бүгд ашиглавал $${((s.limit.ms / 6e4) * MINUTE).toFixed(1)}, одоогоор $${((s.today.ms / 6e4) * MINUTE).toFixed(2)} орчим`)}
          {meter("Хүсэлт", s.today.requests, s.limit.requests, `${n(s.today.people)} хүн`)}
          {meter("Firebase-ийн үнэгүй бичилт, ойролцоогоор", writes, FREE_WRITES, "Дүүрвэл Firebase төлбөртэй болтол дуу таних өдөртөө зогсоно")}
        </section>
        <section className="ad-card" style={{ marginTop: 12 }}><h3>Өдрийн дээд хэмжээ, бүх хүнд</h3>
          <form key={`${s.limit.requests}.${s.limit.ms}`} className="ad-limit" onSubmit={submit}>
            <label>Минут<input name="minutes" type="number" min={0} max={MOST.ms / 6e4} step={1} defaultValue={s.limit.ms / 6e4} required inputMode="numeric" /></label>
            <label>Хүсэлт<input name="requests" type="number" min={0} max={MOST.requests} step={1} defaultValue={s.limit.requests} required inputMode="numeric" /></label>
            <button disabled={busy}>Хадгалах</button>
          </form>
          <div className="ad-acts">{off ? <button type="button" className="tl" disabled={busy} onClick={() => void save(20000, 600, "Дахин нээлээ.")}>Дахин нээх (600 минут)</button>
            : <button type="button" className="tl" disabled={busy} onClick={() => { if (confirm("Дуу таних, Зэв бүх хүнд зогсоно. Гараар шивэх нь ажиллана. Зогсоох уу?")) void save(0, 0, "Бүгдийг зогсоолоо."); }}>Бүгдийг түр зогсоох</button>}</div>
          <p className="ad-said" role="status">{note}</p>
        </section>
        {s.reports.length > 0 && <><h2>Мэдэгдсэн хариулт</h2><p className="ad-note">Зэвийн буруу, доромж хариуг хүн өөрөө илгээсэн. Уншаад устгана.</p>
          <ul className="ad-folk">{s.reports.map((r) => <li key={r.id} className="ad-card ad-report"><p>{r.text}</p><div className="ad-acts"><small>{r.at.slice(0, 10).replaceAll("-", ".")}</small><button type="button" className="tl" disabled={busy} onClick={() => void (async () => { setBusy(true); setNote(""); const ok = await ask<true>("", { report: r.id }); setBusy(false); if (ok) await load(); else setNote(BAD); })()}>Уншсан, устгах</button></div></li>)}</ul></>}
      </>}
    </main>
  );
}
