"use client";
import { useEffect, useState } from "react";
import { BUBBLES } from "@/lib/dict";
import { isReduced } from "@/lib/motion";

/** Temuge's live caption: hears a phrase, then types it out. Tap for the next. */
export default function Bubble() {
  const [i, setI] = useState(0);
  const [n, setN] = useState(0);
  const phrase = BUBBLES[i];
  useEffect(() => {
    if (isReduced()) { setN(99); return; }
    const chars = Array.from(phrase).length;
    let id: number;
    if (n === 0) id = window.setTimeout(() => setN(1), 1150);
    else if (n < chars) id = window.setTimeout(() => setN(n + 1), phrase[n] === " " ? 95 : 42);
    else id = window.setTimeout(() => { setN(0); setI((v) => (v + 1) % BUBBLES.length); }, 2300);
    return () => clearTimeout(id);
  }, [n, phrase]);
  return (
    <button type="button" className="bubble" aria-label={phrase} data-hear={n === 0 ? "" : undefined} onClick={() => { setN(0); setI((i + 1) % BUBBLES.length); }}>
      <span className="bub-wave" aria-hidden><i /><i /><i /><i /><i /></span>
      <span className="bub-text" aria-hidden>
        <span className="bub-size">{phrase}</span>
        <span className="bub-live">{Array.from(phrase).slice(0, n).join("")}<i className="caret" /></span>
      </span>
    </button>
  );
}
