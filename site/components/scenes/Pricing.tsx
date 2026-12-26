"use client";
import { useLang } from "@/lib/i18n";
import { scrollToId } from "@/lib/motion";
import { PLANS } from "@/lib/plans";
import { Head, T } from "../Type";

const STEP = 30, MOST = Math.max(...PLANS.map((p) => p.minutes)) / STEP;

/** One bar is half an hour of speech a month, so the plans can be compared at a glance. */
export default function Pricing() {
  const { t } = useLang();
  const open = PLANS.some((p) => p.price && p.checkout);
  const time = (m: number) => (m < 60 ? `${m} ${t.price.min}` : `${m / 60} ${t.price.hour}`);
  return (
    <section id="price" className="pr" data-sky="night">
      <Head lines={[t.price.a, t.price.b]} className="h-l" />
      <T as="p" className="lead">{t.price.p}</T>
      <ul className="pr-list">
        {PLANS.map((p) => (
          <li key={p.id} className="pr-item">
            <h3>{p.name}</h3>
            <p className="pr-time"><T as="b">{time(p.minutes)}</T><T>{t.price.day}</T></p>
            <div className="pr-bars" aria-hidden>
              {Array.from({ length: MOST }, (_, i) => <i key={i} data-on={i < p.minutes / STEP ? "" : undefined} style={{ "--i": i } as React.CSSProperties} />)}
            </div>
            <T as="p" className="pr-for">{t.price.who[p.id]}</T>
            <div className="pr-end">
              <T as="p" className="pr-cost">{p.price === 0 ? t.price.free : p.price ? `${p.price.toLocaleString("en-US").replace(/,/g, "'")}₮ ${t.price.month}` : t.price.soon}</T>
              {p.price === 0 ? (
                <a className="pr-btn" href="#get" onClick={(e) => { e.preventDefault(); scrollToId("get"); }}><T>{t.price.start}</T></a>
              ) : p.price && p.checkout ? (
                <a className="pr-btn" href={p.checkout} rel="noopener"><T>{t.price.buy.replace("{plan}", p.name)}</T></a>
              ) : null}
            </div>
          </li>
        ))}
      </ul>
      {!open && <T as="p" className="pr-note">{t.price.closed}</T>}
    </section>
  );
}
