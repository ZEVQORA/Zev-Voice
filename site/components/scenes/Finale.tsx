"use client";
import { useRef } from "react";
import { useBackend } from "@/lib/backend";
import { useLang } from "@/lib/i18n";
import { gsap, isReduced, useGSAP } from "@/lib/motion";
import Footer from "../Footer";
import Go from "../Go";
import Land from "../Land";
import Magnetic, { Arrow } from "../Magnetic";
import Temuge from "../Temuge";
import { Head, T } from "../Type";

/** Morning again. Temuge comes up over the steppe like the sun, and hands over the word. */
export default function Finale() {
  const { t } = useLang();
  const { releases } = useBackend();
  const root = useRef<HTMLElement>(null);
  useGSAP(() => {
    if (isReduced()) return;
    const q = gsap.utils.selector(root);
    gsap.timeline({ defaults: { ease: "none" }, scrollTrigger: { trigger: root.current, start: "top 85%", end: "bottom bottom", scrub: true, invalidateOnRefresh: true } })
      .fromTo(q(".l-far"), { yPercent: 46 }, { yPercent: 0 }, 0)
      .fromTo(q(".l-mid"), { yPercent: 74 }, { yPercent: 0 }, 0)
      .fromTo(q(".l-near"), { yPercent: 118 }, { yPercent: 0 }, 0)
      .fromTo(q(".gt-tem"), { y: () => innerHeight * (innerWidth < 900 ? 0.14 : 0.46), scale: 0.72, rotation: -9 }, { y: 0, scale: 1, rotation: 0, ease: "power2.out" }, 0);
  }, { scope: root });
  return (
    <section ref={root} id="start" className="gt" data-sky="day">
      <Land eager={false} />
      <div className="gt-in">
        <div className="gt-tem"><div className="tem-float"><Temuge pose="happy" alt={t.get.alt} /></div></div>
        <Head lines={[t.end.a, t.end.b]} className="h-xl" accent={1} />
        <div className="gt-act">
          <Magnetic href="/download"><T>{releases.android || releases.ios ? t.end.get : t.get.soon}</T><Arrow /></Magnetic>
          <Go href="/pricing" className="tl"><T>{t.end.price}</T></Go>
        </div>
      </div>
      <Footer />
    </section>
  );
}
