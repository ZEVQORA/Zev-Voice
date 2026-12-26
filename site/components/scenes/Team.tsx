"use client";
import { sfx } from "@/lib/sfx";
import { useRef, useState } from "react";
import { useLang } from "@/lib/i18n";
import { clamp, easeInOut, isReduced, live, ScrollTrigger, scrollToY, smooth, useGSAP, whileVisible } from "@/lib/motion";
import { CONTACT, TEAM } from "@/lib/team";
import { Head, T } from "../Type";
import Zevqora from "../Zevqora";

const before = (s: HTMLElement) => (innerWidth < 900 ? s.querySelector<HTMLElement>(".tm-copy")!.offsetHeight : 0);

/** Three voices, one line. Scrolling gives each founder the word in turn; at the end their waves become one. */
export default function Team() {
  const { t, lang } = useLang();
  const root = useRef<HTMLElement>(null);
  const [who, setWho] = useState(0);
  useGSAP(() => {
    const sec = root.current!, svg = sec.querySelector("svg.tm-wave")!, lines = [...svg.querySelectorAll("path")];
    const loud = TEAM.map((_, i) => (i ? 0.25 : 1)); let current = 0, joined = 1;
    if (isReduced()) return;
    /** On a phone the introduction scrolls away first and only the names stay. */
    const st = ScrollTrigger.create({ trigger: sec, start: "top top", end: "bottom bottom" });
    const stop = whileVisible(sec, (time, dt) => {
      const p = clamp((scrollY - st.start - before(sec)) / Math.max(1, st.end - st.start - before(sec))), n = Math.min(TEAM.length - 1, Math.floor(p / 0.27));
      if (n !== current) { current = n; setWho(n); sfx.play("pop", n * 2); sfx.play("swipe"); }
      const W = svg.clientWidth, H = svg.clientHeight, one = easeInOut(smooth(0.8, 0.98, p)), push = 1 + Math.min(1.2, Math.abs(live.vel ?? 0) * 0.02);
      if (one >= 0.98 && joined < 0.98) { sfx.play("boom"); sfx.play("bim", 7, 0.1); }
      joined = one;
      lines.forEach((line, i) => {
        loud[i] += ((i === n ? 1 : 0.22) - loud[i]) * (1 - Math.exp(-dt / 220));
        const own = loud[i] * (1 - one) + 0.55 * one, k = (Math.PI * 2 * (1.6 + i * 0.75 * (1 - one))) / W, ph = time * (1.5 + i * 0.35 * (1 - one)) + i * 2.1 * (1 - one);
        let d = "";
        for (let x = 0; x <= W; x += W < 700 ? 6 : 14) { const edge = Math.sin((Math.PI * x) / W); d += `${d ? "L" : "M"}${x} ${(H / 2 + Math.sin(x * k + ph) * Math.sin(x * k * 0.37 + ph * 0.6) * H * 0.42 * own * edge * push).toFixed(1)}`; }
        line.setAttribute("d", d); line.style.opacity = (0.3 + 0.7 * Math.max(loud[i], one)).toFixed(2); line.style.strokeWidth = (2 + 2.5 * Math.max(loud[i] * (1 - one), one)).toFixed(2);
      });
    });
    return () => { stop(); st.kill(); };
  }, { scope: root });
  const pick = (i: number) => {
    setWho(i); const s = root.current!; if (isReduced()) return;
    const top = s.getBoundingClientRect().top + scrollY + before(s); scrollToY(top + (s.offsetHeight - innerHeight - before(s)) * (0.27 * i + 0.13));
  };
  return (
    <section ref={root} id="team" className="tm" data-sky="white">
      <div className="tm-stage">
        <div className="tm-copy">
          <Zevqora size={48} />
          <Head lines={[t.team.a, t.team.b]} className="h-l" accent={1} />
          <T as="p" className="lead">{t.team.p}</T>
          <a className="tm-mail" href={`mailto:${CONTACT}`}>{CONTACT}</a>
        </div>
        <div className="tm-turn">
        <ul className="tm-list">
          {TEAM.map((m, i) => (
            <li key={m.id} data-on={who === i ? "" : undefined}>
              <h3><button type="button" aria-expanded={who === i} aria-controls={`who-${m.id}`} onClick={() => pick(i)}><T>{m[lang]}</T></button></h3>
              <div className="tm-more" id={`who-${m.id}`}><div>
                <T as="p" className="tm-role">{t.team.role[m.id]}</T>
                <T as="p">{t.team.does[m.id]}</T>
                {m.links.length > 0 && <div className="tm-links">{m.links.map(([name, url]) => <a key={name} href={url} target="_blank" rel="noopener" aria-label={`${m[lang]}, ${name}`}>{name}</a>)}</div>}
              </div></div>
            </li>
          ))}
        </ul>
        <svg className="tm-wave" aria-hidden><path /><path /><path /></svg>
        </div>
      </div>
    </section>
  );
}
