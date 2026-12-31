"use client";
import { useRef, type CSSProperties } from "react";
import { useLang } from "@/lib/i18n";
import { gsap, isReduced, useGSAP } from "@/lib/motion";
import { CONTACT, TEAM } from "@/lib/team";
import Footer from "../Footer";
import { Head, T } from "../Type";
import Zevqora from "../Zevqora";
import Stars from "./Stars";
import Phones from "../Phones";
import "./team.css";

/** Three friends, three stars: the page looks up from the steppe, visits each of them, and comes back down. */
export default function Team() {
  const { t, lang } = useLang(), root = useRef<HTMLDivElement>(null);
  useGSAP(() => { // the company signs the first screen and lets go exactly as it does on the home page (Story.tsx: 6 of 56 parts of its scroll)
    if (isReduced()) return;
    gsap.to(".hero-by-in", { opacity: 0, y: -18, ease: "power1.in", scrollTrigger: { trigger: root.current, start: "top top", end: () => `+=${innerHeight * (innerWidth < 900 ? 2.96 : 3.56) * (6 / 56)}`, scrub: true, invalidateOnRefresh: true } });
  }, { scope: root });
  return (
    <main id="main" className="tp">
      <div ref={root} className="tm" data-sky="night">
        <div className="tm-stage" aria-hidden><Stars root={root}><T>{t.team.deer}</T></Stars></div>
        <div className="tm-by"><span className="hero-by"><span className="hero-by-in"><Zevqora size={34} /></span></span></div>
        <section className="tm-part tm-open">
          <div className="tm-say">
            <Head as="h1" lines={[t.team.a, t.team.b]} className="h-l" accent={1} />
            <T as="p" className="lead">{t.team.p}</T>
          </div>
          <Ground />
        </section>
        {TEAM.map((m) => (
          <section key={m.id} id={m.id} className="tm-part tm-one">
            <div className="tm-say">
              <Head lines={lang === "en" ? m.en.split(" ") : [m.mn]} />
              <T as="p" className="tm-role">{t.team.role[m.id]}</T>
              <T as="p" className="tm-does">{t.team.does[m.id]}</T>
              {m.links.length > 0 && <div className="tm-links">{m.links.map(([name, url]) => <a key={name} className="tl" href={url} target="_blank" rel="noopener" aria-label={`${m[lang]}, ${name}`}>{name}</a>)}</div>}
            </div>
          </section>
        ))}
        <section className="tm-part tm-end">
          <div className="tm-say">
            <Head lines={[t.team.write]} className="h-m" />
            <a className="tm-mail tl" href={`mailto:${CONTACT}`}>{CONTACT}</a>
            <p className="tm-call"><Phones /></p>
          </div>
          <Ground />
          <Footer on="sky" />
        </section>
      </div>
    </main>
  );
}

const FIRES = [[0.7754, 0.0714], [0.8235, 0.0697], [0.874, 0.0699]]; // the doors of the gers, in parts of the painting's width
function Ground() {
  return (
    <div className="tm-land" aria-hidden>
      {/* eslint-disable-next-line @next/next/no-img-element */}
      <img src="/art/steppe-night-1800.webp" srcSet="/art/steppe-night-1800.webp 1800w, /art/steppe-night-3600.webp 3600w" sizes="(max-width:767px) 1500px, 160vw" alt="" width={1800} height={267} fetchPriority="low" decoding="async" draggable={false} />
      {FIRES.map(([x, y]) => <i key={x} style={{ "--x": x, "--y": y } as CSSProperties} />)}
    </div>
  );
}
