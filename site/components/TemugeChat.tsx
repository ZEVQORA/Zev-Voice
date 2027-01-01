"use client";

import { useCallback, useEffect, useLayoutEffect, useRef, useState } from "react";
import { useLang } from "@/lib/i18n";
import { useBackend } from "@/lib/backend";
import { isReduced, live } from "@/lib/motion";
import { fill } from "@/lib/price";
import { Mark, Wordmark } from "./Logo";
import Temuge, { type Pose } from "./Temuge";
import "./temuge-chat.css";

const copy = {
  mn: {
    open: "Temuge-ээс асуух", close: "Чат хаах", help: "Тусламж", hello: "Сайн уу!", name: "Би Temuge.",
    prompt: "Zev Voice-ийн талаар юу мэдмээр байна?", input: "Асуултаа бичээрэй…", send: "Илгээх",
    note: "AI хариулж, андуурч болно. Хувийн зүйл бүү бичээрэй", more: "Бусад асуулт", reset: "Чат шинээр эхлэх",
    topics: ["Zev Voice яаж ажилладаг вэ?", "Хэзээ татаж болох вэ?", "Android, iPhone хоёрын ялгаа юу вэ?", "Хоёр хэлээр хольж ярьж болох уу?"],
    devices: ["Android дээр гарынхаа микрофоныг дараад ярихад бичвэр талбарт шууд орно. Нэг товчоор буцааж болно.", "iPhone дээр ч мөн адил, гарнаасаа шууд ярина. App Store-д хараахан байхгүй тул файлыг нь татаад компьютераар суулгана."],
    computer: ["Ctrl+Alt+Z дараад ярина, дахин дарахад бичвэр курсор дээр орно. Mac дээр ⌃⌥Z.", "Windows анхааруулбал «More info», «Run anyway». Mac дээр эхний удаа Тохиргоо, Privacy & Security, «Open Anyway» дарна."],
    account: "Имэйл, нууц үгээрээ бүртгүүлээд, имэйлд очсон холбоосоор баталгаажуулна. Захидал ирээгүй бол спам хавтсаа шалгаарай. Нууц үгээ мартсан бол апп дотроос сэргээнэ.",
    offline: "Болно. Апп дотор «Гар» → «Яриа таних горим» дотроос хэлээ нэг удаа татна. Дараа нь интернэтгүй үед төхөөрөмж өөрөө таньж бичнэ. Гараар шивэхэд интернэт огт хэрэггүй.",
    undo: "«Устгах» дарахад сая орсон бичвэр буцаж гарна. Юу ч автоматаар илгээгдэхгүй.",
    team: "Zev Voice-ийг ZEVQORA стартап хийдэг: Монголын гурван найз. Асуух зүйлээ info@zev-voice.xyz руу бичээрэй.",
    unknown: "Үүнд би сайн хариулж чадахгүй нь. Доорх сэдвүүдээс сонгох юм уу, info@zev-voice.xyz руу бичээрэй.",
    greet: "Сайн уу! Би Temuge. Zev Voice-ийн талаар асуугаарай.",
    peek: "Асуух зүйл байна уу?",
  },
  en: {
    open: "Ask Temuge", close: "Close chat", help: "Support", hello: "Hello!", name: "I’m Temuge.",
    prompt: "What would you like to know about Zev Voice?", input: "Ask a question…", send: "Send",
    note: "AI may answer, and can be wrong. Keep it impersonal", more: "More questions", reset: "Start a new chat",
    topics: ["How does Zev Voice work?", "When can I download it?", "How do Android and iPhone differ?", "Can I mix two languages?"],
    devices: ["On Android, press the microphone on the keyboard and speak: the text goes straight into the field, and one button takes it back.", "The iPhone works the same way, right in the keyboard. It is not in the App Store yet, so you install the file with a computer."],
    computer: ["Press Ctrl+Alt+Z, speak, press it again, and the text lands at your cursor. On a Mac it is ⌃⌥Z.", "If Windows warns you, choose More info, then Run anyway. On a Mac, the first time, open Settings, Privacy & Security, Open Anyway."],
    account: "Sign up with an email and a password, then confirm with the link we email you. If it has not arrived, look in spam. You can reset a forgotten password in the app.",
    offline: "Yes. In the app open “Гар” → “Яриа таних горим” and download your language once. Without the internet the device then writes what you say by itself. Typing never needs the internet.",
    undo: "Press Remove and the text that just went in comes back out. Nothing is ever sent by itself.",
    team: "Zev Voice is made by ZEVQORA, a startup of three friends from Mongolia. Write to us at info@zev-voice.xyz.",
    unknown: "I can’t answer that one well. Pick a topic below, or write to info@zev-voice.xyz.",
    greet: "Hi! I’m Temuge. What would you like to know about Zev Voice?",
    peek: "Got a question?",
  },
};

