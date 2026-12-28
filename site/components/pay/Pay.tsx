"use client";
import { useCallback, useEffect, useRef, useState } from "react";
import { API } from "@/lib/auth";
import { useLang } from "@/lib/i18n";
import { PLANS } from "@/lib/plans";
import { DAYS, money } from "@/lib/price";
import { Mark, Wordmark } from "../Logo";
import { LangSwitch } from "../Nav";
import Zevqora from "../Zevqora";
import "./pay.css";

/**
 * Where a plan is paid: a QR for the computer, the banks' apps for the phone. It is opened from our account page and from
 * the apps, so nobody signs in here. It says "paid" only when our server says so (app/qpay.py), and then hands over to /paid.
 */
type Bank = { name: string; link: string; logo: string | null };
type Page = { plan: "plus" | "pro"; amount: number; test: boolean; paid: boolean; qr: string | null; link: string | null; banks: Bank[] };
const EVERY = 4000;

export default function Pay({ reference }: { reference: string }) {
  const { t } = useLang(), p = t.pay, [page, setPage] = useState<Page | "gone" | "down" | null>(null), [phone, setPhone] = useState(false), [busy, setBusy] = useState(false), [note, setNote] = useState("");
  const asking = useRef(false), done = useRef(false);
  const ask = useCallback(async <V,>(method: "GET" | "POST", more = ""): Promise<V> => {
    const r = await fetch(`${API}/v1/pay/${encodeURIComponent(reference)}${more}`, { method, signal: AbortSignal.timeout(25000) });
    if (!r.ok) throw r.status;
    return r.json();
  }, [reference]);
  const finish = useCallback(() => { done.current = true; location.replace("/paid"); }, []);
  const open = useCallback(async () => {
    setPage(null);
    try { const got = await ask<Page>("GET"); if (got.paid) finish(); else setPage(got); } catch (x) { setPage(x === 404 || x === 400 || x === 422 ? "gone" : "down"); }
  }, [ask, finish]);
  /** True when it has been paid. A question that got no answer is asked again by the next turn. */
  const look = useCallback(async (hard = false): Promise<boolean | null> => {
    if (asking.current || done.current) return done.current; asking.current = true;
    try { const { paid } = await ask<{ paid: boolean }>("POST", hard ? "?check=true" : ""); if (paid) finish(); return paid; } catch { return null; } finally { asking.current = false; }
  }, [ask, finish]);
  useEffect(() => { setPhone(matchMedia("(pointer: coarse)").matches); void open(); }, [open]);
  const ready = !!page && typeof page === "object";
  useEffect(() => {
    if (!ready) return;
    const turn = () => { if (!document.hidden) void look(); }, timer = setInterval(turn, EVERY);
    document.addEventListener("visibilitychange", turn); // back from the bank's app
    return () => { clearInterval(timer); document.removeEventListener("visibilitychange", turn); };
  }, [ready, look]);
  const check = async () => { setBusy(true); setNote(""); if (!(await look(true))) setNote(p.unpaid); setBusy(false); };

  const qr = ready && page.qr && (
    // eslint-disable-next-line @next/next/no-img-element
    <img className="py-qr" src={`data:image/png;base64,${page.qr}`} alt={p.qr} width={260} height={260} />
  );
  return (
    <div className="ea">
      <header className="lg-top"><a href="/" className="brand" aria-label="Zev Voice"><span className="brand-mark"><Mark /></span><Wordmark className="brand-word" /></a><LangSwitch id="pay" /></header>
      <main className="ea-main py" aria-busy={!page}>
        {!page && <p className="lead" role="status">{p.opening}</p>}
        {(page === "gone" || page === "down") && <>
          <h1 className="h-m">{p[page][0]}</h1><p className="lead">{p[page][1]}</p>
          {page === "down" ? <button type="button" className="ea-go" onClick={() => void open()}>{p.again}</button> : <a className="ea-go" href="/account">{p.account}</a>}
        </>}
        {ready && <>
          <p className="py-what">{PLANS.find((x) => x.id === page.plan)?.name}, {t.account.shop.days.replace("{n}", String(DAYS))}</p>
          <h1 className="py-sum">{money(page.amount)}</h1>
          {page.test && <p className="py-test">{p.test}</p>}
          {phone && page.banks.length > 0 ? <>
            <p className="lead">{p.choose}</p>
            <ul className="py-banks">{page.banks.map((b) => (
              <li key={b.link}><a href={b.link}>
                {/* eslint-disable-next-line @next/next/no-img-element */}
                {b.logo && <img src={b.logo} alt="" width={44} height={44} loading="lazy" referrerPolicy="no-referrer" />}<span>{b.name}</span>
              </a></li>))}</ul>
            {qr && <details className="py-more"><summary>{p.other}</summary>{qr}</details>}
          </> : phone && page.link ? <a className="ea-go" href={page.link}>{p.openQpay}</a> : qr ? <>{qr}<p className="lead">{p.scan}</p></> : page.link ? <a className="ea-go" href={page.link}>{p.openQpay}</a> : <p className="lead">{p.down[1]}</p>}
          <p className="py-wait" role="status"><i aria-hidden />{note || p.waiting}</p>
          <div className="py-do"><button type="button" onClick={() => void check()} disabled={busy}>{busy ? p.checking : t.account.check}</button><a href="/paid?no">{p.stop}</a></div>
        </>}
      </main>
      <footer className="lg-end"><Zevqora size={26} /><a href="/terms">{t.foot.terms}</a><a href="/refund">{t.foot.refund}</a></footer>
    </div>
  );
}
