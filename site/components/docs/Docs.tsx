"use client";
import { useEffect, useState } from "react";
import { DOCS, TOPICS, type Step, type Topic } from "@/lib/docs";
import { useLang } from "@/lib/i18n";
import { CONTACT } from "@/lib/team";
import Footer from "../Footer";
import Go from "../Go";
import { Head, T } from "../Type";
import Phones from "../Phones";
import "./docs.css";

const Chevron = () => <svg viewBox="0 0 20 20" aria-hidden><path d="m7.500 4.500 5.500 5.500-5.500 5.500" /></svg>;

/** The subjects, and one of them at a time. No long pages: what is not needed now is one tap away. */
export default function Docs({ topic }: { topic?: Topic }) {
  const { lang } = useLang(), d = DOCS[lang];
  return (
    <main id="main" className="dc">
      <section className="dc-in" data-sky="white" data-one={topic ? "" : undefined}>
        {topic ? <One topic={topic} /> : <>
          <Head as="h1" lines={[d.title]} className="h-m" />
          <T as="p" className="dc-lead">{d.lead}</T>
          <ul className="dc-list">
            {TOPICS.map((k) => <li key={k}><Go href={`/docs/${k}`}><span><T as="b">{d.topics[k].name}</T><T as="small">{d.topics[k].short}</T></span><Chevron /></Go></li>)}
          </ul>
          <Go href="/faq" className="tl"><T>{d.faq}</T></Go>
        </>}
      </section>
      <Footer on="sky" />
    </main>
  );
}

function One({ topic }: { topic: Topic }) {
  const { lang } = useLang(), d = DOCS[lang], one = d.topics[topic], next = TOPICS[TOPICS.indexOf(topic) + 1], both = !Array.isArray(one.steps);
  const [on, setOn] = useState<"phone" | "computer">("phone"), [mac, setMac] = useState(false);
  useEffect(() => { if (matchMedia("(pointer: fine)").matches) setOn("computer"); setMac(/Mac/.test(navigator.platform) && !navigator.maxTouchPoints); }, []);
  const steps: Step[] = Array.isArray(one.steps) ? one.steps : one.steps[on], cap = (k: string) => (mac ? { Ctrl: "⌃", Alt: "⌥" }[k] ?? k : k);
  return <>
    <Go href="/docs" className="dc-back"><Chevron /><T>{d.back}</T></Go>
    <Head as="h1" lines={[one.name]} className="h-m" />
    {both && <div className="dc-on" role="group">{(["phone", "computer"] as const).map((k) => <button key={k} type="button" aria-pressed={on === k} onClick={() => setOn(k)}>{d.on[k]}</button>)}</div>}
    <ol className="dc-steps" key={on} data-plain={topic === "plan" || topic === "help" ? "" : undefined}>
      {steps.map((s, i) => <li key={i}><span>{typeof s === "string" ? s : s.text}{typeof s !== "string" && <span className="dc-keys">{s.keys.map((k) => <kbd key={k}>{cap(k)}</kbd>)}</span>}</span></li>)}
    </ol>
    {one.try && <div className="dc-try" lang="mn"><p>{one.try[0]}</p><b>{one.try[1]}</b></div>}
    <div className="dc-ways">
      {one.more && (one.more[1] === "mail" ? <a className="dc-do" href={`mailto:${CONTACT}`}>{one.more[0]}</a> : <Go className="dc-do" href={one.more[1]}>{one.more[0]}</Go>)}
      {topic === "help" && <p className="dc-call"><Phones /></p>}
      {next && <Go className="dc-next" href={`/docs/${next}`}><span><small>{d.next}</small>{d.topics[next].name}</span><Chevron /></Go>}
    </div>
  </>;
}
