"use client";
import { useSearchParams } from "next/navigation";
import { useEffect, useRef, useState, type FormEvent, type MouseEvent } from "react";
import { enter, sendReset, type Session } from "@/lib/auth";
import { check, entryHref, entryOf, LEAST, place, type Bad, type Entry } from "@/lib/entry";
import { useLang } from "@/lib/i18n";
import Field from "./Field";
import { Onward, Title } from "./Scene";

type Now = { mode: Entry; busy?: boolean; bad?: Bad; loud?: boolean; sent?: boolean };

/**
 * Sign in, make an account, or ask for a new password. The address says which (lib/entry.ts), so a reload, Back and a
 * link from anywhere show the same form. The email stays when the form changes, a password never does.
 */
export default function Door({ first, said, jump, onIn, onMail }: {
  first: string; said: string; jump: boolean; onIn: (s: Session, made: boolean) => void; /** A letter may be on its way. */ onMail: (on: boolean) => void;
}) {
  const { t } = useLang(), a = t.account, mode = entryOf(useSearchParams().toString()), words = a[mode];
  const [state, setState] = useState<Now>({ mode }), now: Now = state.mode === mode ? state : { mode };
  const form = useRef<HTMLFormElement>(null), turn = useRef(0), flying = useRef(false);
  const { busy, bad, sent } = now;

  // Each visit to a form starts clean, and whatever is still on its way when it is left belongs to nobody.
  useEffect(() => { setState({ mode }); return () => { turn.current++; flying.current = false; }; }, [mode]);
  useEffect(() => { onMail(!!sent); return () => onMail(false); }, [sent, onMail]);
  useEffect(() => { if (bad && bad.at !== "form") form.current?.querySelector<HTMLElement>(bad.at === "email" ? "#email" : "#password")?.focus(); }, [bad]);

  const tell = (b: Bad) => setState({ mode, bad: b, loud: document.activeElement?.id === (b.at === "email" ? "email" : "password") });
  const submit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault(); if (flying.current) return;
    const f = new FormData(e.currentTarget), email = String(f.get("email")).trim(), password = String(f.get("password") ?? "");
    const wrong = check(mode, email, password); if (wrong) return tell(wrong);
    flying.current = true; const mine = turn.current; setState({ mode, busy: true });
    try {
      if (mode === "forgot") { await sendReset(email); if (mine === turn.current) setState({ mode, sent: true }); }
      else { const s = await enter(mode === "up" ? "signUp" : "signInWithPassword", email, password); if (mine === turn.current) onIn(s, mode === "up"); }
    } catch (x) { if (mine === turn.current) tell(place(mode, x)); }
    finally { if (mine === turn.current) flying.current = false; }
  };

  /** Another form of this page: an ordinary address, opened without loading everything again. */
  const way = (to: Entry, text: string, className = "ae-link") => (
    <a href={entryHref(to)} className={className} onClick={(e: MouseEvent) => {
      if (e.metaKey || e.ctrlKey || e.shiftKey || e.altKey || e.button) return;
      e.preventDefault(); if (!flying.current) history.pushState(null, "", entryHref(to));
    }}>{text}</a>
  );
  const clear = () => { if (bad) setState({ mode }); };
  const both = bad?.at === "both", mail = bad?.at === "email", pass = both || bad?.at === "password";

  return (
    <div className={sent ? "ae-mid" : "ae-form"}>
      <div className="ae-head" key={mode + !!sent}>
        <Title view={mode + !!sent} jump={jump}>{sent ? a.sent[0] : words.title}</Title>
        <p role={sent ? "status" : undefined}>{sent ? a.sent[1] : words.lead}</p>
      </div>
      {said && !bad && !sent && mode === "in" && <p className="ae-said" role="status">{said}</p>}
      {/* It stays in the page when the letter is on its way, so that the address is still there to be put right. */}
      <form ref={form} method="post" noValidate hidden={sent} onSubmit={submit} aria-busy={busy}>
        <Field name="email" label={a.email} type="email" inputMode="email" autoComplete="username" enterKeyHint={mode === "forgot" ? "send" : "next"} defaultValue={first} onChange={clear}
          bad={mail || both} loud={now.loud} by={both ? "password-note" : undefined} note={mail && bad && <>{a.error[bad.say]}{bad.say === "exists" && <> {way("in", a.in.go)}</>}</>} />
        {mode !== "forgot" && <Field key={mode} name="password" label={a.password} type="password" autoComplete={mode === "up" ? "new-password" : "current-password"} minLength={mode === "up" ? LEAST : undefined} enterKeyHint="go" onChange={clear}
          bad={pass} loud={now.loud} note={pass && bad ? a.error[bad.say] : mode === "up" ? a.hint : undefined} />}
        {mode === "in" && <p className="ae-lost">{way("forgot", a.forgot.ask)}</p>}
        <p className="ae-trouble" role="alert">{bad?.at === "form" ? a.error[bad.say] : ""}</p>
        <button className="ae-go" aria-disabled={busy}>{busy ? words.busy : words.go}<Onward busy={busy} /></button>
        {mode === "up" && <p className="ae-small">{a.agree.map((w, i) => (i % 2 ? <a key={i} href={i === 1 ? "/terms" : "/privacy"} target="_blank" rel="noopener">{w}<span className="sr-only"> ({a.tab})</span></a> : w))}</p>}
      </form>
      {sent ? <>
        {way("in", a.in.go, "ae-go")}
        <button type="button" className="ae-go is-quiet" onClick={() => setState({ mode })}>{a.sent[2]}</button>
      </> : <p className="ae-other">{mode === "in" ? <>{a.up.ask} {way("up", a.up.go)}</> : mode === "up" ? <>{a.in.ask} {way("in", a.in.go)}</> : way("in", a.back)}</p>}
    </div>
  );
}
