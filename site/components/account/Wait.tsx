"use client";
import { useEffect, useRef, useState } from "react";
import type { Session, Trouble } from "@/lib/auth";
import type { Entry, Letter } from "@/lib/entry";
import { useLang } from "@/lib/i18n";
import { Icon } from "./Field";
import { Onward, Title } from "./Scene";

/** Seconds until `until`, counted only while there is something to count. */
function useLeft(until = 0) {
  const [now, setNow] = useState(() => Date.now()), left = Math.max(0, Math.ceil((until - now) / 1000));
  useEffect(() => { setNow(Date.now()); if (until <= Date.now()) return; const i = setInterval(() => { setNow(Date.now()); if (until <= Date.now()) clearInterval(i); }, 1000); return () => clearInterval(i); }, [until]);
  return left;
}

/** The address is not confirmed yet: the server lets nobody in before that. Says only what is known about the letter. */
export default function Wait({ who, letter, jump, onCheck, onSend, onOut }: {
  who: Session; letter: Letter; jump: boolean; onCheck: () => Promise<Trouble | "not" | null>; onSend: () => void; onOut: (to: Entry) => void;
}) {
  const { t } = useLang(), a = t.account, w = a.wait, left = useLeft(letter.until);
  const [busy, setBusy] = useState(false), [said, setSaid] = useState<Trouble | "not" | null>(null), flying = useRef(false), again = useRef(false);
  const pending = letter.is === "pending", lost = letter.is === "failed" || letter.is === "unknown", over = said === "again" || letter.why === "again";
  if (!pending) again.current = lost; // which of the two comes first; it does not change while a letter is on its way
  const check = async () => {
    if (flying.current) return; flying.current = true; setBusy(true); setSaid(null);
    try { setSaid(await onCheck()); } finally { flying.current = false; setBusy(false); }
  };
  const look = <button key="look" type="button" className={again.current ? "ae-go is-quiet" : "ae-go"} aria-disabled={busy} onClick={() => void check()}>{busy ? w.checking : w.check}</button>;
  const send = (
    <button key="send" type="button" className={again.current ? "ae-go" : "ae-go is-quiet"} aria-disabled={pending || left > 0} onClick={() => { if (!pending && !left) { setSaid(null); onSend(); } }}>
      {pending ? a.forgot.busy : w.send}{left > 0 && <small>{w.later.replace("{n}", String(left))}</small>}
    </button>
  );
  return (
    <>
      <div className="ae-head">
        <Title view="wait" jump={jump}>{w.title}</Title>
        <p className="ae-who"><Icon is="mail" /><span>{who.email}</span></p>
        <p role="status">{letter.made && lost && <><b>{w.made}</b> </>}<span data-bad={letter.is === "failed" ? "" : undefined}>{w[letter.is]}{(letter.why === "wait" || letter.why === "network") && letter.is === "failed" ? " " + a.error[letter.why] : ""}</span></p>
      </div>
      <p className="ae-trouble" role="alert">{over ? a.error.again : said === "not" ? w.not : said ? a.error[said] : ""}</p>
      {over ? <button type="button" className="ae-go" onClick={() => onOut("in")}>{w.again}</button> : again.current ? [send, look] : [look, send]}
      <p className="ae-other">{w.ask} <button type="button" className="ae-link" onClick={() => onOut("up")}>{w.fix}</button></p>
    </>
  );
}

/** Confirmed just now, and only after the sign-in service said so. */
export function Proved({ email, onGo }: { email: string; onGo: () => void }) {
  const { t } = useLang(), [title, text, go] = t.account.proved;
  return (
    <div className="ae-mid">
      <div className="ae-head"><Title view="proved" jump>{title}</Title><p className="ae-who"><Icon is="check" /><span>{email}</span></p><p>{text}</p></div>
      <button type="button" className="ae-go" onClick={onGo}>{go}<Onward /></button>
      <a href="/download" className="ae-go is-quiet">{t.account.get}</a>
    </div>
  );
}
