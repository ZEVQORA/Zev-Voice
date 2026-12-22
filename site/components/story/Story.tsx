"use client";
import { useCallback, useRef, useState } from "react";
import { useLang } from "@/lib/i18n";
import { SENTENCE } from "@/lib/dict";
import { clamp, easeInOut, gsap, isReduced, lerp, live, ScrollTrigger, scrollToId, smooth, useGSAP, whileVisible } from "@/lib/motion";
import { barPath, MARK_H, MARK_PATH, MARK_W, STROKES } from "@/lib/logo";
import { SKIES, storySky } from "@/lib/sky";
import Temuge from "../Temuge";
import Magnetic, { Arrow } from "../Magnetic";
import { Head, T } from "../Type";
import { useBackend } from "@/lib/backend";
import PhoneDemo, { type Phase } from "../demo/PhoneDemo";
import Bubble from "./Bubble";

/**
 * One pinned stage, one continuous thought:
 * the mark on Temuge's palm, a soundwave, a sentence, a keyboard, a phone.
 * Timeline runs 0..100; every threshold below is on that scale.
 */
const CHARS = Array.from(SENTENCE.replace(/ /g, ""));
const N = CHARS.length, MID = Math.floor(N / 2);
const PW = 336, PH = 700, KB_CY = 566; // phone size and keyboard centre
const isLatin = (c: string) => /[a-z]/i.test(c);

