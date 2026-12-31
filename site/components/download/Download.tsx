"use client";
import { AnimatePresence, motion } from "motion/react";
import { useCallback, useEffect, useLayoutEffect, useRef, useState, type KeyboardEvent } from "react";
import { DEVICES, detect, isDevice, nameOf, useOffers, type DeviceId } from "@/lib/devices";
import { GUIDE } from "@/lib/guide";
import { useLang } from "@/lib/i18n";
import { TEST } from "@/lib/test";
import { EASE, gsap, isReduced, live, TIME, useGSAP } from "@/lib/motion";
import Footer from "../Footer";
import { ADDRESS } from "../Go";
import Land from "../Land";
import Magnetic from "../Magnetic";
import Roll from "../Roll";
import Temuge from "../Temuge";
import { Head, T } from "../Type";
import DeviceArt, { DeviceIcon } from "./DeviceArt";
import Guide from "./Guide";
import "./download.css";

const useIso = typeof window === "undefined" ? useEffect : useLayoutEffect;
const order = (id: DeviceId) => DEVICES.findIndex((d) => d.id === id);
/** /download?device=ios&step=2 — so a device or a step can be sent to somebody, and Back closes the guide. */
const address = (id: DeviceId, step: number | null) => `/download?device=${id}${step === null ? "" : `&step=${step + 1}`}`;

