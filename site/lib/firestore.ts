import { KEY } from "./auth";

/** Server only. The database, asked with somebody's own sign-in: what they may do is decided by firebase/firestore.rules, not here. */
export const DOCS = "projects/zev-voice/databases/(default)/documents";
const local = process.env.FIRESTORE_EMULATOR_HOST, people = process.env.FIREBASE_AUTH_EMULATOR_HOST; // Google's own names for tests
const ROOT = local ? `http://${local}` : "https://firestore.googleapis.com";
export const ask = (what: "commit" | "batchGet", bearer: string, body: object) =>
  fetch(`${ROOT}/v1/${DOCS}:${what}`, { method: "POST", headers: { Authorization: bearer, "Content-Type": "application/json" }, body: JSON.stringify(body), cache: "no-store", signal: AbortSignal.timeout(5000) });

let token = "", until = 0;
/** The counter's own small account. It can add to site_stats and do nothing else. Null when it is not set up. */
export async function counter(): Promise<string | null> {
  const email = process.env.ZEV_COUNTER_EMAIL, password = process.env.ZEV_COUNTER_PASSWORD;
  if (!email || !password) return null;
  if (Date.now() > until) {
    const r = await fetch(`${people ? `http://${people}/` : "https://"}identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=${KEY}`, {
      method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ email, password, returnSecureToken: true }), cache: "no-store", signal: AbortSignal.timeout(5000),
    });
    if (!r.ok) throw new Error(`counter sign-in ${r.status}`);
    const a = await r.json(); token = a.idToken; until = Date.now() + (Number(a.expiresIn) - 300) * 1000;
  }
  return "Bearer " + token;
}