export default function Story() {
  const { t } = useLang();
  const root = useRef<HTMLElement>(null);
  const [phase, setPhase] = useState<Phase>("idle");
  const onPhase = useCallback((p: Phase) => setPhase(p), []);

  useGSAP(() => {
    const sec = root.current!;
    const q = <E extends Element = HTMLElement>(s: string) => sec.querySelector(s) as unknown as E;
    const all = (s: string) => [...sec.querySelectorAll<HTMLElement>(s)];
    const rig = q(".rig"), tilt = q(".rig-tilt"), stage = q(".stage");

    const fit = () => {
      const vw = innerWidth, vh = isReduced() ? innerHeight : stage.clientHeight;
      const k = vw < 900 ? clamp(Math.min((vh - 224) / PH, (vw - 40) / PW), 0.62, 1.05) : clamp((vh - 84) / PH, 0.72, 1.5);
      sec.style.setProperty("--k", k.toFixed(4));
    };
    fit();
    addEventListener("resize", fit);
    if (isReduced()) return () => removeEventListener("resize", fit);

    const path = q<SVGPathElement>(".wave path"), waveSvg = q<SVGSVGElement>(".wave");
    const anchor = q(".palm"), glow = q(".palm-glow");
    const chars = all(".sentence .c"), sentence = q(".sentence");
    const cap1 = q(".cap-1"), cap2 = q(".cap-2"), dHead = q(".demo .head");
    let rects: { x: number; y: number; w: number; h: number }[] = [], fs = 40;
    const zoom = () => (innerWidth < 900 ? Math.min((innerWidth * 0.94) / 316, 3.1) : Math.min((innerWidth * 0.62) / 316, stage.clientHeight * 0.00262));
    const home = () => ({ x: rig.offsetLeft + rig.offsetWidth / 2, y: rig.offsetTop + (KB_CY / PH) * rig.offsetHeight, k: rig.offsetWidth / PW });

    const measure = () => {
      const s = sentence.getBoundingClientRect(), st = stage.getBoundingClientRect();
      fs = parseFloat(getComputedStyle(sentence).fontSize);
      rects = chars.map((c) => ({ x: s.left - st.left + c.offsetLeft + c.offsetWidth / 2, y: s.top - st.top + c.offsetTop + c.offsetHeight / 2, w: c.offsetWidth, h: fs * 0.72 }));
    };

    const wide = innerWidth >= 900;
    const tl = gsap.timeline({ defaults: { ease: "none" }, scrollTrigger: { trigger: sec, start: "top top", end: "bottom bottom", scrub: true, invalidateOnRefresh: true, onRefresh: measure } });
    // the hero lets go
    tl.to(q(".hero-copy .head").querySelectorAll(".line"), { yPercent: -60, stagger: 0.8, duration: 12, ease: "power1.in" }, 0)
      .to(q(".hero-copy"), { opacity: 0, duration: 7, ease: "power1.in" }, 2)
      .to(q(".hero-copy .hero-sub"), { y: -24, duration: 10, ease: "power1.in" }, 0)
      .to(q(".tem-rig"), { y: () => -innerHeight * (wide ? 1.05 : 1.15), x: () => innerWidth * 0.05, rotation: 5, scale: 0.86, duration: 21, ease: "power1.in" }, 0)
      .to(q(".bubble-rig"), { y: () => -innerHeight * 0.3, opacity: 0, duration: 7, ease: "power1.in" }, 0)
      .to(q(".l-near"), { yPercent: 95, scale: 1.16, duration: 17, ease: "power1.in" }, 0)
      .to(q(".l-mid"), { yPercent: 62, scale: 0.97, duration: 19, ease: "power1.in" }, 0)
      .to(q(".l-far"), { yPercent: 40, scale: 0.9, duration: 21, ease: "power1.in" }, 0)
      .to(q(".land"), { opacity: 0, duration: 7 }, 13)
      // keyboard rises, then pulls back into a phone
      .fromTo(rig, { y: () => innerHeight * 1.25 - home().y * 0.2, x: () => innerWidth / 2 - home().x, scale: () => zoom() / home().k },
        { y: () => stage.clientHeight * (innerWidth < 900 ? 0.72 : 0.79) - home().y, duration: 11, ease: "power3.out", immediateRender: true }, 43)
      // the tilt lives on its own layer so the perspective stays centred on the keyboard
      .fromTo(tilt, { rotationX: 46, transformPerspective: 1300 }, { rotationX: 24, duration: 11, ease: "power3.out", immediateRender: true }, 43)
      .to(tilt, { rotationX: 0, duration: 14, ease: "power2.inOut" }, 65)
      .to(rig, { x: 0, y: 0, scale: 1, duration: 14, ease: "power2.inOut" }, 65)
      .fromTo(q(".demo .chat"), { opacity: 0 }, { opacity: 1, duration: 3 }, 64.5)
      .fromTo(all(".demo .phone .shell,.demo .phone .glass"), { opacity: 0 }, { opacity: 1, duration: 4 }, 66)
      .to({}, { duration: 0.01 }, 99.99);

    const inTo = (el: HTMLElement, on: boolean) => { if (on !== el.hasAttribute("data-in")) el.toggleAttribute("data-in", on); };
    const lit = new Map<HTMLElement, number>();
    const keyEl = (c: string) => {
      const l = c.toLowerCase();
      return rig.querySelector<HTMLElement>(isLatin(c) ? '[data-k="lang"]' : l === "?" ? '[data-k="."]' : `[data-k="${l}"]`);
    };
    let keyRects: { x: number; y: number }[] = [], lastT = -1;

    const frame = (time: number) => {
      const p = tl.scrollTrigger!.progress, T = p * 100;
      const vw = innerWidth, vh = stage.clientHeight;
      // sky for this moment
      const s = storySky.state;
      s.cover = smooth(5, 17, T) * (1 - smooth(20, 27, T));
      s.night = smooth(63, 75, T);
      s.white = smooth(15, 21, T) * (1 - s.night);
      s.cloud = lerp(1, SKIES.night.cloud, smooth(20, 60, T));
      sec.dataset.act = T < 14 ? "hero" : T < 71 ? "between" : "demo";
      inTo(cap1, T > 24 && T < 34); inTo(cap2, T > 43.500 && T < 53); inTo(dHead, T > 73);
      sec.toggleAttribute("data-demo-in", T > 74);
      if (!rects.length) measure();

      // --- mark, wave, bars
      const showBars = T < 48;
      waveSvg.style.display = showBars ? "" : "none";
      if (showBars) {
        const st = stage.getBoundingClientRect(), a = anchor.getBoundingClientRect();
        const det = easeInOut(clamp((T - 3.500) / 12.500));
        const bob = Math.sin(time * 1.9) * a.height * 0.035 * (1 - det);
        const big = Math.min(vh * 0.3, vw * 0.52);
        const H = lerp(a.height, big, det), u = H / MARK_H;
        const cx = lerp(a.left - st.left + a.width / 2, vw / 2, det) + Math.sin(det * Math.PI) * vw * 0.05;
        const cy = lerp(a.top - st.top + a.height / 2, vh * 0.5, det) + bob;
        const x0 = cx - (MARK_W * u) / 2, y0 = cy - H / 2;
        const gap = Math.min((vw * 0.9) / N, 40), bw = gap * 0.46;
        let dd = "";
        for (let i = 0; i < N; i++) {
          const j = i - MID, aj = Math.abs(j);
          const sp = easeInOut(clamp((T - 16.500 - aj * 0.2) / 7));
          if (aj > 1 && sp <= 0.001) continue;
          const b = STROKES[clamp(j, -1, 1) + 1];
          let w = aj > 1 ? bw * smooth(0, 0.3, sp) : b.w * u, h = aj > 1 ? b.h * u * 0.5 * smooth(0, 0.4, sp) : b.h * u, x = x0 + b.x * u + w / 2, y = y0 + b.y * u + (b.h * u) / 2;
          const env = Math.pow(Math.cos((j / (N * 0.53)) * (Math.PI / 2)), 1.25);
          const n = 0.5 + 0.5 * Math.sin(time * 3.4 + i * 0.83) * Math.sin(time * 2.1 - i * 0.47 + Math.sin(time * 0.9) * 2);
          const wh = Math.max(bw, vh * 0.34 * env * (0.2 + 0.8 * n) * (1 + Math.min(0.5, Math.abs(live.vel) / 90)));
          w = lerp(w, bw, sp); h = lerp(h, wh, sp); x = lerp(x, vw / 2 + j * gap, sp); y = lerp(y, vh * 0.5, sp);
          const wd = clamp((T - 34 - i * 0.16) / 5);
          if (wd > 0) {
            const e = easeInOut(clamp(wd / 0.72)), r = rects[i];
            x = lerp(x, r.x, e); y = lerp(y, r.y, e); h = lerp(h, r.h, e) * (1 - smooth(0.72, 1, wd)); w = lerp(w, Math.min(bw, r.w * 0.5), e);
          }
          if (h < 0.6) continue;
          dd += barPath(x - w / 2, y - h / 2, w, h, j === 0 ? 1 - smooth(0, 0.55, sp) : 0);
        }
        path.setAttribute("d", dd);
        path.style.strokeWidth = String(H * 0.035 * (1 - smooth(4, 11, T)));
        glow.style.opacity = String(1 - smooth(3, 8, T));
      }

      // --- letters
      const active = T > 34 && T < 66;
      sentence.style.visibility = active ? "visible" : "hidden";
      if (active) {
        if (T > 53 && (Math.abs(T - lastT) > 0.001 || !keyRects.length)) {
          const st = stage.getBoundingClientRect();
          keyRects = CHARS.map((c) => { const r = keyEl(c)?.getBoundingClientRect(); return r ? { x: r.left - st.left + r.width / 2, y: r.top - st.top + r.height / 2 } : { x: vw / 2, y: vh }; });
        }
        const ks = (zoom() * 15) / fs;
        chars.forEach((c, i) => {
          const open = smooth(0.62, 1, clamp((T - 34 - i * 0.16) / 5));
          const f = clamp((T - 53.500 - ((i * 7) % N) * 0.17) / 5.200), e = easeInOut(f);
          if (f > 0 && keyRects[i]) {
            const r = rects[i], k = keyRects[i];
            c.style.transform = `translate3d(${lerp(0, k.x - r.x, e)}px,${lerp(0, k.y - r.y, e) - Math.sin(e * Math.PI) * vh * 0.06}px,0) scale(${lerp(1, ks, e)})`;
            c.style.opacity = String(1 - smooth(0.86, 1, f));
          } else { c.style.transform = `scaleY(${open})`; c.style.opacity = open > 0 ? "1" : "0"; }
          const el = keyEl(CHARS[i]);
          if (el) lit.set(el, Math.max(lit.get(el) ?? 0, f >= 0.86 ? 1 - smooth(0, 5, T - (53.500 + ((i * 7) % N) * 0.17 + 4.5)) : 0));
        });
      }
      if (lit.size) { lit.forEach((v, el) => el.style.setProperty("--lit", (active ? v : 0).toFixed(3))); lit.forEach((_, el) => lit.set(el, 0)); if (!active) lit.clear(); }
      lastT = T;
    };
    const stop = whileVisible(sec, frame, "0px");
    const onLang = new MutationObserver(() => requestAnimationFrame(measure));
    onLang.observe(document.documentElement, { attributes: true, attributeFilter: ["lang"] });
    document.fonts?.ready.then(measure);
    ScrollTrigger.refresh();
    return () => { stop(); onLang.disconnect(); removeEventListener("resize", fit); };
  }, { scope: root });

  const step = { idle: -1, listening: 0, transcribing: 1, editing: 2, inserted: 3, sent: 3 }[phase];
  const d = t.demo;
  const { live: voice } = useBackend();
  return (
    <section ref={root} id="demo" data-at=".9" className="story" data-sky="story" data-act="hero">
      <div className="stage">
        <div className="land" aria-hidden>
          {(["far", "mid", "near"] as const).map((l) => (
            // eslint-disable-next-line @next/next/no-img-element
            <img key={l} className={`l-${l}`} src={`/art/steppe-${l}-1800.webp`} srcSet={`/art/steppe-${l}-1800.webp 1800w, /art/steppe-${l}-3600.webp 3600w`} sizes="(max-width:767px) 1500px, 160vw" alt="" draggable={false} fetchPriority="high" />
          ))}
        </div>

        <div className="hero">
          <div className="hero-copy">
            <Head as="h1" lines={[t.hero.a, t.hero.b]} accent={1} className="h-xl" manual />
            <div className="hero-sub">
              <T as="p" className="lead">{t.hero.p}</T>
              <div className="ctas">
                <Magnetic onClick={() => scrollToId("demo")}><T>{t.hero.demo}</T><Arrow down /></Magnetic>
                <Magnetic kind="line" onClick={() => scrollToId("get")}><T>{t.hero.get}</T></Magnetic>
              </div>
            </div>
          </div>
          <div className="tem-rig">
            <div className="tem-float">
              <Temuge pose="wink" alt={t.hero.alt} eager />
              <div className="palm-glow" aria-hidden />
              <div className="palm" aria-hidden><svg viewBox={`0 0 ${MARK_W} ${MARK_H}`}><path d={MARK_PATH} /></svg></div>
              {[[12, 14, 1], [20, 5, 0.6], [73, 4, 0.75], [97, 24, 0.55], [80, 74, 0.7]].map(([x, y, s], i) => (
                <svg key={i} className="spark" viewBox="0 0 24 24" aria-hidden style={{ left: `${x}%`, top: `${y}%`, "--s": s, "--d": `${i * -1.3}s` } as React.CSSProperties}><path d="M12 0c1 7.500 3.500 11 12 12-8.500 1-11 4.500-12 12-1-7.500-3.500-11-12-12C8.500 11 11 7.500 12 0z" /></svg>
              ))}
            </div>
          </div>
          <div className="bubble-rig"><Bubble /></div>
        </div>

        <Head as="p" lines={[t.story.speak]} className="cap cap-1" manual />
        <p className="sentence" aria-hidden>
          {SENTENCE.split(" ").map((w, i) => <span key={i} className="sw">{Array.from(w).map((c, j) => <span key={j} className={`c ${isLatin(c) ? "lat" : ""}`}>{c}</span>)}</span>)}
        </p>
        <Head as="p" lines={[t.story.write]} className="cap cap-2" manual />
        <svg className="wave" aria-hidden>
          <defs><linearGradient id="wg" x1="0" x2="1"><stop offset="0" stopColor="#5BB9FB" /><stop offset=".5" stopColor="#179BFC" /><stop offset="1" stopColor="#0B74DB" /></linearGradient></defs>
          <path stroke="#fff" />
        </svg>

        <div className="demo">
          <div className="demo-copy">
            <Head lines={[d.h]} className="h-xl" manual />
            <T as="p" className="lead demo-lead">{voice ? d.live.p : d.p}</T>
            <ol className="steps" data-step={step}>
              {d.steps.map(([a, b], i) => (
                <li key={i} data-on={step === i ? "" : undefined} data-past={step > i ? "" : undefined} aria-current={step === i ? "step" : undefined}>
                  <b><T>{a}</T></b><span><T>{b}</T></span>
                </li>
              ))}
            </ol>
          </div>
          <div className="rig"><div className="rig-tilt"><div className="rig-in"><PhoneDemo onPhase={onPhase} /></div></div></div>
        </div>
      </div>
    </section>
  );
}
