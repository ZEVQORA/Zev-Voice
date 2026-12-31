"use client";
import { usePathname } from "next/navigation";
import { useEffect } from "react";
import Lenis from "lenis";
import { gsap, isReduced, live, ScrollTrigger } from "@/lib/motion";

export default function SmoothScroll() {
  useEffect(() => {
    let refresh = 0;
    const later = () => { clearTimeout(refresh); refresh = window.setTimeout(() => ScrollTrigger.refresh(), 200); };
    document.fonts?.ready.then(later);
    const html = document.documentElement;
    const mo = new MutationObserver(later);           // copy length changes with language
    mo.observe(html, { attributes: true, attributeFilter: ["lang"] });
    if (isReduced()) return () => mo.disconnect();
    const lenis = new Lenis({ lerp: 0.105, wheelMultiplier: 0.95, syncTouch: false });
    live.lenis = lenis;
    lenis.on("scroll", (l: Lenis) => { live.vel = l.velocity; ScrollTrigger.update(); });
    const raf = (t: number) => lenis.raf(t * 1000);
    gsap.ticker.add(raf);
    gsap.ticker.lagSmoothing(0);
    return () => { gsap.ticker.remove(raf); lenis.destroy(); live.lenis = null; mo.disconnect(); };
  }, []);

  // decorative loops rest while their section is off screen; every page brings its own sections
  const path = usePathname();
  useEffect(() => {
    const io = new IntersectionObserver((es) => es.forEach((e) => e.target.toggleAttribute("data-off", !e.isIntersecting)), { rootMargin: "10% 0px" });
    document.querySelectorAll("main section").forEach((s) => io.observe(s));
    return () => io.disconnect();
  }, [path]);
  return null;
}
