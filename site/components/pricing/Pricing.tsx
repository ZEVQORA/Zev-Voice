"use client";
import { useCallback, useEffect, useRef, useState, type CSSProperties } from "react";
import { useLang } from "@/lib/i18n";
import { isReduced } from "@/lib/motion";
import { PLANS, SELLING, TASTE, type Plan } from "@/lib/plans";
import { cost, gives } from "@/lib/price";
import { passHours } from "@/lib/sky";
import Footer from "../Footer";
import { useGo } from "../Go";
import Magnetic, { Arrow } from "../Magnetic";
import { T } from "../Type";
import Gerege, { IDLE, type Hand } from "./Gerege";
import Steppe from "./Steppe";
import "./pricing.css";

/** Three prices, each in a frame of its own: iron, silver and gold, with the gerege, the pass of the old messengers, in its corner. */
export default function Pricing() {
  const { t, lang } = useLang(), p = t.price;
  const [at, setAt] = useState(0);
  const list = useRef<HTMLUListElement>(null), hand = useRef<Hand>(IDLE);
  useEffect(() => passHours(at), [at]);
  // side by side on a wide screen; on a phone they slide, and the one in the middle is the one being read
  const slid = useCallback(() => {
    const ul = list.current!; if (ul.scrollWidth <= ul.clientWidth + 4) return;
    const mid = ul.scrollLeft + ul.clientWidth / 2, far = [...ul.children].slice(0, PLANS.length).map((e) => Math.abs((e as HTMLElement).offsetLeft + (e as HTMLElement).offsetWidth / 2 - mid)); setAt(far.indexOf(Math.min(...far)));
  }, []);
  const slide = (i: number) => { const ul = list.current!, e = ul.children[i] as HTMLElement; ul.scrollTo({ left: e.offsetLeft + e.offsetWidth / 2 - ul.clientWidth / 2, behavior: isReduced() ? "auto" : "smooth" }); };
  const cut = PLANS.map((x): [string, string] => (x.minutes < 60 ? [String(x.minutes), p.min] : [String(x.minutes / 60), p.hour]));
  return (
    <main id="main" className="pp">
      <section className="pp-top" data-sky="hours">
        <div className="pp-scene">
          <Steppe />
          <h1 className="sr-only">{p.h}</h1>
        </div>
        <div className="pp-sheet">
          <div className="pl-tabs" role="group" aria-label={p.pick} style={{ "--at": at } as CSSProperties}>
            {PLANS.map((x, i) => <button key={x.id} type="button" aria-pressed={at === i} onClick={() => slide(i)}>{x.name}</button>)}
          </div>
          <div className="pl-box">
            <ul ref={list} className="pl" onScroll={slid}>
              {PLANS.map((plan, i) => <Column key={plan.id} plan={plan} i={i} on={at === i} hand={hand} onPick={() => setAt(i)} onNear={() => slide(i)} />)}
              {/* one canvas for the three gereges. It lies in the list, so that on a phone it slides with the cards */}
              <li className="pl-air" aria-hidden><Gerege key={lang} list={list} at={at} cut={cut} hand={hand} /></li>
            </ul>
          </div>
          <Footer on="sky" />
        </div>
      </section>
    </main>
  );
}

