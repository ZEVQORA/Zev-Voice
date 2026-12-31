"use client";
import { useSearchParams } from "next/navigation";
import { useEffect, useLayoutEffect, useRef, useState, type FormEvent, type MouseEvent } from "react";
import { askGoogle, enter, hasGoogle, sendReset, type Session } from "@/lib/auth";
import { remember } from "@/lib/login";
import { check, entryHref, entryOf, LEAST, place, type Bad, type Entry } from "@/lib/entry";
import { useLang } from "@/lib/i18n";
import Field from "./Field";
import { useHum } from "./Clouds";
import { Onward, Title, type Say } from "./Scene";

type Now = { mode: Entry; busy?: boolean; away?: boolean; bad?: Bad; loud?: boolean; sent?: boolean };

/**
 * Sign in, make an account, or ask for a new password. The address says which (lib/entry.ts), so a reload, Back and a
 * link from anywhere show the same form. The email stays when the form changes, a password never does.
 */
export default function Door({ first, said, jump, onIn, onSay }: {
  first: string; said: string; jump: boolean; onIn: (s: Session, made: boolean) => void; /** What the clouds are to say while this form is here. */ onSay: (say: Say | null) => void;
}) {
  const { t } = useLang(), a = t.account, mode = entryOf(useSearchParams().toString()), words = a[mode];
  const [state, setState] = useState<Now>({ mode }), now: Now = state.mode === mode ? state : { mode };
  const form = useRef<HTMLFormElement>(null), turn = useRef(0), flying = useRef(false), [google, setGoogle] = useState(true); // there until the server says it is not, so that nothing jumps
  const { busy, bad, sent, away } = now;
  useEffect(() => { let here = true; void hasGoogle().then((on) => { if (here) setGoogle(on); }); return () => { here = false; }; }, []);
  // Back from Google's page without choosing: the browser may show this page as it was left.
  useEffect(() => { const back = (e: PageTransitionEvent) => { if (e.persisted) { flying.current = false; setState({ mode }); } }; addEventListener("pageshow", back); return () => removeEventListener("pageshow", back); }, [mode]);

  // Each visit to a form starts clean, and whatever is still on its way when it is left belongs to nobody.
  useEffect(() => { setState({ mode }); return () => { turn.current++; flying.current = false; }; }, [mode]);
  useLayoutEffect(() => { onSay(mode === "forgot" ? "mail" : mode); }, [mode, onSay]);
  useLayoutEffect(() => () => onSay(null), [onSay]);
  useHum(!!away);
  useEffect(() => { if (bad && bad.at !== "form") form.current?.querySelector<HTMLElement>(bad.at === "email" ? "#email" : "#password")?.focus(); }, [bad]);

  const tell = (b: Bad) => setState({ mode, bad: b, loud: document.activeElement?.id === (b.at === "email" ? "email" : "password") });
  const submit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault(); if (flying.current) return;
    const f = new FormData(e.currentTarget), email = String(f.get("email")).trim(), password = String(f.get("password") ?? "");
    const wrong = check(mode, email, password); if (wrong) return tell(wrong);
    flying.current = true; const mine = turn.current; setState({ mode, busy: true });
    try {
      if (mode === "forgot") { await sendReset(email); if (mine === turn.current) setState({ mode, sent: true }); }
      else {
        const s = await enter(mode === "up" ? "signUp" : "signInWithPassword", email, password);
        if (mine !== turn.current) return;
        const active = await remember(s);
        if (mine === turn.current) onIn(active, mode === "up");
      }
    } catch (x) { if (mine === turn.current) tell(place(mode, x)); }
    finally { if (mine === turn.current) flying.current = false; }
  };

  const go = async () => {
    if (flying.current) return; flying.current = true; const mine = turn.current; setState({ mode, away: true });
    try { await askGoogle(); } // the button stays busy until Google's page is there
    catch (x) { if (mine === turn.current) { flying.current = false; tell({ at: "form", say: x === "network" ? "network" : "failed" }); } }
  };

  /** Another form of this page: an ordinary address, opened without loading everything again. */
  const way = (to: Entry, text: string, className = "ae-link") => (
    <a href={entryHref(to)} className={className} onClick={(e: MouseEvent) => {
      if (e.metaKey || e.ctrlKey || e.shiftKey || e.altKey || e.button) return;
      e.preventDefault(); if (flying.current) return;
      history.pushState(null, "", entryHref(to));
    }}>{text}</a>
  );
  const clear = () => { if (bad) setState({ mode }); };
  const both = bad?.at === "both", mail = bad?.at === "email", pass = both || bad?.at === "password";

  return (
    <div className={sent ? "ae-mid" : "ae-form"}>
      <div className="ae-head" key={mode + !!sent}>
        <Title view={mode + !!sent} jump={jump}>{sent ? a.sent[0] : words.title}</Title>
        {(sent || words.lead) && <p role={sent ? "status" : undefined}>{sent ? a.sent[1] : words.lead}</p>}
      </div>
      {said && !bad && !sent && mode === "in" && <p className="ae-said" role="status">{said}</p>}
      {/* It stays in the page when the letter is on its way, so that the address is still there to be put right. */}
      {google && mode !== "forgot" && !sent && <>
        <button type="button" className="ae-go is-google" aria-disabled={away} onClick={() => void go()}><Google />{away ? a.google.busy : a.google.go}</button>
        <p className="ae-or">{a.google.or}</p>
      </>}
      <form ref={form} method="post" noValidate hidden={sent} onSubmit={submit} aria-busy={busy}>
        <Field name="email" label={a.email} type="email" inputMode="email" autoComplete="username" enterKeyHint={mode === "forgot" ? "send" : "next"} defaultValue={first} onChange={clear}
          bad={mail || both} loud={now.loud} by={both ? "password-note" : undefined} note={mail && bad && <>{a.error[bad.say]}{bad.say === "exists" && <> {way("in", a.in.go)}</>}</>} />
        {mode !== "forgot" && <Field key={mode} name="password" label={a.password} type="password" autoComplete={mode === "up" ? "new-password" : "current-password"} minLength={mode === "up" ? LEAST : undefined} enterKeyHint="go" onChange={clear}
          bad={pass} loud={now.loud} note={pass && bad ? a.error[bad.say] : mode === "up" ? a.hint : undefined} />}
        {mode === "in" && <p className="ae-lost">{way("forgot", a.forgot.ask)}</p>}
        <p className="ae-trouble" role="alert">{bad?.at === "form" ? a.error[bad.say] : ""}</p>
        <button className="ae-go" aria-disabled={busy}>{busy ? words.busy : words.go}<Onward busy={busy} /></button>
        {(mode === "up" || google && mode === "in") && <p className="ae-small">{a.agree.map((w, i) => (i % 2 ? <a key={i} href={i === 1 ? "/terms" : "/privacy"} target="_blank" rel="noopener">{w}<span className="sr-only"> ({a.tab})</span></a> : w))}</p>}
      </form>
      {sent ? <>
        {way("in", a.in.go, "ae-go")}
        <button type="button" className="ae-go is-quiet" onClick={() => setState({ mode })}>{a.sent[2]}</button>
      </> : <p className="ae-other">{mode === "in" ? <>{a.up.ask} {way("up", a.up.go)}</> : mode === "up" ? <>{a.in.ask} {way("in", a.in.go)}</> : way("in", a.back)}</p>}
    </div>
  );
}

