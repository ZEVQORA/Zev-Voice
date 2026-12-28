// node --test tests/login.test.mjs (Node 24). The Firebase exchange is simulated.
import { registerHooks } from "node:module";
import assert from "node:assert/strict";
import test from "node:test";
import { NextRequest } from "next/server.js";

registerHooks({ resolve(specifier, context, next) {
  if (specifier === "next/server") return next("next/server.js", context);
  if (/^(?:@\/lib\/|\.\/)(auth|entry|site)$/.test(specifier))
    return next(new URL("../lib/" + specifier.split("/").pop() + ".ts", import.meta.url).href, context);
  return next(specifier, context);
} });
const { POST } = await import("../app/api/session/route.ts");
const { remember, restore, refreshLogin, forget } = await import("../lib/login.ts");
const { MARKER, KEEP, hasMember } = await import("../lib/entry.ts");
const host = "zev.example", url = "https://" + host;
const token = "mock." + Buffer.from(JSON.stringify({ email: "user@example.test", email_verified: true, exp: 1900000000 })).toString("base64url") + ".mock";
const initial = { token, email: "user@example.test", refresh: "mock-refresh", confirmed: true };
function send(body, headers = {}) {
  return POST(new NextRequest(url + "/api/session", { method: "POST", body: JSON.stringify(body),
    headers: { host, origin: url, "x-zev-session": "1", "content-type": "application/json", ...headers } }));
}

test("reject cross-origin or incomplete requests without consulting Firebase", async () => {
  const body = { action: "start", refresh: initial.refresh };
  assert.equal((await send(body, { origin: "https://another.example" })).status, 403);
  assert.equal((await send(body, { "x-zev-session": "" })).status, 403);
  assert.equal((await send({ action: "resume", id: crypto.randomUUID() })).status, 401);
});

test("remember, restart, refresh, network interruption, account switching and logout", async (t) => {
  const jar = new Map(), tab = new Map();
  let blocked = false, failure = "", lastEnd;
  const cookies = () => [...jar.values()].map(c => c.name + "=" + encodeURIComponent(c.value)).join("; ");
  globalThis.document = {
    documentElement: { toggleAttribute() {} },
    get cookie() { return jar.has(MARKER) ? MARKER + "=" + jar.get(MARKER).value : ""; },
    set cookie(v) { assert.match(v, /Max-Age=0/); jar.delete(MARKER); },
  };
  Object.defineProperty(globalThis, "sessionStorage", { configurable: true, value: {
    getItem: key => tab.get(key), setItem: (key, value) => tab.set(key, value), removeItem: key => tab.delete(key),
  } });
  t.mock.method(globalThis, "fetch", async (path, options) => {
    if (path !== "/api/session") {
      assert.equal(new URL(path).host, "securetoken.googleapis.com");
      assert.equal(options.body.get("refresh_token"), initial.refresh);
      return failure ? Response.json({ error: { message: failure } }, { status: 400 })
        : Response.json({ id_token: token, refresh_token: initial.refresh });
    }
    const body = JSON.parse(options.body);
    const run = async () => {
      const response = await send(body, { cookie: cookies() });
      assert.match(response.headers.get("cache-control"), /no-store/);
      for (const cookie of response.cookies.getAll()) {
        assert.ok(cookie.secure && cookie.sameSite === "strict");
        if (cookie.name !== MARKER) assert.ok(cookie.httpOnly);
        if (!blocked) cookie.maxAge ? jar.set(cookie.name, cookie) : jar.delete(cookie.name);
      }
      return response;
    };
    const call = run();
    if (body.action === "end") lastEnd = call;
    return call;
  });
  assert.equal(await restore(), null);
  const user = await remember(initial);
  assert.ok(user.login && hasMember());
  assert.equal(jar.get(MARKER).maxAge, 30 * 86400);
  assert.equal(tab.size, 0);
  tab.clear();
  assert.deepEqual(await restore(), user);
  assert.equal((await refreshLogin(user)).refresh, "");
  failure = "UNAVAILABLE";
  await assert.rejects(restore(), reason => reason === "network");
  assert.ok(hasMember());
  failure = "";
  const other = await remember(initial);
  forget(user.login);
  assert.deepEqual(await restore(), other);
  forget(other.login);
  assert.equal(hasMember(), false);
  await lastEnd;
  assert.equal(jar.size, 0);
  assert.equal(await restore(), null);
  tab.set(KEEP, JSON.stringify(initial));
  assert.ok((await restore()).login);
  assert.equal(tab.size, 0);
  failure = "TOKEN_EXPIRED";
  assert.equal(await restore(), null);
  await lastEnd;
  assert.equal(jar.size, 0);
  failure = "";
  blocked = true;
  assert.deepEqual(await remember(initial), initial);
  assert.ok(hasMember());
  forget();
  assert.equal(hasMember(), false);
});
