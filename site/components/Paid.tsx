"use client";
import { useEffect, useState } from "react";
import { ACCOUNT, hasMember, kept, PAYING } from "@/lib/entry";
import { useLang } from "@/lib/i18n";
import { Mark, Wordmark } from "./Logo";
import { LangSwitch } from "./Nav";
import Zevqora from "./Zevqora";

/** Where the payment page sends people. It promises nothing: the app, or our account page, asks our server, and the server asks the payment service. */
export default function Paid() {
  const { t } = useLang(), [seen, setSeen] = useState<{ no: boolean; phone: boolean; site: boolean } | null>(null);
  useEffect(() => {
    const no = new URLSearchParams(location.search).has("no");
    if (hasMember() && kept(PAYING)) return location.replace(ACCOUNT + (no ? "?no" : "")); // begun on our own page in this tab: the answer is there
    setSeen({ no, phone: matchMedia("(pointer: coarse)").matches, site: hasMember() });
  }, []);
  const p = seen?.no ? t.paid.no : t.paid.yes;
  return (
    <div className="ea">
      <header className="lg-top"><a href="/" className="brand" aria-label="Zev Voice"><span className="brand-mark"><Mark /></span><Wordmark className="brand-word" /></a><LangSwitch id="paid" /></header>
      <main className="ea-main">
        {seen && <>
          {/* eslint-disable-next-line @next/next/no-img-element */}
          <img src={`/art/temuge-${seen.no ? "listen" : "happy"}-1040.webp`} alt="" width={260} height={260} data-done={seen.no ? undefined : ""} />
          <h1 className="h-m">{p[0]}</h1>
          <p className="lead">{seen.site ? t.paid.site[seen.no ? 1 : 0] : p[1]}</p>
          {seen.site ? <form><a className="ea-go" href="/account">{t.paid.site[2]}</a></form> : seen.phone && <form><a className="ea-go" href="zevvoice://paid">{t.paid.back}</a></form>}
        </>}
      </main>
      <footer className="lg-end"><Zevqora size={26} /><a href="/terms">{t.foot.terms}</a><a href="/privacy">{t.foot.privacy}</a></footer>
    </div>
  );
}
