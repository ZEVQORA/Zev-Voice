"use client";
import { useCallback, useEffect, useState, type FormEvent } from "react";
import { most, PLAN, type Code, type Codes as State } from "@/lib/people";
import { PLANS } from "@/lib/plans";
import { n } from "./Admin";
import { Again, BAD, dayAt, useAsk, type Props } from "./Manage";

/** Promo codes and the sale for everybody. Who may do this and how much a code can give is decided by firebase/firestore.rules. */
const LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"; // without the ones that look alike
const tail = () => [...crypto.getRandomValues(new Uint8Array(6))].map((x) => LETTERS[x % LETTERS.length]).join("");
const now = () => Math.floor(Date.now() / 1000), PAID = PLANS.filter((p) => p.price);
const less = (price: number, percent: number) => Math.round((price * (100 - percent)) / 1000) * 10; // as app/codes.py
const PERCENTS = [10, 15, 20, 25, 30, 40, 50, 70, 90], SPAN = [7, 14, 30, 90, 365];
const gives = (c: Code) => (c.percent ? `${c.percent}% хямд, ${c.plan === "any" ? "Plus эсвэл Pro" : PLAN[c.plan]}` : `${PLAN[c.plan]} ${c.days} хоног үнэгүй`);
/** What it then costs, and whether somebody who speaks every minute would cost more than they pay. */
function Price({ percent, plan = "any" }: { percent: number; plan?: string }) {
  const rows = PAID.filter((p) => plan === "any" || p.id === plan), low = rows.filter((p) => less(p.price!, percent) * 0.99 < most(p.minutes));
  return <p className="ad-note">{rows.map((p) => `${p.name} ${n(less(p.price!, percent))}₮`).join(", ")}.{low.length > 0 && ` Бүх минутаа ярьсан хүн дээр алдагдалтай: ${low.map((p) => `${p.name} −${n(most(p.minutes) - less(p.price!, percent) * 0.99)}₮`).join(", ")}.`}</p>;
}
const Pick = ({ name, label, of, unit, value, on }: { name: string; label: string; of: number[]; unit: string; value: number; on?: (v: number) => void }) => (
  <label>{label}<select name={name} {...(on ? { value, onChange: (e) => on(Number(e.target.value)) } : { defaultValue: value })}>{of.map((v) => <option key={v} value={v}>{n(v)}{unit}</option>)}</select></label>
);

