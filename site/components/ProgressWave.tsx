"use client";
import { usePathname } from "next/navigation";
import { useEffect, useRef } from "react";
import { gsap, live, scrollToY } from "@/lib/motion";

const N = 34;
/** Scroll progress as a quiet waveform on the edge of the story. The short pages do not need it. */
export default function ProgressWave() {
  return usePathname() === "/" ? <Wave /> : null;
}
function Wave() {
  const ref = useRef<HTMLButtonElement>(null), line = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const el = ref.current!, bars = [...el.querySelectorAll<HTMLElement>("i")];
    let last = -1, max = 0, wide = false;
    // Measured only when something changes size: asking on every frame makes the browser lay the page out again.
    const size = () => { max = document.documentElement.scrollHeight - innerHeight; wide = getComputedStyle(el).display !== "none"; last = -1; };
    const ro = new ResizeObserver(size);
    ro.observe(document.body); ro.observe(document.documentElement);
    const tick = (t: number) => {
      const p = max > 0 ? scrollY / max : 0, v = Math.min(1, Math.abs(live.vel) / 40);
      if (Math.abs(p - last) < 0.00005 && v < 0.004) return;
      last = p;
      if (line.current) line.current.style.transform = `scaleX(${p.toFixed(4)})`;
      if (!wide) return; // a phone shows only the line
      const at = p * (N - 1);
      bars.forEach((b, i) => {
        const near = Math.exp(-((i - at) ** 2) / 5);
        const w = 0.22 + near * (0.6 + v * 0.35 * Math.sin(t * 14 + i * 1.3)) + 0.1 * Math.abs(Math.sin(i * 1.7));
        b.style.transform = `scaleX(${w.toFixed(3)})`;
        b.style.opacity = i <= at + 0.5 ? "1" : ".28";
      });
    };
    gsap.ticker.add(tick);
    return () => { ro.disconnect(); gsap.ticker.remove(tick); };
  }, []);
  return (
    <>
      <button ref={ref} type="button" tabIndex={-1} aria-hidden className="pwave" onClick={(e) => {
        const r = e.currentTarget.getBoundingClientRect();
        scrollToY(((e.clientY - r.top) / r.height) * (document.documentElement.scrollHeight - innerHeight));
      }}>
        {Array.from({ length: N }, (_, i) => <i key={i} />)}
      </button>
      <div ref={line} className="pline" aria-hidden />
    </>
  );
}
