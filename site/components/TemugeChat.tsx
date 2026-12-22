"use client";

import { useEffect, useRef, useState } from "react";
import { useLang } from "@/lib/i18n";
import { useBackend } from "@/lib/backend";
import { live } from "@/lib/motion";
import { Mark, Wordmark } from "./Logo";
import "./temuge-chat.css";

const copy = {
  mn: {
    open: "Temuge-ээс асуух", close: "Чат хаах", help: "Тусламж", hello: "Сайн уу!", name: "Би Temuge.",
    prompt: "Zev Voice-ийн талаар юу мэдмээр байна?", input: "Асуултаа бичээрэй…", send: "Илгээх",
    note: "Бэлэн хариулт · Чат зөвхөн энэ хуудсанд", more: "Бусад асуулт", reset: "Чат шинээр эхлэх",
    topics: ["Zev Voice яаж ажилладаг вэ?", "Хэзээ татаж болох вэ?", "Android, iPhone хоёрын ялгаа юу вэ?", "Хоёр хэлээр хольж ярьж болох уу?"],
    devices: "Android дээр гарынхаа микрофоныг дараад ярьж, бичвэрээ засаж, батлаад шууд оруулна. iPhone дээр Zev Voice апп дотор ярьж, бичвэрээ засаад хуулж авна.",
    unknown: "Энэ асуултад бэлэн хариулт алга. Доорх сэдвүүдээс сонгоод үзээрэй.",
    greet: "Сайн уу! Би Temuge. Zev Voice-ийн талаар асуугаарай.",
  },
  en: {
    open: "Ask Temuge", close: "Close chat", help: "Support", hello: "Hello!", name: "I’m Temuge.",
    prompt: "What would you like to know about Zev Voice?", input: "Ask a question…", send: "Send",
    note: "Preset replies · Messages stay on this page", more: "More questions", reset: "Start a new chat",
    topics: ["How does Zev Voice work?", "When can I download it?", "How do Android and iPhone differ?", "Can I mix two languages?"],
    devices: "On Android, dictate, edit and insert text right on the keyboard. On iPhone, record in the Zev Voice app, then edit and copy the text.",
    unknown: "I don’t have a preset answer for that yet. Try one of the topics below.",
    greet: "Hi! I’m Temuge. What would you like to know about Zev Voice?",
  },
};

const icons = {
  wave: "M3 10v4m4.5-8v12M12 3v18m4.5-14v10M21 9v6",
  download: "M12 3v12m-5-5 5 5 5-5M4 16v2a3 3 0 0 0 3 3h10a3 3 0 0 0 3-3v-2",
  phone: "M8 2.5h8a2.5 2.5 0 0 1 2.5 2.5v14a2.5 2.5 0 0 1-2.5 2.5H8A2.5 2.5 0 0 1 5.5 19V5A2.5 2.5 0 0 1 8 2.5ZM10.5 18.5h3",
  globe: "M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0ZM2 12h20M12 2c-5.5 5-5.5 15 0 20 5.5-5 5.5-15 0-20Z",
  close: "m6 6 12 12M18 6 6 18", arrow: "M6 18 18 6M6 6h12v12",
  send: "M12 20V4M5 11l7-7 7 7", reset: "M4 10a8.5 8.5 0 1 1 1 7M4 4v6h6",
  lock: "M7 10V7a5 5 0 1 1 10 0v3M6 10h12a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2Zm6 4v3",
  chat: "M21 11.5c0 5-4 9-9.5 9-1.5 0-2.9-.3-4.2-.8L3 21l1.3-4.4A9 9 0 0 1 3 11.5c0-5 4-9 9-9s9 4 9 9ZM8 12h.1m3.9 0h.1m3.9 0h.1",
};
function Icon({ id }: { id: keyof typeof icons }) {
  return <svg aria-hidden viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" strokeWidth="1.9" strokeLinecap="round" strokeLinejoin="round"><path d={icons[id]} /></svg>;
}
const topics = ["wave", "download", "phone", "globe"] as const;
type Topic = typeof topics[number] | "mic" | "confirm" | "greet" | "unknown";
type Turn = { question: string; topic: Topic };

// Only match known FAQ topics on the device. There is no chat service or message storage.
function match(text: string): Topic {
  const q = text.trim().toLowerCase();
  if (/татаж|татах|татъя|татна|татвал|download|release|install|tatah|tatna|tataj|store|хэзээ гар|hezee gar|when (?:will|can).*available/.test(q)) return "download";
  if (/микрофон|чагна|microphone|\bmic\b|listen|mikrofon/.test(q)) return "mic";
  if (/монгол|англи|хэлээр|хэлийг|хэл |холь|холи|language|mongol|english|mix|holi[jh]|\bhel\b/.test(q)) return "globe";
  if (/батал|илгэ|send|confirm|insert|ilgeeh/.test(q)) return "confirm";
  if (/iphone|android|утас|андрой|айфон|utas|keyboard|\bios\b/.test(q)) return "phone";
  if (/^(хэзээ|hezee|when)[?! .]*$/.test(q)) return "download";
  if (/яаж|хэрхэн|юу вэ|ажилла|how (does|do i)|what is|zev voice гэж|yaj|herhen|yu ve|yu we/.test(q)) return "wave";
  if (/^(сайн|sain|hello|hi\b|hey\b|snu|сну)/.test(q)) return "greet";
  return "unknown";
}