export default function Codes(props: Props) {
  const ask = useAsk(props), [s, setS] = useState<State | null>(null), [busy, setBusy] = useState(true), [bad, setBad] = useState("");
  const [note, setNote] = useState<{ at: "sale" | "code" | "list"; text: string } | null>(null), [word, setWord] = useState("ZEV"), [end, setEnd] = useState(""), code = word + end, [kind, setKind] = useState<"days" | "percent">("days");
  const [plan, setPlan] = useState("plus"), [percent, setPercent] = useState(20), [off, setOff] = useState(20);
  const load = useCallback(async () => { setBusy(true); setBad(""); const r = await ask<State>("?what=codes"); if (r) setS(r); else setBad(BAD); setBusy(false); }, [ask]);
  useEffect(() => { setEnd(tail()); void load(); }, [load]);
  const save = async (at: "sale" | "code" | "list", body: object, said: string) => {
    if (busy) return false; setBusy(true); setNote(null);
    const ok = await ask<true | "taken">("", body);
    setNote({ at, text: ok === "taken" ? "Ийм код аль хэдийн байна. Өөр нэр өгнө үү." : ok ? said : BAD }); setBusy(false); if (ok === true) await load(); return ok === true;
  };
  const sale = s?.sale && s.sale.percent && s.sale.until > now() ? s.sale : null;
  const start = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault(); const days = Number(new FormData(e.currentTarget).get("span"));
    if (confirm(`Plus, Pro хоёулаа бүх хүнд ${days} хоног ${off}% хямд болно. Эхлүүлэх үү?`)) void save("sale", { percent: off, until: now() + days * 86400 }, "Эхэллээ. Аппууд 1 минутын дотор шинэ үнийг харуулна.");
  };
  const make = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault(); const f = new FormData(e.currentTarget), get = (k: string) => Number(f.get(k));
    if (await save("code", { code, plan, days: kind === "days" ? get("days") : 0, percent: kind === "percent" ? percent : 0, uses: get("uses"), until: now() + get("span") * 86400 }, `${code} бэлэн. Сайтын «Миний бүртгэл» дээр оруулна.`)) setEnd(tail());
  };
  const copy = async (c: string) => { try { await navigator.clipboard.writeText(c); setNote({ at: "list", text: `${c} хуулагдлаа.` }); } catch { setNote({ at: "list", text: BAD }); } };
  const said = (at: string) => <p className="ad-said" role="status">{note?.at === at ? note.text : ""}</p>;
  const live = (c: Code) => c.until > now() && c.used < c.uses;
  return (
    <main className="ad-main" aria-busy={busy}>
      <div className="ad-head"><h1>Промо код</h1><Again on={() => void load()} busy={busy} /></div>
      {bad && <p className="ad-bad" role="alert">{bad}</p>}
      {s && <>
        {!s.selling && <p className="ad-note">Төлбөр хараахан нээгдээгүй. Үнэгүй хоног өгөх код одоо ажиллана, хямдрал төлбөр нээгдмэгц үйлчилнэ.</p>}
        <section className="ad-card" style={{ marginTop: 18 }}><h3>Шинэ код</h3>
          <div className="ad-pick ad-kind" role="group" aria-label="Юу өгөх вэ"><button type="button" aria-pressed={kind === "days"} onClick={() => { setKind("days"); if (plan === "any") setPlan("plus"); }}>Үнэгүй хоног</button><button type="button" aria-pressed={kind === "percent"} onClick={() => setKind("percent")}>Хямдрал</button></div>
          <form className="ad-form" onSubmit={make}>
            <label>Кодын эхлэл<input value={word} onChange={(e) => setWord(e.target.value.toUpperCase().replace(/[^A-Z0-9]/g, ""))} maxLength={14} title="14 хүртэл латин үсэг, тоо" autoComplete="off" autoCapitalize="characters" spellCheck={false} /></label>
            <label>Багц<select value={plan} onChange={(e) => setPlan(e.target.value)}><option value="plus">Plus</option><option value="pro">Pro</option>{kind === "percent" && <option value="any">Аль нь ч</option>}</select></label>
            {kind === "days" ? <Pick key="days" name="days" label="Үнэгүй хугацаа" of={[7, 14, 30, 60, 90, 365]} unit=" хоног" value={30} /> : <Pick key="percent" name="percent" label="Хямдрал" of={PERCENTS} unit="%" value={percent} on={setPercent} />}
            <label>Хэдэн хүн<input name="uses" type="number" min={1} max={100000} step={1} defaultValue={50} required inputMode="numeric" /></label>
            <Pick name="span" label="Код хүчинтэй" of={SPAN} unit=" хоног" value={30} />
            <button disabled={busy}>Код үүсгэх</button>
          </form>
          <p className="ad-note">Код: <b>{code}</b>. Хэн ч таахгүйн тулд сүүлийн 6 тэмдэгт санамсаргүй.</p>
          {kind === "percent" && <Price percent={percent} plan={plan} />}{said("code")}
        </section>
        <section className="ad-card" style={{ marginTop: 12 }}><h3>Бүх хүнд хямдрал</h3>
          {sale ? <><p className="ad-note"><b>{sale.percent}% хямд</b>, {dayAt(sale.until)} хүртэл.</p><Price percent={sale.percent} />
            <div className="ad-acts"><button type="button" className="tl" disabled={busy} onClick={() => void save("sale", { percent: 0, until: now() }, "Хямдрал дууслаа.")}>Хямдралыг зогсоох</button></div></> : <>
            <form className="ad-form" onSubmit={start}><Pick name="off" label="Хямдрал" of={PERCENTS} unit="%" value={off} on={setOff} /><Pick name="span" label="Үргэлжлэх хугацаа" of={SPAN.slice(0, 4)} unit=" хоног" value={7} /><button disabled={busy}>Эхлүүлэх</button></form><Price percent={off} /></>}
          {said("sale")}
        </section>
        <h2>Гаргасан кодууд</h2>{said("list")}
        {s.codes.length ? <ul className="ad-folk">{s.codes.map((c) => (
          <li key={c.code} className="ad-card ad-code">
            <b>{c.code}</b><span className="ad-tag" data-plan={live(c) ? "plus" : undefined}>{live(c) ? "Идэвхтэй" : "Дууссан"}</span>
            <small>{gives(c)} · {n(c.used)} / {n(c.uses)} хүн · {dayAt(c.until)} хүртэл</small>
            {live(c) && <div className="ad-acts"><button type="button" className="tl" onClick={() => void copy(c.code)}>Хуулах</button><button type="button" className="tl" disabled={busy} onClick={() => { if (confirm(`${c.code} кодыг зогсоох уу? Аль хэдийн нээгдсэн багц хэвээр үлдэнэ.`)) void save("list", { code: c.code, until: now() }, `${c.code} зогслоо.`); }}>Зогсоох</button></div>}
          </li>
        ))}</ul> : <p className="ad-none">Одоогоор код алга</p>}
        <p className="ad-note">Нэг бүртгэл нэг кодыг нэг удаа ашиглана. Код, хямдрал хоёр нийлэхгүй, их нь үйлчилнэ. Хямдралын кодод төлбөрийн хуудас нээсэн хүн тоологдоно.</p>
      </>}
    </main>
  );
}
