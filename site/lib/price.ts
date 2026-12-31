import type { Dict } from "./dict";
import { PLANS, type Plan } from "./plans";

/** Everything the site says about money or minutes is written from lib/plans.ts, never typed twice. */
export const DAILY = 1; // minutes left every day once the month is used up (app/plans.py, DAILY)
export const DAYS = 30; // how long a plan lasts, counted from the day it is bought
export const money = (n: number) => `${n.toLocaleString("en-US")}₮`;
export const span = (m: number, t: Dict) => (m < 60 ? `${m} ${t.price.min}` : `${m / 60} ${t.price.hour}`);
export const cost = (p: Plan, t: Dict) => (p.price === null ? t.price.soon : money(p.price));
/** What a plan's money and minutes come to, in things a person can picture. Plain arithmetic on lib/plans.ts. */
export const gives = (p: Plan, t: Dict) => {
  const m = t.price.more, free = PLANS[0].minutes, hour = (x: Plan) => Math.round((x.price ?? 0) / (x.minutes / 60)), least = Math.min(...PLANS.filter((x) => x.price).map(hour));
  return {
    time: span(p.minutes, t),
    more: [m.times.replace("{n}", String(p.minutes / free)), m.day.replace("{n}", span(p.minutes / DAYS, t)), (hour(p) === least ? m.less : m.rate).replace("{n}", money(hour(p))), m.days.replace("{n}", String(DAYS))],
  };
};
/** "{plus.price}" and "{free.time}" inside a sentence. */
export const fill = (s: string, t: Dict) => s.replace(/\{(\w+)\.(time|price)\}/g, (all, id, what) => {
  const p = PLANS.find((x) => x.id === id);
  return p ? (what === "time" ? span(p.minutes, t) : cost(p, t)) : all;
});
