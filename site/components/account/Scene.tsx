"use client";
import { useEffect, useRef, useState, type CSSProperties, type ReactNode } from "react";
import { useLang } from "@/lib/i18n";
import { barPath, MARK_H, MARK_PATH, MARK_W, STROKES } from "@/lib/logo";
import { Mark, Wordmark } from "../Logo";
import { LangSwitch } from "../Nav";
import Zevqora from "../Zevqora";
import "./entry.css";

export type Pose = "wink" | "listen" | "happy" | "think";
/** What hovers over his palm: our mark, the three bars of a voice, or the check they turn into. */
export type Sign = "mark" | "voice" | "check";
const small = (p: Pose) => (p === "wink" ? [1100, 1968] : [360, 1040, 1560]);
const art = (p: Pose) => ({ src: `/art/temuge-${p}-${small(p).at(-2)}.webp`, srcSet: small(p).map((w) => `/art/temuge-${p}-${w}.webp ${w}w`).join(", "), sizes: "(max-width: 599px) 250px, (max-width: 959px) 350px, 640px" });

/** A voice on its way to the form, in the same round bars as our mark, quieter the nearer it gets. */
const BARS = [34, 62, 100, 70, 44, 58, 30, 18, 10];

/** Temuge, one picture over the other. A pose shows once its picture is ready, so nothing blinks or moves. */
function Figure({ pose, sign, next }: { pose: Pose; sign: Sign; next?: Pose }) {
  const [on, setOn] = useState<Pose>("wink"), [had, setHad] = useState<Pose[]>(["wink"]);
  const want = useRef(pose); want.current = pose;
  useEffect(() => { setHad((h) => [...h, pose, ...(next ? [next] : [])].filter((p, i, a) => a.indexOf(p) === i)); }, [pose, next]);
  const ready = (p: Pose, el: HTMLImageElement | null) => { if (el && p === pose && on !== p) el.decode().then(() => { if (want.current === p) setOn(p); }, () => {}); };
  return (
    <div className="ae-tem">
      <span className="ae-wave" key={sign}>{BARS.map((h, i) => <i key={i} style={{ "--h": `${h}%`, "--i": i } as CSSProperties} />)}</span>
      {had.map((p) => (
        // eslint-disable-next-line @next/next/no-img-element
        <img key={p} ref={(el) => ready(p, el)} {...art(p)} alt="" draggable={false} fetchPriority={p === "wink" ? "high" : undefined} className={`is-${p}`} data-on={on === p ? "" : undefined} />
      ))}
      <svg className="ae-sign" data-is={sign} viewBox={`0 0 ${MARK_W} ${MARK_H}`}>
        <defs><linearGradient id="ae-blue" gradientUnits="userSpaceOnUse" x1="0" y1="0" x2={MARK_W} y2={MARK_H}><stop stopColor="#5bb9fb" /><stop offset="0.5" stopColor="#179bfc" /><stop offset="1" stopColor="#0b74db" /></linearGradient></defs>
        <path className="s-mark" d={MARK_PATH} />
        <g className="s-voice">{STROKES.map((b, i) => <path key={i} d={barPath(b.x, b.y + (i === 1 ? 14 : 0), b.w, b.h - (i === 1 ? 28 : 0))} style={{ "--i": i } as CSSProperties} />)}</g>
        <g className="s-check"><path d="M34 132 L88 186 L178 72" pathLength={1} /><path d="M34 132 L88 186 L178 72" pathLength={1} /></g>
      </svg>
    </div>
  );
}

/** With the keys of a phone up there is room for the form only: the picture steps aside and the field stays in view. */
function useKeys() {
  const [up, setUp] = useState(false);
  useEffect(() => {
    const v = window.visualViewport; if (!v) return;
    const on = () => setUp(innerHeight - v.height * v.scale > 140);
    v.addEventListener("resize", on); return () => v.removeEventListener("resize", on);
  }, []);
  useEffect(() => { if (up) document.activeElement?.scrollIntoView({ block: "nearest" }); }, [up]);
  return up;
}

/** One morning above the steppe and one sheet to write on. `quiet`: it is not known yet who is here. `short`: only ever a few lines on the sheet. */
export default function Scene({ pose = "wink", sign = "mark", next, quiet = false, short = false, children }: { pose?: Pose; sign?: Sign; next?: Pose; quiet?: boolean; short?: boolean; children: ReactNode }) {
  const { t } = useLang(), keys = useKeys();
  return (
    <div className="ae" data-quiet={quiet ? "" : undefined} data-keys={keys ? "" : undefined}>
      <div className="ae-sky" aria-hidden>
        {/* eslint-disable-next-line @next/next/no-img-element */}
        <img className="ae-air" src="/art/sky-morning-1280.webp" srcSet="/art/sky-morning-1280.webp 1280w, /art/sky-morning-2560.webp 2560w" sizes="max(100vw, 178vh)" alt="" draggable={false} />
        <div className="ae-land">
          {/* eslint-disable-next-line @next/next/no-img-element */}
          {(["far", "mid", "near"] as const).map((l) => <img key={l} className={`l-${l}`} src={`/art/steppe-${l}-1800.webp`} srcSet={`/art/steppe-${l}-1800.webp 1800w, /art/steppe-${l}-3600.webp 3600w`} sizes="max(160vw, 1100px)" alt="" draggable={false} />)}
        </div>
      </div>
      <header className="ae-top"><a href="/" className="brand" aria-label="Zev Voice"><span className="brand-mark"><Mark /></span><Wordmark className="brand-word" /></a><LangSwitch id="entry" /></header>
      <div className="ae-in">
        <div className="ae-view" aria-hidden><Figure pose={pose} sign={sign} next={next} /></div>
        <main className="ae-card" data-short={short ? "" : undefined} aria-busy={quiet}>{children}</main>
      </div>
      <footer className="ae-end"><Zevqora size={22} /><a href="/refund">{t.foot.refund}</a><a href="/terms">{t.foot.terms}</a><a href="/privacy">{t.foot.privacy}</a></footer>
    </div>
  );
}

/** While it is being found out who is here. Three small bars, and only if it takes a while. */
export const Quiet = () => <div className="ae-quiet" aria-hidden><i /><i /><i /></div>;

/** The first line of a view. When the view changed under the reader (`view` is new, or `jump`), it takes them there. */
export function Title({ view, jump, children }: { view: string; jump: boolean; children: string }) {
  const h = useRef<HTMLHeadingElement>(null), seen = useRef(jump ? "" : view);
  useEffect(() => { document.title = `${children} · Zev Voice`; }, [children]);
  useEffect(() => {
    if (seen.current === view) return; seen.current = view;
    h.current?.focus({ preventScroll: true }); scrollTo(0, 0);
  }, [view]);
  return <h1 ref={h} tabIndex={-1}>{children}</h1>;
}

/** At the end of a main button: the way on, or the three bars of our mark while it is being done. */
export const Onward = ({ busy }: { busy?: boolean }) => (busy ? <span className="ae-busy" aria-hidden><i /><i /><i /></span> : <svg className="ae-arrow" viewBox="0 0 20 20" aria-hidden><path d="M4 10h11M10.500 5.200 15.300 10l-4.800 4.800" /></svg>);