export default function Download() {
  const { t, lang } = useLang(), g = t.get;
  const offers = useOffers();
  const root = useRef<HTMLElement>(null);
  const [visitor, setVisitor] = useState<DeviceId | null>(null);
  const [[id, was], setId] = useState<[DeviceId, DeviceId]>(["android", "android"]);
  const [step, setStep] = useState<number | null>(null);
  const [ready, setReady] = useState(false);
  const [started, setStarted] = useState<DeviceId | null>(null);
  const timer = useRef(0), opened = useRef(false);
  const keys = useRef<(HTMLButtonElement | null)[]>([]);

  const read = useCallback(() => {
    const q = new URLSearchParams(location.search), d = q.get("device"), n = parseInt(q.get("step") ?? "", 10), mine = detect();
    setVisitor(mine);
    const next = isDevice(d) ? d : mine ?? "android";
    setId(([a]) => [next, a]);
    const at = n >= 1 ? Math.min(n - 1, GUIDE.mn[next].length) : null;
    if (at === null) opened.current = false;
    setStep(at);
    setReady(true);
  }, []);
  useIso(() => {
    read();
    addEventListener("popstate", read); addEventListener(ADDRESS, read);
    return () => { removeEventListener("popstate", read); removeEventListener(ADDRESS, read); clearTimeout(timer.current); };
  }, [read]);

  const offer = offers[id], sideload = !!offer?.sideload, dir = order(id) >= order(was) ? 1 : -1;
  const guided = !!offer && (offer.own || /\.(apk|exe|dmg|deb)$/.test(offer.url)); // a store installs by itself
  const pick = (next: DeviceId, focus = false) => {
    if (focus) keys.current[order(next)]?.focus();
    if (next === id) return;
    clearTimeout(timer.current); setStarted(null);
    setId([next, id]);
    const at = step === null ? null : 0;
    setStep(at); history.replaceState(history.state, "", address(next, at));
  };
  const key = (e: KeyboardEvent) => {
    const d = e.key === "ArrowRight" || e.key === "ArrowDown" ? 1 : e.key === "ArrowLeft" || e.key === "ArrowUp" ? -1 : 0;
    if (d) { e.preventDefault(); pick(DEVICES[(order(id) + d + DEVICES.length) % DEVICES.length].id, true); }
  };
  const toStep = (n: number) => { history.replaceState(history.state, "", address(id, n)); setStep(n); };
  const open = (n: number) => {
    if (step === null) { history.pushState(null, "", address(id, n)); opened.current = true; setStep(n); } else toStep(n);
  };
  const close = () => {
    if (opened.current) history.back(); else { history.replaceState(history.state, "", address(id, null)); setStep(null); }
  };
  /** The browser has the file now. Show that it worked, then what comes next. */
  const begun = () => {
    setStarted(id);
    clearTimeout(timer.current);
    if (guided) timer.current = window.setTimeout(() => open(1), 1100);
  };

  useGSAP(() => {
    if (isReduced()) return;
    const q = gsap.utils.selector(root);
    gsap.timeline({ defaults: { ease: "power3.out" } })
      .from(q(".l-far"), { yPercent: 26, duration: 1.2 }, 0).from(q(".l-mid"), { yPercent: 44, duration: 1.3 }, 0).from(q(".l-near"), { yPercent: 70, duration: 1.4 }, 0)
      .from(q(".dl-tem"), { y: 70, opacity: 0, duration: 1.1 }, 0.1)
      .from(q(".dl-hold"), { y: 34, scale: 0.7, opacity: 0, duration: 0.9, ease: "back.out(1.5)" }, 0.42);
    // the land and the friend lean a little against the pointer
    const land = q(".land")[0] as HTMLElement, hold = q(".dl-lean")[0] as HTMLElement;
    const lean = () => { land.style.translate = `${(-live.px * 9).toFixed(2)}px 0`; hold.style.translate = `${(live.px * 10).toFixed(2)}px ${(live.py * 7).toFixed(2)}px`; };
    gsap.ticker.add(lean);
    return () => gsap.ticker.remove(lean);
  }, { scope: root });

  const device = nameOf(id);
  return (
    <main id="main">
      <section ref={root} className="dl" data-sky="day" data-ready={ready ? "" : undefined} data-guide={step !== null ? "" : undefined}>
        <Land />
        <div className="dl-in">
          <Head as="h1" lines={[g.a, g.b]} className="h-xl" accent={1} />

          <div className="dl-tem" aria-hidden>
            <div className="dl-lean">
              <div className="tem-float"><Temuge pose={started ? "happy" : "wink"} preload={["happy"]} alt="" eager />
                <span className="palm-glow" /><span className="dl-hold" data-hop={started ? "" : undefined}><DeviceArt id={id} /></span>
              </div>
            </div>
          </div>

          <div className="dl-act" key={String(ready)}>
            {!offer ? (
              <p className="dl-soon"><b>{g.soon}</b> <T>{g.note}</T></p>
            ) : (
              <Magnetic href={sideload ? undefined : offer.url} file={offer.own && !sideload} onClick={sideload ? () => open(0) : begun} className="dl-btn" label={(sideload ? g.put : g.for).replace("{device}", device)}>
                <span className="dl-ic" data-done={started === id ? "" : undefined} aria-hidden>
                  <svg viewBox="0 0 24 24"><path className="dl-arrow" d="M12 3.500v11.500M6.800 10.200 12 15.400l5.200-5.200" /><path className="dl-tray" d="M4.500 19.500h15" /><path className="dl-ok" d="m5.500 12.500 4.500 4.500L18.800 7.500" pathLength={1} /></svg>
                </span>
                <Roll dir={dir}>{started === id ? g.started : (sideload ? g.put : g.for).replace("{device}", device)}</Roll>
              </Magnetic>
            )}
            <div className="dl-info">
              <AnimatePresence mode="popLayout" initial={false} custom={dir}>
                <motion.div key={id + lang + (started === id)} initial={{ opacity: 0, y: 10 * dir }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0, y: -10 * dir }} transition={{ duration: TIME.tab, ease: EASE.out }}>
                  <p className="dl-meta">{offer && <span>{offer.version} {g.beta}</span>}<span>{g.needs[id]}</span></p>
                  {started === id && offer ? <p><a className="tl" href={offer.url} download={offer.own || undefined}>{g.again}</a></p>
                    : sideload ? <p>{g.ios}</p>
                    : guided && <button type="button" className="dl-how tl" aria-expanded={step !== null} onClick={() => open(0)}>{g.how}</button>}
                  {id === "android" && <p className="dl-test">{TEST[lang].ask} <a className="tl" href="/test">{TEST[lang].link}</a></p>}
                </motion.div>
              </AnimatePresence>
            </div>
          </div>

          <div className="dl-pick">
            <T as="p">{visitor === id ? g.others : g.pick}</T>
            <div role="radiogroup" aria-label={g.pick} onKeyDown={key}>
              {DEVICES.map((d, i) => (
                <button key={d.id} ref={(e) => { keys.current[i] = e; }} type="button" role="radio" aria-checked={d.id === id} tabIndex={d.id === id ? 0 : -1} onClick={() => pick(d.id)}>
                  {d.id === id && <motion.span layoutId="dl-dot" className="dl-dot" transition={{ duration: TIME.tab, ease: EASE.out }} />}
                  <DeviceIcon id={d.id} /><span>{d.name}</span>
                </button>
              ))}
            </div>
          </div>
        </div>
        <Footer />
      </section>
      <AnimatePresence>{ready && step !== null && offer && guided && <Guide key="guide" device={id} offer={offer} step={step} onStep={toStep} onClose={close} visitor={visitor} />}</AnimatePresence>
    </main>
  );
}
