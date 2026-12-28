"use client";
import { useCallback, useEffect, useState } from "react";
import { ATTACKS, alarm, refused, type Security as State } from "@/lib/people";
import { Columns, n } from "./Admin";
import { Again, BAD, Bars, Card, useAsk, type Props } from "./Manage";

const HOUR = () => new Date(Date.now() + 8 * 36e5).getUTCHours();
const SAYS = {
  calm: ["Тайван", "Ердийнхөөс олон халдлага алга."],
  more: ["Ердийнхөөс олон", "Бүгд хаагдсан. Нэг цагийн дараа дахин хараарай."],
  attack: ["Халдлага байж магадгүй", "Хүсэлтүүд хаагдаж байна. Доорх «Халдлагын үед»-ийг дагана уу."],
} as const;
const names = new Intl.DisplayNames(["mn", "en"], { type: "region" });
const country = (code: string) => { if (code === "XX") return "Мэдэгдэхгүй"; try { return names.of(code) ?? code; } catch { return code; } };

/** What was refused at our API, whether the doors are shut right now, and what to do when somebody attacks. Amounts only, never who. */
export default function Security({ onSystem, ...props }: Props & { onSystem: () => void }) {
  const ask = useAsk(props), [s, setS] = useState<State | null>(null), [busy, setBusy] = useState(true), [bad, setBad] = useState("");
  const load = useCallback(async () => { setBusy(true); setBad(""); const r = await ask<State>("?what=security"); if (r) setS(r); else setBad(BAD); setBusy(false); }, [ask]);
  useEffect(() => { void load(); }, [load]);
  const days = s?.days, today = days?.at(-1), state = days ? alarm(days, HOUR()) : null, week = days?.slice(-7) ?? [], total = (k: string) => week.reduce((a, d) => a + (d.all[k] ?? 0), 0);
  const from = [...new Set(week.flatMap((d) => Object.keys(d.all).filter((k) => k.startsWith("from_"))))].map((k): [string, number] => [country(k.slice(5)), total(k)]).sort((a, b) => b[1] - a[1]).slice(0, 8);
  const open = s?.checks.filter((c) => c.ok === false).length ?? 0;
  return (
    <main className="ad-main" aria-busy={busy}>
      <div className="ad-head"><h1>Аюулгүй байдал</h1><Again on={() => void load()} busy={busy} /></div>
      {bad && <p className="ad-bad" role="alert">{bad}</p>}
      {s && <>
        <section className="ad-card ad-state" data-is={open ? "attack" : state ?? "calm"}>
          <b>{open ? "Хамгаалалт дутуу байна" : state ? SAYS[state][0] : "Тооллого асаагүй"}</b>
          <p>{open ? "Доорх шалгалтын улаан мөрийг хөгжүүлэгчид яаралтай үзүүлнэ үү." : state ? SAYS[state][1] : "Өгөгдлийн сангийн шинэ дүрмийг нийтэлсний дараа тоо эндээс харагдана."}</p>
        </section>
        {days && <div className="ad-tiles" style={{ marginTop: 12 }}>
          <Card name="Өнөөдөр хаасан" value={n(refused(today))} />
          <Card name="7 хоногт хаасан" value={n(week.reduce((a, d) => a + refused(d), 0))} />
          <Card name="Серверийн алдаа" value={n(total("crash"))} note="7 хоногт, халдлага биш" />
        </div>}

        <h2>Одоо шалгалаа</h2>
        <ul className="ad-card ad-checks">{s.checks.map((c) => <li key={c.name} data-ok={String(c.ok)}><Sign ok={c.ok} /><span>{c.name}</span><b>{c.ok ? "Хаалттай" : c.ok === false ? "Нээлттэй" : "Хариу алга"}</b></li>)}</ul>

        {days && <>
          <h2>Юу оролдсон бэ</h2>
          <Columns title="Өдөр бүр хаасан хүсэлт" unit="удаа" days={days} of={refused} />
          <ul className="ad-card ad-kinds">{ATTACKS.map(([k, name, why]) => <li key={k}><div><b>{name}</b><p>{why}</p></div><span data-none={total(k) ? undefined : ""}>{n(total(k))}</span></li>)}</ul>
          <div className="ad-lists"><Bars title="Аль улсаас, 7 хоногт" rows={from} /></div>
        </>}

        <h2>Халдлагын үед</h2>
        <ol className="ad-card ad-steps">
          <li><b>Зардал зогсоох</b><p>{s.stopped ? "Яг одоо бүх хүнд зогссон байна. Тайвширмагц дахин нээгээрэй." : "Дуу таних, Зэвийг бүх хүнд түр зогсооно. Гараар шивэх нь ажиллана."}</p><button type="button" className="tl" onClick={onSystem}>Систем рүү очих</button></li>
          <li><b>Үндсэн сайтыг хамгаалах</b><p>Vercel дээр zev-voice төсөл, Firewall, Attack Mode асаана. zev-voice-api төсөл дээр бүү асаа: утас, компьютерын апп ажиллахаа болино.</p><a className="tl" href="https://vercel.com/dashboard" target="_blank" rel="noreferrer">Vercel нээх</a></li>
          <li><b>Нэг хүнийг зогсоох</b><p>«Хэрэглэгчид» дотор имэйлээр нь хайгаад «Зогсоох» дарна.</p></li>
        </ol>
        <p className="ad-note">Хаяг, имэйл, бичвэр хадгалахгүй, зөвхөн тоо. 10 минут хүртэл хоцорч орно. Нууц үг таах оролдлогыг Google, их хэмжээний урсгалыг Vercel өөрсдөө хаадаг тул энд тоологдохгүй.</p>
      </>}
    </main>
  );
}

const Sign = ({ ok }: { ok: boolean | null }) => <svg viewBox="0 0 24 24" aria-hidden><path d={ok ? "M5 12.500 10 17.500 19 7" : ok === false ? "M7 7 17 17M17 7 7 17" : "M6 12H18"} /></svg>;
