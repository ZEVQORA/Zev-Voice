/**
 * What each plan gives. The minutes are the API's own monthly limits (app/plans.py, checked by tests/test_plans.py).
 * `price` is whole tögrög a month, the same as PRICES there. Plans are bought in the app or in /account, where people are signed in.
 */
/** Turn on together with the server's QPay settings (docs/payments.md): the buttons then lead to /account. Change the sentences in lib/dict.ts and lib/legal.ts that say it is not open. */
export const SELLING = false;
/** How often Free may call Zev a month (app/plans.py, TASTE). */
export const TASTE = 5;
export type Plan = { id: "free" | "plus" | "pro"; name: string; minutes: number; price: number | null };
export const PLANS: Plan[] = [
  { id: "free", name: "Free", minutes: 15, price: 0 },
  { id: "plus", name: "Plus", minutes: 120, price: 3900 },
  { id: "pro", name: "Pro", minutes: 540, price: 14900 },
];
