"use client";
import { useLang } from "@/lib/i18n";
import { scrollToY } from "@/lib/motion";
import { CONTACT } from "@/lib/team";
import Go from "./Go";
import { Mark, Wordmark } from "./Logo";
import { LangSwitch } from "./Nav";
import { T } from "./Type";
import MadeBy from "./MadeBy";
import Phones from "./Phones";

/** `land`: lies on the grass, so it brings its own light ground. `sky`: stands directly on the page. */
export default function Footer({ on = "land" }: { on?: "land" | "sky" }) {
  const { t } = useLang();
  return (
    <footer className="ft" data-on={on}>
      <Go href="/" className="ft-brand" aria-label="Zev Voice"><Mark /><Wordmark /></Go>
      <span className="ft-by"><MadeBy size={22} className="ft-zq" /></span>
      <nav className="ft-links" aria-label={t.foot.help}>
        <Go href="/pricing" className="tl"><T>{t.nav.price}</T></Go>
        <Go href="/download" className="tl"><T>{t.nav.download}</T></Go>
        <Go href="/docs" className="tl"><T>{t.nav.docs}</T></Go>
        <Go href="/team" className="tl"><T>{t.foot.team}</T></Go>
        <Go href="/terms" className="tl"><T>{t.foot.terms}</T></Go>
        <Go href="/privacy" className="tl"><T>{t.foot.privacy}</T></Go>
        <Go href="/refund" className="tl"><T>{t.foot.refund}</T></Go>
        <a href={`mailto:${CONTACT}`} className="tl"><T>{t.foot.contact}</T></a>
        <Phones />
      </nav>
      <span className="ft-end">
        <LangSwitch id="foot" />
        <button type="button" className="ft-top" aria-label={t.foot.top} onClick={() => scrollToY(0)}><svg viewBox="0 0 20 20" aria-hidden><path d="M10 16V5M5.200 9.500 10 4.700l4.800 4.800" /></svg></button>
      </span>
    </footer>
  );
}
