"use client";
import { useLang } from "@/lib/i18n";
import { scrollToId } from "@/lib/motion";
import { TASTE } from "@/lib/plans";
import Go from "../Go";
import Finale from "../scenes/Finale";
import Temuge from "../Temuge";
import { Chars, Head, T } from "../Type";
import Company from "./Company";
import { useTurn } from "./turn";
import "./features.css";

/** What a person wants to do, under which sky it is told, where each of its rows works (android/, ios/ and desktop/README.md), and its guide. */
const PARTS = [
  ["speak", "clear", ["all", "all", "all", "all", "all", "open"], "/docs/speak"],
  ["fix", "white", ["all", "all", "all", "all"], "/docs/fix"],
  ["ask", "cloudy", ["all", "all", "all", "all"], "/docs/zev"],
  ["check", "cloudy", ["all", "all", "all"], "/docs/scam"],
  ["type", "night", ["phones", "phones", "phones", "phones", "android", "all"], "/docs/slide"],
  ["keep", "night", ["all", "all", "all", "phones", "all"], ""],
] as const;

/** Everything Zev Voice does, from the morning to the night. The first screen is its contents: six things, in six words. */
export default function Features() {
  const { t } = useLang(), f = t.fx;
  return (
    <main id="main" className="fx">
      <section className="fx-open" data-sky="day">
        <div>
          <T as="h1">{f.h}</T>
          <ul>
            {PARTS.map(([id]) => (
              <li key={id}><a href={`#${id}`} onClick={(e) => { if (e.metaKey || e.ctrlKey || e.shiftKey || e.altKey || e.button) return; e.preventDefault(); history.replaceState(null, "", `#${id}`); scrollToId(id); }}>
                <T as="b">{f.parts[id].name}</T><T>{f.parts[id].short}</T>
              </a></li>
            ))}
          </ul>
          <T as="p" className="fx-small">{f.note}</T>
        </div>
        <div className="fx-tem"><div className="tem-float"><Temuge pose="listen" alt={f.alt} eager /></div></div>
      </section>
      {PARTS.map(([id, sky, where, guide]) => {
        const p = f.parts[id];
        return (
          <section key={id} id={id} className="fx-part" data-sky={sky}>
            <div className="fx-side">
              <Head lines={[p.a, p.b]} className="h-l" />
              <T as="p" className="lead">{p.p}</T>
              {id !== "keep" && <Go href={guide} className="tl fx-how"><T>{f.how}</T></Go>}
            </div>
            <div>
              <Example key={id} said={p.said} meant={p.meant} what={p.what} own={id === "keep"} />
              <dl>
                {p.rows.map(([name, what], i) => (
                  <div key={i}><dt><T>{name}</T></dt><dd><T>{what}</T><T as="small">{f.on[where[i]]}</T></dd></div>
                ))}
              </dl>
              {p.note && <T as="p" className="fx-small">{p.note.replace("{n}", String(TASTE))}</T>}
            </div>
          </section>
        );
      })}
      <Company />
      <Finale />
    </main>
  );
}

/** Before and after in the same place, the way the first page shows it. `own`: said in the language of the page, not an example in Mongolian. */
function Example({ said, meant, what, own }: { said: string; meant: string; what: string; own: boolean }) {
  const { ref, on, again } = useTurn<HTMLDivElement>(), { t, lang } = useLang(), lines = meant.split("\n");
  return (
    <div ref={ref} className="fx-ex" data-on={on ? "" : undefined}>
      <button type="button" lang={own ? lang : "mn"} onClick={again} aria-label={`${said} → ${lines.join(" ")} ${t.fx.play}`}>
        <span className="fx-said" aria-hidden><Chars text={said} /></span>
        <span className="fx-meant" aria-hidden>{lines.map((l, i) => <span key={i}><Chars text={l} from={i * 9} /></span>)}</span>
      </button>
      <T as="p">{what}</T>
    </div>
  );
}
