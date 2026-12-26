"use client";
import { useEffect, useRef, useState } from "react";
import { useLang } from "@/lib/i18n";
import { sfx } from "@/lib/sfx";
import { T } from "./Type";

/** One small button: the page's sounds on or off. Says so in words until the person has used the page once. */
export default function Sound() {
  const { t } = useLang();
  const [, draw] = useState(0);
  /** On a phone it steps aside while somebody reads on, and comes back when they scroll up. In words only on the first screen. */
  const [away, setAway] = useState(false), [top, setTop] = useState(true);
  useEffect(() => {
    let last = scrollY;
    const on = () => { const y = scrollY, d = y - last; if (Math.abs(d) < 6) return; last = y; setTop(y < innerHeight * 0.5); setAway(d > 0 && y > innerHeight * 0.5); };
    addEventListener("scroll", on, { passive: true });
    return () => removeEventListener("scroll", on);
  }, []);
  useEffect(() => { const off = sfx.watch(() => draw((n) => n + 1)), stop = sfx.start(); return () => { off(); stop(); }; }, []);
  // The first touch already wakes the sound, before the click arrives: that click must not turn it off again.
  const first = useRef(false);
  const on = sfx.on && sfx.awake, asking = sfx.on && !sfx.awake;
  return (
    <button type="button" className="sound" onPointerDownCapture={() => { first.current = asking; }} onKeyDownCapture={() => { first.current = asking; }} data-on={on || undefined} data-asking={asking || undefined} data-top={top || undefined} data-away={away || undefined} aria-pressed={sfx.on} aria-label={t.sound.name}
      onClick={(e) => { e.stopPropagation(); if (first.current || asking) { first.current = false; sfx.set(true); setTimeout(() => { sfx.play("whoosh"); sfx.play("boom", 0, 0.35); sfx.play("bim", 5, 0.8); }, 120); } else sfx.set(!sfx.on); }}>
      <span className="sound-bars" aria-hidden><i /><i /><i /></span><T className="sound-word">{t.sound.ask}</T>
    </button>
  );
}
