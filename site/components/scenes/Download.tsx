"use client";
// Plain links: a full page load, so the home page's motion never runs on a page that is gone.
import { sfx } from "@/lib/sfx";
import { useEffect, useRef, useState } from "react";
import { useLang } from "@/lib/i18n";
import { androidPreview } from "@/lib/android-preview";
import { iphoneBeta } from "@/lib/iphone";
import { androidBeta } from "@/lib/android";
import { useBackend } from "@/lib/backend";
import { desktopBeta } from "@/lib/desktop";
import { crossed, gsap, isReduced, scrollToY, useGSAP } from "@/lib/motion";
import { Mark, Wordmark } from "../Logo";
import { LangSwitch } from "../Nav";
import { CONTACT } from "@/lib/team";
import Temuge from "../Temuge";
import { Head, T } from "../Type";
import Zevqora from "../Zevqora";

const Android = () => <svg viewBox="0 0 32 32" aria-hidden><path d="M5 22.500a11 11 0 0 1 22 0zM8.300 8.200l3 4.700M23.700 8.200l-3 4.700" /><circle cx="11.500" cy="18.300" r="1.200" /><circle cx="20.500" cy="18.300" r="1.200" /></svg>;
const Phone = () => <svg viewBox="0 0 32 32" aria-hidden><rect x="8.500" y="3.500" width="15" height="25" rx="4" /><path d="M14 7h4" /></svg>;
const Windows = () => <svg viewBox="0 0 32 32" aria-hidden><rect x="4.500" y="4.500" width="10" height="10" rx="1.500" /><rect x="17.500" y="4.500" width="10" height="10" rx="1.500" /><rect x="4.500" y="17.500" width="10" height="10" rx="1.500" /><rect x="17.500" y="17.500" width="10" height="10" rx="1.500" /></svg>;
const Laptop = () => <svg viewBox="0 0 32 32" aria-hidden><rect x="6" y="6.500" width="20" height="14" rx="2.500" /><path d="M3 25h26" /></svg>;
const Terminal = () => <svg viewBox="0 0 32 32" aria-hidden><rect x="3.500" y="5.500" width="25" height="21" rx="4" /><path d="M9 12.500l4 3.500-4 3.500M16 20h6" /></svg>;

export default function Download() {
  const { t } = useLang();
  const { releases } = useBackend();
  const beta = releases.android?.url === androidBeta.url;
  const preview = beta && androidBeta.version === androidPreview.beside;
  const apk = preview ? androidPreview : androidBeta;
  const root = useRef<HTMLElement>(null);
  const [asked, setAsked] = useState<string | null>(null);
  const [mine, setMine] = useState<string | null>(null);
  useEffect(() => {
    const ua = navigator.userAgent;
    setMine(/Android/.test(ua) ? "android" : /iPhone|iPad/.test(ua) ? "ios" : /Windows/.test(ua) ? "windows" : /Mac/.test(ua) ? "mac" : /Linux/.test(ua) ? "linux" : null);
  }, []);
  const tag = (id: string) => mine === id && <em className="gt-mine"><T>{t.get.mine}</T></em>;
  useGSAP(() => {
    if (isReduced()) return;
    const q = gsap.utils.selector(root);
    let was = -1;
    const heard = (self: { progress: number }) => {
      const p = self.progress;
      if (was >= 0) { if (crossed(was, p, 0.12)) sfx.play("whoosh"); if (was < 0.9 && p >= 0.9) { sfx.play("boom"); sfx.play("bim", 5, 0.1); } }
      was = p;
    };
    const st = { trigger: root.current, start: "top 85%", end: "bottom bottom", scrub: true, onUpdate: heard };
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
            <a key={id} className="gt-btn gt-apk" href={apk.url} download aria-describedby="apk-info">
              {tag(id)}<Icon /><span><b>Android</b><small>APK · v{apk.version}</small></span>
            </a>
          ) : id === "ios" && !releases.ios ? (
            <a key={id} className="gt-btn gt-apk" href="/iphone">
              {tag(id)}<Icon /><span><b>iPhone</b><small>iOS 17+ · v{iphoneBeta.version}</small></span>
            </a>
          ) : releases[id] ? (
            <a key={id} className="gt-btn" href={releases[id].url} rel="noopener">
              <Icon /><span><b>{name}</b><small><T>{`${t.get.now} ${releases[id].version}`}</T></small></span>
            </a>
          ) : (
            <button key={id} type="button" className="gt-btn" data-asked={asked === id ? "" : undefined} aria-describedby="gt-note" onClick={() => setAsked(id)}>
              {tag(id)}<Icon /><span><b>{name}</b><small><T>{t.get.soon}</T></small></span>
            </button>
          ))}
        </div>
        {beta && <div className="apk-info" id="apk-info">
          <strong>Android 8+ · Zev Voice {preview ? "Preview" : "Beta"} v{apk.version}</strong>
          <p>{t.get.install}</p>
          {preview && <p>{t.get.speech} <a className="phone-link" href={androidBeta.url} download>{t.get.previous} v{androidBeta.version}</a></p>}
        </div>}
        {!releases.ios && <div className="apk-info">
          <strong>iPhone · iOS 17+ · v{iphoneBeta.version}</strong>
          <p>{t.get.computer}</p>
          <p><a className="phone-link" href={iphoneBeta.url} download>{t.get.now} (.ipa)</a> · <a className="phone-link" href="/iphone">{t.get.guide}</a></p>
        </div>}
        <div className="gt-row gt-desk">
          {([["windows", "Windows", "10, 11", Windows], ["mac", "Mac", "macOS 11+", Laptop], ["linux", "Linux", "Ubuntu, Debian", Terminal]] as const).map(([id, name, info, Icon]) => (
            <a key={id} className="gt-btn gt-apk" href={desktopBeta[id].url} download aria-describedby="desk-info">
              {tag(id)}<Icon /><span><b>{name}</b><small>{info}</small></span>
            </a>
          ))}
        </div>
        <div className="apk-info" id="desk-info">
          <strong>Windows, Mac, Linux · v{desktopBeta.version} Beta · 3–9 MB</strong>
          <p>{t.get.keys}</p>
          <p>{t.get.first}</p>
          <p>{t.get.mac}</p>
        </div>
        <p id="gt-note" className="gt-note" role="status" data-on={asked ? "" : undefined}>{asked ? t.get.note : ""}</p>
      </div>
      <footer className="ft">
        <span className="ft-brand"><Mark /><Wordmark /></span>
        <span className="ft-by"><T>{t.foot.by}</T><Zevqora size={24} /></span>
        <span className="ft-links">
          <a href="/terms"><T>{t.foot.terms}</T></a>
          <a href="/privacy"><T>{t.foot.privacy}</T></a>
          <a href={`mailto:${CONTACT}`}><T>{t.foot.contact}</T></a>
        </span>
        <span className="ft-end">
          <LangSwitch id="foot" />
          <button type="button" onClick={() => scrollToY(0)}><T>{t.foot.top}</T></button>
        </span>
      </footer>
    </section>
  );
}
