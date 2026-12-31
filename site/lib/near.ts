"use client";
import { gsap, isReduced } from "./motion";

/**
 * Something that notices the pointer: `step` gets where it is inside `el` (0..1 each way) and how much it is there (0..1),
 * eased, on every frame while it is close and until everything is quiet again. Nothing runs the rest of the time.
 */
export function near(el: HTMLElement, step: (x: number, y: number, here: number) => void, touch = false) {
  if (isReduced()) return () => {};
  const want = { x: 0.5, y: 0.5, here: 0 }, at = { ...want };
  let running = false;
  const tick = (_t: number, dt: number) => {
    const k = 1 - Math.exp(-dt / 95);
    for (const i of ["x", "y", "here"] as const) at[i] += (want[i] - at[i]) * k;
    const still = Math.abs(want.x - at.x) + Math.abs(want.y - at.y) + Math.abs(want.here - at.here) < 0.002;
    if (still) { Object.assign(at, want); gsap.ticker.remove(tick); running = false; }
    step(at.x, at.y, at.here);
  };
  const wake = () => { if (!running) { running = true; gsap.ticker.add(tick); } };
  const move = (e: PointerEvent) => {
    if (e.pointerType === "touch" && !touch) return;
    const r = el.getBoundingClientRect();
    want.x = (e.clientX - r.left) / r.width; want.y = (e.clientY - r.top) / r.height;
    if (!want.here) { at.x = want.x; if (!at.here) at.y = want.y; }
    want.here = 1; wake();
  };
  const leave = () => { want.here = 0; wake(); };
  el.addEventListener("pointermove", move, { passive: true }); el.addEventListener("pointerdown", move, { passive: true });
  for (const n of ["pointerleave", "pointercancel"] as const) el.addEventListener(n, leave);
  if (touch) el.addEventListener("pointerup", (e) => { if (e.pointerType === "touch") leave(); });
  return () => {
    gsap.ticker.remove(tick);
    el.removeEventListener("pointermove", move); el.removeEventListener("pointerdown", move);
    for (const n of ["pointerleave", "pointercancel"] as const) el.removeEventListener(n, leave);
  };
}

/** Voice bars: the ones under the pointer speak up. `wide`: how many bars on each side hear it. */
export const speakUp = (bars: HTMLElement[], x: number, here: number, wide: number, much = 1) => {
  const p = x * bars.length;
  bars.forEach((b, i) => { b.style.transform = here ? `scaleY(${(1 + here * much * Math.exp(-((i + 0.5 - p) ** 2) / (wide * wide))).toFixed(3)})` : ""; });
};
