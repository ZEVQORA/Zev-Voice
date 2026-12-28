"use client";
import { useEffect, useState } from "react";
import { askedGoogle, enterGoogle } from "@/lib/auth";
import { ACCOUNT, KEEP } from "@/lib/entry";
import { useLang } from "@/lib/i18n";
import Scene, { Onward, Title } from "./account/Scene";

/**
 * Google sends the person here after they chose an account. When this tab asked (the account page), it signs in here and goes back.
 * Otherwise an app asked in the phone's browser, and we only hand it the answer.
 * The code in it is of no use to anyone else: it works once, together with the session the app kept (Backend.swift, Account.java).
 */
export default function GoogleReturn() {
  const { t } = useLang(), g = t.auth.google;
  const [app, setApp] = useState<string | null>(), [site, setSite] = useState<"busy" | "failed" | null>(null);
  useEffect(() => {
    const q = new URLSearchParams(location.search), good = q.has("state") && (q.has("code") || q.has("error"));
    const asked = askedGoogle();
    if (asked) {
      history.replaceState(null, "", location.pathname);
      if (!q.has("code")) return location.replace(ACCOUNT); // the person changed their mind
      setSite("busy");
      enterGoogle(String(q), asked).then((s) => { sessionStorage.setItem(KEEP, JSON.stringify(s)); location.replace(ACCOUNT); }).catch(() => setSite("failed"));
      return;
    }
    const to = good ? `zevvoice://google?${q}` : null;
    setApp(to);
    history.replaceState(null, "", location.pathname); // the code does not stay in the address bar or history
    if (to) location.href = to;
  }, []);
  const [title, text] = site ? g.site[site] : app === null ? [g.used, g.again] : [g.title, g.text];
  return (
    <Scene say={site === "failed" || app === null && !site ? "used" : "in"}>
      <div className="ae-head" key={title}><Title view={title} jump={false}>{title}</Title><p role="status">{text}</p></div>
      {site === "failed" ? <a className="ae-go" href={ACCOUNT}>{g.site.back}</a> : app && <a className="ae-go" href={app}>{g.go}<Onward /></a>}
    </Scene>
  );
}
