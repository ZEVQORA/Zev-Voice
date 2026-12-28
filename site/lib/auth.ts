import { OLD, SITE } from "./site";

/**
 * Completes the links in Firebase's emails. The key is the public one every app carries (app/web-key.txt, kept equal
 * by tests/test_web_key.py): it can only sign people in and names our project, so a link cannot bring its own.
 */
export const KEY = "AIzaSyAMyBhXzhi02LSNVwyye0-nl4UZ60bZ7oc";
export type AuthError = "used" | "weak" | "network" | "failed";

async function call(method: "update" | "resetPassword", body: object): Promise<{ email?: string }> {
  let answer: Response;
  try {
    answer = await fetch(`https://identitytoolkit.googleapis.com/v1/accounts:${method}?key=${KEY}`, {
      method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body), referrerPolicy: "no-referrer",
    });
  } catch { throw "network" satisfies AuthError; }
  const data = await answer.json().catch(() => null);
  if (answer.ok) return data ?? {};
  const code: string = data?.error?.message ?? "";
  throw (/OOB_CODE|USER_DISABLED|USER_NOT_FOUND/.test(code) ? "used" : code.startsWith("WEAK_PASSWORD") || code.startsWith("PASSWORD_DOES_NOT_MEET") ? "weak" : "failed") satisfies AuthError;
}
/** Confirms an address, or takes back a changed one. Uses the link up. */
export const applyCode = (oobCode: string) => call("update", { oobCode });
/** Whose password this link changes. Does not use the link up. */
export const checkReset = (oobCode: string) => call("resetPassword", { oobCode });
export const saveReset = (oobCode: string, newPassword: string) => call("resetPassword", { oobCode, newPassword });

/** Our own server. The site talks to it with the visitor's own sign-in, like the apps (its ZEV_CORS_ORIGINS lets this site in). */
export const API = process.env.NEXT_PUBLIC_ZEV_API ?? "https://api.zev-voice.xyz";
const GOOGLE = "https://identitytoolkit.googleapis.com/v1/accounts:";
export type Trouble = "wrong" | "exists" | "weak" | "wait" | "again" | "network" | "failed";
export type Session = { login?: string; token: string; refresh: string; email: string; until: number; confirmed: boolean; /** Signed in with Google: there is no password to ask for. */ google?: boolean };

async function post(url: string, body: object, token?: string): Promise<Record<string, string>> {
  let r: Response;
  try {
    r = await fetch(url, { method: "POST", headers: { "Content-Type": "application/json", ...(token ? { Authorization: "Bearer " + token } : {}) }, body: JSON.stringify(body), referrerPolicy: "no-referrer", signal: AbortSignal.timeout(20000) });
  } catch { throw "network" satisfies Trouble; }
  const a = await r.json().catch(() => null);
  if (r.ok) return a ?? {};
  const code = String(a?.error?.message ?? "");
  throw (/EMAIL_EXISTS/.test(code) ? "exists" : /^(WEAK_PASSWORD|PASSWORD_DOES_NOT_MEET)/.test(code) ? "weak" : /TOO_MANY_ATTEMPTS/.test(code) ? "wait" : /CREDENTIAL_TOO_OLD|TOKEN_EXPIRED|USER_NOT_FOUND|INVALID_REFRESH_TOKEN|INVALID_ID_TOKEN|USER_DISABLED/.test(code) ? "again"
    : /INVALID_LOGIN_CREDENTIALS|INVALID_PASSWORD|EMAIL_NOT_FOUND|INVALID_EMAIL|MISSING_PASSWORD/.test(code) ? "wrong" : r.status >= 500 ? "network" : "failed") satisfies Trouble;
}
/** What the token says about its owner. Read for the screen only: the server and the database check it themselves. */
function claims(token: string): Record<string, unknown> {
  try { return JSON.parse(new TextDecoder().decode(Uint8Array.from(atob(token.split(".")[1].replace(/-/g, "+").replace(/_/g, "/")), (c) => c.charCodeAt(0)))); } catch { return {}; }
}
export const session = (token: string, refresh: string): Session => {
  const c = claims(token); return { token, refresh, email: String(c.email ?? ""), until: Number(c.exp ?? 0) * 1000, confirmed: c.email_verified === true, google: (c.firebase as { sign_in_provider?: string } | undefined)?.sign_in_provider === "google.com" };
};

