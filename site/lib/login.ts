import { renew, session, type Session, type Trouble } from "./auth";
import { CHANGED, KEEP, loginId, MARKER, markMember } from "./entry";

async function request(body: object, leaving = false) {
  let r: Response;
  try {
    r = await fetch("/api/session", {
      method: "POST", credentials: "same-origin", cache: "no-store", keepalive: leaving,
      headers: { "Content-Type": "application/json", "X-Zev-Session": "1" },
      body: JSON.stringify(body), signal: AbortSignal.timeout(15000),
    });
  } catch { throw "network" satisfies Trouble; }
  if (!r.ok) throw (r.status === 401 ? "again" : "network") satisfies Trouble;
  return await r.json() as { id: string; token: string };
}

function notify() {
  markMember();
  try { localStorage.setItem(CHANGED, crypto.randomUUID()); } catch {}
}

function tab(s: Session | null) {
  try {
    if (s?.refresh) sessionStorage.setItem(KEEP, JSON.stringify(s));
    else sessionStorage.removeItem(KEEP);
  } catch {}
}

/** If cookies are blocked, the previous tab-only sign-in still works. */
export async function remember(s: Session): Promise<Session> {
  try {
    const { token, id } = await request({ action: "start", refresh: s.refresh });
    if (id && token && loginId() === id) {
      tab(null);
      notify();
      return { ...session(token, ""), login: id };
    }
  } catch (why) { if (why === "again") throw why; }
  tab(s);
  markMember();
  return s;
}

export function forget(id: string | undefined) {
  tab(null);
  if (id && id === loginId()) {
    // Remove the marker immediately, even offline. Never send a token through localStorage.
    document.cookie = MARKER + "=; Path=/; Max-Age=0; Secure; SameSite=Strict";
    void request({ action: "end", id }, true).catch(() => {});
    notify();
  } else markMember();
}

async function resume(id: string): Promise<Session> {
  const result = await request({ action: "resume", id });
  if (id !== loginId() || id !== result.id || !result.token) throw "again" satisfies Trouble;
  return { ...session(result.token, ""), login: id };
}

export async function restore(): Promise<Session | null> {
  const id = loginId();
  if (id) {
    tab(null);
    try { return await resume(id); }
    catch (why) {
      if (why !== "again") throw why;
      forget(id);
      return null;
    }
  }
  let old: Session | null = null;
  try { old = JSON.parse(sessionStorage.getItem(KEEP) ?? "null"); } catch {}
  if (!old?.refresh) return null;
  try { return await remember(old); }
  catch (why) { if (why !== "again") throw why; tab(null); return null; }
}

export async function refreshLogin(s: Session): Promise<Session> {
  if (s.login) return resume(s.login);
  const next = await renew(s);
  try { if (JSON.parse(sessionStorage.getItem(KEEP) ?? "null")?.refresh === s.refresh && !loginId()) tab(next); } catch {}
  return next;
}
