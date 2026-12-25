"use client";
import { AnimatePresence, motion } from "motion/react";
import { useEffect, useRef, useState } from "react";
import { useLang } from "@/lib/i18n";
import { isReduced } from "@/lib/motion";
import { StatusBar } from "../StatusBar";
import { Mark } from "../Logo";
import { Head, T } from "../Type";

type OS = "android" | "computer" | "ios";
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

/** What was said, in the field: arriving word by word, being corrected, about to be taken back. */
function Said({ s }: { s: number }) {
  const words = useLang().t.dev.ui.say.split(" ");
  return <span className={`said s${s}`}>{words.map((w, i) => <span key={i} style={{ "--i": i } as React.CSSProperties}>{s === 2 && i === 1 ? <mark>{w}</mark> : w} </span>)}</span>;
}
function ComputerScreen({ s }: { s: number }) {
  const { t } = useLang(); const u = t.dev.ui;
  return (
    <div className="cs">
      <div className="cs-win">
        <div className="cs-bar"><i /><i /><i /><span>{u.note}</span></div>
        <p>{s === 0 || s === 1 ? <span className="ph">{u.field}</span> : <Said s={s === 2 ? 1 : 3} />}<i className="caret" /></p>
      </div>
      <div className="cs-low">
        {s === 0 ? <span className="cs-keys"><kbd>Ctrl</kbd><kbd>Alt</kbd><kbd>Z</kbd></span> : (
          <span className="cs-bubble"><Mark />{s === 1 ? <Wave n={21} /> : <>{u.in}<b data-press={s === 3 ? "" : undefined}>{u.undo}</b></>}</span>
        )}
      </div>
    </div>
  );
}
function AndroidScreen({ s }: { s: number }) {
  const { t } = useLang(); const u = t.dev.ui;
  return (
    <div className="as">
      <StatusBar />
      <div className="as-page"><b>{u.note}</b>
        <div className="as-field">{s === 0 ? <span className="ph">{u.field}</span> : <Said s={s} />}<i className="caret" /></div>
      </div>
      <div className="as-kb">
        <div className="as-strip" data-s={s}>
          {s === 0 && <span className="as-st">{u.listening}</span>}
          {s > 0 && <span className="as-in"><Check />{u.in}<b data-press={s === 3 ? "" : undefined}>{u.undo}</b></span>}
          <span className={`as-btn ${s === 0 ? "hot" : ""}`}><Mark /></span>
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
  const [desk, setDesk] = useState(560); // how wide the laptop may be here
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
  const pick = (o: OS) => {
    if (o === os) return;
    const el = root.current!, zoom = parseFloat(getComputedStyle(el.querySelector(".dv-phone")!).zoom) || 1;
    setDesk(Math.round(Math.min(620, el.querySelector(".dv-copy")!.clientWidth / zoom)));
    setOs(o); setS(0); setAuto(true);
  };
  const A = os === "android", C = os === "computer";
  const body = C ? { borderRadius: 24, padding: 10, width: desk, height: Math.round(desk * 0.64) } : A ? { borderRadius: 40, padding: 8, width: 330, height: 690 } : { borderRadius: 56, padding: 11, width: 336, height: 690 };
  return (
    <section ref={root} id="devices" className="dv" data-sky="night" data-os={os}>
      <div className="dv-light" aria-hidden />
      <div className="dv-copy">
        <Head lines={[t.dev.a, t.dev.b]} className="h-l" />
        <div className="dv-pick" role="group" aria-label={t.dev.pick}>
          {(["android", "computer", "ios"] as OS[]).map((o) => (
            <button key={o} type="button" aria-pressed={os === o} onClick={() => pick(o)}>
              {os === o && <motion.span layoutId="dv-dot" className="dv-dot" transition={spring} />}
              <span>{o === "android" ? "Android" : o === "ios" ? "iPhone" : t.dev.pc}</span>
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
            {os === "ios" && <p className="dv-note">{t.dev.ios.note}</p>}
          </motion.div>
        </AnimatePresence>
      </div>
      <div className="dv-phone" data-os={os} aria-hidden>
        <motion.div className="dv-body" initial={false} animate={body} transition={morph}>
          <motion.div className="dv-screen" initial={false} animate={{ borderRadius: C ? 15 : A ? 32 : 45 }} transition={morph}>
            <AnimatePresence initial={false}>
              <motion.div key={os + lang} className="dv-pane" initial={{ clipPath: A ? "inset(0 100% 0 0)" : "inset(0 0 0 100%)" }} animate={{ clipPath: "inset(0 0% 0 0%)", zIndex: 1 }} exit={{ zIndex: 0, scale: 0.94, opacity: 0.4 }} transition={{ duration: 0.75, ease: [0.7, 0, 0.15, 1] }}>
                {A ? <AndroidScreen s={s} /> : C ? <ComputerScreen s={s} /> : <IosScreen s={Math.min(s, 3)} />}
              </motion.div>
            </AnimatePresence>
            <motion.span className="dv-cam" initial={false} animate={{ width: C ? 7 : A ? 13 : 96, height: C ? 7 : A ? 13 : 27, borderRadius: 14, y: C ? -8 : A ? 12 : 10 }} transition={morph} />
          </motion.div>
          <motion.i className="dv-key k1" initial={false} animate={{ top: A ? 170 : 150, height: A ? 92 : 32, left: A ? 329 : -2, opacity: C ? 0 : 1 }} transition={morph} />
          <motion.i className="dv-key k2" initial={false} animate={{ top: A ? 290 : 208, height: A ? 54 : 58, left: A ? 329 : -2, opacity: C ? 0 : 1 }} transition={morph} />
          <motion.i className="dv-base" initial={false} animate={{ scaleX: C ? 1 : 0.4, opacity: C ? 1 : 0 }} transition={morph} />
        </motion.div>
      </div>
    </section>
  );
}
