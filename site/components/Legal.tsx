"use client";
import { useLang } from "@/lib/i18n";
import { iphoneBeta } from "@/lib/iphone";
import { LEGAL, type LegalPage, type StorePage } from "@/lib/legal";
import { fill } from "@/lib/price";
import { CONTACT } from "@/lib/team";
import Footer from "./Footer";
import Go from "./Go";
import { LangSwitch } from "./Nav";
import Phones from "./Phones";
import "./legal.css";

/** An address inside a sentence becomes a link. */
const links = (s: string, refund: string | null) => s.split(/(https:\/\/[a-z.-]+[a-z]|\/refund)/).map((p, i) => (i % 2 ? (p === "/refund" ? refund && <Go key={i} href={p}>{refund}</Go> : <a key={i} href={p} rel="noopener">{p.slice(8)}</a>) : p));

/** What the store builds do not have: buying, and the first Android version with the phone's own speech service. */
const SALE = ["Төлбөр", "Төлөвлөгөө ба төлбөр", "Payment", "Plans and payment"];
const store = (parts: string[][]) => parts.filter(([title]) => !SALE.includes(title)).map((part) => part.map((p) => p.replace(/^(Хуучин Android бета .*? тодорхойлно|The older Android beta .*? or Google)\. /, "")));

/** Made for reading: a quiet sheet under the same sky. `plain`: for the App Store and Google Play builds, with no way to the rest of the site. */
export default function Legal({ page, plain = false }: { page: LegalPage | StorePage; plain?: boolean }) {
  const { lang, t } = useLang();
  const doc = LEGAL[lang][page];
  return (
    <main id="main" className={plain ? "lp lp-plain" : "lp"} data-sky="white">
      <article key={lang}>
        {plain && <LangSwitch id="legal" names />}
        <h1 className="h-m">{doc.title}</h1>
        <p className="lp-date">{doc.date}</p>
        <p className="lead">{doc.lead}</p>
        {page === "iphone" && (
          <div className="lp-get">
            <Go href="/download?device=ios&step=1">{t.get.how}</Go>
            <a className="tl" href={iphoneBeta.url} download>{t.guide.file} · {iphoneBeta.version}</a>
          </div>
        )}
        {(plain ? store(doc.parts) : doc.parts).map(([title, ...text]) => (
          <section key={title}><h2>{title}</h2>{text.map((p) => <p key={p}>{links(fill(p, t), plain ? null : LEGAL[lang].refund.title)}</p>)}</section>
        ))}
        <section><h2>{doc.ask}</h2><p><a href={`mailto:${CONTACT}`}>{CONTACT}</a></p><p style={{ display: "flex", gap: 24 }}><Phones className="" /></p></section>
      </article>
      {!plain && <Footer on="sky" />}
    </main>
  );
}
