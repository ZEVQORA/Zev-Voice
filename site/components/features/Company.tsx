"use client";
import { useEffect, useRef, useState } from "react";
import { useLang } from "@/lib/i18n";
import { CONTACT } from "@/lib/team";
import { TEST } from "@/lib/test";
import Go from "../Go";
import { Head, T } from "../Type";
import Zevqora from "../Zevqora";
import Phones from "../Phones";
import "./company.css";

/** Who makes it: ZEVQORA signs in full, on a white morning. */
export default function Company() {
  const { t, lang } = useLang(), c = t.co;
  const sign = useRef<HTMLDivElement>(null), [seen, setSeen] = useState(false);
  useEffect(() => {
    const io = new IntersectionObserver((es) => { if (es[es.length - 1].isIntersecting) { setSeen(true); io.disconnect(); } }, { rootMargin: "0px 0px -18% 0px" });
    io.observe(sign.current!); return () => io.disconnect();
  }, []);
  return (
    <section id="zevqora" className="co" data-sky="white">
      <div ref={sign} className="co-sign" data-in={seen ? "" : undefined}><Zevqora size="em" /></div>
      <div className="co-in">
        <div>
          <Head lines={[c.a, c.b]} className="h-m" />
          <T as="p" className="lead">{c.p}</T>
        </div>
        <p className="co-act"><Go href="/team" className="tl"><T>{c.team}</T></Go><a href="/test" className="tl"><T>{TEST[lang].link}</T></a><a href={`mailto:${CONTACT}`} className="tl"><T>{c.write}</T></a><Phones /></p>
      </div>
    </section>
  );
}
