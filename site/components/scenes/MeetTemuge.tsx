"use client";
import { AnimatePresence, motion, useMotionValue, useSpring } from "motion/react";
import { useEffect, useRef, useState, type CSSProperties, type PointerEvent } from "react";
import { useLang } from "@/lib/i18n";
import { EASE, isReduced, TIME } from "@/lib/motion";
import { TASTE } from "@/lib/plans";
import { Mark } from "../Logo";
import Temuge from "../Temuge";
import { Chars, Head, T } from "../Type";
import Halo, { type Mood } from "./Halo";

const MOODS: Mood[] = ["listen", "think", "answer"], HOLD = [2500, 1000, 3800]; // ms: it is said, it thinks, it answers
const POSE = { listen: "listen", think: "think", answer: "happy" } as const;
const soft = { stiffness: 70, damping: 16 };

/** What is said to Zev, and what comes back. It tells the three by itself until somebody chooses one. */
export default function MeetTemuge() {
  const { t, lang } = useLang(), asks = t.tem.asks;
  const root = useRef<HTMLElement>(null), stage = useRef<HTMLDivElement>(null), timer = useRef(0), n = useRef(0);
  const [{ at, step, run }, set] = useState({ at: 0, step: 0, run: 0 });
  const [auto, setAuto] = useState(true), [seen, setSeen] = useState(false), [joy, setJoy] = useState(false);
  const [pops, setPops] = useState<number[]>([]);
  const x = useSpring(useMotionValue(0), soft), y = useSpring(useMotionValue(0), soft), r = useSpring(useMotionValue(0), soft);

  useEffect(() => {
    if (isReduced()) set((s) => ({ ...s, step: 2 }));
    const io = new IntersectionObserver((es) => setSeen(es[es.length - 1].isIntersecting), { threshold: 0.35 });
    io.observe(stage.current!);
    return () => { io.disconnect(); clearTimeout(timer.current); };
  }, []);
  useEffect(() => {
    if (!seen || isReduced() || (step === 2 && !auto)) return;
    const id = setTimeout(() => set((s) => (s.step < 2 ? { ...s, step: s.step + 1 } : { at: (s.at + 1) % asks.length, step: 0, run: s.run + 1 })), HOLD[step]);
    return () => clearTimeout(id);
  }, [seen, step, auto, run, asks.length]);

  const ask = (i: number) => { setAuto(false); set((s) => ({ at: i, step: isReduced() ? 2 : 0, run: s.run + 1 })); };
  const tap = () => {
    clearTimeout(timer.current); setJoy(true); timer.current = window.setTimeout(() => setJoy(false), 1700);
    if (isReduced()) return;
    const id = ++n.current; setPops((p) => [...p.slice(-2), id]); setTimeout(() => setPops((p) => p.filter((v) => v !== id)), 1100);
  };
  /** Temuge leans towards the pointer from anywhere in the scene. */
  const follow = (e: PointerEvent) => {
    if (e.pointerType !== "mouse" || isReduced()) return;
    const b = stage.current!.getBoundingClientRect(), far = (v: number) => Math.max(-1, Math.min(1, v));
    const dx = far((e.clientX - b.left - b.width / 2) / b.width), dy = far((e.clientY - b.top - b.height / 2) / b.height);
    x.set(dx * 26); y.set(dy * 20); r.set(dx * 4);
  };
  const mood = MOODS[step], [, said, answer] = asks[at], words = said.split(" ");
  return (
    <section ref={root} className="mt" data-sky="cloudy" onPointerMove={follow} onPointerLeave={() => { x.set(0); y.set(0); r.set(0); }}>
      <div className="mt-copy">
        <Head lines={[t.tem.a, t.tem.b]} className="h-l" />
        <T as="p" className="lead">{t.tem.p}</T>
      </div>

      <div className="mt-talk">
        <div className="mt-line">
          <AnimatePresence mode="popLayout" initial={false}>
            <motion.p key={`${run}${lang}`} className="mt-said" data-live={step === 0 ? "" : undefined} initial={{ opacity: 0, y: 22, scale: 0.96 }} animate={{ opacity: 1, y: 0, scale: 1 }} exit={{ opacity: 0, y: -18, scale: 0.97 }} transition={{ duration: TIME.page, ease: EASE.out }}>
              <span className="mt-mark" aria-hidden><Mark /></span>
              <span><b>{t.tem.wake}</b> {words.map((w, i) => <span key={i} className="mt-w" style={{ "--i": i } as CSSProperties}>{w} </span>)}</span>
            </motion.p>
          </AnimatePresence>
        </div>
        <div className="mt-pick" role="group" aria-label={t.tem.pick}>
          {asks.map(([name], i) => (
            <button key={i} type="button" aria-pressed={at === i} onClick={() => ask(i)}>
              {at === i && <motion.span layoutId="mt-dot" className="mt-dot" transition={{ duration: TIME.tab, ease: EASE.out }} />}
              <T>{name}</T>
            </button>
          ))}
        </div>
        <T as="p" className="mt-note">{t.tem.note.replace("{n}", String(TASTE))}</T>
      </div>

      <div ref={stage} className="mt-stage" data-mood={mood}>
        <Halo mood={mood} />
        <motion.button type="button" className="mt-btn" aria-label={t.tem.btn} style={{ x, y, rotate: r }} whileTap={{ scale: 0.97 }} onClick={tap}>
          <span className="mt-float"><Temuge pose={joy ? "happy" : POSE[mood]} preload={["think", "happy"]} alt="Temuge" /></span>
          {pops.map((id) => <span key={id} className="mt-pop" aria-hidden>{Array.from({ length: 9 }, (_, i) => <i key={i} style={{ "--a": `${i * 40 - 90}deg`, "--h": `${[26, 44, 20][i % 3]}px` } as CSSProperties} />)}</span>)}
        </motion.button>
        <div className="mt-ans" role="status">
          <AnimatePresence mode="popLayout" initial={false}>
            {step > 0 && (
              <motion.div key={`${run}${lang}`} layout className="mt-out" initial={{ opacity: 0, scale: 0.5, y: 14 }} animate={{ opacity: 1, scale: 1, y: 0 }} exit={{ opacity: 0, scale: 0.9, y: -10, transition: { duration: TIME.button } }} transition={{ type: "spring", stiffness: 330, damping: 27 }}>
                {step === 1 ? <span className="mt-dots" aria-hidden><i /><i /><i /></span> : <motion.span layout="position" className="mt-words" aria-label={answer}><span aria-hidden><Chars text={answer} /></span></motion.span>}
              </motion.div>
            )}
          </AnimatePresence>
        </div>
      </div>
    </section>
  );
}
