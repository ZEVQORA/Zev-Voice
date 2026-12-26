"use client";
import { sfx } from "@/lib/sfx";
import { AnimatePresence, motion } from "motion/react";
import { useEffect, useRef, useState } from "react";
import { useLang } from "@/lib/i18n";
import { gsap, isReduced, whileVisible } from "@/lib/motion";
import { Mark } from "../Logo";
import { Head, T } from "../Type";

type S = "off" | "on" | "ask" | "done" | "gone";
/** Silence is a straight line across the whole screen, until you press. */
export default function Control() {
  const { t } = useLang();
  const c = t.ctl;
  const [s, setS] = useState<S>("off");
  const root = useRef<HTMLElement>(null);
  const amp = useRef({ v: 0 });

  useEffect(() => {
    const el = root.current!, svg = el.querySelector<SVGSVGElement>(".ct-wave")!, paths = [...svg.querySelectorAll("path")];
    let still = false;
    return whileVisible(el, (time) => {
      const a = amp.current.v;
      if (a < 0.002 && still) return;
      still = a < 0.002;
      const W = svg.clientWidth, H = svg.clientHeight, m = H / 2;
      paths.forEach((p, n) => {
        let d = "";
        const ph = time * (3.2 + n * 0.8) + n * 1.4;
        for (let x = 0; x <= W; x += W < 768 ? 7 : 10) {
          const u = x / W, env = Math.pow(Math.sin(Math.PI * u), 1.6), hole = 1 - Math.exp(-(((x - W / 2) / 120) ** 2)) * 0.5;
          const v = Math.sin(x * 0.021 + ph) * 0.55 + Math.sin(x * 0.047 - ph * 1.7) * 0.3 + Math.sin(x * 0.0093 + ph * 0.6) * 0.5;
          const pulse = 0.55 + 0.45 * Math.sin(time * 4.1 + Math.sin(time * 1.7) * 2);
          d += `${d ? "L" : "M"}${x} ${(m + v * env * hole * pulse * a * H * (0.36 - n * 0.09)).toFixed(1)}`;
        }
        p.setAttribute("d", d);
      });
    });
  }, []);
  const before = useRef(s);
  useEffect(() => {
    if (before.current !== s) { before.current = s; if (s === "on") { sfx.play("bim", 2); sfx.play("whoosh"); } else if (s === "done") { sfx.play("boom"); sfx.play("bim", 7, 0.12); } else if (s === "gone") sfx.play("down"); else sfx.play("pop", 1); }
    gsap.to(amp.current, { v: s === "on" ? (isReduced() ? 0.4 : 1) : 0, duration: s === "on" ? 0.9 : 0.55, ease: s === "on" ? "power3.out" : "power3.inOut", overwrite: true });
    if (s !== "on") return;
    const id = setTimeout(() => setS("ask"), 7000); // never keeps listening on its own
    return () => clearTimeout(id);
  }, [s]);

  const label = s === "on" ? c.on : s === "ask" ? c.ask : s === "done" ? c.done : s === "gone" ? c.gone : c.off;
  const sp = { type: "spring", stiffness: 300, damping: 26 } as const;
  return (
    <section ref={root} className="ct" data-sky="clear" data-s={s}>
      <div className="ct-copy">
        <Head lines={[c.a, c.b]} className="h-l" />
        <T as="p" className="lead">{c.p}</T>
      </div>
      <div className="ct-stage">
        <svg className="ct-wave" aria-hidden><path /><path /><path /></svg>
        <button type="button" className="ct-btn" aria-pressed={s === "on"} aria-label={s === "on" ? c.release : c.press} onClick={() => setS(s === "on" ? "ask" : "on")}>
          <span className="ct-ring" aria-hidden /><span className="ct-face"><Mark /></span>
        </button>
        <div className="ct-out">
          <p className="ct-label" role="status"><i aria-hidden />{label}</p>
          <AnimatePresence mode="popLayout" initial={false}>
            {(s === "ask" || s === "done") && (
              <motion.div key="card" className="ct-draft" initial={{ opacity: 0, scaleX: 0.6, scaleY: 0.12 }} animate={{ opacity: 1, scaleX: 1, scaleY: 1 }} exit={{ opacity: 0, scaleY: 0.05 }} transition={sp}>
                <span className="ct-text">{c.draft}</span>
                {s === "ask" ? (
                  <span className="ct-acts">
                    <button type="button" className="no" onClick={() => setS("gone")}>{c.no}</button>
                    <button type="button" className="yes" onClick={() => setS("done")}>{c.yes}</button>
                  </span>
                ) : (
                  <motion.svg viewBox="0 0 20 20" className="ct-check" aria-hidden><motion.path d="m4 10.500 4 4L16 6" initial={{ pathLength: 0 }} animate={{ pathLength: 1 }} transition={{ duration: 0.45, ease: "easeOut" }} /></motion.svg>
                )}
              </motion.div>
            )}
          </AnimatePresence>
        </div>
      </div>
    </section>
  );
}
