"use client";
import { useCallback, useEffect, useRef, useState, type FormEvent } from "react";
import { renew, signIn, type Session } from "@/lib/auth";
import { DOWNLOADS, type Day } from "@/lib/counts";
import { Mark, Wordmark } from "../Logo";
import Zevqora from "../Zevqora";
import { Devices, People, Plans, System } from "./Manage";
import Codes from "./Codes";
import Lists from "./Lists";
import Security from "./Security";
import "./admin.css";

/** The founders' dashboard: how the site and the app are used, who uses them, what they bought, and the few things to steer. In Mongolian only. */
const KEEP = "zev-admin"; // this tab only, gone when it is closed
const PAGES = [["all", "Тойм"], ["people", "Хэрэглэгчид"], ["lists", "Хүлээлт, тест"], ["plans", "Багц"], ["codes", "Промо код"], ["devices", "Төхөөрөмж"], ["security", "Аюулгүй байдал"], ["system", "Систем"]] as const;
const PERIODS = [[1, "Өнөөдөр"], [7, "7 хоног"], [30, "30 хоног"]] as const;
const NAMES: Record<string, string> = {
  page_home: "Нүүр", page_features: "Боломжууд", page_download: "Татах", page_pricing: "Үнэ", page_faq: "Асуулт", page_team: "Баг", page_iphone: "iPhone заавар", page_terms: "Нөхцөл", page_privacy: "Нууцлал", page_refund: "Буцаалт",
  click_android: "Android татах", click_ios: "iPhone татах", click_windows: "Windows татах", click_mac: "Mac татах", click_linux: "Linux татах", click_plus: "Plus авах", click_pro: "Pro авах", click_chat: "Тэмүгэтэй ярих",
  from_direct: "Шууд, холбоосоор", from_google: "Google", from_facebook: "Facebook", from_instagram: "Instagram", from_tiktok: "TikTok", from_youtube: "YouTube", from_other: "Бусад сайт",
  on_phone: "Утас", on_computer: "Компьютер",
};
export const n = (x: number) => Math.round(x).toLocaleString("en-US");
export const date = (day: number) => { const d = new Date(day * 864e5); return `${d.getUTCMonth() + 1}/${d.getUTCDate()}`; };
const sum = (days: Day[], of: (d: Day) => number) => days.reduce((a, d) => a + of(d), 0);
const minutes = (d: Day) => d.app.ms / 6e4, visits = (d: Day) => d.site.visits ?? 0;

