"use client";
import { useEffect, useRef } from "react";
import { isReduced, whileVisible } from "@/lib/motion";

export type Mood = "listen" | "think" | "answer";
const TAU = Math.PI * 2, EAR = Math.PI * 1.04; // the hand is held to the ear on the left
const turn = (a: number, b: number) => { const d = Math.abs(a - b) % TAU; return Math.min(d, TAU - d); };

/** A voice drawn in a circle around Temuge. It listens at the ear, goes round while thinking, and opens with the answer. */
export default function Halo({ mood }: { mood: Mood }) {
  const ref = useRef<HTMLCanvasElement>(null), now = useRef(mood), since = useRef(-1);
  useEffect(() => { now.current = mood; since.current = -1; }, [mood]);
  useEffect(() => {
    const cv = ref.current!, c = cv.getContext("2d");
    if (!c) return;
    let W = 0, k = 1;
    const size = () => { k = Math.min(devicePixelRatio || 1, 2); W = cv.clientWidth; cv.width = cv.height = Math.round(W * k); };
    const ro = new ResizeObserver(() => { size(); if (isReduced()) draw(0, 16); });
    const N = innerWidth < 768 ? 72 : 108, len = new Float32Array(N);
    const mouse = { a: 0, here: 0, want: 0 };
    const move = (e: PointerEvent) => {
      if (e.pointerType !== "mouse") return;
      const r = cv.getBoundingClientRect(), dx = e.clientX - r.left - r.width / 2, dy = e.clientY - r.top - r.height / 2, d = Math.hypot(dx, dy) / r.width;
      mouse.a = Math.atan2(dy, dx); mouse.want = d < 1.1 ? Math.min(1, 1.5 - d) : 0;
    };
    const draw = (t: number, dt: number) => {
      if (!W) return;
      const m = now.current, R = W * 0.4, ease = 1 - Math.exp(-dt / 80);
      if (since.current < 0) since.current = t;
      const age = t - since.current;
      mouse.here += (mouse.want - mouse.here) * (1 - Math.exp(-dt / 160));
      c.setTransform(k, 0, 0, k, 0, 0); c.clearRect(0, 0, W, W); c.translate(W / 2, W / 2); c.lineCap = "round"; c.lineWidth = Math.max(2.4, (R * TAU) / N * 0.4);
      for (let i = 0; i < N; i++) {
        const a = (i / N) * TAU - Math.PI / 2, voice = 0.5 + 0.5 * Math.sin(t * 7.4 + i * 1.7) * Math.sin(t * 3.1 - i * 0.6);
        const say = m === "listen" ? voice * (0.12 + 0.88 * Math.exp(-(turn(a, EAR) ** 2) / 0.5))
          : m === "think" ? Math.exp(-(turn(a, t * 3.4) ** 2) / 0.16) * 0.85
          : Math.exp(-age * 1.9) * (0.55 + 0.45 * Math.sin(i * 2.1)) + 0.14 * voice;
        const heard = Math.exp(-(turn(a, mouse.a) ** 2) / 0.05) * 0.75 * mouse.here;
        len[i] += (Math.min(1.1, say + heard) - len[i]) * (isReduced() ? 1 : ease);
        const l = len[i], from = R + R * 0.02, to = from + R * (0.035 + 0.2 * l), x = Math.cos(a), y = Math.sin(a), b = Math.min(1, l * 1.5);
        c.strokeStyle = `rgba(${Math.round(255 - 243 * b)},${Math.round(255 - 127 * b)},${Math.round(255 - 19 * b)},${(0.72 + 0.28 * b).toFixed(2)})`;
        c.beginPath(); c.moveTo(x * from, y * from); c.lineTo(x * to, y * to); c.stroke();
      }
    };
    size(); ro.observe(cv);
    if (isReduced()) { draw(0, 16); return () => ro.disconnect(); }
    addEventListener("pointermove", move, { passive: true });
    const stop = whileVisible(cv, draw, "0px");
    return () => { stop(); ro.disconnect(); removeEventListener("pointermove", move); };
  }, []);
  return <canvas ref={ref} className="mt-halo" aria-hidden />;
}
