"use client";
import { sfx } from "@/lib/sfx";
import { AnimatePresence, motion } from "motion/react";
import { useEffect, useRef, useState } from "react";
import { useLang } from "@/lib/i18n";
import type { Lang } from "@/lib/dict";
import { gsap, live, scrollToId, scrollToY } from "@/lib/motion";
import { Mark, Wordmark } from "./Logo";
import { T } from "./Type";

const spring = { type: "spring", stiffness: 420, damping: 34 } as const;
const LINKS = [["features", "features"], ["devices", "devices"], ["price", "price"], ["faq", "faq"]] as const;

export function LangSwitch({ id = "nav" }: { id?: string }) {
  const { lang, setLang, t } = useLang();
  return (
    <div className="lang" role="group" aria-label={t.nav.lang}>
      {(["mn", "en"] as Lang[]).map((l) => (
        <button key={l} type="button" lang={l} aria-pressed={lang === l} aria-label={l === "mn" ? "Монгол" : "English"} onClick={() => { if (lang !== l) { sfx.play("swipe"); sfx.play("bim", l === "mn" ? 2 : 4, 0.1); setLang(l); } }}>
          {lang === l && <motion.span layoutId={`lang-${id}`} className="lang-dot" transition={spring} />}
          <span>{l.toUpperCase()}</span>
        </button>
      ))}
    </div>
  );
}

export default function Nav() {
  const { t } = useLang();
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
      let cur: string | null = null;
      for (const [id] of LINKS) {
        const el = document.getElementById(id); if (!el) continue;
        const r = el.getBoundingClientRect(), at = parseFloat(el.dataset.at ?? "0") * r.height * 0.8;
        if (r.top + at < innerHeight * 0.5 && r.bottom > innerHeight * 0.2) cur = id;
      }
      setActive(cur);
    };
    on();
    addEventListener("scroll", on, { passive: true });
    return () => removeEventListener("scroll", on);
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
    addEventListener("keydown", key);
    return () => { live.lenis?.start(); removeEventListener("keydown", key); };
  }, [open]);

  const jump = (e: React.MouseEvent, id: string) => { e.preventDefault(); setOpen(false); gsap.delayedCall(open ? 0.15 : 0, () => scrollToId(id)); };
  const mark = hover ?? active;

  return (
    <header className={`nav ${lifted ? "lifted" : ""} ${hidden && !open ? "tucked" : ""} ${open ? "open" : ""}`}>
      <a href="#main" className="skip">{t.nav.skip}</a>
      <div className="nav-bar">
        <a href="#top" className="brand" aria-label="Zev Voice" onClick={(e) => { e.preventDefault(); setOpen(false); scrollToY(0); }}>
          <span id="nav-mark" className="brand-mark"><Mark /></span>
          <Wordmark className="brand-word" />
        </a>
        <nav className="nav-links" onPointerLeave={() => setHover(null)} aria-label={t.nav.menu}>
          {LINKS.map(([id, k]) => (
            <a key={id} href={`#${id}`} onClick={(e) => jump(e, id)} onPointerEnter={() => setHover(id)} aria-current={active === id ? "true" : undefined}>
              {mark === id && <motion.span layoutId="nav-under" className="nav-under" transition={spring} />}
              <T>{t.nav[k]}</T>
            </a>
          ))}
        </nav>
        <div className="nav-end">
          <LangSwitch />
          <a href="#get" className="nav-get" onClick={(e) => jump(e, "get")}><T>{t.nav.download}</T></a>
          <button ref={btn} type="button" className="burger" aria-expanded={open} aria-controls="menu" aria-label={open ? t.nav.close : t.nav.menu} onClick={() => setOpen((o) => !o)}>
            <i /><i /><i />
          </button>
        </div>
      </div>
      <AnimatePresence>
        {open && (
          <motion.div ref={panel} id="menu" className="menu" role="dialog" aria-modal="true" aria-label={t.nav.menu}
            initial={{ clipPath: "inset(0 0 100% 0)" }} animate={{ clipPath: "inset(0 0 0% 0)" }} exit={{ clipPath: "inset(0 0 100% 0)" }} transition={{ duration: 0.55, ease: [0.7, 0, 0.15, 1] }}>
            {[...LINKS, ["get", "download"] as const].map(([id, k], i) => (
              <motion.a key={id} href={`#${id}`} onClick={(e) => jump(e, id)} initial={{ y: 46, opacity: 0 }} animate={{ y: 0, opacity: 1 }} transition={{ delay: 0.14 + i * 0.05, type: "spring", stiffness: 210, damping: 24 }}>
                <T>{t.nav[k]}</T>
              </motion.a>
            ))}
            <Mark className="menu-mark" />
          </motion.div>
        )}
      </AnimatePresence>
    </header>
  );
}
