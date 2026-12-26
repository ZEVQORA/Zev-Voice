"use client";
import { sfx } from "@/lib/sfx";
import { Fragment, useEffect, useRef, type ElementType } from "react";
import { useLang } from "@/lib/i18n";

/** Body text that swaps language in place. Remounts on language change only. */
export function T({ children, as: Tag = "span", className = "" }: { children: string; as?: ElementType; className?: string }) {
  const { lang } = useLang();
  return <Tag key={lang} className={`swap ${className}`}>{children}</Tag>;
}

export function Chars({ text, from = 0 }: { text: string; from?: number }) {
  let i = from;
  return (
    <>
      {text.split(" ").map((w, wi, all) => (
        <Fragment key={wi}>
          <span className="w">
            {Array.from(w).map((c, ci) => <span key={ci} className="c" style={{ "--i": i++ } as React.CSSProperties}>{c}</span>)}
          </span>
          {wi < all.length - 1 && " "}
        </Fragment>
      ))}
    </>
  );
}

/**
 * Headline whose letters open up out of sound bars, the way the product turns
 * a voice into words. Plays once when it enters, again on language change.
 */
export function Head({ lines, as: Tag = "h2", className = "", accent, manual = false }: {
  lines: string[]; as?: ElementType; className?: string; accent?: number; manual?: boolean;
}) {
  const { lang } = useLang();
  const ref = useRef<HTMLElement>(null);
  useEffect(() => {
    const el = ref.current;
    if (!el || manual) return;
    const io = new IntersectionObserver((es) => { const e = es[es.length - 1];  if (e.isIntersecting) { el.dataset.in = ""; sfx.play("whoosh"); io.disconnect(); } }, { rootMargin: "0px 0px -18% 0px" });
    io.observe(el);
    return () => io.disconnect();
  }, [manual]);
  let n = 0;
  return (
    <Tag ref={ref} className={`head ${className}`} aria-label={lines.join(" ")}>
      {lines.map((l, i) => {
        const from = n; n += l.replace(/ /g, "").length;
        return (
          <span key={lang + i} aria-hidden className={`line ${accent === i ? "accent" : ""}`}>
            <Chars text={l} from={from} />
          </span>
        );
      })}
    </Tag>
  );
}
