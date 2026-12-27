/**
 * What each plan gives. The minutes are the API's own monthly limits (app/plans.py, checked by tests/test_plans.py).
 * `price` is whole tögrög a month. To open sales, set `checkout` (the https payment page): the button appears by itself.
 */
/** How often Free may call Zev a month (app/plans.py, TASTE). */
export const TASTE = 5;
export type Plan = { id: "free" | "plus" | "pro"; name: string; minutes: number; price: number | null; checkout: string | null };
export const PLANS: Plan[] = [
  { id: "free", name: "Free", minutes: 15, price: 0, checkout: null },
  { id: "plus", name: "Plus", minutes: 120, price: 3900, checkout: null },
  { id: "pro", name: "Pro", minutes: 540, price: 14900, checkout: null },
];
