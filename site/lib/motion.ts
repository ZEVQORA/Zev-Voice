"use client";
import gsap from "gsap";
import { ScrollTrigger } from "gsap/ScrollTrigger";
import { useGSAP } from "@gsap/react";
import type Lenis from "lenis";

gsap.registerPlugin(ScrollTrigger, useGSAP);
ScrollTrigger.config({ ignoreMobileResize: true });
export { gsap, ScrollTrigger, useGSAP };

export const clamp = (v: number, a = 0, b = 1) => Math.min(b, Math.max(a, v));
export const lerp = (a: number, b: number, t: number) => a + (b - a) * t;
export const smooth = (a: number, b: number, v: number) => { const t = clamp((v - a) / (b - a)); return t * t * (3 - 2 * t); };
export const easeOut = (t: number) => 1 - Math.pow(1 - t, 3);
export const easeInOut = (t: number) => (t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2);

/** One rhythm for the whole site. The same numbers live in globals.css as --t-* and --ease-*. */
export const EASE = { out: [0.16, 1, 0.3, 1], inOut: [0.65, 0, 0.15, 1], voice: [0.2, 1.25, 0.35, 1] } as const;
export const TIME = { micro: 0.16, button: 0.24, tab: 0.34, panel: 0.42, page: 0.56, scene: 1.1 } as const;

export const isReduced = () => typeof window !== "undefined" && document.documentElement.hasAttribute("data-reduced");

/** Shared, mutable, never rendered by React. */
export const live = { px: 0, py: 0, tx: 0, ty: 0, vel: 0, lenis: null as Lenis | null };

let bound = false;
export function bindPointer() {
  if (bound) return;
  bound = true;
  window.addEventListener("pointermove", (e) => {
    if (e.pointerType === "touch") return;
    live.tx = (e.clientX / innerWidth) * 2 - 1;
    live.ty = (e.clientY / innerHeight) * 2 - 1;
  }, { passive: true });
  gsap.ticker.add((_t, dt) => {
    const k = 1 - Math.exp(-dt / 180);
    live.px += (live.tx - live.px) * k;
    live.py += (live.ty - live.py) * k;
  });
}

export function scrollToY(y: number) {
  if (live.lenis && !isReduced()) live.lenis.scrollTo(y, { duration: Math.min(2.4, 0.9 + Math.abs(y - scrollY) / 5200), easing: easeInOut });
  else window.scrollTo(0, y);
}
function placeOf(id: string) {
  const el = document.getElementById(id);
  if (!el) return null;
  const at = parseFloat(el.dataset.at ?? "0"); // position inside a pinned stage, 0..1
  const r = el.getBoundingClientRect();
  return r.top + scrollY + (at && !isReduced() ? at * (r.height - innerHeight) : 0);
}
export function scrollToId(id: string) { const y = placeOf(id); if (y !== null) scrollToY(y); }
/** The same, without the ride: for arriving from another page. */
export function jumpToId(id: string) {
  const y = placeOf(id);
  if (y === null) return;
  if (live.lenis) live.lenis.scrollTo(y, { immediate: true, force: true }); else window.scrollTo(0, y);
}

/** Runs fn every frame while el is near the viewport. */
export function whileVisible(el: Element, fn: (time: number, dt: number) => void, margin = "10%") {
  let on = false;
  const tick = (t: number, dt: number) => fn(t, dt);
  const io = new IntersectionObserver((es) => { const e = es[es.length - 1]; 
    if (e.isIntersecting && !on) { on = true; gsap.ticker.add(tick); }
    else if (!e.isIntersecting && on) { on = false; gsap.ticker.remove(tick); }
  }, { rootMargin: margin });
  io.observe(el);
  return () => { io.disconnect(); if (on) gsap.ticker.remove(tick); };
}
