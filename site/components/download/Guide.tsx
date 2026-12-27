"use client";
import { AnimatePresence, motion, useDragControls } from "motion/react";
import { useEffect, useRef, useState, type ReactNode } from "react";
import { createPortal } from "react-dom";
import { isPhone, nameOf, type DeviceId, type Offer } from "@/lib/devices";
import { GUIDE, KEYS } from "@/lib/guide";
import { useLang } from "@/lib/i18n";
import { EASE, isReduced, live, TIME } from "@/lib/motion";
import { SITE } from "@/lib/site";
import { CONTACT } from "@/lib/team";
import Go from "../Go";
import Temuge from "../Temuge";
import { DeviceIcon } from "./DeviceArt";
import GuideView from "./GuideView";

const links = (s: string): ReactNode[] => s.split(/(https:\/\/[a-z.]+[a-z])/).map((p, i) => (i % 2 ? <a key={i} href={p} target="_blank" rel="noopener">{p.slice(8)}</a> : p));

/** Installing, one step at a time: a panel beside the page on a computer, a sheet from below on a phone. */
export default function Guide({ device, offer, step, onStep, onClose, visitor }: {
  device: DeviceId; offer: Offer; step: number; onStep: (n: number) => void; onClose: () => void; visitor: DeviceId | null;
}) {
  const { lang, t } = useLang(), g = t.guide;
  const steps = GUIDE[lang][device], done = step >= steps.length, s = steps[Math.min(step, steps.length - 1)];
  const file = offer.url.split("/").pop() ?? "Zev Voice";
  const [sheet, setSheet] = useState(false), [copied, setCopied] = useState(false);
  const box = useRef<HTMLDivElement>(null), body = useRef<HTMLDivElement>(null), head = useRef<HTMLHeadingElement>(null);
  const drag = useDragControls();
  // The direction of the last move, so the next step comes from the side it lies on.
  const last = useRef([step, 1]);
  if (last.current[0] !== step) last.current = [step, step > last.current[0] ? 1 : -1];
  const dir = last.current[1];

  useEffect(() => {
    const m = matchMedia("(max-width: 899px)"), on = () => setSheet(m.matches);
    on(); m.addEventListener("change", on);
    return () => m.removeEventListener("change", on);
  }, []);
  const close = useRef(onClose); close.current = onClose;
  useEffect(() => {
    const from = document.activeElement as HTMLElement | null;
    head.current?.focus({ preventScroll: true });
    const key = (e: KeyboardEvent) => {
      if (e.key === "Escape") { close.current(); return; }
      if (e.key !== "Tab" || !matchMedia("(max-width: 899px)").matches) return;
      const f = [...box.current!.querySelectorAll<HTMLElement>("a[href],button:not(:disabled),summary")], i = f.indexOf(document.activeElement as HTMLElement);
      if (e.shiftKey && i <= 0) { e.preventDefault(); f[f.length - 1].focus(); } else if (!e.shiftKey && i === f.length - 1) { e.preventDefault(); f[0].focus(); }
    };
    addEventListener("keydown", key);
    return () => { removeEventListener("keydown", key); from?.focus?.({ preventScroll: true }); };
  }, []);
  // Under a sheet the page holds still. Beside a panel it stays free.
  useEffect(() => {
    if (!sheet) return;
    const root = document.documentElement;
    live.lenis?.stop(); root.dataset.sheet = "";
    return () => { live.lenis?.start(); delete root.dataset.sheet; };
  }, [sheet]);
  useEffect(() => { body.current?.scrollTo(0, 0); }, [step, device]);

  const go = onStep;
  const copy = () => navigator.clipboard?.writeText(`${SITE}/download?device=${device}`).then(() => { setCopied(true); setTimeout(() => setCopied(false), 2200); }).catch(() => {});
  const away = s.computer && isPhone(visitor);
  const hid = sheet ? { y: "104%", x: 0 } : { x: "108%", y: 0 };

  return createPortal(
    <>
      <motion.div className="gd-dim" onClick={onClose} initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0 }} transition={{ duration: TIME.panel }} aria-hidden />
      <motion.div ref={box} className="gd" role="dialog" aria-modal={sheet || undefined} aria-labelledby="gd-title" data-lenis-prevent
        initial={isReduced() ? false : hid} animate={{ x: 0, y: 0 }} exit={{ ...hid, transition: { duration: 0.32, ease: EASE.inOut } }} transition={{ duration: 0.48, ease: EASE.out }}
        drag={sheet ? "y" : false} dragControls={drag} dragListener={false} dragConstraints={{ top: 0, bottom: 0 }} dragElastic={{ top: 0, bottom: 0.9 }}
        onDragEnd={(_, i) => { if (i.offset.y > 110 || i.velocity.y > 520) onClose(); }}>
        <header className="gd-top" onPointerDown={(e) => { if (sheet && !(e.target as Element).closest("button")) drag.start(e); }}>
          <span className="gd-ic"><DeviceIcon id={device} /></span>
          <h2 id="gd-title" ref={head} tabIndex={-1}>{g.title.replace("{device}", nameOf(device))}</h2>
          <button type="button" className="gd-x" aria-label={g.close} onClick={onClose}><svg viewBox="0 0 20 20" aria-hidden><path d="m5 5 10 10M15 5 5 15" /></svg></button>
        </header>
        <div className="gd-go">
          <span aria-live="polite">{done ? g.done : g.step.replace("{n}", String(step + 1)).replace("{all}", String(steps.length))}</span>
          <span className="gd-bars">{steps.map((x, i) => <button key={i} type="button" aria-label={`${i + 1}. ${x.title}`} aria-current={i === step ? "step" : undefined} data-past={i < step ? "" : undefined} onClick={() => i !== step && go(i)}><i /></button>)}</span>
        </div>

        <div ref={body} className="gd-body">
          <AnimatePresence mode="popLayout" initial={false} custom={dir}>
            <motion.div key={`${device}-${step}-${lang}`} custom={dir} className="gd-step"
              variants={{ from: (d: number) => ({ x: d * 56, opacity: 0 }), here: { x: 0, opacity: 1 }, to: (d: number) => ({ x: d * -56, opacity: 0 }) }}
              initial="from" animate="here" exit="to" transition={{ duration: TIME.tab, ease: EASE.out }}>
              {done ? (
                <div className="gd-done">
                  <Temuge pose="happy" alt="Temuge" dense eager />
                  <h3>{g.speak}</h3>
                  {isPhone(device) ? device === "ios" && <p>{g.weekly}</p> : (
                    <dl aria-label={g.keys}>{KEYS[lang].map(([k, what]) => <div key={k}><dt>{(device === "mac" ? ["control", "option", k] : ["Ctrl", "Alt", k]).map((x) => <kbd key={x}>{x}</kbd>)}</dt><dd>{what}</dd></div>)}</dl>
                  )}
                  <button type="button" className="tl" onClick={() => go(0)}>{g.again}</button>
                </div>
              ) : (
                <>
                  <GuideView view={s.view} file={file} />
                  <h3>{s.title}</h3>
                  {s.text.map((p) => <p key={p}>{links(p)}</p>)}
                  {s.warn && <p className="gd-warn">{s.warn}</p>}
                  {away ? <div className="gd-away"><p>{g.phone}</p><button type="button" onClick={copy} data-done={copied ? "" : undefined}>{copied ? g.copied : g.copy}</button></div>
                    : s.get && <a className="gd-file" href={offer.url} download={offer.own || undefined} rel={offer.own ? undefined : "noopener"}><svg viewBox="0 0 20 20" aria-hidden><path d="M10 3v9.500M5.800 8.600 10 12.800l4.200-4.200M4 16.500h12" /></svg><span>{g.file}<small>{file}</small></span></a>}
                  {s.help && <div className="gd-help">{s.help.map(([q, a]) => <details key={q} name="gd-help"><summary>{q}<i aria-hidden /></summary><p>{links(a.replace("{file}", file))}</p></details>)}</div>}
                </>
              )}
            </motion.div>
          </AnimatePresence>
        </div>

        <footer className="gd-end">
          <button type="button" className="gd-back" disabled={step === 0} onClick={() => go(step - 1)}>{g.back}</button>
          <span className="gd-ask">{device === "ios" && <Go href="/iphone" className="tl">{g.full}</Go>}{device !== "ios" && <a className="tl" href={`mailto:${CONTACT}`}>{g.ask}</a>}</span>
          <button type="button" className="gd-next" onClick={() => (done ? onClose() : go(step + 1))}>{done ? g.close : step === steps.length - 1 ? g.last : g.next}</button>
        </footer>
      </motion.div>
    </>, document.body);
}
