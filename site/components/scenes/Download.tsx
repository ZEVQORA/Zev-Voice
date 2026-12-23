"use client";
import { useRef, useState } from "react";
import { useLang } from "@/lib/i18n";
import { androidBeta } from "@/lib/android";
import { useBackend } from "@/lib/backend";
import { gsap, isReduced, scrollToY, useGSAP } from "@/lib/motion";
import { Mark, Wordmark } from "../Logo";
import { LangSwitch } from "../Nav";
import Temuge from "../Temuge";
import { Head, T } from "../Type";

const Android = () => <svg viewBox="0 0 32 32" aria-hidden><path d="M5 22.500a11 11 0 0 1 22 0zM8.300 8.200l3 4.700M23.700 8.200l-3 4.700" /><circle cx="11.500" cy="18.300" r="1.200" /><circle cx="20.500" cy="18.300" r="1.200" /></svg>;
const Phone = () => <svg viewBox="0 0 32 32" aria-hidden><rect x="8.500" y="3.500" width="15" height="25" rx="4" /><path d="M14 7h4" /></svg>;

export default function Download() {
  const { t } = useLang();
  const { releases } = useBackend();
  const beta = releases.android?.url === androidBeta.url;
  const root = useRef<HTMLElement>(null);
  const [asked, setAsked] = useState<string | null>(null);
  useGSAP(() => {
    if (isReduced()) return;
    const q = gsap.utils.selector(root);
    const st = { trigger: root.current, start: "top 85%", end: "bottom bottom", scrub: true };
    gsap.timeline({ defaults: { ease: "none" }, scrollTrigger: st })
      .fromTo(q(".l-far"), { yPercent: 46 }, { yPercent: 0 }, 0)
      .fromTo(q(".l-mid"), { yPercent: 74 }, { yPercent: 0 }, 0)
      .fromTo(q(".l-near"), { yPercent: 118 }, { yPercent: 0 }, 0)
      .fromTo(q(".gt-tem"), { y: () => innerHeight * 0.5, scale: 0.72, rotation: -9 }, { y: 0, scale: 1, rotation: 0, ease: "power2.out" }, 0);
  }, { scope: root });
  return (
    <section ref={root} id="get" className="gt" data-sky="day">
      <div className="land" aria-hidden>
        {(["far", "mid", "near"] as const).map((l) => (
          // eslint-disable-next-line @next/next/no-img-element
          <img key={l} className={`l-${l}`} src={`/art/steppe-${l}-1800.webp`} srcSet={`/art/steppe-${l}-1800.webp 1800w, /art/steppe-${l}-3600.webp 3600w`} sizes="(max-width:767px) 1500px, 160vw" alt="" loading="lazy" draggable={false} />
        ))}
      </div>
      <div className="gt-in">
        <div className="gt-tem"><div className="tem-float"><Temuge pose="happy" alt={t.get.alt} /></div></div>
        <Head lines={[t.get.a, t.get.b]} className="h-xl" accent={1} />
        <div className="gt-row">
          {([["android", "Android", Android], ["ios", "iPhone", Phone]] as const).map(([id, name, Icon]) => id === "android" && beta ? (
            <a key={id} className="gt-btn gt-apk" href={androidBeta.url} download aria-describedby="apk-info">
              <Icon /><span><b>{t.get.apk}</b><small>Android 8+ · Beta</small></span>
            </a>
          ) : releases[id] ? (
            <a key={id} className="gt-btn" href={releases[id].url} rel="noopener">
              <Icon /><span><b>{name}</b><small><T>{`${t.get.now} ${releases[id].version}`}</T></small></span>
            </a>
          ) : (
            <button key={id} type="button" className="gt-btn" data-asked={asked === id ? "" : undefined} aria-describedby="gt-note" onClick={() => setAsked(id)}>
              <Icon /><span><b>{name}</b><small><T>{t.get.soon}</T></small></span>
            </button>
          ))}
        </div>
        {beta && <div className="apk-info" id="apk-info">
          <strong>Android 8+ · v0.7 Beta · 1 MB</strong>
          <p>{t.get.install}</p>
          <p>{t.get.speech}</p>
        </div>}
        <p id="gt-note" className="gt-note" role="status" data-on={asked ? "" : undefined}>{asked ? t.get.note : ""}</p>
      </div>
      <footer className="ft">
        <span className="ft-brand"><Mark /><Wordmark /></span>
        <T as="span" className="ft-line">{t.foot.by}</T>
        <span className="ft-end">
          <LangSwitch id="foot" />
          <button type="button" onClick={() => scrollToY(0)}><T>{t.foot.top}</T></button>
        </span>
      </footer>
    </section>
  );
}
