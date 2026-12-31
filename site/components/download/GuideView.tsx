"use client";
import type { ReactNode } from "react";
import type { View } from "@/lib/guide";
import { useLang } from "@/lib/i18n";
import { Mark } from "../Logo";

const Bars = () => <span className="gv-bars">{[0.4, 0.8, 0.55, 1, 0.5, 0.86, 0.38].map((h, i) => <i key={i} style={{ height: `${h * 100}%`, animationDelay: `${-i * 0.21}s` }} />)}</span>;

/** What the visitor is about to see on their own screen, drawn small. Never a real screenshot, never a real button. */
export default function GuideView({ view, file }: { view: View; file: string }) {
  const { t } = useLang();
  let inside: ReactNode = null;
  switch (view.kind) {
    case "file":
      inside = <div className="gv-file"><span className="gv-doc"><Mark /></span><b>{file}</b><span className="gv-tray"><i /></span></div>;
      break;
    case "need":
      inside = (
        <div className="gv-need">
          <svg viewBox="0 0 300 130" aria-hidden>
            <rect x="26" y="22" width="112" height="74" rx="9" /><path d="M10 106h144" />
            <path className="gv-cable" d="M154 96c34 0 34 24 60 24s30-14 30-22" />
            <rect x="220" y="14" width="48" height="84" rx="12" /><path d="M237 23h14" />
          </svg>
          <Mark className="gv-m1" /><Mark className="gv-m2" />
        </div>
      );
      break;
    case "ask":
      inside = <div className="gv-ask"><Mark /><b>{view.title}</b><span>{view.text}</span>{view.link && <u>{view.link}</u>}<em>{view.yes}</em></div>;
      break;
    case "path":
      inside = (
        <ol className="gv-path">
          {view.at.map((p, i) => <li key={p} style={{ "--i": i } as React.CSSProperties}><span>{p}</span><svg viewBox="0 0 12 12"><path d="m4 2 4 4-4 4" /></svg></li>)}
          {view.on && <li className="gv-on" style={{ "--i": view.at.length } as React.CSSProperties}><span>{view.on}</span>{/Trust|Open/.test(view.on) ? <em>OK</em> : <i />}</li>}
        </ol>
      );
      break;
    case "drag":
      inside = <div className="gv-drag"><span className="gv-doc"><Mark /><b>{view.from}</b></span><span className="gv-win"><b>{view.to}</b><i /></span></div>;
      break;
    case "keys":
      inside = <div className="gv-keys"><div>{view.keys.map((k, i) => <kbd key={k} style={{ "--i": i } as React.CSSProperties}>{k}</kbd>)}</div><span className="gv-say"><Mark /><Bars /></span></div>;
      break;
    case "keyboard":
      inside = (
        <div className="gv-kb">
          <span className="gv-field">{t.dev.ui.say}</span>
          <div className="gv-board"><span className="gv-strip"><Bars /><em><Mark /></em></span>{[11, 11, 9].map((n, r) => <span key={r} className="gv-row">{Array.from({ length: n }, (_, i) => <i key={i} />)}</span>)}</div>
        </div>
      );
  }
  return <div className="gv" aria-hidden data-kind={view.kind}>{inside}</div>;
}