/* One hand-drawn set: a round 1.8 line, with a soft tint behind the part that matters. */
const icons = {
  wave: ["", "M3 9.800v4.400M7 6v12M11 9v6M15.500 7.500H21M15.500 12H21M15.500 16.500h3"],
  download: ["M3.500 14.500h17V17a4 4 0 0 1-4 4h-9a4 4 0 0 1-4-4z", "M12 3v10.500M7.800 9.600 12 13.800l4.200-4.200M3.500 15v2a4 4 0 0 0 4 4h9a4 4 0 0 0 4-4v-2"],
  phone: ["M11.500 6.500h6.500a2.500 2.500 0 0 1 2.500 2.500v10a2.500 2.500 0 0 1-2.500 2.500h-6.500z", "M6 2.500h5.500A2.500 2.500 0 0 1 14 5v10.500a2.500 2.500 0 0 1-2.500 2.500H6a2.500 2.500 0 0 1-2.500-2.500V5A2.500 2.500 0 0 1 6 2.500ZM8 15h1.500M17 6.500h1A2.500 2.500 0 0 1 20.500 9v10a2.500 2.500 0 0 1-2.500 2.500h-5a2.500 2.500 0 0 1-2-1"],
  globe: ["M12.500 9.500h5A3.500 3.500 0 0 1 21 13v3a3.500 3.500 0 0 1-1.500 2.900V21.500l-3-2h-4A3.500 3.500 0 0 1 9 16v-3a3.500 3.500 0 0 1 3.500-3.500Z", "M6 15.500l-2 1.300v-3A4 4 0 0 1 2.800 11V7A4 4 0 0 1 6.800 3h6.400a4 4 0 0 1 3.900 3M12.500 9.500h5A3.500 3.500 0 0 1 21 13v3a3.500 3.500 0 0 1-1.500 2.900V21.500l-3-2h-4A3.500 3.500 0 0 1 9 16v-3a3.500 3.500 0 0 1 3.500-3.500Z"],
  close: ["", "m7 7 10 10M17 7 7 17"],
  send: ["", "M12 19V5.500M6 11l6-6 6 6"],
  reset: ["", "M4.500 9.500a8 8 0 1 1-.3 4.500M4 4.500v5h5"],
  lock: ["M6.500 10.500h11a2 2 0 0 1 2 2V18a3 3 0 0 1-3 3h-9a3 3 0 0 1-3-3v-5.500a2 2 0 0 1 2-2Z", "M8 10.500V7.300a4 4 0 0 1 8 0v3.200M6.500 10.500h11a2 2 0 0 1 2 2V18a3 3 0 0 1-3 3h-9a3 3 0 0 1-3-3v-5.500a2 2 0 0 1 2-2Z"],
  more: ["", "M6 12h.01M12 12h.01M18 12h.01"],
} as const;
function Icon({ id }: { id: keyof typeof icons }) {
  const [tint, line] = icons[id];
  return (
    <svg aria-hidden className={`tc-i tc-i-${id}`} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round">
      {tint && <path d={tint} fill="currentColor" stroke="none" opacity=".2" />}<path d={line} />
    </svg>
  );
}
/** A speech bubble that carries the three bars of the Zev mark. */
const ChatGlyph = () => (
  <svg className="tl-glyph" viewBox="0 0 34 32" aria-hidden>
    <path d="M17 1.500c8.300 0 15 5.700 15 13s-6.700 13-15 13c-1.700 0-3.400-.2-4.900-.7-1.900 1.500-4.400 2.600-7.200 2.900-.8.100-1.200-.8-.7-1.400 1-1.200 1.600-2.600 1.800-4.100C3.500 21.900 2 18.400 2 14.500c0-7.300 6.700-13 15-13Z" fill="#fff" />
    <path d="M11 13v3.500" /><path d="M17 9.500v10" /><path d="M23 12v5" />
  </svg>
);
/** The same little portrait everywhere; the pose follows what is being said. */
function Face({ pose }: { pose: Exclude<Pose, "wink"> }) {
  return <span className="tc-face" data-pose={pose} aria-hidden><i /><i /><i /></span>;
}
const topics = ["wave", "download", "phone", "globe"] as const;
type Topic = typeof topics[number] | "mic" | "confirm" | "greet" | "price" | "privacy" | "iphone" | "computer" | "account" | "offline" | "undo" | "team" | "unknown";
/** `said` is the AI's answer as it arrives; without it the turn shows our own answer to `topic`. */
type Turn = { question: string; topic: Topic; at: number; said?: string };

