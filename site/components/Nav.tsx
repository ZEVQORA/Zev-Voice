"use client";
import { usePathname } from "next/navigation";
import { AnimatePresence, motion } from "motion/react";
import { useEffect, useRef, useState, type ComponentProps } from "react";
import type { Lang } from "@/lib/dict";
import { ACCOUNT, CHANGED, isAccount, markMember, SIGNUP } from "@/lib/entry";
import { useLang } from "@/lib/i18n";
import { EASE, live, TIME } from "@/lib/motion";
import Go from "./Go";
import { Mark, Wordmark } from "./Logo";
import { T } from "./Type";

const slide = { duration: TIME.tab, ease: EASE.out };
const LINKS = [["features", "/features"], ["price", "/pricing"], ["docs", "/docs"], ["faq", "/faq"]] as const;
/** The account page stands outside the shell with the sky, so it is an ordinary page load. */
const To = ({ href, ...rest }: ComponentProps<typeof Go>) => (isAccount(href) ? <a href={href} {...rest} /> : <Go href={href} {...rest} />);

/** Both ways in, or the account itself: globals.css shows the one that fits this tab, so the first paint is already right. */
function Ways() {
  const { t } = useLang();
  return <><To href={ACCOUNT} className="way-me"><T>{t.nav.account}</T></To><To href={ACCOUNT} className="way-in"><T>{t.nav.in}</T></To><To href={SIGNUP} className="way-up"><T>{t.nav.up}</T></To></>;
}

/** `names`: the languages by their whole names, where there is room for them. */
export function LangSwitch({ id = "nav", names = false }: { id?: string; names?: boolean }) {
  const { lang, setLang, t } = useLang();
  return (
    <div className="lang" role="group" aria-label={t.nav.lang}>
      {(["mn", "en"] as Lang[]).map((l) => (
        <button key={l} type="button" lang={l} aria-pressed={lang === l} aria-label={l === "mn" ? "Монгол" : "English"} onClick={() => { if (lang !== l) setLang(l); }}>
          {lang === l && <motion.span layoutId={`lang-${id}`} className="lang-dot" transition={slide} />}
          <span>{names ? (l === "mn" ? "Монгол" : "English") : l.toUpperCase()}</span>
        </button>
      ))}
    </div>
  );
}

