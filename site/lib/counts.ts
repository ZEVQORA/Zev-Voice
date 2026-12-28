/**
 * What the site counts: how often, never who. No cookie, no address, no identity. The lists are closed, so a day is one
 * small document (firebase/firestore.rules, site_stats) and nothing a visitor sends can add a name of its own.
 */
export const PAGES = { "/": "home", "/features": "features", "/download": "download", "/pricing": "pricing", "/faq": "faq", "/team": "team", "/iphone": "iphone", "/terms": "terms", "/privacy": "privacy", "/refund": "refund" } as const;
export const CLICKS = ["android", "ios", "windows", "mac", "linux", "plus", "pro", "chat"] as const;
export const DOWNLOADS = CLICKS.slice(0, 5);
export const SOURCES = ["direct", "google", "facebook", "instagram", "tiktok", "youtube", "other"] as const;
export const DEVICES = ["phone", "computer"] as const;

export type Beacon = { pages?: string[]; clicks?: string[]; visit?: { new: boolean; from: string; device: string } };
const MOST = 40; // of one thing in one message

/** A message from a page as amounts to add, or null when it is not one of ours. */
export function amounts(b: unknown): Record<string, number> | null {
  if (!b || typeof b !== "object") return null;
  const { pages = [], clicks = [], visit } = b as Beacon, out: Record<string, number> = {};
  if (!Array.isArray(pages) || !Array.isArray(clicks) || pages.length + clicks.length > 2 * MOST) return null;
  const add = (kind: string, all: readonly string[], one: unknown) => {
    if (typeof one !== "string" || !all.includes(one)) return false;
    const k = `${kind}_${one}`; out[k] = Math.min(MOST, (out[k] ?? 0) + 1); return true;
  };
  if (!pages.every((p) => add("page", Object.values(PAGES), p)) || !clicks.every((c) => add("click", CLICKS, c))) return null;
  if (visit) {
    if (!add("from", SOURCES, visit.from) || !add("on", DEVICES, visit.device)) return null;
    out.visits = 1; if (visit.new === true) out.fresh = 1;
  }
  return Object.keys(out).length ? out : null;
}

/** Where a visit came from, as one word of the list. */
export function source(referrer: string, own: string): string {
  let host = "";
  try { host = new URL(referrer).hostname; } catch { return "direct"; }
  if (host === own) return "direct";
  const known = SOURCES.find((s) => new RegExp(`(^|\\.)${s}\\.`).test(host));
  return known ?? (/(^|\.)(fb|messenger)\./.test(host) ? "facebook" : host === "youtu.be" ? "youtube" : "other");
}

/** One day as the dashboard gets it. */
export type Day = { day: number; site: Record<string, number>; app: { requests: number; ms: number; people: number; use: Record<string, number> } };
/** Days since 1970 in Ulaanbaatar, as the database rules count them. */
export const dayOf = (now: number) => Math.floor((now + 8 * 36e5) / 864e5);
