"use client";
import { useEffect, useRef, useState } from "react";
import { useLang } from "@/lib/i18n";
import { isReduced } from "@/lib/motion";
import Go from "../Go";
import { Chars, Head, T } from "../Type";

/** What was said closes into sound bars and opens again as what was meant. Scroll tells it once, a tap tells it again. */
export default function OwnWords() {
  const { t } = useLang();
  return (
    <section className="ow" data-sky="night">
      <Head lines={[t.own.a, t.own.b]} className="h-l" />
      <ul>{t.own.rows.map((r, i) => <Row key={i} row={r} />)}</ul>
      <Go href="/features" className="tl ow-all"><T>{t.own.all}</T></Go>
    </section>
  );
}

function Row({ row: [name, what, said, meant] }: { row: string[] }) {
  const ref = useRef<HTMLLIElement>(null), timer = useRef(0);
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
  return (
    <li ref={ref} data-on={on ? "" : undefined}>
      <div className="ow-text"><T as="h3">{name}</T><T as="p">{what}</T></div>
      <button type="button" className="ow-line" lang="mn" onClick={again} aria-label={`${said} → ${meant}`}>
        <span className="ow-said" aria-hidden><Chars text={said} /></span>
        <span className="ow-meant" aria-hidden><Chars text={meant} /></span>
      </button>
    </li>
  );
}
