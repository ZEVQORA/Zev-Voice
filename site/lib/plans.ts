/**
 * What each plan gives. The minutes are the API's own monthly limits (app/plans.py, checked by tests/test_plans.py).
 * To open sales, set `price` (whole tögrög a month) and `checkout` (the https payment page): the button appears by itself.
 */
export type Plan = { id: "free" | "plus" | "pro"; name: string; minutes: number; price: number | null; checkout: string | null };
export const PLANS: Plan[] = [
  { id: "free", name: "Free", minutes: 30, price: 0, checkout: null },
  { id: "plus", name: "Plus", minutes: 120, price: null, checkout: null },
  { id: "pro", name: "Pro", minutes: 540, price: null, checkout: null },
];