// Our own answers: at once, free, and always there when the AI is not.
function match(text: string): Topic {
  const q = text.trim().toLowerCase();
  if (/үнэ|төлбөр|хэд вэ|plus|\bpro\b|free|price|cost|pay|une(?:tei|gui)?\b|tolbor|hed ve/.test(q)) return "price";
  if (/нууц(?!\s*үг)|хадгал|хаашаа|аюулгүй|privacy|private|safe|store|secure|hadgal|nuuts(?!\s*ug)|hashaa/.test(q)) return "privacy";
  if (/нэвтр|бүртг|нууц\s*үг|имэйл|мэйл|баталгаажуул|password|sign|log ?in|account|email|nevtr|burtg|nuuts\s*ug|mail/.test(q)) return "account";
  if (/интернэт|оффлайн|offline|internet|сүлжээ/.test(q)) return "offline";
  if (/устга|буцаа|undo|remove|delete|ustga|butsaa/.test(q)) return "undo";
  if (/хэн (?:хий|бүт)|баг|үүсгэн|zevqora|founder|team|who made|hen hii/.test(q)) return "team";
  if (/iphone|айфон|\bios\b|ipad|aifon/.test(q)) return "iphone";
  if (/windows|linux|\bmac|макбук|компьютер|computer|laptop|kompyuter|ctrl/.test(q)) return "computer";
  if (/татаж|татах|татъя|татна|татвал|download|release|install|tatah|tatna|tataj|хэзээ гар|hezee gar|when (?:will|can).*available/.test(q)) return "download";
  if (/микрофон|чагна|microphone|\bmic\b|listen|mikrofon/.test(q)) return "mic";
  if (/монгол|англи|хэлээр|хэлийг|хэл |холь|холи|language|mongol|english|mix|holi[jh]|\bhel\b/.test(q)) return "globe";
  if (/илгэ|send|confirm|insert|ilgeeh/.test(q)) return "confirm";
  if (/iphone|android|утас|андрой|айфон|utas|keyboard|\bios\b/.test(q)) return "phone";
  if (/^(хэзээ|hezee|when)[?! .]*$/.test(q)) return "download";
  if (/яаж|хэрхэн|юу вэ|ажилла|how (does|do i)|what is|zev voice гэж|yaj|herhen|yu ve|yu we/.test(q)) return "wave";
  if (/^(сайн|sain|hello|hi\b|hey\b|snu|сну)/.test(q)) return "greet";
  return "unknown";
}

