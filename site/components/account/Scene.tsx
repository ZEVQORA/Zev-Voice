"use client";
import { useEffect, useRef, useState, type CSSProperties, type ReactNode } from "react";
import { useLang } from "@/lib/i18n";
import Land from "../Land";
import { Mark, Wordmark } from "../Logo";
import MadeBy from "../MadeBy";
import { LangSwitch } from "../Nav";
import { Chars } from "../Type";
import Clouds, { useHum, type Say } from "./Clouds";
import "./entry.css";

export type { Say };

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
 * The ways into an account stand on the steppe of the home page, in the same morning. Over its hills floats a voice made
 * of cloud, which says something else on each view. Without `say` it is not known yet who is here.
 */
export default function Scene({ say, children }: { say?: Say | null; children: ReactNode }) {
  const { t } = useLang(), keys = useKeys();
  return (
    <div className="ae" data-say={say ?? undefined} data-quiet={say ? undefined : ""} data-keys={keys ? "" : undefined}>
      <Clouds say={say ?? null} /><Land />
      <header className="ae-top"><a href="/" className="brand" aria-label="Zev Voice"><span className="brand-mark"><Mark /></span><Wordmark className="brand-word" /></a><LangSwitch id="entry" /></header>
      <div className="ae-in"><main className="ae-main" aria-busy={!say}>{children}</main><div className="ae-voice" aria-hidden /></div>
      <footer className="ae-end"><MadeBy size={24} className="ae-by" /><a href="/refund">{t.foot.refund}</a><a href="/terms">{t.foot.terms}</a><a href="/privacy">{t.foot.privacy}</a></footer>
    </div>
  );
}

/** While it is being found out who is here. Three small bars, and only if it takes a while. */
export const Quiet = () => <div className="ae-quiet" aria-hidden><i /><i /><i /></div>;

/** The first line of a view, as large as fits on one line, in the lettering of the site: its letters open up out of the bars of a voice, and after the \n they are blue. When the view changed under the reader (`view` is new, or `jump`), it takes them there. */
export function Title({ view, jump, children }: { view: string; jump: boolean; children: string }) {
  const h = useRef<HTMLHeadingElement>(null), seen = useRef(jump ? "" : view);
  useEffect(() => { document.title = `${children.replace("\n", " ").replace(/\.$/, "")} · Zev Voice`; }, [children]);
  useEffect(() => {
    if (seen.current === view) return; seen.current = view;
    h.current?.focus({ preventScroll: true }); scrollTo(0, 0);
  }, [view]);
  const [one, two] = children.split("\n"), all = children.replace("\n", " ");
  return <h1 ref={h} tabIndex={-1} className="head" aria-label={all} style={{ "--n": all.length } as CSSProperties}><span key={all} aria-hidden><Chars text={one} />{two && <> <span className="accent"><Chars text={two} from={one.replace(/ /g, "").length} /></span></>}</span></h1>;
}

/** At the end of a main button: the three bars of our mark while it is being done. The clouds speak along. */
export function Onward({ busy }: { busy?: boolean }) {
  useHum(!!busy);
  return busy ? <span className="ae-busy" aria-hidden><i /><i /><i /></span> : null;
}
