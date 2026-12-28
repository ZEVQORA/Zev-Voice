"use client";
import { useLang } from "@/lib/i18n";
import { Mark, Wordmark } from "./Logo";
import { LangSwitch } from "./Nav";
import Phones from "./Phones";

/** An address that leads nowhere, or a page that broke. `again`: try the same page once more. */
export default function Lost({ again }: { again?: () => void }) {
  const { t } = useLang(), l = again ? t.lost.broken : t.lost.none;
  return (
    <div className="ea">
      <header className="lg-top"><a href="/" className="brand" aria-label="Zev Voice"><span className="brand-mark"><Mark /></span><Wordmark className="brand-word" /></a><LangSwitch id="lost" /></header>
      <main className="ea-main">
        {/* eslint-disable-next-line @next/next/no-img-element */}
        <img src="/art/temuge-listen-1040.webp" alt="" width={260} height={260} />
        <h1 className="h-m">{l[0]}</h1>
        <p className="lead">{l[1]}</p>
        <form>{again ? <button type="button" className="ea-go" onClick={again}>{l[2]}</button> : <a className="ea-go" href="/">{l[2]}</a>}</form>
      </main>
      <footer className="lg-end"><a href="/docs">{t.nav.docs}</a><Phones className="" /></footer>
    </div>
  );
}
