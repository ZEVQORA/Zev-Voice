"use client";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { applyCode, checkReset, saveReset, type AuthError } from "@/lib/auth";
import { ACCOUNT, entryHref, LEAST } from "@/lib/entry";
import { useLang } from "@/lib/i18n";
import Field from "./account/Field";
import Scene, { Onward, Quiet, Title } from "./account/Scene";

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
  const flying = useRef(false), first = useRef<State>("wait");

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
  const run = (work: Promise<unknown>) => { flying.current = true; setError(null); setState("busy"); work.then(() => setState("done"), fail).finally(() => { flying.current = false; }); };
  const submit = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault(); if (!link.current || flying.current) return;
    if (mode !== "resetPassword") return run(applyCode(link.current.code));
    const password = String(new FormData(e.currentTarget).get("password"));
    if (password.length < LEAST) { setError("weak"); return; }
    run(saveReset(link.current.code, password));
  };
  const words = state === "used" ? a.used : a[mode], done = state === "done", reset = mode === "resetPassword", weak = error === "weak";
  if (first.current === "wait" && state !== "wait") first.current = state; // the first thing said here takes nobody's place
  useEffect(() => { if (weak) document.getElementById("password")?.focus(); }, [weak]);
  return (
    <Scene pose={done ? "happy" : state === "used" ? "think" : "listen"} sign={done && mode === "verifyEmail" ? "check" : state === "used" || reset ? "mark" : "voice"} next="happy" short>
      {state === "wait" && !reset ? <Quiet /> : <>
        <div className="ae-head" key={done || state === "used" ? state : "ask"}>
          <Title view={done || state === "used" ? state : "ask"} jump={(done || state === "used") && first.current !== state}>{done ? a[mode].done : words.title}</Title>
          {state === "ready" && reset && email ? <p>{a.whose.split("{email}")[0]}<b className="ae-who">{email}</b>{a.whose.split("{email}")[1]}</p> : <p role="status">{done ? a[mode].next : words.text}</p>}
        </div>
        {(state === "ready" || state === "busy") && (
          <form method="post" noValidate onSubmit={submit} aria-busy={state === "busy"}>
            {reset && <>
              <input type="email" name="username" autoComplete="username" value={email} readOnly hidden />
              <Field name="password" label={a.password} type="password" autoComplete="new-password" minLength={LEAST} enterKeyHint="go" bad={weak} loud note={a.error.weak} />
            </>}
            <p className="ae-trouble" role="alert">{error && !weak ? a.error[error] : ""}</p>
            <button className="ae-go" aria-disabled={state === "busy"}>{state === "busy" ? a.busy : words.go}<Onward busy={state === "busy"} /></button>
          </form>
        )}
        {done && <a href={ACCOUNT} className="ae-go">{reset ? t.account.in.go : t.account.title}</a>}
        {state === "used" && <><a href={ACCOUNT} className="ae-go">{t.account.in.go}</a>{reset && <a href={entryHref("forgot")} className="ae-go is-quiet">{a.renew}</a>}</>}
      </>}
    </Scene>
  );
}