export default function Nav() {
  const { t } = useLang();
  const path = usePathname();
  const [lifted, setLifted] = useState(false);
  const [hidden, setHidden] = useState(false);
  const [open, setOpen] = useState(false);
  const [hover, setHover] = useState<string | null>(null);
  const [active, setActive] = useState<string | null>(null);
  const btn = useRef<HTMLButtonElement>(null);
  const panel = useRef<HTMLDivElement>(null);

  useEffect(() => {
    let last = scrollY, run = 0;
    const on = () => {
      const y = scrollY, d = y - last; last = y;
      setLifted(y > 40);
      run = Math.sign(d) === Math.sign(run) ? run + d : d;
      if (y < 200 || run < -50) setHidden(false); else if (run > 260) setHidden(true);
      if (path !== "/") return setActive(LINKS.find(([, href]) => href === path || path.startsWith(href + "/"))?.[0] ?? null);
      const a = document.getElementById("features"), b = document.getElementById("devices");
      setActive(a && b && a.getBoundingClientRect().top < innerHeight * 0.5 && b.getBoundingClientRect().bottom > innerHeight * 0.5 ? "features" : null);
    };
    setHidden(false); setHover(null);
    on();
    addEventListener("scroll", on, { passive: true });
    return () => removeEventListener("scroll", on);
  }, [path]);

  // The browser may bring this page back as it was left, from before signing in or out.
  useEffect(() => {
    const sync = (e: StorageEvent) => { if (e.key === CHANGED || e.key === null) markMember(); };
    markMember();
    addEventListener("pageshow", markMember);
    addEventListener("storage", sync);
    addEventListener("focus", markMember);
    return () => {
      removeEventListener("pageshow", markMember);
      removeEventListener("storage", sync);
      removeEventListener("focus", markMember);
    };
  }, []);

  useEffect(() => {
    if (!open) return;
    live.lenis?.stop();
    const p = panel.current!;
    p.querySelector<HTMLElement>("a,button")?.focus({ preventScroll: true });
    const key = (e: KeyboardEvent) => {
      if (e.key === "Escape") { setOpen(false); btn.current?.focus(); }
      if (e.key !== "Tab") return;
      const f = [btn.current!, ...p.querySelectorAll<HTMLElement>("a,button")];
      const i = f.indexOf(document.activeElement as HTMLElement);
      if (e.shiftKey && i <= 0) { e.preventDefault(); f[f.length - 1].focus(); }
      else if (!e.shiftKey && i === f.length - 1) { e.preventDefault(); f[0].focus(); }
    };
    const wide = matchMedia("(min-width: 1024px)"), grow = () => { if (wide.matches) setOpen(false); };
    addEventListener("keydown", key); wide.addEventListener("change", grow);
    return () => { live.lenis?.start(); removeEventListener("keydown", key); wide.removeEventListener("change", grow); };
  }, [open]);

  const mark = hover ?? active;
  return (
    <header className={`nav ${lifted ? "lifted" : ""} ${hidden && !open ? "tucked" : ""} ${open ? "open" : ""}`}>
      <a href="#main" className="skip">{t.nav.skip}</a>
      <div className="nav-bar">
        <Go href="/" className="brand" aria-label="Zev Voice" onClick={() => setOpen(false)}>
          <span id="nav-mark" className="brand-mark"><Mark /></span>
          <Wordmark className="brand-word" />
        </Go>
        <nav className="nav-links" onPointerLeave={() => setHover(null)} aria-label={t.nav.menu}>
          {LINKS.map(([k, href]) => (
            <To key={k} href={href} onPointerEnter={() => setHover(k)} aria-current={active === k ? (path === href ? "page" : "true") : undefined}>
              {mark === k && <motion.span layoutId="nav-under" className="nav-under" transition={slide} />}
              <T>{t.nav[k]}</T>
            </To>
          ))}
        </nav>
        <div className="nav-end">
          <LangSwitch />
          <span className="nav-acc"><Ways /></span>
          <Go href="/download" className="nav-get" onClick={() => setOpen(false)} aria-current={path === "/download" ? "page" : undefined}><T>{t.nav.download}</T></Go>
          <button ref={btn} type="button" className="burger" aria-expanded={open} aria-controls="menu" aria-label={open ? t.nav.close : t.nav.menu} onClick={() => setOpen((o) => !o)}>
            <i /><i /><i />
          </button>
        </div>
      </div>
      <AnimatePresence>
        {open && (
          <motion.div ref={panel} id="menu" className="menu" role="dialog" aria-modal="true" aria-label={t.nav.menu}
            initial={{ clipPath: "inset(0 0 100% 0)" }} animate={{ clipPath: "inset(0 0 0% 0)" }} exit={{ clipPath: "inset(0 0 100% 0)" }} transition={{ duration: 0.48, ease: EASE.inOut }}>
            {[...LINKS, ["download", "/download"] as const].map(([k, href], i) => (
              <span key={k} className="menu-row">
                <motion.span initial={{ y: "105%" }} animate={{ y: 0 }} transition={{ delay: 0.12 + i * 0.05, duration: 0.5, ease: EASE.out }}>
                  <To href={href} onClick={() => setOpen(false)} aria-current={path === href ? "page" : undefined}><T>{t.nav[k]}</T></To>
                </motion.span>
              </span>
            ))}
            <motion.div className="menu-acc" initial={{ opacity: 0, y: 14 }} animate={{ opacity: 1, y: 0 }} transition={{ delay: 0.32, duration: 0.4, ease: EASE.out }}><Ways /></motion.div>
            <motion.div className="menu-lang" initial={{ opacity: 0, y: 14 }} animate={{ opacity: 1, y: 0 }} transition={{ delay: 0.36, duration: 0.4, ease: EASE.out }}><LangSwitch id="menu" names /></motion.div>
            <Mark className="menu-mark" />
          </motion.div>
        )}
      </AnimatePresence>
    </header>
  );
}
