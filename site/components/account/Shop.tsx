"use client";
import { useEffect, useState, type FormEvent } from "react";
import { useLang } from "@/lib/i18n";
import { PLANS, type Plan } from "@/lib/plans";
import { DAYS, money, span } from "@/lib/price";
import "./shop.css";

/**
 * Where a plan is bought: choose one of two passes, see what it comes to and until when, pay. One button, and the price
 * stands on it. Nothing here opens a plan; the server does, when the payment service has told it (components/account/Account.tsx).
 */
export type Paid = "plus" | "pro";
export type Cut = { code: string; prices: Partial<Record<Paid, number>> };
/** What is known about a payment that was begun here. */
export type Bill = "looking" | "waiting" | null;
const PAID = PLANS.filter((p): p is Plan & { id: Paid; price: number } => !!p.price);

export default function Shop({ plan, until, prices, cut, busy, bill, first, day, onBuy, onCheck, onCode }: {
  plan: Plan["id"]; until: number | null; /** What the server asks for today, or null while nothing is sold. */ prices: Record<Paid, number> | null; cut: Cut | null; busy: string; bill: Bill;
  first: Paid | null; day: (d: Date) => string; onBuy: (p: Paid) => void; onCheck: () => void; /** True when the code was good. */ onCode: (code: string) => Promise<boolean>;
}) {
  const { t, lang } = useLang(), a = t.account, s = a.shop, [on, setOn] = useState<Paid>(first ?? (plan === "pro" ? "pro" : "plus")), [typing, setTyping] = useState(false);
  const pick = PAID.find((p) => p.id === on)!, now = prices?.[on] ?? pick.price, total = (prices && cut?.prices[on]) || now, less = pick.price - total;
  // the days that are left stay when the same plan is bought again; between two plans the server works it out
  const end = plan === "free" || plan === on ? new Date(Math.max(Date.now(), plan === on ? (until ?? 0) * 1000 : 0) + DAYS * 864e5) : null;
  const redeem = async (e: FormEvent<HTMLFormElement>) => { e.preventDefault(); const code = String(new FormData(e.currentTarget).get("code")).trim(); if (code && !busy && await onCode(code)) setTyping(false); };
  return (
    <section className="ac-card sh" id="plans" aria-labelledby="sh-h">
      <h2 id="sh-h">{a.plans}</h2>
      {bill && <div className="sh-bill" role="status">
        <p><b>{bill === "looking" ? s.looking : s.waiting}</b>{bill === "waiting" && <span>{s.waitingMore}</span>}</p>
        {bill === "looking" ? <i className="sh-run" aria-hidden /> : <button type="button" className="ac-do is-soft" disabled={!!busy} onClick={onCheck}>{busy === "check" ? a.busy : a.check}</button>}
      </div>}
      <fieldset className="sh-two">
        <legend className="sr-only">{s.pick}</legend>
        {PAID.map((p) => {
          const price = prices?.[p.id] ?? p.price;
          return (
            <label key={p.id} className={`sh-one is-${p.id}`}>
              <input type="radio" name="plan" value={p.id} checked={on === p.id} onChange={() => setOn(p.id)} />
              {/* eslint-disable-next-line @next/next/no-img-element */}
              <img src={`/art/gerege-${p.id}-${lang}.webp`} alt="" width={280} height={504} />
              <span className="sh-say"><b>{p.name}</b><span>{t.price.time.replace("{n}", span(p.minutes, t))}</span><strong>{money(price)}</strong>{plan === p.id && <em>{s.mine}</em>}</span>
              <svg className="sh-tick" viewBox="0 0 24 24" aria-hidden><path d="M5 12.500 10 17.500 19 7" /></svg>
            </label>
          );
        })}
      </fieldset>
      {prices ? <>
        <dl className="sh-sum">
          {less > 0 && <div><dt>{s.full}</dt><dd>{money(pick.price)}</dd></div>}
          {less > 0 && <div className="is-less"><dt>{total < now ? s.code.replace("{code}", cut!.code) : s.sale}</dt><dd>−{money(less)}</dd></div>}
          <div className="is-all"><dt>{pick.name}, {s.days.replace("{n}", String(DAYS))}{end && <span>{a.till.replace("{date}", day(end))}</span>}</dt><dd key={total}>{money(total)}</dd></div>
        </dl>
        <button type="button" className="ac-do" disabled={!!busy || bill === "looking"} onClick={() => onBuy(on)}>{busy === on ? s.opening : s.pay.replace("{price}", money(total))}</button>
        <ul className="sh-how">{s.how.map((x) => <li key={x}>{x}</li>)}</ul>
      </> : <p className="sh-shut">{a.shut}</p>}
      <div className="sh-foot">
        {typing ? <form className="ac-code" onSubmit={redeem}><label htmlFor="code">{a.code.name}</label><div><input id="code" name="code" required maxLength={40} autoFocus autoComplete="off" autoCapitalize="characters" spellCheck={false} /><button className="ac-do" disabled={!!busy}>{busy === "code" ? a.busy : a.code.go}</button></div></form>
          : <button type="button" className="tl" onClick={() => setTyping(true)}>{a.code.ask}</button>}
        <a className="tl" href="/refund">{a.rules}</a>
      </div>
    </section>
  );
}

/** The one moment that is worth a picture: it is paid, and the pass is theirs. */
export function Thanks({ plan, till, onClose }: { plan: Paid; till: string; onClose: () => void }) {
  const { t, lang } = useLang(), s = t.account.shop, [phone, setPhone] = useState(false);
  useEffect(() => setPhone(matchMedia("(pointer: coarse)").matches), []);
  return (
    <section className={`ac-card sh-thanks is-${plan}`} role="status">
      {/* eslint-disable-next-line @next/next/no-img-element */}
      <img src={`/art/gerege-${plan}-${lang}.webp`} alt="" width={280} height={504} />
      <div>
        <h2>{t.account.paid.replace("{plan}", PLANS.find((p) => p.id === plan)!.name)}</h2>
        <p>{t.account.till.replace("{date}", till)}. {s.there}</p>
        <a className="ac-do" href={phone ? "zevvoice://paid" : "/download"}>{phone ? s.open : t.account.get}</a>
        <button type="button" className="ac-do is-soft" onClick={onClose}>{s.see}</button>
      </div>
    </section>
  );
}