export default function TemugeChat() {
  const { lang, t } = useLang();
  const { releases } = useBackend();
  const c = copy[lang];
  const faq = t.faq.items;
  const answers: Record<Topic, string> = {
    wave: faq[0][1], download: releases.android || releases.ios ? t.faq.getNow : faq[5][1],
    phone: c.devices, globe: faq[1][1], confirm: faq[2][1], mic: faq[3][1],
    greet: c.greet, unknown: c.unknown,
  };
  const dialog = useRef<HTMLDialogElement>(null);
  const feed = useRef<HTMLDivElement>(null);
  const [open, setOpen] = useState(false);
  const [turns, setTurns] = useState<Turn[]>([]);
  const [draft, setDraft] = useState("");
  const [more, setMore] = useState(false);
  const fresh = !turns.length;

  useEffect(() => {
    if (!open) return;
    const panel = dialog.current!;
    const viewport = window.visualViewport;
    const fit = () => {
      const h = viewport?.height ?? window.innerHeight;
      panel.style.setProperty("--available", h + "px");
      panel.style.setProperty("--keyboard", Math.max(0, window.innerHeight - h - (viewport?.offsetTop ?? 0)) + "px");
      panel.toggleAttribute("data-short", h < 575);
    };
    fit();
    viewport?.addEventListener("resize", fit);
    viewport?.addEventListener("scroll", fit);
    live.lenis?.stop();
    panel.showModal();
    return () => {
      viewport?.removeEventListener("resize", fit);
      viewport?.removeEventListener("scroll", fit);
      live.lenis?.start();
    };
  }, [open]);

  useEffect(() => {
    if (!open) return;
    const list = feed.current!;
    const scroll = () => {
      const last = list.querySelector<HTMLElement>(".tc-turn:last-child .tc-reply");
      if (!last) { list.scrollTop = 0; return; }
      // Keep the reply in view even when suggestions take up most of a small screen.
      const top = last.getBoundingClientRect().top - list.getBoundingClientRect().top + list.scrollTop;
      list.scrollTop = Math.min(list.scrollHeight, Math.max(0, top - 16));
    };
    scroll();
    const observer = new ResizeObserver(scroll);
    observer.observe(list);
    return () => observer.disconnect();
  }, [open, turns, more, fresh]);

  function ask(question: string, topic: Topic) {
    if (!question) return;
    setTurns(previous => [...previous, { question, topic }]);
    setMore(topic === "unknown" || topic === "greet");
    setDraft("");
  }

  return (
    <>
      <button className="tc-launch" aria-haspopup="dialog" aria-controls="temuge-chat" aria-expanded={open} aria-label={c.open} onClick={() => setOpen(true)}>
        <span className="tc-friend" aria-hidden />
        <strong>Temuge</strong><span className="tc-badge"><Icon id="chat" /></span>
      </button>
      <dialog id="temuge-chat" className="tc" ref={dialog} aria-label={c.open} data-lenis-prevent
        onClose={() => setOpen(false)} onClick={e => { if (e.target === e.currentTarget) dialog.current?.close(); }}>
        {open && <div className="tc-inner" data-first={fresh}>
          <div className="tc-sky">
            <div className="tc-bar">
              {fresh ? <div className="tc-logo" aria-label="Zev Voice"><Mark /><Wordmark /></div> :
                <div className="tc-contact"><span className="tc-avatar" /><div><strong>Temuge</strong><small>Zev Voice · {c.help}</small></div></div>}
              {!fresh && <button type="button" aria-label={c.reset} title={c.reset} onClick={() => { setTurns([]); setDraft(""); setMore(false); }}><Icon id="reset" /></button>}
              <button type="button" aria-label={c.close} onClick={() => dialog.current?.close()}><Icon id="close" /></button>
            </div>
            {fresh && <>
              <div className="tc-welcome"><b>{c.hello}</b><span>{c.name}</span></div>
              <span className="tc-mascot" aria-hidden><i /><i /></span>
            </>}
          </div>
          <div className="tc-feed" ref={feed}>
            <div role="log" aria-label="Temuge" aria-live="polite" aria-relevant="additions">
              <div className="tc-reply"><span className="tc-avatar" /><p>{c.prompt}</p></div>
              {turns.map(({ question, topic }, i) => (
                <div key={i} className="tc-turn">
                  <p className="tc-me">{question}</p>
                  <div className="tc-reply"><span className="tc-avatar" /><p>{answers[topic]}</p></div>
                </div>
              ))}
            </div>
            {fresh || more ? <div className="tc-list">
              {topics.map((topic,i) => <button key={topic} type="button" onClick={() => ask(c.topics[i],topic)}>
                <span><Icon id={topic} /></span>{c.topics[i]}<Icon id="arrow" />
              </button>)}
            </div> : <button className="tc-more" type="button" onClick={() => setMore(true)}>{c.more}<Icon id="chat" /></button>}
          </div>
          <div className="tc-bottom">
            <form onSubmit={e => { e.preventDefault(); ask(draft.trim(),match(draft)); }}>
              <input aria-label={c.input} placeholder={c.input} value={draft} maxLength={400} autoComplete="off" spellCheck={false} onChange={e => setDraft(e.target.value)} />
              <button type="submit" disabled={!draft.trim()} aria-label={c.send}><Icon id="send" /></button>
            </form>
            <small><Icon id="lock" />{c.note}</small>
          </div>
        </div>}
      </dialog>
    </>
  );
}
