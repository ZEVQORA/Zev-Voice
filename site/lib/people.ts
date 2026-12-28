/** What the dashboard knows about who uses Zev Voice, and its plain words for devices and functions (app/devices.py has the same names). */
export type Grant = { plan: "free" | "plus" | "pro"; until: number; blocked: boolean; by: string; at: string };
export type Person = { uid: string; email: string; plan: "free" | "plus" | "pro"; until: number; paid: number; since: number; last: number; apps: Record<string, string>; grant: Grant | null };
export type Month = { requests: number; ms: number; zev?: number; use?: Record<string, number> };
export type People = { people: Person[]; next: string | null; all: number | null; week: number | null };
export type System = {
  api: { up: boolean; ready: boolean; ms: number; version: string; selling: boolean } | null;
  today: { requests: number; ms: number; people: number }; limit: { requests: number; ms: number; by: string | null };
  reports: Report[];
};
/** A promo code: days of a plan for nothing, or a percentage off one purchase (app/codes.py, firebase/firestore.rules). */
export type Code = { code: string; plan: "plus" | "pro" | "any"; days: number; percent: number; uses: number; used: number; until: number; at: string };
/** An answer of Zev that somebody sent to us as wrong or offensive. */
export type Report = { id: string; text: string; at: string };
export type Codes = { codes: Code[]; sale: { percent: number; until: number } | null; selling: boolean };
export const PLATFORMS: Record<string, string> = { android: "Android", iphone: "iPhone", windows: "Windows", mac: "Mac", linux: "Linux", computer: "Компьютер", other: "Бусад" };
export const FEATURES: Record<string, string> = { speech: "Ярьж бичих", tidy: "Цэгцлэх", translate: "Орчуулах", letters: "Латин, кирилл", zev: "Зэвээс асуух" };
export const PLAN: Record<string, string> = { free: "Free", plus: "Plus", pro: "Pro" };
/** The plan that counts now: what was bought or what an admin gave, whichever is more (app/plans.py, better). */
export const planOf = (p: Person, now = Date.now() / 1000) => {
  const rank = { free: 0, plus: 1, pro: 2 }, bought = p.until > now ? p.plan : "free", given = p.grant && p.grant.until > now ? p.grant.plan : "free";
  const mine = rank[given] > rank[bought] || (given === bought && (p.grant?.until ?? 0) > p.until);
  return { plan: mine ? given : bought, until: mine ? p.grant!.until : bought === "free" ? 0 : p.until, given: mine && given !== "free" };
};
/** What everybody may use in a day until an admin says otherwise, and the most an admin can set (firebase/firestore.rules). */
export const CEILING = { requests: 20000, ms: 36e6 }, MOST = { requests: 200000, ms: 36e7 };
/** Dollars for a minute of speech with the words shown live (docs/gemini-provider.md). */
export const MINUTE = 0.0064;
/** Tögrög for a dollar, and what somebody costs who speaks every minute of a plan, with the minute a day (docs/payments.md). */
export const DOLLAR = 3625, most = (minutes: number) => (minutes + 31) * MINUTE * DOLLAR;
/** The two lists an admin can write to: who waits for the opening (one email ever) and who tests on Android (each email once). */
export const LISTS = { waitlist: "waitlist", testers: "voice_testers" } as const;
export type Listed = { id: string; email: string; language: string; phone: string; joined_utc: string; notified_utc: string | null; mailed_utc: string | null; /** The last day they used the app, for testers. */ last: number | null };
/** Everybody with an account (GET /v1/people): Google's sign-in service knows also who never spoke. */
export type Accounts = { all: number; confirmed: number; people: { uid: string; email: string; confirmed: boolean; since: number; last: number }[] };
