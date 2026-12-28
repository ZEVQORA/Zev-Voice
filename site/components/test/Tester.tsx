"use client";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { useLang } from "@/lib/i18n";
import { TEST } from "@/lib/test";
import Field from "../account/Field";
import Scene, { Onward, Title } from "../account/Scene";

type State = "ask" | "done" | "leave" | "left";

/** Somebody with an Android phone offers to test, or leaves again with the link from our email (?leave=). */
export default function Tester() {
  const { lang } = useLang(), t = TEST[lang];
  const [state, setState] = useState<State>("ask"), [busy, setBusy] = useState(false), [bad, setBad] = useState<"" | "email" | "phone" | "bad" | "limited">("");
  const place = useRef(""), flying = useRef(false);
  useEffect(() => {
    const id = new URLSearchParams(location.search).get("leave"); if (!id) return;
    place.current = id; setState("leave"); history.replaceState(null, "", location.pathname);
  }, []);
  useEffect(() => { if (bad === "email" || bad === "phone") document.getElementById(bad)?.focus(); }, [bad]);
  const send = async (method: "POST" | "DELETE", body: object, then: State) => {
    if (flying.current) return; flying.current = true; setBusy(true); setBad("");
    try {
      const r = await fetch("/api/test", { method, headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });
      if (r.ok) setState(then); else setBad(r.status === 400 && method === "POST" ? "email" : r.status === 429 ? "limited" : "bad");
    } catch { setBad("bad"); }
    flying.current = false; setBusy(false);
  };
  const submit = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault(); if (state === "leave") return void send("DELETE", { id: place.current }, "left");
    const f = new FormData(e.currentTarget), email = String(f.get("email")).trim(), phone = String(f.get("phone")).trim();
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) return setBad("email");
    if (phone.length < 2) return setBad("phone");
    void send("POST", { email, phone, website: String(f.get("website") ?? "") }, "done");
  };
  const [title, text] = { ask: [t.title, t.text], done: [t.done, t.next], leave: [t.leave, t.leaveText], left: [t.left, t.leftText] }[state];
  return (
    <Scene pose={state === "done" ? "happy" : state === "leave" ? "think" : "listen"} sign={state === "done" ? "check" : "mark"} next="happy" short={state !== "ask"}>
      <div className="ae-head" key={state}>
        <Title view={state} jump={state === "done" || state === "left"}>{title}</Title>
        <p role={state === "ask" ? undefined : "status"}>{text}</p>
      </div>
      {state === "ask" || state === "leave" ? (
        <form method="post" noValidate onSubmit={submit} aria-busy={busy}>
          {state === "ask" && <>
            <Field name="email" label={t.email} type="email" autoComplete="email" inputMode="email" maxLength={254} bad={bad === "email"} loud note={bad === "email" ? t.emailBad : t.emailNote} />
            <Field name="phone" label={t.phone} icon="phone" autoComplete="off" maxLength={60} enterKeyHint="go" bad={bad === "phone"} loud note={bad === "phone" ? t.phoneBad : t.phoneNote} />
            <input name="website" tabIndex={-1} autoComplete="off" hidden />
          </>}
          <p className="ae-trouble" role="alert">{bad === "bad" || bad === "limited" ? t[bad] : ""}</p>
          <button className="ae-go" aria-disabled={busy}>{busy ? t.busy : state === "ask" ? t.go : t.leaveGo}<Onward busy={busy} /></button>
          {state === "ask" && <p className="ae-note">{t.note}</p>}
        </form>
      ) : <a href={state === "done" ? "/download?device=android" : "/"} className="ae-go">{state === "done" ? t.get : t.home}</a>}
    </Scene>
  );
}
