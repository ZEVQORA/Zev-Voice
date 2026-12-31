"use client";
import { Suspense, useCallback, useEffect, useRef, useState, type FormEvent } from "react";
import { API, removeAccount, sendLink, type Session, type Trouble } from "@/lib/auth";
import type { Dict } from "@/lib/dict";
import { forget, refreshLogin, restore } from "@/lib/login";
import { CHANGED, entryHref, keep, kept, letterAfter, loginId, PAYING, WANTED, wantedOf, type Entry, type Letter } from "@/lib/entry";
import { useLang } from "@/lib/i18n";
import { PLANS } from "@/lib/plans";
import { OLD } from "@/lib/site";
import { Mark, Wordmark } from "../Logo";
import { LangSwitch } from "../Nav";
import Zevqora from "../Zevqora";
import Door from "./Door";
import Link from "./Link";
import Scene, { Quiet, type Say } from "./Scene";
import Shop, { Thanks, type Bill, type Cut, type Paid } from "./Shop";
import Wait, { Proved } from "./Wait";
import "./account.css";

/**
 * The same account as in the apps: what plan it has, how much is left, and paying for more. The plan stands in the
 * account itself, so what is bought here is open on the phone and the computer too.
 */
const TRY = "zev-pay-test", PAGES = [OLD + "/pay/", "https://byl.mn/"];
/** When to ask whether it was paid, in seconds after the person is back. The word of the payment service takes a moment. */
const ASK_AT = [0, 3, 6, 10, 15, 22, 30, 45];
type Usage = { share: number; left_seconds: number; today_seconds: number; resets: string };
type Mine = { linked: boolean | null; test: boolean; plan: "free" | "plus" | "pro"; until: number | null; limit: { seconds: number }; usage: Usage | null; prices: Record<"plus" | "pro", number> | null };

const PAUSE = 30_000, REST = 60_000, NONE: Letter = { is: "none" }; // between two letters: a pause for the hand, not a limit (the servers keep their own)

