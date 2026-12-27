"use client";
import { useCallback, useEffect, useRef, useState, type FormEvent } from "react";
import { API, enter, removeAccount, renew, sendLink, sendReset, type Session, type Trouble } from "@/lib/auth";
import type { Dict } from "@/lib/dict";
import { useLang } from "@/lib/i18n";
import { PLANS } from "@/lib/plans";
import { money, span } from "@/lib/price";
import { Mark, Wordmark } from "../Logo";
import { LangSwitch } from "../Nav";
import Zevqora from "../Zevqora";
import "./account.css";

/**
 * The same account as in the apps: what plan it has, how much is left, and paying for more. The plan stands in the
 * account itself, so what is bought here is open on the phone and the computer too. Kept in this tab only.
 */
const KEEP = "zev-account", PAYING = "zev-paying";
type Usage = { share: number; left_seconds: number; today_seconds: number; resets: string };
type Mine = { plan: "free" | "plus" | "pro"; until: number | null; limit: { seconds: number }; usage: Usage | null; prices: Record<"plus" | "pro", number> | null };
const kept = <V,>(k: string): V | null => { try { return JSON.parse(sessionStorage.getItem(k) ?? "null"); } catch { return null; } };
const keep = (k: string, v: unknown) => { try { if (v === null) sessionStorage.removeItem(k); else sessionStorage.setItem(k, JSON.stringify(v)); } catch {} };

export default function Account() {
  const { t } = useLang(), a = t.account;
  const [who, setWho] = useState<Session | null>(), [said, setSaid] = useState("");
  useEffect(() => setWho(kept<Session>(KEEP)), []);
  const be = useCallback((s: Session | null, why = "") => { keep(KEEP, s); if (!s) keep(PAYING, null); setSaid(why); setWho(s); }, []);
  return (
    <div className="ea">
      <header className="lg-top"><a href="/" className="brand" aria-label="Zev Voice"><span className="brand-mark"><Mark /></span><Wordmark className="brand-word" /></a><LangSwitch id="account" /></header>
      {who === undefined ? <main className="ea-main" /> : !who ? <Door said={said} onIn={be} /> : !who.confirmed ? <Wait who={who} onChange={be} /> : <Mine who={who} onChange={be} />}
      <footer className="lg-end"><Zevqora size={26} /><a href="/refund">{t.foot.refund}</a><a href="/terms">{t.foot.terms}</a><a href="/privacy">{t.foot.privacy}</a></footer>
      <span className="sr-only" role="status">{who ? a.title : ""}</span>
    </div>
  );
}

function Field({ name, label, ...rest }: { name: string; label: string } & React.InputHTMLAttributes<HTMLInputElement>) {
  const { t } = useLang(), [show, setShow] = useState(false), secret = rest.type === "password";
  return <>
    <label htmlFor={name}>{label}</label>
    <div className="ea-field"><input id={name} name={name} required {...rest} type={secret && show ? "text" : rest.type} />{secret && <button type="button" onClick={() => setShow(!show)} aria-pressed={show}>{show ? t.auth.hide : t.auth.show}</button>}</div>
  </>;
}

