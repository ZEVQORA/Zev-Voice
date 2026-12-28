"use client";
import { useEffect, useRef, useState, type CSSProperties, type ReactNode } from "react";
import { tellHour } from "@/lib/hour";
import { useLang } from "@/lib/i18n";
import { Mark, Wordmark } from "../Logo";
import { LangSwitch } from "../Nav";
import Zevqora from "../Zevqora";
import Clouds, { useHum, type Say } from "./Clouds";
import "./entry.css";

export type { Say };

/** The page keeps the hour of Ulaanbaatar for as long as it is open. */
function useHour() {
  useEffect(() => {
    const metas = [...document.querySelectorAll<HTMLMetaElement>('meta[name="theme-color"]')], were = metas.map((m) => m.content);
    const on = () => { const top = tellHour(); metas.forEach((m) => { m.content = top; }); };
    on(); const i = setInterval(on, 15e3); return () => { clearInterval(i); metas.forEach((m, k) => { m.content = were[k]; }); };
  }, []);
}

/** With the keys of a phone up there is room for the form only: the field stays in view. */
function useKeys() {
  const [up, setUp] = useState(false);
  useEffect(() => {
    const v = window.visualViewport; if (!v) return;
    const on = () => setUp(innerHeight - v.height * v.scale > 140);
    v.addEventListener("resize", on); return () => v.removeEventListener("resize", on);
  }, []);
  useEffect(() => { if (up) document.activeElement?.scrollIntoView({ block: "nearest" }); }, [up]);
  return up;
}

/**
 * The ways into an account stand in the sky over Ulaanbaatar as it is at this hour: its sun, its evening, its stars.
 * Out of the clouds rises a voice, which says something else on each view. Without `say` it is not known yet who is here.
 */
export default function Scene({ say, children }: { say?: Say | null; children: ReactNode }) {
  const { t } = useLang(), keys = useKeys(); useHour();
  return (
    <div className="ae" data-say={say ?? undefined} data-quiet={say ? undefined : ""} data-keys={keys ? "" : undefined}>
      <Clouds say={say ?? null} />
      <header className="ae-top"><a href="/" className="brand" aria-label="Zev Voice"><span className="brand-mark"><Mark /></span><Wordmark className="brand-word" /></a><LangSwitch id="entry" /></header>
      <div className="ae-in"><main className="ae-main" aria-busy={!say}>{children}</main><div className="ae-voice" aria-hidden /></div>
      <footer className="ae-end"><Zevqora size={22} /><a href="/refund">{t.foot.refund}</a><a href="/terms">{t.foot.terms}</a><a href="/privacy">{t.foot.privacy}</a></footer>
    </div>
  );
}

/** While it is being found out who is here. Three small bars, and only if it takes a while. */
export const Quiet = () => <div className="ae-quiet" aria-hidden><i /><i /><i /></div>;

/** The first line of a view, set as large as fits on one line; after the \n its words are blue, as in the first line of the site. When the view changed under the reader (`view` is new, or `jump`), it takes them there. */
export function Title({ view, jump, children }: { view: string; jump: boolean; children: string }) {
  const h = useRef<HTMLHeadingElement>(null), seen = useRef(jump ? "" : view);
  useEffect(() => { document.title = `${children.replace("\n", " ")} · Zev Voice`; }, [children]);
  useEffect(() => {
    if (seen.current === view) return; seen.current = view;
    h.current?.focus({ preventScroll: true }); scrollTo(0, 0);
  }, [view]);
  const [one, two] = children.split("\n");
  return <h1 ref={h} tabIndex={-1} style={{ "--n": children.length } as CSSProperties}>{one}{two && <> <span>{two}</span></>}</h1>;
}

/** At the end of a main button: the way on, or the three bars of our mark while it is being done. The clouds speak along. */
export function Onward({ busy }: { busy?: boolean }) {
  useHum(!!busy);
  return busy ? <span className="ae-busy" aria-hidden><i /><i /><i /></span> : <svg className="ae-arrow" viewBox="0 0 20 20" aria-hidden><path d="M4 10h11M10.500 5.200 15.300 10l-4.800 4.800" /></svg>;
}
