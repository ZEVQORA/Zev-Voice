"use client";
import { AnimatePresence, motion } from "motion/react";
import { useEffect, useRef, useState } from "react";
import { useLang } from "@/lib/i18n";
import { isReduced } from "@/lib/motion";
import { StatusBar } from "../demo/PhoneDemo";
import { Mark } from "../Logo";
import { Head, T } from "../Type";

type OS = "android" | "ios";
const spring = { type: "spring", stiffness: 260, damping: 30 } as const;
const morph = { type: "spring", stiffness: 170, damping: 24, mass: 0.9 } as const;
const MN = ["фцужэнгшүзкъ", "йыбөахролдпе", "ячёсмитьвющ"], EN = ["qwertyuiop", "asdfghjkl", "zxcvbnm"];

const Keys = ({ rows, tag, space, ios = false }: { rows: string[]; tag: string; space: string; ios?: boolean }) => (
  <div className={`mk ${ios ? "mk-ios" : ""}`} aria-hidden>
    {rows.map((r) => <div key={r}>{r.split("").map((c) => <i key={c}>{c}</i>)}</div>)}
    <div><i className="f">{tag}</i><i className="sp">{space}</i><i className="f">.</i></div>
  </div>
);
const Wave = ({ n = 27 }: { n?: number }) => <div className="mw" aria-hidden>{Array.from({ length: n }, (_, i) => <i key={i} style={{ "--e": Math.pow(Math.sin((Math.PI * (i + 0.5)) / n), 0.8).toFixed(3), "--d": `${((i * 137) % 100) / -80}s` } as React.CSSProperties} />)}</div>;
const Check = () => <svg viewBox="0 0 20 20" aria-hidden><path d="m4 10.500 4 4L16 6" /></svg>;

function AndroidScreen({ s }: { s: number }) {
  const { t } = useLang(); const u = t.dev.ui;
  return (
    <div className="as">
      <StatusBar />
      <div className="as-page"><b>{u.note}</b>
        <div className="as-field">{s === 4 ? <motion.span layoutId="as-text" transition={spring}>{u.say}</motion.span> : <span className="ph">{u.field}</span>}<i className="caret" /></div>
      </div>
      <div className="as-kb">
        <div className="as-strip" data-s={s}>
          {s === 0 && <span className="as-st">{u.listening}</span>}
          {s === 1 && <span className="as-words">{u.say.split(" ").map((w, i) => <span key={i} style={{ "--i": i } as React.CSSProperties}>{w}</span>)}</span>}
          {(s === 2 || s === 3) && <motion.span layoutId="as-text" className={s === 2 ? "as-edit" : ""} transition={spring}>{s === 2 ? <>{u.say.split(" ")[0]} <mark>{u.say.split(" ")[1]}</mark> {u.say.split(" ").slice(2).join(" ")}</> : u.say}</motion.span>}
          <span className={`as-btn ${s === 0 ? "hot" : ""} ${s >= 2 && s < 4 ? "ok" : ""} ${s === 3 ? "press" : ""}`}>{s >= 2 && s < 4 ? <Check /> : <Mark />}</span>
        </div>
        {s === 0 ? <Wave /> : <Keys rows={MN} tag="МН" space="Монгол" />}
      </div>
    </div>
  );
}
function IosScreen({ s }: { s: number }) {
  const { t } = useLang(); const u = t.dev.ui;
  const [en, setEn] = useState(false);
  useEffect(() => { if (s !== 3 || isReduced()) return; const id = setInterval(() => setEn((v) => !v), 1700); return () => clearInterval(id); }, [s]);
  if (s === 3) return (
    <div className="is is-kb"><StatusBar />
      <div className="is-note"><b>{u.note}</b><p>{en ? <>Өнөөдөр гоё өдөр байна. Let’s go</> : <>Өнөөдөр гоё өдөр байна.</>}<i className="caret" /></p></div>
      <div className="is-keys"><Keys ios rows={en ? EN : MN} tag={en ? "EN" : "МН"} space={en ? "English" : "Монгол"} /></div>
    </div>
  );
  return (
    <div className="is"><StatusBar />
      <div className="is-top"><Mark /><b>Zev Voice</b></div>
      <div className="is-body">
        <p className="is-cap">{s === 0 ? u.rec : u.edit}</p>
        {s === 0 ? <Wave n={31} /> : <p className="is-text">{s === 1 ? <>{u.say.split(" ")[0]} <mark>{u.say.split(" ")[1]}</mark> {u.say.split(" ").slice(2).join(" ")}<i className="caret" /></> : u.say}</p>}
      </div>
      <div className="is-dock">
        {s === 0 ? <span className="is-rec"><i /></span> : <span className={`is-copy ${s === 2 ? "done" : ""}`}>{s === 2 ? <><Check />{u.copied}</> : u.copy}</span>}
      </div>
    </div>
  );
}