/** Google's own mark, in its own colours, as its rules for sign-in buttons ask. */
const Google = () => (
  <svg viewBox="0 0 48 48" width="20" height="20" aria-hidden="true">
    <path fill="#4285F4" d="M45.1 24.5c0-1.6-.1-3.1-.4-4.5H24v8.5h11.8c-.5 2.8-2.1 5.1-4.4 6.7v5.5h7.1c4.2-3.8 6.6-9.5 6.6-16.2z" />
    <path fill="#34A853" d="M24 46c5.9 0 10.9-2 14.5-5.3l-7.1-5.5c-2 1.3-4.5 2.1-7.4 2.1-5.7 0-10.5-3.9-12.3-9H4.4v5.7C8 41.1 15.4 46 24 46z" />
    <path fill="#FBBC05" d="M11.7 28.3c-.4-1.3-.7-2.8-.7-4.3s.3-2.9.7-4.3V14H4.4C2.9 17 2 20.4 2 24s.9 7 2.4 10l7.3-5.7z" />
    <path fill="#EA4335" d="M24 10.7c3.2 0 6.1 1.1 8.4 3.3l6.3-6.3C34.9 4.2 29.9 2 24 2 15.4 2 8 6.9 4.4 14l7.3 5.7c1.8-5.1 6.6-9 12.3-9z" />
  </svg>
);
