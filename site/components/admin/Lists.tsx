"use client";
import { useCallback, useEffect, useRef, useState } from "react";
import type { Listed } from "@/lib/people";
import { SITE } from "@/lib/site";
import { WANTED } from "@/lib/test";
import { n } from "./Admin";
import { ago, Again, BAD, Card, dayAt, OUT, server, useAsk, type Props } from "./Manage";

/**
 * Who waits for the opening and who tests on Android, and an email to them. Nothing goes by itself: an admin writes it, sees
 * it first and confirms. Our server marks everybody before their email leaves, so nobody gets it twice (app/waitlist.py).
 */
type Of = "waitlist" | "testers";
const WAIT = "https://waitlist.zev-voice.xyz", TEST = SITE + "/test";
const FIRST: Record<Of, [string, string]> = {
  waitlist: ["Zev Voice нээгдлээ", "Сайн байна уу?\n\nТаны хүлээсэн Zev Voice нээгдлээ. Та хамгийн эхний хэрэглэгчдийн нэг.\n\n1. Доорх товчоор татна: Android, Windows, Mac, Linux.\n2. Бүртгүүлээд имэйлээ баталгаажуулна.\n3. Микрофон дээр дараад монголоор ярина. Бичвэр тань бэлэн гарна.\n\nЭхлэхэд үнэгүй. iPhone хувилбарыг App Store-д гаргахаар бэлтгэж байна.\n\nАлдаа гарвал, санаа байвал энэ захидалд хариулаарай."],
  testers: ["Туршилтын мэдээ: өнөөдөр", "Сайн байна уу?\n\nӨнөөдөр:\n- \n\nТанаас хүсэх зүйл: аппаа нээгээд нэг удаа ярьж үзээрэй. Болохгүй зүйл байвал энэ захидалд хариулаарай."],
};
const at = (s: string) => dayAt(Date.parse(s) / 1000);

const AN_HOUR = 15; // as app/waitlist.py
const clock = (ms: number) => new Date(ms).toLocaleTimeString("en-GB", { hour: "2-digit", minute: "2-digit" });
type Mine = Props & { /** A sign-in that is good for another while, when this page still has it. */ fresh: () => Promise<string | null> };

export default function Lists(props: Mine) {
  const [of, setOf] = useState<Of>("waitlist");
  return (
    <main className="ad-main">
      <div className="ad-pick" role="group" aria-label="Жагсаалт" style={{ width: "fit-content", marginBottom: 18 }}>
        {([["waitlist", "Хүлээлгийн жагсаалт"], ["testers", "Android тест"]] as const).map(([id, name]) => <button key={id} type="button" aria-pressed={id === of} onClick={() => setOf(id)}>{name}</button>)}
      </div>
      <List key={of} of={of} {...props} />
    </main>
  );
}

