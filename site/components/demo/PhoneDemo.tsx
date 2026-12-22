"use client";
import { useCallback, useEffect, useRef, useState } from "react";
import { gsap, isReduced } from "@/lib/motion";
import { useLang } from "@/lib/i18n";
import { SENTENCE } from "@/lib/dict";
import { useBackend } from "@/lib/backend";
import { MAX_SECONDS, record, transcribe, type Recording } from "@/lib/voice";
import { Mark } from "../Logo";
import Keyboard, { type KMode } from "./Keyboard";

export type Phase = "idle" | "listening" | "transcribing" | "editing" | "inserted" | "sent";
const WORDS = SENTENCE.split(" ");
type Note = "ask" | "denied" | "silent" | "busy" | "slow" | "down";
const NOTE: Record<string, Note> = { NotAllowedError: "denied", NotFoundError: "denied", audio_empty: "silent", no_speech_recognized: "silent", busy: "busy", rate_limited: "busy", timeout: "slow" };

export function StatusBar({ dark = false }: { dark?: boolean }) {
  return (
    <div className={`sbar ${dark ? "dark" : ""}`} aria-hidden>
      <span>9:41</span>
      <svg viewBox="0 0 58 14"><path d="M1 9.500h2.600V13H1zM5.400 7H8v6H5.400zM9.800 4.300h2.600V13H9.800zM14.200 1.500h2.600V13h-2.600z" /><path d="M27 3.200c2.700 0 5.100 1 6.900 2.800l-1.500 1.700A7.700 7.700 0 0 0 27 5.500c-2.100 0-4 .8-5.400 2.200L20.100 6A9.700 9.700 0 0 1 27 3.200zm0 4.300c1.500 0 2.900.6 3.900 1.700L27 13.200l-3.900-4A5.300 5.300 0 0 1 27 7.500z" /><rect x="38.600" y="2" width="16" height="10.400" rx="3" fill="none" stroke="currentColor" strokeWidth="1" opacity=".5" /><rect x="40.300" y="3.700" width="11.500" height="7" rx="1.600" /><path d="M55.600 5.500v3.400c.8-.3 1.300-1 1.300-1.700s-.5-1.400-1.300-1.700z" opacity=".5" /></svg>
    </div>
  );
}

