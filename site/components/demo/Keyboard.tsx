"use client";
import { memo, useEffect, useMemo, useRef } from "react";
import { gsap, isReduced } from "@/lib/motion";
import { useLang } from "@/lib/i18n";

/** Layout follows the real Zev Voice Android keyboard. */
const ROWS = {
  mn: ["фцужэнгшүзкъ", "йыбөахролдпе", "ячёсмитьвющ"].map((r) => r.split("")),
  en: ["qwertyuiop", "asdfghjkl", "zxcvbnm"].map((r) => r.split("")),
};
export const KW = 316, KEYS_H = 192;
const PAD = 5, GX = 4, RH = 41, GY = 7;

export type KMode = "keys" | "listen" | "write";
type Props = { mode: KMode; layout: "mn" | "en"; shift: boolean; onKey: (k: string) => void; disabled?: boolean };

function Keyboard({ mode, layout, shift, onKey, disabled }: Props) {
  const { t } = useLang();
  const ref = useRef<HTMLDivElement>(null);
  const keys = useMemo(() => {
    const rows = ROWS[layout];
    const most = Math.max(...rows.map((r) => r.length));
    const w = (KW - PAD * 2 - GX * (most - 1)) / most;
    return rows.flatMap((r, ri) => {
      const x0 = (KW - (r.length * w + (r.length - 1) * GX)) / 2;
      return r.map((c, ci) => ({ c, x: x0 + ci * (w + GX), y: ri * (RH + GY), w, h: RH }));
    });
  }, [layout]);

  // Keys slim down into sound bars, listen, then dissolve upwards into the draft.
  useEffect(() => {
    const el = ref.current!;
    const els = [...el.querySelectorAll<HTMLElement>(".k[data-l]")];
    const n = els.length, mid = 70, step = (KW - 44) / (n - 1);
    const col = (i: number) => { const r = Math.floor(i / (n / 3)), c = i % Math.ceil(n / 3); return Math.min(n - 1, c * 3 + r); };
    const order = els.map((_, i) => col(i));
    const used = new Set<number>(); order.forEach((o, i) => { while (used.has(o)) o = (o + 1) % n; used.add(o); order[i] = o; });
    let tick: ((time: number) => void) | null = null;
    const rm = isReduced();
    if (mode === "listen") {
      const s = { a: 0 };
      els.forEach((k, i) => gsap.to(k, { left: 22 + order[i] * step - 2, top: mid - 3, width: 4, height: 6, borderRadius: 3, backgroundColor: "#179BFC", duration: rm ? 0 : 0.62, delay: rm ? 0 : Math.abs(order[i] - n / 2) * 0.006, ease: "power3.inOut", overwrite: true }));
      gsap.to(s, { a: 1, duration: 0.5, delay: rm ? 0 : 0.6 });
      tick = (time) => {
        if (s.a <= 0) return;
        els.forEach((k, i) => {
          const x = order[i] / (n - 1), env = Math.pow(Math.sin(Math.PI * x), 0.7);
          const syl = 0.35 + 0.65 * Math.pow(Math.abs(Math.sin(time * 3.1 + Math.sin(time * 1.3) * 2)), 0.8);
          const v = rm ? 0.5 + 0.5 * Math.sin(order[i] * 1.9) : 0.5 + 0.5 * Math.sin(time * 11 + order[i] * 0.9) * Math.sin(time * 5.3 - order[i] * 0.55);
          const h = 6 + 96 * env * syl * v * s.a;
          k.style.height = `${h.toFixed(1)}px`; k.style.top = `${(mid - h / 2).toFixed(1)}px`;
        });
      };
      gsap.ticker.add(tick);
    } else if (mode === "write") {
      els.forEach((k, i) => gsap.to(k, { top: -46, height: 3, opacity: 0, left: 16 + order[i] * step * 0.8, duration: rm ? 0 : 0.7, delay: rm ? 0 : order[i] * 0.03, ease: "power2.in", overwrite: true }));
    } else {
      els.forEach((k, i) => {
        const q = keys[i];
        gsap.to(k, { left: q.x, top: q.y, width: q.w, height: q.h, opacity: 1, borderRadius: 7, backgroundColor: "#ffffff", duration: rm ? 0 : 0.6, delay: rm ? 0 : (i % 11) * 0.012, ease: "expo.out", overwrite: true, clearProps: "backgroundColor,borderRadius" });
      });
    }
    return () => { if (tick) gsap.ticker.remove(tick); };
  }, [mode, keys]);

  const off = disabled || mode !== "keys";
  const hit = (k: string) => (e: React.PointerEvent | React.MouseEvent) => { e.preventDefault(); onKey(k); };
  const B = ({ k, label, x, w, children, tone = "alt" }: { k: string; label: string; x: number; w: number; children: React.ReactNode; tone?: string }) => (
    <button type="button" tabIndex={-1} className={`k ${tone}`} data-k={k} aria-label={label} disabled={off} onPointerDown={(e) => e.preventDefault()} onClick={hit(k)} style={{ left: x, top: 3 * (RH + GY), width: w, height: RH }}><span>{children}</span></button>
  );
  return (
    <div ref={ref} className="keys" data-mode={mode} style={{ height: KEYS_H }}>
      {keys.map((k) => (
        <button key={layout + k.c} type="button" tabIndex={-1} className="k" data-l data-k={k.c} disabled={off} onPointerDown={(e) => e.preventDefault()} onClick={hit(k.c)} style={{ left: k.x, top: k.y, width: k.w, height: k.h }}>
          <span>{shift ? k.c.toUpperCase() : k.c}</span>
        </button>
      ))}
      <B k="shift" label={t.demo.shift} x={5} w={38} tone={shift ? "alt lit" : "alt"}>
        <svg viewBox="0 0 20 20"><path d="M10 3.5 3.8 10h3.4v5.6h5.6V10h3.4z" /></svg>
      </B>
      <B k="lang" label={t.demo.swap} x={47} w={40}>{layout === "mn" ? "МН" : "EN"}</B>
      <B k="," label="," x={91} w={24} tone="">,</B>
      <B k=" " label={t.demo.space} x={119} w={96} tone="space">{layout === "mn" ? "Монгол" : "English"}</B>
      <B k="." label="." x={219} w={24} tone="">.</B>
      <B k="back" label={t.demo.back} x={247} w={64}>
        <svg viewBox="0 0 24 20"><path d="M8.2 3.5H20a1.6 1.6 0 0 1 1.6 1.6v9.8A1.6 1.6 0 0 1 20 16.500H8.200L2.400 10zM11.500 7.300l5.200 5.400M16.700 7.300l-5.200 5.400" /></svg>
      </B>
    </div>
  );
}
export default memo(Keyboard);