/** Google's page, and back to app/auth/google: the one address of this site that Google knows. The phones come back to it too. */
const ASKED = "zev-google", BACK = "/auth/google";
/** Google knows the old address, which hands its answer on to this one. */
const back = () => (location.origin === SITE ? OLD : location.origin) + BACK;
/** The server says whether Google is switched on. Until it does there is no button. */
export const hasGoogle = () => fetch(API + "/v1/config").then((r) => r.json()).then((c) => c?.google === true, () => false);
/** Firebase wants this tab's own session id back together with the answer, so an answer from anywhere else opens nothing. */
export async function askGoogle(): Promise<void> {
  const a = await post(`${GOOGLE}createAuthUri?key=${KEY}`, { providerId: "google.com", continueUri: back(), oauthScope: "email", customParameter: { prompt: "select_account" } });
  if (!a.sessionId || !a.authUri?.startsWith("https://accounts.google.com/")) throw "failed" satisfies Trouble;
  try { sessionStorage.setItem(ASKED, a.sessionId); } catch { throw "failed" satisfies Trouble; }
  location.assign(a.authUri);
}
/** The session this tab went to Google with. Good for one answer; null when an app asked. */
export function askedGoogle(): string | null {
  try { const s = sessionStorage.getItem(ASKED); sessionStorage.removeItem(ASKED); return s; } catch { return null; }
}
export async function enterGoogle(query: string, sessionId: string): Promise<Session> {
  const a = await post(`${GOOGLE}signInWithIdp?key=${KEY}`, { requestUri: `${back()}?${query}`, sessionId, returnSecureToken: true });
  if (!a.idToken || !a.refreshToken) throw "failed" satisfies Trouble;
  return session(a.idToken, a.refreshToken);
}
/** Signs in, or makes an account and signs in. */
export async function enter(how: "signInWithPassword" | "signUp", email: string, password: string): Promise<Session> {
  const a = await post(`${GOOGLE}${how}?key=${KEY}`, { email, password, returnSecureToken: true });
  if (!a.idToken || !a.refreshToken) throw "failed" satisfies Trouble;
  return session(a.idToken, a.refreshToken);
}
/** A fresh token: after an hour, after the address was confirmed and after a payment, because the plan stands in the token. */
export async function renew(s: Session): Promise<Session> {
  const a = await post(`https://securetoken.googleapis.com/v1/token?key=${KEY}`, { grant_type: "refresh_token", refresh_token: s.refresh });
  return session(a.id_token, a.refresh_token ?? s.refresh);
}
/** The letter with the link: our own one, or Firebase's plain one when our mail is not set up. */
export const sendLink = (s: Session) => post(`${API}/v1/confirm-email`, {}, s.token).catch(() => post(`${GOOGLE}sendOobCode?key=${KEY}`, { requestType: "VERIFY_EMAIL", idToken: s.token }));
/** Never says whether the address has an account. Our own letter, or Firebase's when ours cannot go out. */
export const sendReset = (email: string) => post(`${API}/v1/reset-password`, { email }).catch(() => post(`${GOOGLE}sendOobCode?key=${KEY}`, { requestType: "PASSWORD_RESET", email })).catch((e: Trouble) => { if (e !== "wrong" && e !== "again") throw e; });
/** For good. What our server keeps with the account goes first; when that fails nothing else is deleted. */
export async function removeAccount(s: Session, password: string): Promise<void> {
  // Without a password it has to be a fresh sign-in, or Google refuses. Looked at first, so that nothing is deleted by halves.
  if (s.google && Date.now() / 1000 - Number(claims(s.token).auth_time ?? 0) > 240) throw "again" satisfies Trouble;
  const now = s.google ? (s.login ? s : await renew(s)) : await enter("signInWithPassword", s.email, password);
  let r: Response;
  try { r = await fetch(`${API}/v1/words`, { method: "DELETE", headers: { Authorization: "Bearer " + now.token } }); } catch { throw "network" satisfies Trouble; }
  if (!r.ok && r.status !== 403) throw "failed" satisfies Trouble; // 403: the address was never confirmed, so nothing is kept
  await post(`${GOOGLE}delete?key=${KEY}`, { idToken: now.token });
}

/** For the dashboard only. The sign-in token is good for an hour; whether it opens anything is decided by the database. */
export const signIn = (email: string, password: string): Promise<{ token: string } | "wrong" | "network"> =>
  enter("signInWithPassword", email, password).then((s) => ({ token: s.token }), (e: Trouble) => (e === "network" ? "network" : "wrong"));
