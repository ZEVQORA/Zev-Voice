"use client";
import { sfx } from "@/lib/sfx";
import Zevqora from "./Zevqora";
import { useEffect, useRef, useState } from "react";
import { gsap, live } from "@/lib/motion";
import { barPath, MARK_H, MARK_W, STROKES } from "@/lib/logo";
import { sky } from "@/lib/sky";

/** First visit only. The inline script in <head> decides before first paint. */
export default function Intro() {
  const [gone, setGone] = useState(false);
  const svg = useRef<SVGSVGElement>(null);
  const box = useRef<HTMLDivElement>(null);
  const root = useRef<HTMLDivElement>(null);
  const by = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const html = document.documentElement;
    if (html.dataset.intro !== "play") { html.dataset.intro = "done"; setGone(true); return; }
    try { localStorage.setItem("zev-seen", "1"); } catch {}
    live.lenis?.stop();
    const paths = [...svg.current!.querySelectorAll<SVGPathElement>("[data-s]")];
    const s = { form: 0, amp: 0, tail: 0, sheen: -0.4, veil: 1 };
    const sheen = svg.current!.querySelector<SVGRectElement>("#sheen")!;
    const draw = () => {
      const t = gsap.ticker.time;
      STROKES.forEach((b, i) => {
        const wob = (0.5 + 0.5 * Math.sin(t * (9.5 + i * 1.7) + i * 2.1)) * 0.75 + 0.12;
        const liveH = 34 + wob * [120, 215, 150][i] * s.amp;
        const w = 22 + (b.w - 22) * s.form, h = liveH + (b.h - liveH) * s.form;
        const cx = MARK_W / 2 + (i - 1) * 52, cy = MARK_H / 2;
        const x = cx - w / 2 + (b.x - (cx - w / 2)) * s.form, y = cy - h / 2 + (b.y - (cy - h / 2)) * s.form;
        paths.forEach((p) => +p.dataset.s! === i && p.setAttribute("d", barPath(x, y, w, h, i === 1 ? s.tail : 0)));
      });
      sheen.setAttribute("x", String(s.sheen * MARK_W));
      sky.intro = s.veil;
    };
    gsap.ticker.add(draw);
    const end = () => {
      gsap.ticker.remove(draw);
      sky.intro = 0; html.dataset.intro = "done"; live.lenis?.start(); setGone(true);
      off();
    };
    const open = () => { html.dataset.intro = "open"; };
    const tl = gsap.timeline({ onComplete: end }).timeScale(1.2);
    tl.fromTo(svg.current, { opacity: 0 }, { opacity: 1, duration: 0.22, ease: "none" }, 0.12)
      .to(s, { amp: 1, duration: 0.3, ease: "power2.out" }, 0.15)
      .to(s, { form: 1, duration: 0.5, ease: "back.out(1.25)" }, 0.55)
      .to(s, { tail: 1, duration: 0.42, ease: "power3.out" }, 0.64)
      .to(s, { sheen: 1.25, duration: 0.42, ease: "power1.inOut" }, 0.92)
      .fromTo(by.current, { opacity: 0, y: 14 }, { opacity: 1, y: 0, duration: 0.4, ease: "power3.out" }, 0.62)
      .to(by.current, { opacity: 0, duration: 0.25, ease: "power2.in" }, 1.72)
      .add(() => sfx.play("rise"), 0.12).add(() => { sfx.play("boom"); sfx.play("bim", 5, 0.1); }, 0.66).add(() => sfx.play("whoosh"), 1.7)
      .add(() => {
        const a = box.current!.getBoundingClientRect(), b = document.getElementById("nav-mark")!.getBoundingClientRect();
        gsap.to(box.current, { x: b.left + b.width / 2 - (a.left + a.width / 2), duration: 0.62, ease: "power2.inOut" });
        gsap.to(box.current, { y: b.top + b.height / 2 - (a.top + a.height / 2), duration: 0.62, ease: "power3.in" });
        gsap.to(box.current, { scale: b.height / a.height, duration: 0.62, ease: "power2.inOut" });
      }, 1.7)
      .add(open, 1.94)
      .to(s, { veil: 0, duration: 0.95, ease: "power2.inOut" }, 1.82)
      .to(root.current, { opacity: 0, duration: 0.12, ease: "none" }, 2.32);
    const skip = () => { open(); tl.timeScale(4); };
    const off = () => ["pointerdown", "wheel", "keydown", "touchstart"].forEach((e) => removeEventListener(e, skip));
    ["pointerdown", "wheel", "keydown", "touchstart"].forEach((e) => addEventListener(e, skip, { passive: true }));
    return () => { tl.kill(); gsap.ticker.remove(draw); off(); sky.intro = 0; live.lenis?.start(); };
  }, []);

  if (gone) return null;
  return (
    <div ref={root} className="intro" aria-hidden>
      <div ref={box} className="intro-box">
        <svg ref={svg} viewBox={`0 0 ${MARK_W} ${MARK_H}`} style={{ opacity: 0, overflow: "visible" }}>
          <defs>
            <linearGradient id="sg" x1="0" x2="1"><stop offset="0" stopColor="#fff" stopOpacity="0" /><stop offset=".5" stopColor="#fff" stopOpacity=".75" /><stop offset="1" stopColor="#fff" stopOpacity="0" /></linearGradient>
            <clipPath id="sc">{[0, 1, 2].map((i) => <path key={i} data-s={i} />)}</clipPath>
          </defs>
          {[0, 1, 2].map((i) => <path key={i} data-s={i} fill="#179BFC" />)}
          <g clipPath="url(#sc)"><rect id="sheen" y="-20" width={MARK_W * 0.42} height={MARK_H + 40} fill="url(#sg)" transform="skewX(-14)" /></g>
        </svg>
      </div>
      <div ref={by} className="intro-by"><Zevqora size={40} /></div>
    </div>
  );
}
