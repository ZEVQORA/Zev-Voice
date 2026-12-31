"use client";
import { useEffect, useRef, useState } from "react";
import { isReduced } from "@/lib/motion";

/** As the own words on the first page (scenes/OwnWords.tsx): turns once when it is reached, starts over when it is left upwards, and turns again on a tap. */
export function useTurn<E extends HTMLElement>() {
  const ref = useRef<E>(null), timer = useRef(0);
  const [on, setOn] = useState(false);
  useEffect(() => {
    if (isReduced()) { setOn(true); return; }
    const io = new IntersectionObserver((es) => {
      const e = es[es.length - 1];
      if (e.isIntersecting) { clearTimeout(timer.current); timer.current = window.setTimeout(() => setOn(true), 420); }
      else if (e.boundingClientRect.top > innerHeight * 0.5) { clearTimeout(timer.current); setOn(false); }
    }, { rootMargin: "0px 0px -30% 0px", threshold: 0.6 });
    io.observe(ref.current!);
    return () => { io.disconnect(); clearTimeout(timer.current); };
  }, []);
  const again = () => {
    if (isReduced()) return;
    clearTimeout(timer.current); setOn(false);
    timer.current = window.setTimeout(() => setOn(true), 900);
  };
  return { ref, on, again };
}
