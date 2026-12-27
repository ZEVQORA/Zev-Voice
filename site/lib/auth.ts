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

/** For the dashboard only. The sign-in token is good for an hour; whether it opens anything is decided by the database. */
export async function signIn(email: string, password: string): Promise<{ token: string } | "wrong" | "network"> {
  try {
    const r = await fetch(`https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=${KEY}`, {
      method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ email, password, returnSecureToken: true }), referrerPolicy: "no-referrer",
    });
    const a = await r.json().catch(() => null);
    return r.ok && a?.idToken ? { token: a.idToken } : r.status >= 500 ? "network" : "wrong";
  } catch { return "network"; }
}
