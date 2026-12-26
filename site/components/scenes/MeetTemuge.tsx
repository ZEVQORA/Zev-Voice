"use client";
import { AnimatePresence, motion, useMotionValue, useSpring } from "motion/react";
import { useEffect, useRef, useState } from "react";
import { useLang } from "@/lib/i18n";
import { isReduced } from "@/lib/motion";
import { sfx } from "@/lib/sfx";
import Temuge, { type Pose } from "../Temuge";
import { Head, T } from "../Type";

type Mood = "listen" | "think" | "happy";
/** Come close and it listens. Wait and it thinks. Tap and it celebrates. */
export default function MeetTemuge() {
  const { t, lang } = useLang();
  const [mood, setMood] = useState<Mood>("think");
  const [hi, setHi] = useState(true);
  const [pops, setPops] = useState<number[]>([]);
  const near = useRef(false), timer = useRef(0), n = useRef(0);
  const x = useSpring(useMotionValue(0), { stiffness: 70, damping: 16 }), y = useSpring(useMotionValue(0), { stiffness: 70, damping: 16 }), r = useSpring(useMotionValue(0), { stiffness: 90, damping: 14 });
  useEffect(() => () => clearTimeout(timer.current), []);
  const [asked, setAsked] = useState<number | null>(null);
  const say = (m: Mood) => { setHi(false); setAsked(null); setMood(m); };
  /** An example of what is said to Zev, and what comes back. */
  const ask = (i: number) => {
    clearTimeout(timer.current); say("listen"); sfx.play("pop", i * 2);
    timer.current = window.setTimeout(() => {
      setMood("think"); sfx.play("rise");
      timer.current = window.setTimeout(() => { setMood("happy"); setAsked(i); sfx.play("bim", i + 4); timer.current = window.setTimeout(() => setMood("listen"), 2600); }, isReduced() ? 0 : 900);
    }, isReduced() ? 0 : 450);
  };
  const settle = (ms: number) => { clearTimeout(timer.current); timer.current = window.setTimeout(() => say(near.current ? "listen" : "think"), ms); };
  const tap = () => {
    say("happy"); sfx.play("boom"); sfx.play("bim", 3 + (n.current % 4), 0.05);
    if (!isReduced()) { const id = ++n.current; setPops((p) => [...p.slice(-2), id]); setTimeout(() => setPops((p) => p.filter((v) => v !== id)), 1100); }
    settle(2300);
  };
  const line = asked !== null ? t.tem.asks[asked][1] : hi ? t.tem.hi : t.tem[mood];
  return (
    <section className="mt" data-sky="cloudy">
      <div className="mt-copy">
        <Head lines={[t.tem.a, t.tem.b]} className="h-l" />
        <T as="p" className="lead">{t.tem.p}</T>
        <div className="mt-asks" role="group" aria-label={t.tem.try}>
          {t.tem.asks.map(([q], i) => <button key={i} type="button" data-on={asked === i || undefined} onClick={() => ask(i)}><T>{q}</T></button>)}
        </div>
        <T as="p" className="mt-hint">{t.tem.try}</T>
      </div>
      <div className="mt-stage">
      <motion.button type="button" className="mt-btn" aria-label={t.tem.btn} style={{ x, y, rotate: r }} whileTap={{ scale: 0.97 }}
        onPointerEnter={(e) => { if (e.pointerType !== "mouse") return; near.current = true; if (mood !== "happy") say("listen"); }}
        onPointerMove={(e) => { if (e.pointerType !== "mouse" || isReduced()) return; const b = e.currentTarget.getBoundingClientRect(); const dx = (e.clientX - b.left) / b.width - 0.5, dy = (e.clientY - b.top) / b.height - 0.5; x.set(dx * 34); y.set(dy * 26); r.set(dx * 5); }}
        onPointerLeave={() => { near.current = false; x.set(0); y.set(0); r.set(0); if (mood !== "happy") settle(500); }}
        onClick={tap}>
        <span className="mt-float"><Temuge pose={mood as Pose} preload={["listen", "happy"]} alt="Temuge" /></span>
        <span className="mt-shadow" aria-hidden />
        {pops.map((id) => <span key={id} className="mt-pop" aria-hidden>{Array.from({ length: 9 }, (_, i) => <i key={i} style={{ "--a": `${i * 40 - 90}deg`, "--h": `${[26, 44, 20][i % 3]}px` } as React.CSSProperties} />)}</span>)}
        <span className="mt-sign" aria-hidden data-mood={hi ? "hi" : mood}><i /><i /><i /><i /><i /></span>
      </motion.button>
      <div className="mt-say" role="status">
        <AnimatePresence mode="popLayout" initial={false}>
          <motion.span key={line + lang} initial={{ opacity: 0, scale: 0.8, y: 10 }} animate={{ opacity: 1, scale: 1, y: 0 }} exit={{ opacity: 0, scale: 0.9, y: -8 }} transition={{ type: "spring", stiffness: 380, damping: 26 }}>{line}</motion.span>
        </AnimatePresence>
      </div>
      </div>
    </section>
  );
}
