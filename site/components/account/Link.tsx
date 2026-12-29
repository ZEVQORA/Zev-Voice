"use client";
import { useState } from "react";
import type { Trouble } from "@/lib/auth";
import { useLang } from "@/lib/i18n";

/** A private link that adds Zev Voice to the person's own Claude or ChatGPT. It is shown once: the server keeps only its hash. */
export default function Link({ linked, ask, onAgain }: { linked: boolean; ask: <V>(method: "GET" | "POST" | "DELETE", path: string) => Promise<V>; onAgain: () => void }) {
  const { t } = useLang(), a = t.account.link;
  const [url, setUrl] = useState(""), [on, setOn] = useState(linked), [busy, setBusy] = useState(false), [copied, setCopied] = useState(false), [bad, setBad] = useState("");
  const run = async (work: () => Promise<void>) => {
    if (busy) return; setBusy(true); setBad("");
    try { await work(); } catch (x) { if (x === "again") return onAgain(); setBad(t.account.error[x as Trouble] ?? t.account.error.failed); }
    setBusy(false);
  };
  const make = () => run(async () => { setUrl((await ask<{ url: string }>("POST", "/v1/link")).url); setOn(true); setCopied(false); });
  const shut = () => run(async () => { await ask("DELETE", "/v1/about?link=true"); setUrl(""); setOn(false); });
  const copy = async () => { try { await navigator.clipboard.writeText(url); setCopied(true); } catch { setBad(a.hand); } };
  return (
    <section className="ac-card ac-link">
      <h2>{a.title}</h2>
      <p className="ac-small">{url ? a.once : on ? a.on : a.lead}</p>
      {url ? <>
        <input readOnly value={url} aria-label={a.name} onFocus={(e) => e.currentTarget.select()} />
        <button type="button" className="ac-do" onClick={() => void copy()} aria-live="polite">{copied ? a.copied : a.copy}</button>
        <ol>{a.steps.map((s) => <li key={s}>{s}</li>)}</ol>
        <p className="ac-small">{a.where}</p>
      </> : <button type="button" className={"ac-do" + (on ? " is-soft" : "")} disabled={busy} onClick={() => void make()}>{busy ? t.account.busy : on ? a.anew : a.make}</button>}
      {on && <button type="button" className="tl" disabled={busy} onClick={() => void shut()}>{a.shut}</button>}
      {bad && <p className="ac-said" role="alert">{bad}</p>}
    </section>
  );
}
