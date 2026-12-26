"use client";
// Plain links: a full page load, so the home page's motion never runs on a page that is gone.
import { useLang } from "@/lib/i18n";
import { LEGAL, type LegalPage } from "@/lib/legal";
import { iphoneBeta } from "@/lib/iphone";
import { CONTACT } from "@/lib/team";
import { Mark, Wordmark } from "./Logo";
import { LangSwitch } from "./Nav";
import Zevqora from "./Zevqora";

/** An address inside a sentence becomes a link. */
const links = (s: string) => s.split(/(https:\/\/[a-z.]+)/).map((p, i) => (i % 2 ? <a key={i} href={p} rel="noopener">{p.slice(8)}</a> : p));

export default function Legal({ page }: { page: LegalPage }) {
  const { lang, t } = useLang();
  const doc = LEGAL[lang][page], other = page === "terms" ? "privacy" : "terms";
  return (
    <div className="lg">
      <header className="lg-top">
        <a href="/" className="brand" aria-label="Zev Voice"><span className="brand-mark"><Mark /></span><Wordmark className="brand-word" /></a>
        <LangSwitch id="legal" />
      </header>
      <main className="lg-main" key={lang}>
        <h1 className="h-m">{doc.title}</h1>
        <p className="lg-date">{doc.date}</p>
        <p className="lead">{doc.lead}</p>
        {page === "iphone" && <a className="lg-get" href={iphoneBeta.url} download>{t.get.now} · v{iphoneBeta.version} Beta</a>}
        {doc.parts.map(([title, ...text]) => (
          <section key={title}><h2>{title}</h2>{text.map((p) => <p key={p}>{links(p)}</p>)}</section>
        ))}
        <section><h2>{doc.ask}</h2><p><a href={`mailto:${CONTACT}`}>{CONTACT}</a></p></section>
      </main>
      <footer className="lg-end"><Zevqora size={26} /><a href={`/${other}`}>{t.foot[other]}</a><a href="/">{t.foot.home}</a></footer>
    </div>
  );
}
