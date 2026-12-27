"use client";
import { useRef } from "react";
import { useLang } from "@/lib/i18n";
import { clamp, easeInOut, isReduced, lerp, ScrollTrigger, smooth, useGSAP, whileVisible } from "@/lib/motion";
import { Head, T } from "../Type";

/** Two voices, two waves in opposite phase. Scroll brings them into one line. */
const WORDS: [string, "mn" | "en"][] = [["Энэ", "mn"], ["weekend", "en"], ["уулзаад", "mn"], ["coffee", "en"], ["уух", "mn"], ["уу?", "mn"]];
const APART = [0.08, 0.68, 0.45, 0.25, 0.84, 0.94]; // where the words ride on a phone: below their place in the sentence, so that none flies over another
const DRIFT: [string, "mn" | "en", number][] = [
  ["маргааш", "mn", -0.62], ["өглөө", "mn", 0.12], ["найзууд", "mn", 0.44], ["ажил", "mn", -0.3], ["хамт", "mn", 0.72],
  ["meeting", "en", -0.5], ["later", "en", 0.02], ["deadline", "en", 0.34], ["let’s go", "en", 0.66], ["online", "en", -0.2],
];

export default function Bilingual() {
  const { t } = useLang();
  const root = useRef<HTMLElement>(null);
  useGSAP(() => {
    const sec = root.current!, stage = sec.querySelector<HTMLElement>(".bi-stage")!;
    const a = sec.querySelector<SVGPathElement>(".s-mn")!, b = sec.querySelector<SVGPathElement>(".s-en")!;
    const line = sec.querySelector<HTMLElement>(".bi-line")!;
    const words = [...line.querySelectorAll<HTMLElement>("b")], drift = [...sec.querySelectorAll<HTMLElement>(".bi-drift i")];
    if (isReduced()) return;
    let home: { x: number; y: number }[] = [];
    const measure = () => { const l = line.offsetLeft - line.offsetWidth / 2; home = words.map((w) => ({ x: l + w.offsetLeft + w.offsetWidth / 2, y: line.offsetTop - line.offsetHeight / 2 + w.offsetTop + w.offsetHeight / 2 })); };
    const st = ScrollTrigger.create({ trigger: sec, start: "top top", end: "bottom bottom", onRefresh: measure });
    measure();
    const frame = (time: number) => {
      const p = clamp((scrollY - st.start) / Math.max(1, st.end - st.start), -0.4, 1);
      const W = stage.clientWidth, H = stage.clientHeight, narrow = W < 768 && H > W;
      const cy = home.length ? line.offsetTop : H * 0.6;
      const j = easeInOut(clamp((p + 0.12) / 0.74));               // 0 apart, 1 joined
      const amp = H * (narrow ? 0.13 : 0.19) * (1 - j), k = (Math.PI * 2 * (narrow ? 0.9 : 1.35)) / W, ph = time * 0.35 + p * 4;
      const under = lerp(0, (home[home.length - 1]?.y ?? cy) - cy + (narrow ? 34 : 62), smooth(0.7, 1, j));
      const base = narrow ? cy + line.offsetHeight / 2 + 12 + 24 * (1 - j) + amp * 1.25 : cy + under; // on a phone the waves run below the sentence, and the words jump up into it one after another
      const wave = (x: number, s: number) => base + s * amp * Math.sin(x * k + ph) + Math.sin(x * 0.011 + time * 1.6) * 3.5 * j;
      const path = (s: number) => { let d = ""; for (let x = -20; x <= W + 20; x += 18) d += `${d ? "L" : "M"}${x} ${wave(x, s).toFixed(1)}`; return d; };
      a.setAttribute("d", path(1)); b.setAttribute("d", path(-1));
      words.forEach((w, i) => {
        const h = home[i]; if (!h) return;
        const s = WORDS[i][1] === "mn" ? 1 : -1, e = easeInOut(clamp(narrow ? (j - 0.08 - i * 0.1) / 0.4 : (j - 0.18 - i * 0.035) / 0.62));
        const sx = W * (narrow ? APART[i] : 0.08 + (i / (WORDS.length - 1)) * 0.84) + Math.sin(time * 0.3 + i) * (narrow ? 6 : 12);
        const sy = wave(sx, s) - (narrow ? 22 : 34), slope = Math.atan(s * amp * k * Math.cos(sx * k + ph));
        w.style.transform = `translate3d(${lerp(sx - h.x, 0, e).toFixed(1)}px,${lerp(sy - h.y, 0, e).toFixed(1)}px,0) rotate(${(slope * (1 - e)).toFixed(4)}rad) scale(${lerp(narrow ? 0.64 : 0.5, 1, e).toFixed(3)})`;
      });
      drift.forEach((el, i) => {
        const [, l, at] = DRIFT[i], s = l === "mn" ? 1 : -1;
        const x = W * (((at + 1 + time * 0.012 * (1 + (i % 3) * 0.3) + p * 0.5) % 1.7) / 1.7 * 1.3 - 0.15);
        const y = wave(x, s) + (i % 2 ? 30 : -56);
        el.style.transform = `translate3d(${x.toFixed(1)}px,${y.toFixed(1)}px,0) translate(-50%,-50%) rotate(${Math.atan(s * amp * k * Math.cos(x * k + ph)).toFixed(3)}rad)`;
        el.style.opacity = (0.5 * (1 - smooth(0.25, 0.7, j))).toFixed(3);
      });
    };
    const stop = whileVisible(sec, frame);
    document.fonts?.ready.then(measure);
    return () => { stop(); st.kill(); };
  }, { scope: root });
  return (
    <section ref={root} id="features" className="bi" data-sky="night">
      <div className="bi-stage">
        <div className="bi-copy">
          <Head lines={[t.bi.a, t.bi.b]} className="h-l" />
          <T as="p" className="lead">{t.bi.p}</T>
        </div>
        <svg className="bi-svg" aria-hidden><path className="s-mn" /><path className="s-en" /></svg>
        <div className="bi-drift" aria-hidden>{DRIFT.map(([w, l], i) => <i key={i} className={l}>{w}</i>)}</div>
        <p className="bi-line" lang="mn">{WORDS.map(([w, l], i) => <span key={i}><b className={l} lang={l}>{w}</b>{" "}</span>)}</p>
      </div>
    </section>
  );
}