export default function PhoneDemo({ onPhase }: { onPhase: (p: Phase) => void }) {
  const { t, lang } = useLang();
  const d = t.demo;
  const [phase, setPhase] = useState<Phase>("idle");
  const [shown, setShown] = useState(0);
  const [draft, setDraft] = useState("");
  const [msg, setMsg] = useState("");
  const [sent, setSent] = useState<string[]>([]);
  const [layout, setLayout] = useState<"mn" | "en">("mn");
  const [shift, setShift] = useState(false);
  const area = useRef<HTMLTextAreaElement>(null);
  const field = useRef<HTMLDivElement>(null);
  const ghost = useRef<HTMLDivElement>(null);
  const root = useRef<HTMLDivElement>(null);
  const timers = useRef<number[]>([]);
  const { live } = useBackend();
  const [note, setNote] = useState<Note | null>(null);
  const take = useRef<{ off: AbortController; rec?: Recording } | null>(null);
  const cap = live ? 400 : 90;

  const clear = () => { timers.current.forEach(clearTimeout); timers.current = []; };
  const after = (ms: number, f: () => void) => { timers.current.push(window.setTimeout(f, ms)); };
  const drop = () => { take.current?.off.abort(); take.current?.rec?.cancel(); take.current = null; };
  useEffect(() => () => { clear(); drop(); }, []);
  useEffect(() => onPhase(phase), [phase, onPhase]);

  const edit = useCallback((text: string) => {
    setDraft(text); setPhase("editing");
    if (matchMedia("(pointer:fine)").matches) requestAnimationFrame(() => {
      const a = area.current; if (!a) return;
      a.focus({ preventScroll: true }); a.setSelectionRange(a.value.length, a.value.length);
    });
  }, []);
  const simulate = useCallback(() => {
    clear();
    setPhase("transcribing"); setShown(0);
    const gap = [620, 820, 1010, 1230, 1500, 1680];
    WORDS.forEach((_, i) => after(gap[i], () => setShown(i + 1)));
    after(2250, () => edit(SENTENCE));
  }, [edit]);

  // Real voice, only when the backend is up. A take that was cancelled or replaced is ignored.
  const failed = (e: unknown) => {
    const x = e as Error; drop(); clear(); setPhase("idle"); setNote(NOTE[x.name] ?? NOTE[x.message] ?? "down");
  };
  const finish = async () => {
    const mine = take.current; if (!mine?.rec) return;
    clear(); setPhase("transcribing");
    try {
      const wav = await mine.rec.stop();
      if (take.current !== mine) return;
      const text = await transcribe(wav, mine.off.signal);
      if (take.current !== mine) return;
      take.current = null; edit(text.slice(0, 400));
    } catch (e) { if (take.current === mine) failed(e); }
  };
  const speak = async () => {
    const mine: NonNullable<typeof take.current> = { off: new AbortController() };
    take.current = mine; setPhase("idle"); setNote("ask");
    try {
      const rec = await record();
      if (take.current !== mine) return rec.cancel();
      mine.rec = rec; setNote(null); setPhase("listening"); after(MAX_SECONDS * 1000, finish);
    } catch (e) { if (take.current === mine) failed(e); }
  };

  const write = () => (take.current ? void finish() : simulate());
  const start = () => {
    clear(); drop(); setNote(null); setMsg(""); setSent([]); setDraft(""); setShown(0);
    if (live) return void speak();
    setPhase("listening"); after(3300, simulate);
  };
  const cancel = () => { clear(); drop(); setNote(null); setDraft(""); setShown(0); setPhase("idle"); };
  const insert = () => {
    const text = draft.trim(); if (!text) return cancel();
    const g = ghost.current!, a = area.current!, f = field.current!, r = root.current!;
    const k = r.getBoundingClientRect().width / r.offsetWidth || 1;
    const R = r.getBoundingClientRect(), A = a.getBoundingClientRect(), F = f.getBoundingClientRect();
    a.blur();
    if (isReduced()) { setMsg(text); setDraft(""); setPhase("inserted"); return; }
    g.textContent = text;
    gsap.killTweensOf(g);
    gsap.timeline({ onComplete: () => { g.style.opacity = "0"; } })
      .set(g, { opacity: 1, x: (A.left - R.left) / k, y: (A.top - R.top) / k, width: F.width / k - 28, scale: 1, color: "#022259" })
      .to(g, { y: (F.top - R.top) / k + 9, duration: 0.62, ease: "back.inOut(1.3)" })
      .to(g, { x: (F.left - R.left) / k + 14, duration: 0.62, ease: "power2.inOut" }, "<")
      .add(() => setMsg(text));
    setDraft(""); setPhase("inserted");
  };
  const send = () => { if (!msg.trim()) return; setSent((s) => [...s.slice(-1), msg.trim()]); setMsg(""); if (phase === "inserted") setPhase("sent"); };

  const key = useCallback((k: string) => {
    if (k === "shift") return setShift((s) => !s);
    if (k === "lang") return setLayout((l) => (l === "mn" ? "en" : "mn"));
    const a = area.current;
    const ch = shift ? k.toUpperCase() : k;
    setShift(false);
    if (a && phase === "editing") {
      let s = a.selectionStart ?? a.value.length; const e = a.selectionEnd ?? s, v = a.value;
      let next: string;
      if (k === "back") { if (s === e) s = Math.max(0, s - 1); next = v.slice(0, s) + v.slice(e); }
      else { next = (v.slice(0, s) + ch + v.slice(e)).slice(0, cap); s = Math.min(next.length, s + 1); }
      setDraft(next);
      requestAnimationFrame(() => a.setSelectionRange(s, s));
    } else setMsg((m) => (k === "back" ? m.slice(0, -1) : (m + ch).slice(0, cap)));
  }, [phase, shift, cap]);

  const kmode: KMode = phase === "listening" ? "listen" : phase === "transcribing" ? "write" : "keys";
  const busy = phase === "listening" || phase === "transcribing";
  const status = phase === "idle" && note ? d.live[note] : d[phase];

  return (
    <div ref={root} className="phone" data-phase={phase}>
      <div className="shell" aria-hidden><i className="b1" /><i className="b2" /><i className="b3" /></div>
      <div className="screen">
        <div className="chat">
          <StatusBar />
          <div className="chat-top">
            <svg viewBox="0 0 12 20" aria-hidden><path d="M10 2 2.500 10 10 18" /></svg>
            <span className="ava" aria-hidden>{d.contact[0]}</span>
            <span><b>{d.contact}</b><small>{d.active}</small></span>
          </div>
          <div className="msgs">
            <p className="in" key={lang}>{d.msg}</p>
            {sent.map((s, i) => <p className="out" key={i + s}>{s}</p>)}
          </div>
          <div className="compose">
            <div ref={field} className="field" data-full={msg ? "" : undefined}>
              {msg ? <span>{msg}</span> : <span className="ph">{d.field}</span>}
              {phase !== "editing" && !busy && <i className="caret" />}
            </div>
            <button type="button" className="send" disabled={!msg.trim()} aria-label={d.send} onClick={send}>
              <svg viewBox="0 0 20 20" aria-hidden><path d="M10 16V4.500M4.800 9.500 10 4.300l5.200 5.200" /></svg>
            </button>
          </div>
        </div>
        <div className="kb">
          <div className="strip">
            {phase === "editing" || busy ? (
              <button type="button" className="ic no" aria-label={d.cancel} onClick={cancel}><svg viewBox="0 0 20 20" aria-hidden><path d="m5 5 10 10M15 5 5 15" /></svg></button>
            ) : null}
            <div className="strip-mid">
              {phase === "editing" ? (
                <textarea ref={area} value={draft} maxLength={cap} rows={2} spellCheck={false} aria-label={d.draft} inputMode={typeof window !== "undefined" && matchMedia("(pointer:coarse)").matches ? "none" : "text"}
                  onChange={(e) => setDraft(e.target.value.replace(/\n/g, ""))} onKeyDown={(e) => { if (e.key === "Enter") { e.preventDefault(); insert(); } if (e.key === "Escape") cancel(); }} />
              ) : phase === "transcribing" && !take.current ? (
                <p className="words">{WORDS.map((w, i) => <span key={i} data-on={i < shown ? "" : undefined}>{w}</span>)}</p>
              ) : (
                <p className="status" key={phase + lang + note}>{status}</p>
              )}
            </div>
            {phase === "editing" ? (
              <button type="button" className="ic yes" aria-label={d.insert} onClick={insert}><svg viewBox="0 0 20 20" aria-hidden><path d="m4 10.500 4 4L16 6" /></svg></button>
            ) : phase === "inserted" || phase === "sent" ? (
              <button type="button" className="ic again" aria-label={live ? d.live.again : d.replay} onClick={start}><svg viewBox="0 0 20 20" aria-hidden><path d="M15.800 10a5.800 5.800 0 1 1-1.900-4.300M14.200 2.500v3.500h-3.500" /></svg></button>
            ) : phase === "idle" ? (
              <button type="button" className="mic" aria-label={live ? d.live.mic : d.mic} onClick={start}><Mark /></button>
            ) : null}
          </div>
          <Keyboard mode={kmode} layout={layout} shift={shift} onKey={key} />
          <div className="listen-ui" data-on={phase === "listening" ? "" : undefined}>
            <button type="button" tabIndex={phase === "listening" ? 0 : -1} aria-hidden={phase !== "listening"} aria-label={d.stop} className="stop" onClick={write}><i /></button>
          </div>
          <div className="homebar" aria-hidden />
        </div>
        <div ref={ghost} className="ghost" aria-hidden />
      </div>
      <div className="glass" aria-hidden />
      <span className="sr" role="status">{phase === "idle" && !note ? "" : status}</span>
    </div>
  );
}
