"use client";
import { sfx } from "@/lib/sfx";
import { useEffect, useRef } from "react";
import { useLang } from "@/lib/i18n";
import { gsap, isReduced } from "@/lib/motion";
import { Head, T } from "../Type";

/** One wrong word, one cursor, one correction. Then it goes in. */
export default function FinalWord() {
  const { t, lang } = useLang();
  const root = useRef<HTMLElement>(null);
  useEffect(() => {
    const el = root.current!;
    const q = (s: string) => el.querySelector<HTMLElement>(s)!;
    const cur = q(".ed-cur"), sel = q(".ed-sel"), wrong = q(".ed-wrong"), right = q(".ed-right"), slot = q(".ed-slot"), big = q(".ed-big"), ok = q(".ed-ok"), fly = q(".ed-fly"), stage = q(".ed-stage"), caret = q(".ed-caret");
    if (isReduced()) { el.dataset.final = ""; return; }
    const at = (n: HTMLElement, fx = 0.5, fy = 0.6) => { const s = stage.getBoundingClientRect(), r = n.getBoundingClientRect(); return { x: r.left - s.left + r.width * fx, y: r.top - s.top + r.height * fy }; };
    let tl: gsap.core.Timeline | null = null;
    const play = () => {
      tl?.kill();
      gsap.set([cur, sel, wrong, right, big, ok, fly, caret], { clearProps: "all" });
      const from = at(slot, 2.6, 1.5);
      tl = gsap.timeline({ repeat: -1, repeatDelay: 1.4, defaults: { ease: "power3.inOut" } });
      tl.set(slot, { width: () => wrong.offsetWidth })
        .fromTo(cur, { ...from, opacity: 0 }, { opacity: 1, duration: 0.3 }, 0.4)
        .to(cur, { x: () => at(slot, -0.06).x, y: () => at(slot).y, duration: 0.95 }, 0.5)
        .to(cur, { scale: 0.86, duration: 0.1 }, 1.45)
        .call(() => sfx.play("tick", 0), [], 1.46).call(() => sfx.play("swipe"), [], 1.58).call(() => sfx.play("down"), [], 2.5)
        .call(() => sfx.play("pop", 3), [], 3.02).call(() => sfx.play("pop", 6), [], 4.68).call(() => sfx.play("whoosh"), [], 4.86).call(() => sfx.play("bim", 5), [], 5.5)
        .to(cur, { x: () => at(slot, 1.08).x, duration: 0.5, ease: "power2.inOut" }, 1.55)
        .fromTo(sel, { scaleX: 0 }, { scaleX: 1, duration: 0.5, ease: "power2.inOut" }, 1.55)
        .to(cur, { scale: 1, duration: 0.15 }, 2.08)
        .to(wrong, { scaleY: 0, duration: 0.22, ease: "power2.in" }, 2.5)
        .to(sel, { scaleX: 0.06, duration: 0.22 }, 2.5)
        .set(sel, { opacity: 0 }, 2.72).set(caret, { opacity: 1 }, 2.72)
        .to(slot, { width: () => right.offsetWidth, duration: 0.3 }, 2.9)
        .fromTo(right, { scaleY: 0 }, { scaleY: 1, duration: 0.55, ease: "elastic.out(1,.6)" }, 3)
        .set(caret, { opacity: 0 }, 3.7)
        .to(cur, { x: () => at(ok).x, y: () => at(ok).y, duration: 0.95 }, 3.7)
        .to(cur, { scale: 0.86, duration: 0.09, yoyo: true, repeat: 1 }, 4.68)
        .to(ok, { scale: 0.88, duration: 0.09, yoyo: true, repeat: 1 }, 4.68)
        .to(big, { opacity: 0.16, duration: 0.5 }, 4.85)
        .fromTo(fly, { opacity: 0, y: () => -(at(ok).y - at(big).y) * 0.75, scale: () => Math.min(1.9, (stage.clientWidth - fly.offsetLeft) / Math.max(1, fly.offsetWidth)) }, { opacity: 1, y: 0, scale: 1, duration: 0.85, ease: "back.inOut(1.1)" }, 4.8)
        .to(cur, { opacity: 0, y: "+=40", duration: 0.5 }, 5.5)
        .to(fly, { opacity: 0, duration: 0.4 }, 8.2)
        .to(right, { scaleY: 0, duration: 0.2 }, 8.2).to(slot, { width: () => wrong.offsetWidth, duration: 0.2 }, 8.3)
        .to(wrong, { scaleY: 1, duration: 0.3 }, 8.45).to(big, { opacity: 1, duration: 0.5 }, 8.4);
    };
    const io = new IntersectionObserver((es) => { const e = es[es.length - 1];  if (e.isIntersecting) { if (tl) tl.play(); else play(); } else tl?.pause(); }, { threshold: 0.35 });
    io.observe(stage);
    let w = innerWidth;
    const rs = () => { if (innerWidth !== w && tl) { w = innerWidth; play(); } };
    addEventListener("resize", rs);
    return () => { io.disconnect(); tl?.kill(); removeEventListener("resize", rs); };
  }, [lang]);
  const e = t.edit;
  return (
    <section ref={root} className="ed" data-sky="white">
      <div className="ed-copy">
        <Head lines={[e.a, e.b]} className="h-l" />
        <T as="p" className="lead">{e.p}</T>
      </div>
      <div className="ed-stage" key={lang}>
        <p className="ed-big">
          {e.pre}{" "}
          <span className="ed-nb"><span className="ed-slot"><i className="ed-sel" aria-hidden /><span className="ed-wrong" aria-hidden>{e.wrong}</span><span className="ed-right">{e.right}</span><i className="ed-caret" aria-hidden /></span>{" "}{e.post.split(" ")[0]}</span>{" "}{e.post.split(" ").slice(1).join(" ")}
        </p>
        <div className="ed-field" aria-hidden>
          <span className="ph">{e.field}</span>
          <span className="ed-fly">{`${e.pre} ${e.right} ${e.post}`}</span>
          <span className="ed-ok"><svg viewBox="0 0 20 20"><path d="m4 10.500 4 4L16 6" /></svg></span>
        </div>
        <svg className="ed-cur" viewBox="0 0 32 36" aria-hidden><path d="M4 3v25l6.600-6.200 4.300 10 4.800-2-4.200-9.800H24.600z" /></svg>
      </div>
    </section>
  );
}