function List({ of, fresh, ...props }: Mine & { of: Of }) {
  const here = useRef(true);
  useEffect(() => { here.current = true; return () => { here.current = false; }; }, []);
  const ask = useAsk(props), wait = of === "waitlist";
  const [s, setS] = useState<{ people: Listed[]; all: number | null } | null>(null), [busy, setBusy] = useState(true), [bad, setBad] = useState("");
  const [subject, setSubject] = useState(FIRST[of][0]), [text, setText] = useState(FIRST[of][1]), [note, setNote] = useState(""), [sending, setSending] = useState(false), [seen, setSeen] = useState("");
  const load = useCallback(async () => { setBusy(true); setBad(""); const r = await ask<{ people: Listed[]; all: number | null }>(`?what=list&of=${of}`); if (r) setS(r); else setBad(BAD); setBusy(false); }, [ask, of]);
  useEffect(() => { void load(); }, [load]);
  const people = s?.people ?? [], told = (p: Listed) => (wait ? p.notified_utc : p.mailed_utc), today = Math.floor((Date.now() + 288e5) / 864e5);
  const languages = wait ? (["mn", "en"] as const).filter((l) => people.some((p) => p.language === l && !told(p))) : (["mn"] as const);
  const [language, setLanguage] = useState<"mn" | "en">("mn"), to = languages.some((l) => l === language) ? language : languages[0] ?? "mn";
  const reach = wait ? people.filter((p) => p.language === to && !told(p)).length : s?.all ?? 0, words = JSON.stringify([subject, text, to]);
  const say = (status: number) => { if (status === 401 || status === 403) props.onLeave(OUT); else setNote(status === 429 ? "Өнөөдрийн захидлын хязгаар дууслаа. Үлдсэнийг маргааш үргэлжлүүлнэ." : status === 502 ? "Захидал явсангүй. Шуудангийн сервер нууц үгийг зөвшөөрсөнгүй: ZEV_MAIL_USER-ийн шуудан дээр шинэ App password үүсгэж ZEV_MAIL_PASSWORD-ыг солино." : status === 503 ? "Захидал явсангүй. Түр хүлээгээд дахин дарна уу. Хүлээж авсан хүнд давхар очихгүй." : BAD); };
  const slow = reach > AN_HOUR ? ` Цагт ${AN_HOUR} хүнд явна, нийт ${Math.ceil(reach / AN_HOUR)} цаг орчим. Энэ хуудсыг нээлттэй байлгаарай.` : "";
  const write = async (test: boolean) => {
    if (sending || (!test && !confirm(`«${subject.trim()}» захидал ${wait ? `${n(reach)} хүнд` : `${n(reach)} тестлэгчид`} очно.${slow} Буцаах боломжгүй. Илгээх үү?`))) return;
    setSending(true); setNote("Илгээж байна…"); let sent = 0, no = 0, tries = 0;
    while (here.current) {
      const r = await server<{ sent: number; bad: number; left: number | null; wait?: number }>((await fresh()) ?? props.token, "/v1/waitlist", { subject: subject.trim(), text: text.trim(), language: to, to: of, test });
      if (typeof r === "number") {
        // On the way: the mailbox or the internet may be back in a while. Whoever has it does not get it again.
        if (!test && sent && (r === 503 || r === 0) && tries++ < 6) { await pause(600, sent, null); continue; }
        say(r); break;
      }
      tries = 0;
      sent += r.sent; no += r.bad;
      if (test) { setSeen(words); setNote("Таны хаяг руу илгээлээ. Имэйлээ нээж хараад, болсон бол бүгдэд нь илгээнэ."); break; }
      if (r.left && r.wait) { await pause(r.wait, sent, r.left); continue; }
      if (!r.left || !(r.sent + r.bad)) { setNote(sent || no ? `${n(sent)} хүнд очлоо.${no ? ` ${n(no)} хаяг буруу байна.` : ""}` : "Энэ захидлыг бүгд аль хэдийн авсан."); break; }
      setNote(`${n(sent)} илгээлээ, ${n(r.left)} үлдлээ…`);
    }
    if (!here.current) return;
    setSending(false); if (!test) void load();
  };
  const pause = async (seconds: number, sent: number, left: number | null) => {
    const until = Date.now() + seconds * 1000;
    setNote(`${n(sent)} илгээлээ${left === null ? "" : `, ${n(left)} үлдлээ`}. ${clock(until)}-д өөрөө үргэлжилнэ. Энэ хуудсыг нээлттэй байлгаарай.`);
    while (here.current && Date.now() < until) await new Promise((go) => setTimeout(go, 1000));
  };
  const drop = async (p: Listed) => { if (confirm(`${p.email} хаягийг жагсаалтаас хасах уу?`)) { if (await ask("", { list: of, id: p.id })) await load(); else setBad(BAD); } };
  return (
    <div aria-busy={busy}>
      <div className="ad-head"><h1>{wait ? "Хүлээлгийн жагсаалт" : "Android тест"}</h1><Again on={() => void load()} busy={busy} /></div>
      <p className="ad-note"><a className="tl" href={wait ? WAIT : TEST} target="_blank" rel="noreferrer">{wait ? "Бүртгэлийн хуудсыг нээх" : "Тестлэгчийн бүртгэлийг нээх"}</a></p>
      {bad && <p className="ad-bad" role="alert">{bad}</p>}
      <div className="ad-tiles" style={{ marginTop: 18 }}>
        {wait ? <><Card name="Бүртгүүлсэн" value={s?.all == null ? "–" : n(s.all)} /><Card name="Мэдэгдэл авсан" value={s ? n(people.filter(told).length) : "–"} /><Card name="Хүлээж байгаа" value={s ? n(people.filter((p) => !told(p)).length) : "–"} /></>
          : <><Card name="Тестлэгч" value={s?.all == null ? "–" : `${n(s.all)} / ${WANTED}`} note={s?.all == null ? undefined : s.all >= WANTED ? "хүрэлцлээ" : `${WANTED - s.all} хүн дутуу`} /><Card name="Аппаа ашигласан" value={s ? n(people.filter((p) => p.last).length) : "–"} /><Card name="Өнөөдөр ашигласан" value={s ? n(people.filter((p) => p.last === today).length) : "–"} /></>}
      </div>
      <h2>Захидал бичих</h2>
      <section className="ad-card">
        <p>{wait ? "Энэ хүмүүс нээгдэхийг нь мэдэх гэж бүртгүүлсэн. Хүн бүрт нэг л удаа очих тул нээгдсэн өдрөө явуулаарай. Цагт 15 захидал явна: хуудсыг хаавал зогсоно, дахин дарахад үлдсэн хүнээс үргэлжилнэ." : "Туршилт яаж явж байгааг өдөр бүр бичиж болно. Нэг захидал хүн бүрт нэг л удаа очно. Доор нь «Тестлэгчээс гарах» холбоос өөрөө орно."}</p>
        <form className="ad-mail" onSubmit={(e) => { e.preventDefault(); void write(seen !== words); }}>
          {languages.length > 1 && <div className="ad-pick" role="group" aria-label="Хэл" style={{ width: "fit-content" }}>{languages.map((l) => <button key={l} type="button" aria-pressed={l === to} onClick={() => setLanguage(l)}>{l === "mn" ? "Монгол" : "English"}</button>)}</div>}
          <label>Гарчиг<input value={subject} onChange={(e) => setSubject(e.target.value)} minLength={3} maxLength={120} required /></label>
          <label>Бичвэр<textarea value={text} onChange={(e) => setText(e.target.value)} minLength={3} maxLength={3000} required /></label>
          <div className="ad-acts">
            {seen === words ? <><button className="ad-send" disabled={sending || !reach}>{n(reach)} хүнд илгээх</button><button type="button" className="tl" disabled={sending} onClick={() => void write(true)}>Өөртөө дахин илгээх</button></> : <button className="ad-send" disabled={sending}>Эхлээд өөртөө илгээж харах</button>}
          </div>
          <p className="ad-said" role="status">{note}</p>
        </form>
      </section>
      <h2>Хүмүүс</h2>
      {people.length ? <ul className="ad-folk">{people.map((p) => (
        <li key={p.id} className="ad-card ad-line"><span className="ad-who">{p.email}</span><span className="ad-tag">{wait ? (told(p) ? "Мэдэгдсэн" : p.language.toUpperCase()) : p.last ? `Ашигласан ${ago(p.last)}` : "Ашиглаагүй"}</span>
          <small>{at(p.joined_utc)}{p.phone && ` · ${p.phone}`}{told(p) && ` · захидал ${at(told(p)!)}`}</small><button type="button" className="tl" onClick={() => void drop(p)}>Хасах</button></li>
      ))}</ul> : <p className="ad-none">{busy ? "Уншиж байна…" : "Одоогоор хүн алга"}</p>}
    </div>
  );
}