export default function Account() {
  const { t } = useLang(), a = t.account;
  const [who, setWho] = useState<Session | null>(), [said, setSaid] = useState(""), [first, setFirst] = useState("");
  const [letter, setLetter] = useState<Letter>(NONE), [proved, setProved] = useState(false), [say, setSay] = useState<Say | null>(null);
  const now = useRef<Session | null>(null), turn = useRef(0), sending = useRef(-1), moved = useRef(false);

  const [unavailable, setUnavailable] = useState(false), [wanted, setWanted] = useState<Paid | null>(null);
  const hold = useCallback((s: Session | null) => { now.current = s; setWho(s); }, []);
  const be = useCallback((s: Session | null, why = "", to: Entry = "in", email = "") => {
    turn.current++; moved.current = true; // answers still on their way to the last person are not for this one
    if (!s) { forget(now.current?.login); keep(PAYING, null); }
    setSaid(why); setFirst(email); setLetter(NONE); setProved(false); hold(s);
    if (location.pathname + location.search !== entryHref(to)) history.replaceState(null, "", entryHref(to));
    scrollTo(0, 0);
  }, [hold]);
  useEffect(() => {
    if (["pay", "byl"].some((k) => new URLSearchParams(location.search).get(k) === "test")) keep(TRY, true);
    const wants = wantedOf(location.search); if (wants) keep(WANTED, wants); // kept through signing in, also with Google
    setWanted(kept<Paid>(WANTED));
    let active = true;
    const mine = turn.current;
    void restore().then((s) => {
      if (active && mine === turn.current) hold(s);
    }, () => { if (active && mine === turn.current) setUnavailable(true); });
    return () => { active = false; };
  }, [hold]);
  // Drop the previous person's page, including any account or payment requests still in flight.
  useEffect(() => {
    const sync = () => {
      if (who !== undefined && loginId() !== (who?.login ?? null)) {
        turn.current++;
        keep(PAYING, null);
        location.reload();
      }
    };
    const storage = (e: StorageEvent) => { if (e.key === CHANGED || e.key === null) sync(); };
    addEventListener("storage", storage);
    addEventListener("pageshow", sync);
    addEventListener("focus", sync);
    return () => {
      removeEventListener("storage", storage);
      removeEventListener("pageshow", sync);
      removeEventListener("focus", sync);
    };
  }, [who]);

  /** Asks whether the address is confirmed. The newer token is kept either way. */
  const look = useCallback(async (): Promise<Trouble | "not" | null> => {
    const mine = turn.current; if (!now.current) return null;
    try { const s = await refreshLogin(now.current); if (mine !== turn.current) return null; hold(s); if (s.confirmed) setProved(true); return s.confirmed ? null : "not"; }
    catch (x) { return mine === turn.current ? (x as Trouble) : null; }
  }, [hold]);
  /** One letter for one press: never by itself, not on a reload and not when the language changes. The account is already made. */
  const send = useCallback(async (made: boolean) => {
    const mine = turn.current; if (sending.current === mine || !now.current) return; sending.current = mine;
    let left = false; setLetter({ is: "pending", made });
    try {
      if (now.current.until < Date.now() + 60_000) { const x = await look(); if (!x) return; if (x !== "not") throw x; }
      left = true; await sendLink(now.current);
      if (mine === turn.current) setLetter({ is: "accepted", made, until: Date.now() + PAUSE });
    } catch (x) { if (mine === turn.current) setLetter({ is: letterAfter(x, left && navigator.onLine), made, why: x as Trouble, until: x === "wait" ? Date.now() + REST : undefined }); }
    finally { if (sending.current === mine) sending.current = -1; }
  }, [look]);
  const waiting = !!who && !who.confirmed;
  // Back from the inbox in another tab: looked at once, quietly. Nothing is asked again and again.
  useEffect(() => {
    if (!waiting) return; let last = 0;
    const on = () => { if (document.visibilityState === "visible" && Date.now() - last > 5000) { last = Date.now(); void look(); } };
    document.addEventListener("visibilitychange", on); return () => document.removeEventListener("visibilitychange", on);
  }, [waiting, look]);

  const jump = moved.current, open = !!who?.confirmed && !proved;
  useEffect(() => { if (open) document.title = `${a.title} · Zev Voice`; }, [open, a.title]);
  if (unavailable) return <Scene say="used">
    <div className="ae-mid"><div className="ae-head"><p role="alert">{a.down}</p></div>
      <button type="button" className="ae-go" onClick={() => location.reload()}>{a.again}</button>
      <button type="button" className="ae-go is-quiet" onClick={() => { forget(loginId() ?? undefined); location.reload(); }}>{a.out}</button>
    </div>
  </Scene>;
  return <>
    {open ? (
      <div className="ea">
        <header className="lg-top"><a href="/" className="brand" aria-label="Zev Voice"><span className="brand-mark"><Mark /></span><Wordmark className="brand-word" /></a><LangSwitch id="account" /></header>
        <Mine who={who} onChange={be} />
        <footer className="lg-end"><Zevqora size={26} /><a href="/refund">{t.foot.refund}</a><a href="/terms">{t.foot.terms}</a><a href="/privacy">{t.foot.privacy}</a></footer>
      </div>
    ) : (
      <Scene say={proved ? "done" : waiting ? "mail" : say}>
        <Suspense fallback={<Quiet />}>
          {who === undefined ? <Quiet /> : proved && who ? <Proved email={who.email} onGo={() => { setProved(false); scrollTo(0, 0); }} />
            : who ? <Wait who={who} letter={letter} jump={jump} onCheck={look} onSend={() => void send(!!letter.made)} onOut={(to) => be(null, "", to, who.email)} />
            : <Door first={first} said={said || (wanted ? a.shop.enter.replace("{plan}", PLANS.find((p) => p.id === wanted)!.name) : "")} jump={jump} onSay={setSay} onIn={(s, made) => { be(s); if (made && !s.confirmed) void send(true); }} />}
        </Suspense>
      </Scene>
    )}
    <span className="sr-only" role="status">{open ? a.title : ""}</span>
  </>;
}