/** Sign in, make an account, or ask for a new password: one small form. */
function Door({ said, onIn }: { said: string; onIn: (s: Session) => void }) {
  const { t } = useLang(), a = t.account;
  const [mode, setMode] = useState<"in" | "up" | "forgot">("in"), [busy, setBusy] = useState(false), [bad, setBad] = useState<Trouble | null>(null), [sent, setSent] = useState(false);
  const turn = (m: typeof mode) => { setMode(m); setBad(null); setSent(false); };
  const submit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault(); if (busy) return;
    const f = new FormData(e.currentTarget), email = String(f.get("email")).trim(), password = String(f.get("password") ?? "");
    setBusy(true); setBad(null); setSent(false);
    try {
      if (mode === "forgot") { await sendReset(email); setSent(true); }
      else {
        const s = await enter(mode === "up" ? "signUp" : "signInWithPassword", email, password);
        if (mode === "up") await sendLink(s).catch(() => {}); // the next screen can send it again
        return onIn(s);
      }
    } catch (x) { setBad(x as Trouble); }
    setBusy(false);
  };
  return (
    <main className="ea-main">
      <h1 className="h-m">{mode === "in" ? a.title : mode === "up" ? a.up : a.forgot}</h1>
      <p className="lead">{mode === "in" ? a.lead : mode === "up" ? a.newLead : a.forgotLead}</p>
      <form onSubmit={submit}>
        <Field name="email" label={a.email} type="email" autoComplete="username" />
        {mode !== "forgot" && <Field key={mode} name="password" label={a.password} type="password" autoComplete={mode === "up" ? "new-password" : "current-password"} minLength={mode === "up" ? 8 : undefined} />}
        <button className="ea-go" disabled={busy}>{busy ? a.busy : mode === "in" ? a.in : mode === "up" ? a.up : a.send}</button>
        <p className="ea-note" role={bad ? "alert" : "status"} data-bad={bad ? "" : undefined}>{bad ? a.error[bad] : sent ? a.sent : mode === "up" ? a.agree : said}</p>
      </form>
      <div className="ac-ways">
        {mode === "in" ? <><button type="button" className="tl" onClick={() => turn("up")}>{a.up}</button><button type="button" className="tl" onClick={() => turn("forgot")}>{a.forgot}</button></>
          : <button type="button" className="tl" onClick={() => turn("in")}>{a.back}</button>}
      </div>
    </main>
  );
}

/** The address is not confirmed yet: the server lets nobody in before that. */
function Wait({ who, onChange }: { who: Session; onChange: (s: Session | null) => void }) {
  const { t } = useLang(), a = t.account, [title, text, done, again, sent, not] = a.confirm;
  const [busy, setBusy] = useState(false), [note, setNote] = useState(""), [bad, setBad] = useState(false);
  const run = async (work: () => Promise<string>) => {
    if (busy) return; setBusy(true); setNote("");
    try { setNote(await work()); setBad(false); } catch (x) { setNote(a.error[x as Trouble]); setBad(true); }
    setBusy(false);
  };
  return (
    <main className="ea-main">
      {/* eslint-disable-next-line @next/next/no-img-element */}
      <img src="/art/temuge-listen-1040.webp" alt="" width={260} height={260} />
      <h1 className="h-m">{title}</h1>
      <p className="lead">{text.replace("{email}", who.email)}</p>
      <form onSubmit={(e) => { e.preventDefault(); void run(async () => { const s = await renew(who); if (s.confirmed) { onChange(s); return ""; } return not; }); }}>
        <button className="ea-go" disabled={busy}>{busy ? a.busy : done}</button>
        <p className="ea-note" role={bad ? "alert" : "status"}>{note}</p>
      </form>
      <div className="ac-ways"><button type="button" className="tl" onClick={() => void run(async () => { await sendLink(who); return sent; })}>{again}</button><button type="button" className="tl" onClick={() => onChange(null)}>{a.out}</button></div>
    </main>
  );
}

const time = (seconds: number, t: Dict) => {
  const m = Math.floor(seconds / 60), h = Math.floor(m / 60), a = t.account;
  return h ? `${h} ${a.hour}${m % 60 ? ` ${m % 60} ${a.min}` : ""}` : `${m} ${a.min}`;
};

