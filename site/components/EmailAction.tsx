"use client";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { applyCode, checkReset, saveReset, type AuthError } from "@/lib/auth";
import { useLang } from "@/lib/i18n";
import { Mark, Wordmark } from "./Logo";
import { LangSwitch } from "./Nav";
import Zevqora from "./Zevqora";

type Mode = "verifyEmail" | "resetPassword" | "recoverEmail";
type State = "wait" | "ready" | "busy" | "done" | "used";

/** Where the links in our emails land: confirm the address or choose a new password. */
export default function EmailAction() {
  const { t } = useLang(), a = t.auth;
  const link = useRef<{ mode: Mode; code: string } | null>(null);
  const [mode, setMode] = useState<Mode>("verifyEmail");
  const [state, setState] = useState<State>("wait");
  const [email, setEmail] = useState("");
  const [error, setError] = useState<AuthError | null>(null);
  const [show, setShow] = useState(false);

  useEffect(() => {
    if (!link.current) {
      const q = new URLSearchParams(location.search), m = q.get("mode"), code = q.get("oobCode");
      if (!code || (m !== "verifyEmail" && m !== "resetPassword" && m !== "recoverEmail")) { setState("used"); return; }
      link.current = { mode: m, code };
      history.replaceState(null, "", location.pathname); // the code does not stay in the address bar or history
    }
    const { mode: m, code } = link.current; setMode(m);
    // An email scanner may open the link before the person does, so confirming always waits for a tap.
    if (m !== "resetPassword") { setState("ready"); return; }
    checkReset(code).then((r) => { setEmail(r.email ?? ""); setState("ready"); }, fail);
  }, []);
  const fail = (e: AuthError) => { if (e === "used") setState("used"); else { setError(e); setState("ready"); } };
  const run = (work: Promise<unknown>) => { setError(null); setState("busy"); work.then(() => setState("done"), fail); };
  const submit = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault(); if (!link.current || state === "busy") return;
    if (mode === "resetPassword") run(saveReset(link.current.code, String(new FormData(e.currentTarget).get("password")))); else run(applyCode(link.current.code));
  };
  const words = state === "used" ? a.used : a[mode], done = state === "done";
  return (
    <div className="ea">
      <header className="lg-top"><a href="/" className="brand" aria-label="Zev Voice"><span className="brand-mark"><Mark /></span><Wordmark className="brand-word" /></a><LangSwitch id="auth" /></header>
      <main className="ea-main">
        {/* eslint-disable-next-line @next/next/no-img-element */}
        <img src={`/art/temuge-${done ? "happy" : state === "used" ? "think" : "listen"}-1040.webp`} alt="" width={260} height={260} key={done ? "happy" : state} data-done={done ? "" : undefined} />
        <div aria-live="polite">
          <h1 className="h-m">{done ? a[mode].done : words.title}</h1>
          <p className="lead">{done ? a[mode].next : state === "ready" && email ? a.whose.replace("{email}", email) : words.text}</p>
        </div>
        {(state === "ready" || state === "busy") && (
          <form onSubmit={submit}>
            {mode === "resetPassword" && <>
              <input type="email" name="username" autoComplete="username" value={email} readOnly hidden />
              <label htmlFor="password">{a.password}</label>
              <div className="ea-field"><input id="password" name="password" type={show ? "text" : "password"} autoComplete="new-password" minLength={6} required aria-describedby="ea-note" /><button type="button" onClick={() => setShow(!show)} aria-pressed={show}>{show ? a.hide : a.show}</button></div>
            </>}
            <button className="ea-go" disabled={state === "busy"}>{state === "busy" ? a.busy : words.go}</button>
            <p id="ea-note" role={error ? "alert" : undefined} className="ea-note">{error ? a.error[error as "weak"] : mode === "resetPassword" ? a.error.weak : ""}</p>
          </form>
        )}
      </main>
      <footer className="lg-end"><Zevqora size={26} /><a href="/terms">{t.foot.terms}</a><a href="/privacy">{t.foot.privacy}</a></footer>
    </div>
  );
}