export default function Admin() {
  const [token, setToken] = useState<string | null>(), [days, setDays] = useState<Day[] | null>(null);
  const [trouble, setTrouble] = useState(""), [busy, setBusy] = useState(false), [period, setPeriod] = useState<number>(7), [page, setPage] = useState<(typeof PAGES)[number][0]>("all");
  const own = useRef<Session | null>(null); // in memory only: a long sending needs more than the hour that a sign-in lasts
  const leave = useCallback((why = "") => { sessionStorage.removeItem(KEEP); own.current = null; setToken(null); setDays(null); setTrouble(why); }, []);
  const load = useCallback(async (t: string) => {
    setBusy(true);
    try {
      const r = await fetch("/api/stats", { headers: { Authorization: "Bearer " + t } });
      if (r.ok) { setDays(await r.json()); setTrouble(""); }
      else if (r.status === 401 || r.status === 403) leave("Нэвтрэх хугацаа дууссан, эсвэл энэ бүртгэл админ биш байна.");
      else setTrouble("Тоог уншиж чадсангүй. Дахин оролдоно уу.");
    } catch { setTrouble("Интернэт алга. Дахин оролдоно уу."); }
    setBusy(false);
  }, [leave]);
  useEffect(() => { const t = sessionStorage.getItem(KEEP); setToken(t); if (t) void load(t); }, [load]);
  const fresh = useCallback(async () => {
    const s = own.current; if (!s || s.until > Date.now() + 120_000) return s?.token ?? null;
    try { own.current = await renew(s); return own.current.token; } catch { return s.token; }
  }, []);
  const enter = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault(); if (busy) return;
    const f = new FormData(e.currentTarget); setBusy(true); setTrouble("");
    const a = await signIn(String(f.get("email")).trim(), String(f.get("password")));
    if (typeof a === "string") { setBusy(false); setTrouble(a === "wrong" ? "Имэйл эсвэл нууц үг буруу байна." : "Интернэт алга. Дахин оролдоно уу."); return; }
    own.current = a; sessionStorage.setItem(KEEP, a.token); setToken(a.token); await load(a.token);
  };

  return (
    <div className="ea ad" lang="mn">
      <header className="ad-top">
        <a href="/" className="brand" aria-label="Zev Voice"><span className="brand-mark"><Mark /></span><Wordmark className="brand-word" /></a>
        {days && <button type="button" className="tl" onClick={() => leave()}>Гарах</button>}
      </header>
      {days && <nav className="ad-tabs" aria-label="Самбар">{PAGES.map(([id, name]) => <button key={id} type="button" aria-current={id === page ? "page" : undefined} onClick={() => setPage(id)}>{name}</button>)}</nav>}
      {token === undefined ? <main className="ea-main" /> : days && token ? (
        page === "people" ? <People token={token} onLeave={leave} /> : page === "plans" ? <Plans token={token} onLeave={leave} /> : page === "lists" ? <Lists token={token} onLeave={leave} fresh={fresh} /> : page === "codes" ? <Codes token={token} onLeave={leave} /> : page === "security" ? <Security token={token} onLeave={leave} onSystem={() => setPage("system")} /> : page === "system" ? <System token={token} onLeave={leave} />
          : page === "devices" ? <Devices days={days} /> : <Board days={days} period={period} onPeriod={setPeriod} busy={busy} trouble={trouble} onAgain={() => void load(token)} />
      ) : (
        <main className="ea-main">
          <h1 className="h-m">Самбар</h1>
          <p className="lead">Zev Voice-ийн админ бүртгэлээр нэвтэрнэ.</p>
          {token ? <form onSubmit={(e) => { e.preventDefault(); void load(token); }}><button className="ea-go" disabled={busy}>{busy ? "Түр хүлээнэ үү…" : "Дахин оролдох"}</button><p className="ea-note" role={trouble ? "alert" : undefined}>{trouble}</p></form> : (
            <form onSubmit={enter}>
              <label htmlFor="email">Имэйл</label>
              <div className="ea-field"><input id="email" name="email" type="email" autoComplete="username" required /></div>
              <label htmlFor="password">Нууц үг</label>
              <div className="ea-field"><input id="password" name="password" type="password" autoComplete="current-password" required /></div>
              <button className="ea-go" disabled={busy}>{busy ? "Түр хүлээнэ үү…" : "Нэвтрэх"}</button>
              <p className="ea-note" role={trouble ? "alert" : undefined}>{trouble}</p>
            </form>
          )}
        </main>
      )}
      <footer className="ad-end"><Zevqora size={24} /></footer>
    </div>
  );
}