function Field({ name, label, ...rest }: { name: string; label: string } & React.InputHTMLAttributes<HTMLInputElement>) {
  const { t } = useLang(), [show, setShow] = useState(false), secret = rest.type === "password";
  return <>
    <label htmlFor={name}>{label}</label>
    <div className="ea-field"><input id={name} name={name} required {...rest} type={secret && show ? "text" : rest.type} />{secret && <button type="button" onClick={() => setShow(!show)} aria-pressed={show}>{show ? t.auth.hide : t.auth.show}</button>}</div>
  </>;
}

const time = (seconds: number, t: Dict) => {
  const m = Math.floor(seconds / 60), h = Math.floor(m / 60), a = t.account;
  return h ? `${h} ${a.hour}${m % 60 ? ` ${m % 60} ${a.min}` : ""}` : `${m} ${a.min}`;
};

function Mine({ who, onChange }: { who: Session; onChange: (s: Session | null, why?: string) => void }) {
  const { t, lang } = useLang(), a = t.account;
  const now = useRef(who), [mine, setMine] = useState<Mine | null>(null), [busy, setBusy] = useState(""), [note, setNote] = useState<{ text: string; bad?: boolean } | null>(null);
  const [gone, setGone] = useState(false), [sure, setSure] = useState(false), [cut, setCut] = useState<Cut | null>(null), [bill, setBill] = useState<Bill>(null), [got, setGot] = useState<Paid | null>(null);
  const [first] = useState(() => kept<Paid>(WANTED)), alive = useRef(true);
  const words = useRef(a); words.current = a;
  const leave = useCallback((why = "") => onChange(null, why), [onChange]);

  /** Asks our server as this person. A token that has run out is renewed first; `fresh` renews it anyway. */
  const ask = useCallback(async <V,>(method: "GET" | "POST" | "DELETE", path: string, body?: object, fresh = false): Promise<V> => {
    if (fresh || now.current.until < Date.now() + 60_000) { now.current = await refreshLogin(now.current); }
    let r: Response;
    try { r = await fetch(API + path, { method, headers: { Authorization: "Bearer " + now.current.token, ...(body ? { "Content-Type": "application/json" } : {}) }, body: body && JSON.stringify(body), signal: AbortSignal.timeout(20000) }); } catch { throw "network" satisfies Trouble; }
    if (r.status === 401) throw "again" satisfies Trouble;
    if (r.status === 429 && path === "/v1/code") throw "wait" satisfies Trouble;
    if (!r.ok) throw (await r.json().catch(() => null))?.error?.code?.match(/^code_(\w+)$/)?.[1] ?? ("failed" satisfies Trouble);
    return r.json();
  }, []);
  const load = useCallback(async (fresh = false) => {
    setGone(false);
    try {
      const [m, c] = await Promise.all([ask<Omit<Mine, "prices" | "test" | "linked">>("GET", "/v1/account", undefined, fresh), fetch(API + "/v1/config").then((r) => r.json()).catch(() => null)]);
      setMine((old) => ({ ...m, linked: old?.linked ?? null, prices: c?.prices ?? null, test: c?.byl_test === true && kept(TRY) === true }));
      if (c?.mcp) ask<{ linked: boolean }>("GET", "/v1/about").then(({ linked }) => setMine((old) => old && { ...old, linked }), () => {}); // the page does not wait for it
    } catch (x) { if (x === "again") leave(words.current.error.again); else setGone(true); }
  }, [ask, leave]);
  /** The return URL is never proof of payment: the server is asked for what the payment service told it. True when there is nothing more to ask. */
  const look = useCallback(async (id: number): Promise<boolean> => {
    try {
      const { plan, paid, test } = await ask<{ plan: string | null; paid: boolean; test: boolean }>("POST", `/v1/checkout/${id}`);
      if (paid && test) { keep(PAYING, null); setBill(null); setNote({ text: words.current.testPaid }); return true; }
      if (!plan) return false;
      keep(PAYING, null); keep(WANTED, null); await load(true); setBill(null); setNote(null); setCut(null); setGot(plan as Paid); scrollTo({ top: 0 }); return true;
    } catch (x) { if (x !== "again") return false; leave(words.current.error.again); return true; }
  }, [ask, load, leave]);
  const check = async () => {
    const id = kept<number>(PAYING); if (!id || busy) return; setBusy("check"); setNote(null);
    if (!(await look(id))) setNote({ text: a.unpaid }); setBusy("");
  };
  const begun = useRef(false);
  useEffect(() => {
    alive.current = true;
    if (!begun.current) {
      begun.current = true;
      const id = kept<number>(PAYING), no = new URLSearchParams(location.search).has("no"); if (id) setBill("looking");
      void (async () => {
        await load(); if (!id) return;
        const since = Date.now();
        for (const at of no ? [0] : ASK_AT) { // somebody who turned back is asked about once: they may have paid after all
          await new Promise((r) => setTimeout(r, Math.max(0, since + at * 1000 - Date.now())));
          if (!alive.current || kept<number>(PAYING) !== id || await look(id)) return;
        }
        if (no) { keep(PAYING, null); setBill(null); setNote({ text: `${words.current.shop.no}` }); } else setBill("waiting");
      })();
    }
    return () => { alive.current = false; };
  }, [load, look]);
  /** Free days open at once; a discount is kept here and goes along when the plan is bought. */
  const redeem = async (typed: string): Promise<boolean> => {
    if (busy) return false; setBusy("code"); setNote(null); let good = false;
    try {
      const c = await ask<{ code: string; plan: string; percent: number; until: number | null; prices: Cut["prices"] | null }>("POST", "/v1/code", { code: typed }); good = true;
      if (c.percent) { setCut({ code: c.code, prices: c.prices ?? {} }); setNote({ text: (mine?.prices ? a.code.off : a.code.later).replace("{n}", String(c.percent)) }); }
      else { await load(); setNote({ text: a.code.open.replace("{plan}", PLANS.find((p) => p.id === c.plan)?.name ?? "").replace("{date}", day(new Date((c.until ?? 0) * 1000))) }); }
    } catch (x) { if (x === "again") { leave(a.error.again); return false; } const why = x as keyof typeof a.code.bad; setNote({ text: a.code.bad[why] ?? a.error[x as Trouble] ?? a.error.failed, bad: true }); }
    setBusy(""); return good;
  };
  const buy = async (plan: string) => {
    if (busy) return; setBusy(plan); setNote(null);
    try {
      const page = await ask<{ id: number; url: string }>("POST", "/v1/checkout", { plan, test: !!mine?.test, ...(!mine?.test && cut?.prices[plan as "plus"] ? { code: cut.code } : {}) });
      if (!PAGES.some((p) => page.url.startsWith(p))) throw "failed";
      keep(PAYING, page.id); keep(WANTED, plan); location.href = page.url; // the button stays busy until the payment page is there
    } catch (x) { if (x === "again") return leave(a.error.again); setNote({ text: x === "network" ? a.error.network : a.noPage, bad: true }); setBusy(""); }
  };
  useEffect(() => { const back = (e: PageTransitionEvent) => { if (e.persisted) { setBusy(""); if (kept<number>(PAYING)) setBill("waiting"); } }; addEventListener("pageshow", back); return () => removeEventListener("pageshow", back); }, []);

  const day = (d: Date, year = true) => (lang === "mn" ? `${year ? `${d.getFullYear()} оны ` : ""}${d.getMonth() + 1} сарын ${d.getDate()}` : d.toLocaleDateString("en-US", { month: "long", day: "numeric", ...(year ? { year: "numeric" } : {}) }));
  const plan = mine && PLANS.find((p) => p.id === mine.plan), u = mine?.usage;
  const shop = mine && <Shop plan={mine.plan} until={mine.until} prices={mine.prices} cut={cut} busy={busy} bill={bill} first={first} day={day} onBuy={(p) => void buy(p)} onCheck={() => void check()} onCode={redeem} />;
  return (
    <main className="ac-main" aria-busy={!mine && !gone}>
      <div className="ac-head"><div><h1>{a.title}</h1><p>{who.email}</p></div><button type="button" className="tl" onClick={() => leave()}>{a.out}</button></div>
      {note && <p className="ac-said" role={note.bad ? "alert" : "status"}>{note.text}</p>}
      {gone && <section className="ac-card"><p>{a.down}</p><button type="button" className="ac-do" onClick={() => void load()}>{a.again}</button></section>}
      {got && mine && <Thanks plan={got} till={day(new Date((mine.until ?? 0) * 1000))} onClose={() => setGot(null)} />}
      {plan && mine && !got && <>
        {(first || bill) && shop}
        <section className="ac-card">
          <div className="ac-plan"><b>{plan.name}</b><span>{mine.until && plan.id !== "free" ? a.till.replace("{date}", day(new Date(mine.until * 1000))) : a.free}</span></div>
          {u && <>
            <div className="ac-line"><span>{a.month}</span><span><b>{a.left.replace("{left}", time(u.left_seconds, t))}</b> {a.all.replace("{all}", time(mine.limit.seconds, t))}</span></div>
            <div className="ac-bar" role="img" aria-label={`${Math.round((1 - u.share) * 100)}%`}><i style={{ width: `${Math.max(0, 1 - u.share) * 100}%` }} /></div>
            <p className="ac-small">{u.left_seconds ? "" : a.gone.replace("{n}", `${u.today_seconds} ${lang === "mn" ? "секунд" : "seconds"}`) + " "}{a.fresh.replace("{date}", day(new Date(u.resets + "T00:00:00"), false))}</p>
          </>}
        </section>
        {mine.test && <section className="ac-card">
          <h2>{a.testTitle}</h2>
          <p className="ac-small">{a.testNotice}</p>
          <button type="button" className="ac-do" disabled={!!busy} onClick={() => { if (!kept<number>(PAYING) || confirm(a.testAgain)) void buy("plus"); }}>{busy === "plus" ? a.busy : a.testButton}</button>
        </section>}
        {!first && !bill && shop}
        {mine.linked !== null && <Link linked={mine.linked} ask={ask} onAgain={() => leave(a.error.again)} />}
      </>}
      <div className="ac-ways"><a className="tl" href="/download">{a.get}</a>{!sure && <button type="button" className="tl" onClick={() => setSure(true)}>{a.remove}</button>}</div>
      {sure && <Remove who={now.current} onKeep={() => setSure(false)} onGone={() => leave(a.removed)} />}
    </main>
  );
}

/** For good, so it asks for the password again, or for a fresh sign-in with Google. */
function Remove({ who, onKeep, onGone }: { who: Session; onKeep: () => void; onGone: () => void }) {
  const { t } = useLang(), a = t.account, [title, text, go, stay] = a.sure, [busy, setBusy] = useState(false), [bad, setBad] = useState<Trouble | null>(null);
  const submit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault(); if (busy) return; const password = String(new FormData(e.currentTarget).get("password") ?? ""); setBusy(true); setBad(null);
    try { await removeAccount(who, password); onGone(); } catch (x) { setBad(x as Trouble); setBusy(false); }
  };
  return (
    <section className="ac-card">
      <h2>{title}</h2><p className="ac-small">{text}</p>
      <form onSubmit={submit}>
        <input type="email" name="username" autoComplete="username" value={who.email} readOnly hidden />
        {!who.google && <Field name="password" label={a.password} type="password" autoComplete="current-password" />}
        <div className="ac-two"><button className="ac-do is-red" disabled={busy}>{busy ? a.busy : go}</button><button type="button" className="ac-do is-soft" onClick={onKeep}>{stay}</button></div>
        {bad && <p className="ac-said" role="alert">{a.error[bad]}</p>}
      </form>
    </section>
  );
}
