/**
 * The ways into the account page, and the one thing the rest of the site may know about a session: whether this browser
 * has one. Small and free of the sign-in code on purpose, because the navigation of every page reads it.
 */
export type Entry = "in" | "up" | "forgot";
export const ACCOUNT = "/account";
const MODE = { in: "", up: "?mode=signup", forgot: "?mode=forgot" } as const satisfies Record<Entry, string>;
export const entryHref = (e: Entry) => ACCOUNT + MODE[e];
export const SIGNUP = entryHref("up");
/** Which form the address asks for. Anything it does not know is the ordinary sign-in; it never opens anything by itself. */
export const entryOf = (search: string): Entry => {
  const m = new URLSearchParams(search).get("mode");
  return m === "signup" ? "up" : m === "forgot" ? "forgot" : "in";
};
/** The account page stands outside the shell with the sky, so every link to it is an ordinary page load. */
export const isAccount = (href: string) => href.split(/[?#]/)[0] === ACCOUNT;

/** A public marker for navigation, never a credential. KEEP is the legacy tab-only fallback. */
export const MARKER = "__Host-zev-member", CHANGED = "zev-login-change";
export function loginId(): string | null {
  try { return document.cookie.split("; ").find((part) => part.startsWith(MARKER + "="))?.slice(MARKER.length + 1) || null; }
  catch { return null; }
}
export const KEEP = "zev-account";
/** What this tab remembers about buying, never on another: the payment that was begun, and the plan that was chosen before signing in. */
export const PAYING = "zev-paying", WANTED = "zev-wanted";
export const kept = <V>(k: string): V | null => { try { return JSON.parse(sessionStorage.getItem(k) ?? "null"); } catch { return null; } };
export const keep = (k: string, v: unknown) => { try { if (v === null) sessionStorage.removeItem(k); else sessionStorage.setItem(k, JSON.stringify(v)); } catch {} };
export const wantedOf = (search: string): "plus" | "pro" | null => { const p = new URLSearchParams(search).get("plan"); return p === "plus" || p === "pro" ? p : null; };
/** On <html> while signed in. Set before the first paint in app/layout.tsx; it says nothing about who. */
export const MEMBER = "data-member";
export function hasMember() {
  if (loginId()) return true;
  try { return !!JSON.parse(sessionStorage.getItem(KEEP) ?? "null")?.refresh; } catch { return false; }
}
export function markMember() {
  document.documentElement.toggleAttribute(MEMBER, hasMember());
}

export const LEAST = 8; // characters in a new password, the same as in the apps
export type Where = "email" | "password" | "both" | "form";
export type Said = "noEmail" | "badEmail" | "gmail" | "noPassword" | "exists" | "wrong" | "weak" | "easy" | "wait" | "again" | "network" | "failed";
export type Bad = { at: Where; say: Said };

/** Gmail misspelled so that no letter can reach it. The same list and answers in the apps: shared/mail.tsv. */
const NO_MAIL = ["gmail.co", "gmail.cm", "gmail.om", "gmail.con", "gmail.cim", "gmail.comm", "gmail.vom", "gmail.xom", "gmail.mn", "gmai.com", "gmial.com", "gmal.com", "gmaill.com"];
export const misspelled = (email: string) => NO_MAIL.includes(email.trim().toLowerCase().split("@").pop()!);

/** What can be said about a form before anything is sent. A password is only ever looked at, never changed. */
export function check(mode: Entry, email: string, password: string): Bad | null {
  if (!email) return { at: "email", say: "noEmail" };
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) return { at: "email", say: "badEmail" };
  if (mode !== "in" && misspelled(email)) return { at: "email", say: "gmail" };
  if (mode === "forgot") return null;
  if (!password) return { at: "password", say: "noPassword" };
  return mode === "up" && password.length < LEAST ? { at: "password", say: "weak" } : null;
}
/** Where an answer from the sign-in service belongs on the form. A wrong email and a wrong password look the same. */
export function place(mode: Entry, trouble: unknown): Bad {
  if (trouble === "exists") return { at: "email", say: "exists" };
  if (trouble === "weak") return { at: "password", say: "easy" }; // long enough for us, still refused there
  if (trouble === "wrong") return mode === "up" ? { at: "email", say: "badEmail" } : { at: "both", say: "wrong" };
  return { at: "form", say: trouble === "wait" || trouble === "network" ? trouble : "failed" };
}

/** The letter with the link. `none`: nobody asked for one here, so nothing is said about one. */
export type Letter = { is: "none" | "pending" | "accepted" | "failed" | "unknown"; made?: boolean; why?: Said; until?: number };
/** `left`: the request had gone out. If the line then broke, the letter may have gone too: neither sent nor failed. */
export const letterAfter = (trouble: unknown, left: boolean): Letter["is"] => (trouble === "network" && left ? "unknown" : "failed");
