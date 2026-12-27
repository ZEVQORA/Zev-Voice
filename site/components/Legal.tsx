"use client";
import { useLang } from "@/lib/i18n";
import { iphoneBeta } from "@/lib/iphone";
import { LEGAL, type LegalPage } from "@/lib/legal";
import { CONTACT } from "@/lib/team";
import Footer from "./Footer";
import Go from "./Go";
import "./legal.css";

/** An address inside a sentence becomes a link. */
const links = (s: string) => s.split(/(https:\/\/[a-z.]+)/).map((p, i) => (i % 2 ? <a key={i} href={p} rel="noopener">{p.slice(8)}</a> : p));

/** Made for reading: a quiet sheet under the same sky. */
export default function Legal({ page }: { page: LegalPage }) {
  const { lang, t } = useLang();
  const doc = LEGAL[lang][page];
  return (
    <main id="main" className="lp" data-sky="white">
      <article key={lang}>
        <h1 className="h-m">{doc.title}</h1>
        <p className="lp-date">{doc.date}</p>
        <p className="lead">{doc.lead}</p>
        {page === "iphone" && (
          <div className="lp-get">
            <Go href="/download?device=ios&step=1">{t.get.how}</Go>
            <a className="tl" href={iphoneBeta.url} download>{t.guide.file} · {iphoneBeta.version}</a>
          </div>
        )}
        {doc.parts.map(([title, ...text]) => (
          <section key={title}><h2>{title}</h2>{text.map((p) => <p key={p}>{links(p)}</p>)}</section>
        ))}
        <section><h2>{doc.ask}</h2><p><a href={`mailto:${CONTACT}`}>{CONTACT}</a></p></section>
      </article>
      <Footer on="sky" />
    </main>
  );
}
