"use client";
import Zevqora from "../Zevqora";
import { sfx } from "@/lib/sfx";
import { useRef } from "react";
import { useLang } from "@/lib/i18n";
import { SENTENCE } from "@/lib/dict";
import { clamp, crossed, easeInOut, gsap, isReduced, lerp, live, ScrollTrigger, scrollToId, smooth, useGSAP, whileVisible } from "@/lib/motion";
import { barPath, MARK_H, MARK_PATH, MARK_W, STROKES } from "@/lib/logo";
import { SKIES, storySky } from "@/lib/sky";
import Temuge from "../Temuge";
import Magnetic, { Arrow } from "../Magnetic";
import { Head, T } from "../Type";
import { useBackend } from "@/lib/backend";
import Bubble from "./Bubble";

// The mark opens into a waveform, then resolves into text.
const CHARS = Array.from(SENTENCE.replace(/ /g, ""));
const N = CHARS.length, MID = Math.floor(N / 2);
const isLatin = (c: string) => /[a-z]/i.test(c);

export default function Story() {
  const { t } = useLang();
  const root = useRef<HTMLElement>(null);
  const { releases } = useBackend();
  const available = releases.android || releases.ios;

  useGSAP(() => {
    const sec = root.current!;
    const q = <E extends Element = HTMLElement>(s: string) => sec.querySelector(s) as unknown as E;
    const all = (s: string) => [...sec.querySelectorAll<HTMLElement>(s)];
    const stage = q(".stage");
    if (isReduced()) return;

    const path = q<SVGPathElement>(".wave path"), waveSvg = q<SVGSVGElement>(".wave");
    const anchor = q(".palm"), glow = q(".palm-glow");
    const chars = all(".sentence .c"), sentence = q(".sentence");
    const cap1 = q(".cap-1"), cap2 = q(".cap-2");
    let rects: { x: number; y: number; w: number; h: number }[] = [], fs = 40;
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
      .to({}, { duration: 0.01 }, 55.99);

    const inTo = (el: HTMLElement, on: boolean) => { if (on !== el.hasAttribute("data-in")) el.toggleAttribute("data-in", on); };
    let was = -1;
    const frame = (time: number) => {
      const p = tl.scrollTrigger!.progress, T = p * 56;
      if (was >= 0 && was !== T) {
        if (crossed(was, T, 3.5)) sfx.play("whoosh");            // the mark leaves the hand
        if (crossed(was, T, 17.5)) { sfx.play("boom"); }          // it bursts into a wave
        if (crossed(was, T, 25)) sfx.play("bim", 2);
        if (crossed(was, T, 34.2) && T > was) sfx.play("rise");   // and becomes words
        const letter = Math.floor((T - 37.4) / 0.16);
        if (letter !== Math.floor((was - 37.4) / 0.16) && letter >= 0 && letter < N) sfx.play("tick", letter);
        if (crossed(was, T, 44)) sfx.play("bim", 5);
      }
      was = T;
      const vw = innerWidth, vh = stage.clientHeight;
      // sky for this moment
      const s = storySky.state;
      s.cover = smooth(5, 17, T) * (1 - smooth(20, 27, T));
      s.night = 0;
      s.white = smooth(15, 21, T);
      s.cloud = lerp(1, SKIES.white.cloud, smooth(20, 48, T));
      sec.dataset.act = T < 14 ? "hero" : "between";
      inTo(cap1, T > 24 && T < 34);
      inTo(cap2, T > 43);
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

      sentence.style.visibility = T > 34 ? "visible" : "hidden";
      if (T > 34) chars.forEach((c, i) => {
        const open = smooth(0.62, 1, clamp((T - 34 - i * 0.16) / 5));
        c.style.transform = `scaleY(${open})`;
        c.style.opacity = String(open);
      });
    };
    const stop = whileVisible(sec, frame, "0px");
    const onLang = new MutationObserver(() => requestAnimationFrame(measure));
    onLang.observe(document.documentElement, { attributes: true, attributeFilter: ["lang"] });
    document.fonts?.ready.then(measure);
    ScrollTrigger.refresh();
    return () => { stop(); onLang.disconnect(); };
  }, { scope: root });

  return (
    <section ref={root} id="top" className="story" data-sky="story" data-act="hero">
      <div className="stage">
        <div className="land" aria-hidden>
          {(["far", "mid", "near"] as const).map((l) => (
            // eslint-disable-next-line @next/next/no-img-element
            <img key={l} className={`l-${l}`} src={`/art/steppe-${l}-1800.webp`} srcSet={`/art/steppe-${l}-1800.webp 1800w, /art/steppe-${l}-3600.webp 3600w`} sizes="(max-width:767px) 1500px, 160vw" alt="" draggable={false} fetchPriority="high" />
          ))}
        </div>

        <div className="hero">
          <div className="hero-copy">
            <button type="button" className="hero-by" onClick={() => scrollToId("team")} aria-label={t.hero.by.join("ZEVQORA").trim()}>
              {t.hero.by[0] && <T>{t.hero.by[0]}</T>}<Zevqora size={46} />{t.hero.by[1] && <T>{t.hero.by[1]}</T>}
            </button>
            <Head as="h1" lines={[t.hero.a, t.hero.b]} accent={1} className="h-xl" manual />
            <div className="hero-sub">
              <T as="p" className="lead">{t.hero.p}</T>
              <div className="ctas">
                <Magnetic onClick={() => scrollToId("get")}><T>{available ? t.hero.get : t.get.soon}</T><Arrow down /></Magnetic>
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

      </div>
    </section>
  );
}