export default function Devices() {
  const { t, lang } = useLang();
  const [os, setOs] = useState<OS>("android");
  const [s, setS] = useState(0);
  const [auto, setAuto] = useState(true);
  const [seen, setSeen] = useState(false);
  const root = useRef<HTMLElement>(null);
  const d = t.dev[os];
  const n = d.steps.length;
  useEffect(() => {
    const io = new IntersectionObserver((es) => setSeen(es[es.length - 1].isIntersecting), { threshold: 0.4 });
    io.observe(root.current!.querySelector(".dv-phone")!);
    return () => io.disconnect();
  }, []);
  useEffect(() => {
    if (!auto || !seen || isReduced()) return;
    const id = setTimeout(() => setS((v) => (v + 1) % n), 2600);
    return () => clearTimeout(id);
  }, [s, auto, seen, n]);
  const pick = (o: OS) => { if (o === os) return; setOs(o); setS(0); setAuto(true); };
  const A = os === "android";
  return (
    <section ref={root} id="devices" className="dv" data-sky="night" data-os={os}>
      <div className="dv-light" aria-hidden />
      <div className="dv-copy">
        <Head lines={[t.dev.a, t.dev.b]} className="h-l" />
        <div className="dv-pick" role="group" aria-label={t.dev.pick}>
          {(["android", "ios"] as OS[]).map((o) => (
            <button key={o} type="button" aria-pressed={os === o} onClick={() => pick(o)}>
              {os === o && <motion.span layoutId="dv-dot" className="dv-dot" transition={spring} />}
              <span>{o === "android" ? "Android" : "iPhone"}</span>
            </button>
          ))}
        </div>
        <AnimatePresence mode="popLayout" initial={false}>
          <motion.div key={os} className="dv-text" initial={{ opacity: 0, x: A ? -46 : 46, filter: "blur(6px)" }} animate={{ opacity: 1, x: 0, filter: "blur(0px)" }} exit={{ opacity: 0, x: A ? 46 : -46, filter: "blur(6px)" }} transition={{ duration: 0.5, ease: [0.2, 0.8, 0.2, 1] }}>
            <T as="p" className="lead">{d.p}</T>
            <ol className="dv-steps">
              {d.steps.map(([a, b], i) => (
                <li key={i}><button type="button" aria-current={s === i ? "step" : undefined} onClick={() => { setS(i); setAuto(false); }}>
                  <b>{a}</b><span>{b}</span>
                  {s === i && <motion.i layoutId="dv-bar" className="dv-bar" transition={spring} />}
                </button></li>
              ))}
            </ol>
            {!A && <p className="dv-note">{t.dev.ios.note}</p>}
          </motion.div>
        </AnimatePresence>
      </div>
      <div className="dv-phone" aria-hidden>
        <motion.div className="dv-body" initial={false} animate={{ borderRadius: A ? 40 : 56, padding: A ? 8 : 11, rotateY: A ? -9 : 9, width: A ? 330 : 336 }} transition={morph}>
          <motion.div className="dv-screen" initial={false} animate={{ borderRadius: A ? 32 : 45 }} transition={morph}>
            <AnimatePresence initial={false}>
              <motion.div key={os + lang} className="dv-pane" initial={{ clipPath: A ? "inset(0 100% 0 0)" : "inset(0 0 0 100%)" }} animate={{ clipPath: "inset(0 0% 0 0%)", zIndex: 1 }} exit={{ zIndex: 0, scale: 0.94, opacity: 0.4 }} transition={{ duration: 0.75, ease: [0.7, 0, 0.15, 1] }}>
                {A ? <AndroidScreen s={Math.min(s, 4)} /> : <IosScreen s={Math.min(s, 3)} />}
              </motion.div>
            </AnimatePresence>
            <motion.span className="dv-cam" initial={false} animate={{ width: A ? 13 : 96, height: A ? 13 : 27, borderRadius: 14, y: A ? 12 : 10 }} transition={morph} />
          </motion.div>
          <motion.i className="dv-key k1" initial={false} animate={{ top: A ? 170 : 150, height: A ? 92 : 32, x: A ? 333 : 0, left: A ? 0 : -3 }} transition={morph} />
          <motion.i className="dv-key k2" initial={false} animate={{ top: A ? 290 : 208, height: A ? 54 : 58, x: A ? 333 : 0, left: A ? 0 : -3 }} transition={morph} />
        </motion.div>
      </div>
    </section>
  );
}
