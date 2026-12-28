"use client";
import { useEffect, useState } from "react";
import { askedGoogle, enterGoogle } from "@/lib/auth";
import { ACCOUNT, KEEP } from "@/lib/entry";
import { useLang } from "@/lib/i18n";
import { Mark, Wordmark } from "./Logo";
import { LangSwitch } from "./Nav";
import Zevqora from "./Zevqora";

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
  return (
    <div className="ea">
      <header className="lg-top"><a href="/" className="brand" aria-label="Zev Voice"><span className="brand-mark"><Mark /></span><Wordmark className="brand-word" /></a><LangSwitch id="auth" /></header>
      <main className="ea-main">
        {/* eslint-disable-next-line @next/next/no-img-element */}
        <img src={`/art/temuge-${app === null || site ? "think" : "happy"}-1040.webp`} alt="" width={260} height={260} />
        <h1 className="h-m">{site ? g.site[site][0] : app === null ? g.used : g.title}</h1>
        <p className="lead">{site ? g.site[site][1] : app === null ? g.again : g.text}</p>
        {site === "failed" && <form><a className="ea-go" href={ACCOUNT}>{g.site.back}</a></form>}
        {app && <form><a className="ea-go" href={app}>{g.go}</a></form>}
      </main>
      <footer className="lg-end"><Zevqora size={26} /><a href="/terms">{t.foot.terms}</a><a href="/privacy">{t.foot.privacy}</a></footer>
    </div>
  );
}