/** Text that wraps leaves its bubble too wide; pull the edge back to the longest line. */
function hug(el: HTMLElement | null) {
  if (!el) return;
  el.style.width = "";
  const range = document.createRange();
  range.selectNodeContents(el);
  const box = el.getBoundingClientRect().width, text = range.getBoundingClientRect().width;
  if (!box || !text) return; // not on screen yet: its natural width is right until it can be measured
  const css = getComputedStyle(el);
  el.style.width = Math.ceil(text * el.offsetWidth / box + // it may be mid-animation
    parseFloat(css.paddingLeft) + parseFloat(css.paddingRight)) + 1 + "px";
}
/** Fetch the welcome picture before it is asked for, so Temuge is there when the chat opens. */
let warmed = false;
function warm() {
  if (warmed) return;
  warmed = true;
  for (const name of ["steppe-far-1800", "steppe-mid-1800", "temuge-happy-1040", "temuge-think-360"]) new Image().src = `/art/${name}.webp`;
}
const SIDE = "(orientation: landscape) and (max-height: 500px) and (min-width: 560px)";
const SHEET = "(max-width: 520px) and (min-height: 501px), (max-width: 559px)";
const BEAT = 720; // Temuge takes a breath before a preset answer appears

export default function TemugeChat() {
  const { lang, t } = useLang();
  const { releases } = useBackend();
  const c = copy[lang];
  const q = t.faq.q;
  const answers: Record<Topic, string | string[]> = {
    wave: q.what[1], download: releases.android || releases.ios ? t.faq.getNow : q.when[1],
    phone: c.devices, globe: q.mix[1], confirm: q.send[1], mic: q.mic[1],
    greet: c.greet, unknown: c.unknown, price: fill(q.cost[1], t), privacy: q.voice[1], iphone: q.iphone[1],
    computer: c.computer, account: c.account, offline: c.offline, undo: c.undo, team: c.team,
  };
  const dialog = useRef<HTMLDialogElement>(null);
  const feed = useRef<HTMLDivElement>(null);
  const field = useRef<HTMLTextAreaElement>(null);
  const [open, setOpen] = useState(false);
  const [turns, setTurns] = useState<Turn[]>([]);
  const [draft, setDraft] = useState("");
  const [more, setMore] = useState(false);
  const [thinking, setThinking] = useState(false);
  const [short, setShort] = useState(false); // little height left, usually because of a keyboard
  const [side, setSide] = useState(false); // a phone on its side
  const [settled, setSettled] = useState(false); // the large Temuge has finished stepping aside
  const beat = useRef(0);
  const asking = useRef<AbortController | null>(null);
  const fresh = !turns.length;
  const hello = fresh && (side || !short); // show the welcome world
  const big = side || hello;

  const shut = useCallback(() => {
    const panel = dialog.current;
    if (!panel?.open || panel.dataset.closing !== undefined) return;
    if (isReduced()) return panel.close();
    panel.dataset.closing = "";
    window.setTimeout(() => panel.close(), 210);
  }, []);

  useEffect(() => {
    if (!open) return;
    const panel = dialog.current!;
    const viewport = window.visualViewport;
    const wide = matchMedia(SIDE);
    const fit = () => {
      const h = viewport?.height ?? window.innerHeight;
      const keyboard = Math.max(0, window.innerHeight - h - (viewport?.offsetTop ?? 0));
      panel.style.setProperty("--available", h + "px");
      panel.style.setProperty("--keyboard", keyboard + "px");
      panel.toggleAttribute("data-keyboard", keyboard > 60);
      setSide(wide.matches);
      setShort(h < 500 || keyboard > 60);
    };
    fit();
    viewport?.addEventListener("resize", fit);
    viewport?.addEventListener("scroll", fit);
    wide.addEventListener("change", fit);
    live.lenis?.stop();
    delete panel.dataset.closing;
    panel.style.removeProperty("--drag");
    panel.showModal();
    // With a mouse there is no on-screen keyboard to raise, so typing can start at once.
    if (matchMedia("(hover: hover) and (pointer: fine)").matches) field.current?.focus({ preventScroll: true });
    return () => {
      viewport?.removeEventListener("resize", fit);
      viewport?.removeEventListener("scroll", fit);
      wide.removeEventListener("change", fit);
      live.lenis?.start();
    };
  }, [open]);

  useEffect(() => {
    if (big) { setSettled(false); return; }
    const id = window.setTimeout(() => setSettled(true), 520);
    return () => clearTimeout(id);
  }, [big]);

  // The composer grows with the text; CSS caps the height.
  useLayoutEffect(() => {
    const el = field.current;
    if (!el) return;
    el.style.height = "0";
    el.style.height = el.scrollHeight + "px";
  }, [draft, open, side, short]);

  useEffect(() => {
    if (!open) return;
    const list = feed.current!;
    const place = (behavior: ScrollBehavior) => {
      const turn = list.querySelector<HTMLElement>(".tc-turn:last-child");
      if (!turn) { list.scrollTop = 0; return; }
      const pad = 18, at = (n: HTMLElement) => n.getBoundingClientRect().top - list.getBoundingClientRect().top + list.scrollTop;
      const reply = turn.querySelector<HTMLElement>(".tc-reply")!;
      // Show the end of the chat, unless that would push the question or the start of the reply out of view.
      const start = reply.offsetHeight + turn.querySelector<HTMLElement>(".tc-me")!.offsetHeight > list.clientHeight - 60 ? reply : turn;
      list.scrollTo({ top: Math.max(0, Math.min(list.scrollHeight - list.clientHeight, at(start) - pad)), behavior });
    };
    // Bubbles are drawn before the dialog is shown, and their room changes with the screen: fit them again.
    const fit = () => list.querySelectorAll<HTMLElement>(".tc-me, .tc-reply p").forEach(hug);
    fit();
    place(isReduced() ? "auto" : "smooth");
    let first = true;
    const observer = new ResizeObserver(() => { if (first) first = false; else { fit(); place("auto"); } });
    observer.observe(list);
    document.fonts.addEventListener("loadingdone", fit);
    return () => { observer.disconnect(); document.fonts.removeEventListener("loadingdone", fit); };
  }, [open, turns, more, thinking]);

  useEffect(() => () => { clearTimeout(beat.current); asking.current?.abort(); }, []);
  useEffect(() => { const on = () => setOpen(true); addEventListener("temuge:open", on); return () => removeEventListener("temuge:open", on); }, []); // asked for from the page
  useEffect(() => { const id = window.setTimeout(warm, 4000); return () => clearTimeout(id); }, []); // after the page's own artwork

  function ask(question: string, topic: Topic, typed = false) {
    if (!question) return;
    setTurns(previous => [...previous, { question, topic, at: Date.now() }]);
    setMore(topic === "unknown" || topic === "greet");
    if (typed) setDraft("");
    else feed.current?.focus({ preventScroll: true }); // the tapped suggestion is about to leave
    clearTimeout(beat.current);
    asking.current?.abort();
    if (typed) return void think(question, topic);
    if (isReduced()) return;
    setThinking(true);
    beat.current = window.setTimeout(() => setThinking(false), BEAT);
  }
  /** A typed question goes to the AI. If it cannot answer, ours is shown instead, and nobody sees an error. */
  async function think(question: string, topic: Topic) {
    const stop = asking.current = new AbortController();
    const late = window.setTimeout(() => stop.abort(), 9000); // for the first words only
    const mine = (said?: string) => setTurns(all => all.map((turn, i) => i === all.length - 1 ? { ...turn, said } : turn));
    const before = turns.slice(-3).flatMap(turn => [turn.question.slice(0, 400), (turn.said ?? [answers[turn.topic]].flat().join(" ")).slice(0, 900)]);
    setThinking(true);
    let said = "";
    try {
      const reply = await fetch("/api/temuge", { method: "POST", signal: stop.signal, headers: { "Content-Type": "application/json" }, body: JSON.stringify({ turns: [...before, question] }) });
      if (reply.status !== 200 || !reply.body) throw new Error("no answer");
      const words = reply.body.pipeThrough(new TextDecoderStream()).getReader();
      for (;;) {
        const { done, value } = await words.read();
        if (done) break;
        clearTimeout(late);
        said += value;
        if (said.trim()) { mine(said.trim()); setThinking(false); }
      }
      if (!said.trim()) throw new Error("empty");
      setMore(false);
    } catch {
      if (asking.current !== stop) return; // another question took over
      mine(undefined);
      setMore(topic === "unknown" || topic === "greet");
    } finally {
      clearTimeout(late);
      if (asking.current === stop) setThinking(false);
    }
  }
  function restart() {
    clearTimeout(beat.current);
    asking.current?.abort(); asking.current = null;
    setThinking(false); setTurns([]); setDraft(""); setMore(false);
    field.current?.focus({ preventScroll: true });
  }

  // On the phone sheet, a swipe down on the sky puts the chat away.
  function drag(e: React.PointerEvent<HTMLDivElement>) {
    if (e.pointerType === "mouse" || (e.target as Element).closest("button") || !matchMedia(SHEET).matches) return;
    const el = e.currentTarget, panel = dialog.current!, y0 = e.clientY, t0 = e.timeStamp;
    let dy = 0;
    el.setPointerCapture(e.pointerId);
    panel.dataset.drag = "";
    const move = (m: PointerEvent) => { dy = Math.max(0, m.clientY - y0); panel.style.setProperty("--drag", dy + "px"); };
    const end = (m: PointerEvent) => {
      el.removeEventListener("pointermove", move);
      el.removeEventListener("pointerup", end);
      el.removeEventListener("pointercancel", end);
      delete panel.dataset.drag;
      const flick = dy > 36 && dy / Math.max(1, m.timeStamp - t0) > 0.55;
      if (m.type === "pointerup" && (dy > 130 || flick)) shut();
      else panel.style.setProperty("--drag", "0px");
    };
    el.addEventListener("pointermove", move);
    el.addEventListener("pointerup", end);
    el.addEventListener("pointercancel", end);
  }

  const pose: Exclude<Pose, "wink"> = thinking ? "think" : draft.trim() ? "listen" : turns.at(-1)?.topic === "unknown" && !turns.at(-1)?.said ? "think" : "happy";
  const face = (topic: Topic) => topic === "unknown" ? "think" : topic === "greet" || topic === "download" ? "happy" : "listen";
  const clock = (at: number) => new Date(at).toLocaleTimeString(lang === "mn" ? "en-GB" : "en-US", { hour: "numeric", minute: "2-digit" });
  const asked = new Set(turns.map(turn => turn.topic));
  const left = topics.filter(topic => !asked.has(topic));
  const offers = fresh || more ? topics : left.slice(0, 2);
  const ready = !!draft.trim();

  return (
    <>
      <button type="button" className="tc-launch" data-count="chat" aria-haspopup="dialog" aria-controls="temuge-chat" aria-expanded={open} aria-label={c.open}
        onPointerEnter={warm} onFocus={warm} onClick={() => setOpen(true)}>
        <span className="tl-say" aria-hidden><b>{c.hello}</b> {c.peek}</span>
        <span className="tl-orb" aria-hidden />
        <span className="tl-friend" aria-hidden><i /><i /></span>
        <span className="tl-cup" aria-hidden />
        <span className="tl-chat" aria-hidden><ChatGlyph /></span>
      </button>
      <dialog id="temuge-chat" className="tc" ref={dialog} aria-label={c.open} data-lenis-prevent
        data-view={hello ? "hello" : "talk"} data-side={side ? "" : undefined}
        onCancel={e => { e.preventDefault(); shut(); }} onClose={() => { delete dialog.current?.dataset.closing; setOpen(false); }}
        onClick={e => { if (e.target === e.currentTarget) shut(); }}>
        {open && <>
          <div className="tc-inner">
            <div className="tc-world" aria-hidden><i className="tc-sun" /><i className="tc-far" /><i className="tc-mid" /><i className="tc-mist" /></div>
            <div className="tc-top" onPointerDown={drag}>
              <div className="tc-bar">
                {hello ? <div className="tc-logo" role="img" aria-label="Zev Voice"><Mark /><Wordmark /></div> :
                  <div className="tc-contact"><strong>Temuge</strong><small><span>Zev Voice · </span>{c.help}</small></div>}
                {!fresh && <button type="button" aria-label={c.reset} title={c.reset} onClick={restart}><Icon id="reset" /></button>}
                <button type="button" aria-label={c.close} onClick={shut}><Icon id="close" /></button>
              </div>
              {hello && <div className="tc-hello"><h2><span>{c.hello}</span> <span>{c.name}</span></h2><p>{c.prompt}</p></div>}
            </div>
            <div className="tc-feed" ref={feed} tabIndex={-1}>
              <div className="tc-log" role="log" aria-label="Temuge" aria-live="polite" aria-relevant="additions">
                {turns.map(({ question, topic, at, said }, i) => {
                  const waiting = thinking && i === turns.length - 1;
                  const lines = said ? said.split(/\n+/) : [answers[topic]].flat();
                  return (
                    <div key={i} className="tc-turn">
                      {(!i || at - turns[i - 1].at > 3e5) && <time className="tc-time" dateTime={new Date(at).toISOString()}>{clock(at)}</time>}
                      <p className="tc-me" ref={hug}>{question}</p>
                      <div className="tc-reply" data-waiting={waiting ? "" : undefined}>
                        <Face pose={waiting ? "think" : said ? "happy" : face(topic)} />
                        <div>{waiting ? <span className="tc-dots" aria-hidden><i /><i /><i /></span> : lines.map((line, n) => <p key={n} ref={hug}>{line}</p>)}</div>
                      </div>
                    </div>
                  );
                })}
              </div>
              {!thinking && <div className="tc-offers" key={turns.length + (more ? "+" : "")}>
                {offers.map(topic => (
                  <button key={topic} type="button" onClick={() => ask(c.topics[topics.indexOf(topic)], topic)}>
                    <Icon id={topic} /><span>{c.topics[topics.indexOf(topic)]}</span>
                  </button>
                ))}
                {!fresh && !more && left.length !== 1 && left.length !== 2 &&
                  <button type="button" className="tc-more" onClick={() => setMore(true)}><span>{c.more}</span><Icon id="more" /></button>}
              </div>}
            </div>
            <div className="tc-bottom">
              <form data-ready={ready ? "" : undefined} onSubmit={e => { e.preventDefault(); ask(draft.trim(), match(draft), true); }}
                onPointerDown={e => { if (e.target === e.currentTarget) { e.preventDefault(); field.current?.focus(); } }}>
                <textarea ref={field} rows={1} aria-label={c.input} placeholder={c.input} value={draft} maxLength={400} autoComplete="off" spellCheck={false} enterKeyHint="send"
                  onChange={e => setDraft(e.target.value)}
                  onKeyDown={e => { if (e.key === "Enter" && !e.shiftKey && !e.nativeEvent.isComposing) { e.preventDefault(); e.currentTarget.form!.requestSubmit(); } }} />
                <button type="submit" disabled={!ready} aria-label={c.send} onPointerDown={e => e.preventDefault()}><Icon id="send" /></button>
              </form>
              <small><Icon id="lock" />{c.note}</small>
            </div>
          </div>
          {/* Temuge stands in front of the panel, not inside it. */}
          {(big || !settled) && <div className="tc-mascot" data-away={big ? undefined : ""} aria-hidden>
            <Temuge pose={pose} alt="" eager dense preload={["listen", "think"]} /><i /><i />
          </div>}
          {!big && <div className="tc-mini" aria-hidden><Face pose={pose} /></div>}
        </>}
      </dialog>
    </>
  );
}