function Column({ plan, i, on, hand, onPick, onNear }: { plan: Plan; i: number; on: boolean; hand: React.RefObject<Hand>; onPick: () => void; onNear: () => void }) {
  const { t, lang } = useLang(), p = t.price, { time, more } = gives(plan, t), [before, after] = p.time.split("{n}");
  const free = plan.price === 0, rows = free ? p.has : more, grip = useRef({ x: 0, far: 0, held: false });
  return (
    <li className={`pl-one is-${plan.id}`} data-on={on ? "" : undefined} style={{ "--n": i } as CSSProperties} onPointerEnter={(e) => { if (e.pointerType === "mouse") onPick(); }} onFocus={onPick}
      onClickCapture={(e) => { const ul = e.currentTarget.parentElement!; if (!on && ul.scrollWidth > ul.clientWidth + 4) { e.preventDefault(); e.stopPropagation(); onNear(); } }}>
      <Frame id={plan.id} />
      <div className="pl-top">
        {/* the gerege itself is drawn on the canvas above; here a hand takes hold of it */}
        <div className="pl-hang" aria-hidden
          onPointerDown={(e) => { grip.current = { x: e.clientX, far: 0, held: e.pointerType === "mouse" }; if (e.pointerType === "mouse") e.currentTarget.setPointerCapture(e.pointerId); }}
          onPointerMove={(e) => { const g = grip.current; if (!g.held) return; const d = e.clientX - g.x; g.x = e.clientX; g.far += Math.abs(d); hand.current.pull(i, d * 0.013); }}
          onPointerUp={() => { const g = grip.current; if (g.held && g.far > 6) hand.current.free(i); g.held = false; }}
          onPointerCancel={() => { grip.current.held = false; hand.current.free(i); }}
          onClick={() => { if (grip.current.far <= 6) { onPick(); hand.current.flip(i); } }}>
          {/* seen until the living one is ready, and where there is no WebGL. The time is cut into the picture: a new plan needs a new one */}
          {/* eslint-disable-next-line @next/next/no-img-element */}
          <img className="pl-still" src={`/art/gerege-${plan.id}-${lang}.webp`} alt="" width={280} height={504} draggable={false} />
        </div>
        <div className="pl-say">
          <h2>{plan.name}</h2>
          <T as="p" className="pl-pass">{p.pass[plan.id]}</T>
          <p className="pl-cost"><b>{cost(plan, t)}</b> <span>/ <T>{p.month}</T></span></p>
          <p className="pl-time">{before}<b>{time}</b>{after}</p>
        </div>
      </div>
      <div className="pl-do" data-count={free ? undefined : plan.id}>
        {free ? <Magnetic href="/download"><T>{p.start}</T><Arrow /></Magnetic>
          : SELLING ? <Magnetic href={`/account?plan=${plan.id}`}><T>{p.buy.replace("{plan}", plan.name)}</T><Arrow /></Magnetic>
          : <Buy name={plan.name} onAsk={onPick} />}
      </div>
      <div className="pl-has">
        <T as="h3">{free ? p.inFree : p.plus}</T>
        <ul>
          {!free && <li className="pl-tem"><Tick /><div><T as="b">{p.tem[0]}</T><T as="p">{p.tem[1]}</T></div></li>}
          {free && <li><Tick /><T>{p.taste.replace("{n}", String(TASTE))}</T></li>}
          {rows.map((line) => <li key={line}><Tick /><T>{line}</T></li>)}
        </ul>
      </div>
    </li>
  );
}

const Tick = () => <svg viewBox="0 0 24 24" aria-hidden><path d="M4.500 12.800 9.600 18 19.500 6.500" /></svg>;

/** Each price has a frame of its own metal; three corners turn like the key pattern on a chest, in the fourth lies the gerege. */
function Frame({ id }: { id: string }) {
  const corner = <path d="M12 76V40H40V12H76M12 31V12H31V25.500H19V19H25" />;
  return (
    <svg className="pl-frame" aria-hidden>
      <defs><linearGradient id={`frame-${id}`} x1="0" y1="0" x2="1" y2="1">{[0, 1, 2, 3, 4].map((k) => <stop key={k} offset={k / 4} className={`s${k % 2}`} />)}</linearGradient></defs>
      <rect className="edge" stroke={`url(#frame-${id})`} />
      <rect className="run x" /><rect className="run x far" /><rect className="run y" /><rect className="run y far" />
      <svg><path d="M12 76V12H76" /></svg><svg x="100%"><g transform="scale(-1 1)">{corner}</g></svg><svg y="100%"><g transform="scale(1 -1)">{corner}</g></svg><svg x="100%" y="100%"><g transform="scale(-1 -1)">{corner}</g></svg>
    </svg>
  );
}

/** Sales are not open: the button says so when it is pressed, and shows the way that is open. */
function Buy({ name, onAsk }: { name: string; onAsk: () => void }) {
  const { t } = useLang(), p = t.price, go = useGo(), [asked, setAsked] = useState(false);
  return (
    <>
      <Magnetic className={asked ? "is-shut" : ""} onClick={() => { if (!asked) { setAsked(true); onAsk(); } }}>
        <span className="pl-roll"><span aria-hidden={asked}><T>{p.buy.replace("{plan}", name)}</T><Arrow /></span><span aria-hidden={!asked}><T>{p.shut}</T></span></span>
      </Magnetic>
      <p className="pl-later" aria-live="polite">{asked && <><span className="sr-only">{p.shut}. </span><a className="tl" href="/download" onClick={(e) => { if (e.metaKey || e.ctrlKey || e.shiftKey || e.altKey || e.button) return; e.preventDefault(); go("/download"); }}>{p.later}</a></>}</p>
    </>
  );
}