function Board({ days, period, onPeriod, busy, trouble, onAgain }: { days: Day[]; period: number; onPeriod: (p: number) => void; busy: boolean; trouble: string; onAgain: () => void }) {
  const now = days.slice(-period), before = days.slice(-2 * period, -period), shown = days.slice(-Math.max(7, period));
  const tile = (name: string, of: (d: Day) => number, note?: string, each = 1) => <Tile key={name} name={name} value={sum(now, of) / each} was={sum(before, of) / each} note={note} />;
  const downloads = (d: Day) => DOWNLOADS.reduce((a, k) => a + (d.site[`click_${k}`] ?? 0), 0);
  const pages = (d: Day) => Object.entries(d.site).reduce((a, [k, v]) => a + (k.startsWith("page_") ? v : 0), 0);
  return (
    <main className="ad-main" aria-busy={busy}>
      <div className="ad-head">
        <h1>Тойм</h1>
        <div className="ad-pick" role="group" aria-label="Хугацаа">{PERIODS.map(([p, name]) => <button key={p} type="button" aria-pressed={p === period} onClick={() => onPeriod(p)}>{name}</button>)}</div>
        <button type="button" className="tl" onClick={onAgain} disabled={busy}>{busy ? "Уншиж байна…" : "Шинэчлэх"}</button>
      </div>
      {trouble && <p className="ad-bad" role="alert">{trouble}</p>}

      <h2>Сайт</h2>
      <div className="ad-tiles">
        {tile("Зочилсон", visits)}
        {tile("Анх удаа ирсэн", (d) => d.site.fresh ?? 0)}
        {tile("Хуудас үзсэн", pages)}
        {tile("Татах товч дарсан", downloads)}
      </div>
      <Columns title="Өдөр бүрийн зочилсон тоо" unit="удаа" days={shown} of={visits} />
      <div className="ad-lists">
        <Rows title="Үзсэн хуудас" kind="page_" days={now} />
        <Rows title="Дарсан товч" kind="click_" days={now} />
        <Rows title="Хаанаас ирсэн" kind="from_" days={now} />
        <Rows title="Юугаар үзсэн" kind="on_" days={now} />
      </div>

      <h2>Апп</h2>
      <div className="ad-tiles">
        {tile(period === 1 ? "Ашигласан хүн" : "Өдөрт ашигласан хүн", (d) => d.app.people, period === 1 ? undefined : "дунджаар", period)}
        {tile("Хүсэлт", (d) => d.app.requests)}
        {tile("Ярьсан минут", minutes)}
      </div>
      <Columns title="Өдөр бүрийн ярьсан минут" unit="мин" days={shown} of={minutes} />
      <p className="ad-note">Сайтад хэн орсныг хадгалдаггүй, зөвхөн тоо. Өдөр Улаанбаатарын цагаар солигдоно.</p>
    </main>
  );
}

function Tile({ name, value, was, note }: { name: string; value: number; was: number; note?: string }) {
  const change = was ? Math.round(((value - was) / was) * 100) : null;
  return (
    <div className="ad-card ad-tile"><span>{name}</span><b>{n(value)}</b>
      <small>{note && `${note} · `}{change === null ? "өмнөхөд тоо алга" : change === 0 ? "өмнөхтэй ижил" : `өмнөхөөс ${change > 0 ? "+" : "−"}${n(Math.abs(change))}%`}</small></div>
  );
}

/** One amount a day. Point at a day, or go through them with the keyboard, to read it; the table has them all. */
export function Columns<D extends { day: number }>({ title, unit, days, of }: { title: string; unit: string; days: D[]; of: (d: D) => number }) {
  const [at, setAt] = useState<number | null>(null), values = days.map(of), top = Math.max(...values, 1), i = at !== null && at < days.length ? at : days.length - 1;
  return (
    <section className="ad-card">
      <div className="ad-line"><h3>{title}</h3><p aria-live="polite"><b>{n(values[i])}</b> {unit} · {i === days.length - 1 ? "өнөөдөр" : date(days[i].day)}</p></div>
      <div className="ad-cols" onPointerLeave={() => setAt(null)}>
        {days.map((d, k) => (
          <button key={d.day} type="button" aria-label={`${date(d.day)}: ${n(values[k])} ${unit}`} data-on={k === i ? "" : undefined} onPointerEnter={() => setAt(k)} onFocus={() => setAt(k)} onClick={() => setAt(k)}>
            <i style={{ height: `${(values[k] / top) * 100}%` }} /></button>
        ))}
      </div>
      <div className="ad-ends"><span>{date(days[0].day)}</span><span>өнөөдөр</span></div>
      <details><summary>Хүснэгтээр харах</summary><table><tbody>{days.map((d, k) => <tr key={d.day}><th scope="row">{date(d.day)}</th><td>{n(values[k])} {unit}</td></tr>).reverse()}</tbody></table></details>
    </section>
  );
}

function Rows({ title, kind, days }: { title: string; kind: string; days: Day[] }) {
  const all = Object.keys(NAMES).filter((k) => k.startsWith(kind)).map((k) => [k, sum(days, (d) => d.site[k] ?? 0)] as const).filter(([, v]) => v).sort((a, b) => b[1] - a[1]), top = all[0]?.[1] ?? 1;
  return (
    <section className="ad-card"><h3>{title}</h3>
      {all.length ? <ul className="ad-rows">{all.map(([k, v]) => <li key={k}><span>{NAMES[k]}</span><b>{n(v)}</b><i style={{ width: `${(v / top) * 100}%` }} /></li>)}</ul> : <p className="ad-none">Одоогоор тоо алга</p>}
    </section>
  );
}