function Mine({ who, onChange }: { who: Session; onChange: (s: Session | null, why?: string) => void }) {
  const { t, lang } = useLang(), a = t.account;
  const now = useRef(who), [mine, setMine] = useState<Mine | null>(null), [busy, setBusy] = useState(""), [note, setNote] = useState<{ text: string; bad?: boolean } | null>(null), [paying, setPaying] = useState<number | null>(null);
  const [gone, setGone] = useState(false), [sure, setSure] = useState(false);
  const words = useRef(a); words.current = a;
  const leave = useCallback((why = "") => onChange(null, why), [onChange]);

  /** Asks our server as this person. A token that has run out is renewed first; `fresh` renews it anyway. */
  const ask = useCallback(async <V,>(method: "GET" | "POST", path: string, body?: object, fresh = false): Promise<V> => {
    if (fresh || now.current.until < Date.now() + 60_000) { now.current = await renew(now.current); keep(KEEP, now.current); }
    let r: Response;
    try { r = await fetch(API + path, { method, headers: { Authorization: "Bearer " + now.current.token, ...(body ? { "Content-Type": "application/json" } : {}) }, body: body && JSON.stringify(body), signal: AbortSignal.timeout(20000) }); } catch { throw "network" satisfies Trouble; }
    if (r.status === 401) throw "again" satisfies Trouble;
    if (!r.ok) throw "failed" satisfies Trouble;
    return r.json();
  }, []);
  const load = useCallback(async (fresh = false) => {
    setGone(false);
    try {
      const [m, c] = await Promise.all([ask<Omit<Mine, "prices">>("GET", "/v1/account", undefined, fresh), fetch(API + "/v1/config").then((r) => r.json()).catch(() => null)]);
      setMine({ ...m, prices: c?.prices ?? null });
    } catch (x) { if (x === "again") leave(words.current.error.again); else setGone(true); }
  }, [ask, leave]);
  /** Only our server can say that it was paid, after asking the payment service itself. */
  const check = useCallback(async (id: number, asked: boolean) => {
    setBusy("check"); if (asked) setNote(null);
    try {
      const { plan } = await ask<{ plan: string | null }>("POST", `/v1/checkout/${id}`);
      if (plan) { keep(PAYING, null); setPaying(null); await load(true); setNote({ text: words.current.paid.replace("{plan}", PLANS.find((p) => p.id === plan)?.name ?? "") }); }
      else setNote({ text: words.current.unpaid });
    } catch (x) { if (x === "again") leave(words.current.error.again); else setNote({ text: words.current.error[x as Trouble], bad: true }); }
    setBusy("");
  }, [ask, load, leave]);
  const begun = useRef(false);
  useEffect(() => {
    if (begun.current) return; begun.current = true;
    const id = kept<number>(PAYING); setPaying(id); void load().then(() => { if (id) void check(id, false); });
  }, [load, check]);
  const buy = async (plan: string) => {
    if (busy) return; setBusy(plan); setNote(null);
    try {
      const page = await ask<{ id: number; url: string }>("POST", "/v1/checkout", { plan });
      if (!page.url.startsWith("https://byl.mn/")) throw "failed";
      keep(PAYING, page.id); location.href = page.url; // the button stays busy until the payment page is there
    } catch (x) { if (x === "again") return leave(a.error.again); setNote({ text: x === "network" ? a.error.network : a.noPage, bad: true }); setBusy(""); }
  };
  useEffect(() => { const back = (e: PageTransitionEvent) => { if (e.persisted) { setBusy(""); setPaying(kept<number>(PAYING)); } }; addEventListener("pageshow", back); return () => removeEventListener("pageshow", back); }, []);

  const day = (d: Date, year = true) => (lang === "mn" ? `${year ? `${d.getFullYear()} оны ` : ""}${d.getMonth() + 1} сарын ${d.getDate()}` : d.toLocaleDateString("en-US", { month: "long", day: "numeric", ...(year ? { year: "numeric" } : {}) }));
  const plan = mine && PLANS.find((p) => p.id === mine.plan), u = mine?.usage;
  return (
    <main className="ac-main" aria-busy={!mine && !gone}>
      <div className="ac-head"><div><h1>{a.title}</h1><p>{who.email}</p></div><button type="button" className="tl" onClick={() => leave()}>{a.out}</button></div>
      {note && <p className="ac-said" role={note.bad ? "alert" : "status"}>{note.text}</p>}
      {gone && <section className="ac-card"><p>{a.down}</p><button type="button" className="ac-do" onClick={() => void load()}>{a.again}</button></section>}
      {plan && mine && <>
        <section className="ac-card">
          <div className="ac-plan"><b>{plan.name}</b><span>{mine.until && plan.id !== "free" ? a.till.replace("{date}", day(new Date(mine.until * 1000))) : a.free}</span></div>
          {u && <>
            <div className="ac-line"><span>{a.month}</span><span><b>{a.left.replace("{left}", time(u.left_seconds, t))}</b> {a.all.replace("{all}", time(mine.limit.seconds, t))}</span></div>
            <div className="ac-bar" role="img" aria-label={`${Math.round((1 - u.share) * 100)}%`}><i style={{ width: `${Math.max(0, 1 - u.share) * 100}%` }} /></div>
            <p className="ac-small">{u.left_seconds ? "" : a.gone.replace("{n}", `${u.today_seconds} ${lang === "mn" ? "секунд" : "seconds"}`) + " "}{a.fresh.replace("{date}", day(new Date(u.resets + "T00:00:00"), false))}</p>
          </>}
        </section>
        <section className="ac-card">
          <h2>{a.plans}</h2>
          {paying && <button type="button" className="ac-do" disabled={!!busy} onClick={() => void check(paying, true)}>{busy === "check" ? a.busy : a.check}</button>}
          <ul className="ac-list">
            {PLANS.filter((p) => p.price).map((p) => (
              <li key={p.id}>
                <div><b>{p.name}</b><span>{a.time.replace("{time}", span(p.minutes, t))}</span></div>
                <div className="ac-cost"><b>{money(mine.prices?.[p.id as "plus"] ?? p.price ?? 0)}</b><span>{t.price.month}</span></div>
                {mine.prices && <button type="button" className={paying ? "ac-do is-soft" : "ac-do"} disabled={!!busy} onClick={() => void buy(p.id)}>{busy === p.id ? a.busy : mine.plan === p.id ? a.more : a.pay.replace("{plan}", p.name)}</button>}
              </li>
            ))}
          </ul>
          <p className="ac-small">{mine.prices ? a.once : a.shut} <a href="/refund">{a.rules}</a></p>
        </section>
      </>}
      <div className="ac-ways"><a className="tl" href="/download">{a.get}</a>{!sure && <button type="button" className="tl" onClick={() => setSure(true)}>{a.remove}</button>}</div>
      {sure && <Remove who={now.current} onKeep={() => setSure(false)} onGone={() => leave(a.removed)} />}
    </main>
  );
}

/** For good, so it asks for the password again. */
function Remove({ who, onKeep, onGone }: { who: Session; onKeep: () => void; onGone: () => void }) {
  const { t } = useLang(), a = t.account, [title, text, go, stay] = a.sure, [busy, setBusy] = useState(false), [bad, setBad] = useState<Trouble | null>(null);
  const submit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault(); if (busy) return; const password = String(new FormData(e.currentTarget).get("password")); setBusy(true); setBad(null);
    try { await removeAccount(who, password); onGone(); } catch (x) { setBad(x as Trouble); setBusy(false); }
  };
  return (
    <section className="ac-card">
      <h2>{title}</h2><p className="ac-small">{text}</p>
      <form onSubmit={submit}>
        <input type="email" name="username" autoComplete="username" value={who.email} readOnly hidden />
        <Field name="password" label={a.password} type="password" autoComplete="current-password" />
        <div className="ac-two"><button className="ac-do is-red" disabled={busy}>{busy ? a.busy : go}</button><button type="button" className="ac-do is-soft" onClick={onKeep}>{stay}</button></div>
        {bad && <p className="ac-said" role="alert">{a.error[bad]}</p>}
      </form>
    </section>
  );
}
