// Speech without the internet in the real app (Linux, X11), with the real recogniser: a recorded sentence comes from the
// microphone, the field is a page in Chromium. Nobody is signed in, nothing was agreed to, and there is no server.
// Then the page «Яриа таних горим» in Chromium, with a small app behind it, for the pictures.
// Needs a debug build (cargo build), Xvfb, openbox, xdotool, dbus-launch, scrot, pulseaudio, Playwright, and scripts/voices.py's folder.
// Usage: ZEV_VOICES=<folder> NODE_PATH=$(npm root -g) node desktop/tests/offline.mjs <folder for pictures>. ONLY=page makes only the pictures.
import { createRequire } from "node:module";
import { execFileSync, spawn } from "node:child_process";
import { createServer } from "node:http";
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, extname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import assert from "node:assert/strict";
const { chromium } = createRequire(import.meta.url)("playwright");
const here = resolve(dirname(fileURLToPath(import.meta.url)), ".."), out = resolve(process.argv[2]), home = mkdtempSync(join(tmpdir(), "zev-off-"));
mkdirSync(out, { recursive: true });
let browser;
const wait = (ms) => new Promise((done) => setTimeout(done, ms)), until = async (what, look) => { for (let i = 0; i < 100; i++) { const v = await look(); if (v) return v; await wait(100); } throw new Error(`Never: ${what}`); };

// ---------- the app ----------
if (process.env.ONLY !== "page") {
const asked = [], server = createServer((q, r) => { asked.push(q.url); r.writeHead(503).end(); });
await new Promise((done) => server.listen(0, "127.0.0.1", done));
const base = `http://127.0.0.1:${server.address().port}`, display = ":79", env = { ...process.env, DISPLAY: display, HOME: home, XDG_CONFIG_HOME: home, XDG_DATA_HOME: home, ZEV_API_BASE_URL: base, ZEV_AUTH_BASE_URL: base, NO_AT_BRIDGE: "1", LC_ALL: "C.UTF-8" };
delete env.WAYLAND_DISPLAY;
// The microphone is what a loudspeaker plays that nobody hears, as fast as a person speaks.
writeFileSync(join(home, ".asoundrc"), "pcm.!default { type pulse }\nctl.!default { type pulse }\n");
writeFileSync(join(home, "sound.pa"), `load-module module-native-protocol-unix auth-anonymous=1 socket=${home}/sound\nload-module module-null-sink sink_name=voice\nset-default-source voice.monitor\n`); env.PULSE_SERVER = `unix:${home}/sound`; env.PULSE_RUNTIME_PATH = home;
const speak = () => new Promise((done) => start("paplay", "--device=voice", join(here, "../native/zev-asr/tests/mn.wav")).once("exit", done));
const folder = join(home, "com.zevqora.zevvoice.desktop"); mkdirSync(folder, { recursive: true }); writeFileSync(join(folder, "settings.json"), JSON.stringify({ hear: "offline", sounds: false }));
const running = [], start = (what, ...args) => { const p = spawn(what, args, { env, stdio: ["ignore", "ignore", "pipe"] }); p.stderr.on("data", () => {}); running.push(p); return p; };
const x = (...args) => execFileSync("xdotool", args.map(String), { env }).toString().trim(), key = (...k) => x("key", "--clearmodifiers", ...k), shot = (name) => execFileSync("scrot", ["-o", join(out, `${name}.png`)], { env });

try {
  start("Xvfb", display, "-screen", "0", "1000x700x24"); await wait(1500); start("openbox"); start("pulseaudio", "-n", "-F", join(home, "sound.pa"), "--exit-idle-time=-1", "--daemonize=no", "--disallow-exit"); await wait(1500);
  const bus = execFileSync("dbus-launch", { env }).toString().match(/DBUS_SESSION_BUS_ADDRESS=(.*)\nDBUS_SESSION_BUS_PID=(\d+)/); env.DBUS_SESSION_BUS_ADDRESS = bus[1]; running.push({ kill: () => process.kill(+bus[2]) });
  const zev = start(join(here, "target/debug/zev-voice"), "--hidden"); await wait(4000);
  browser = await chromium.launch({ headless: false, env, args: ["--no-sandbox", "--window-size=800,500", "--window-position=60,30"] });
  const page = await browser.newPage({ viewport: null }); await page.setContent(`<title>Field</title><textarea id=t style="width:95%;height:180px;font:18px sans-serif"></textarea><script>sent=0;addEventListener("keydown",e=>{if(e.key==="Enter")sent++})</script>`); await page.bringToFront(); await page.focus("#t"); await wait(800);
  const field = () => page.inputValue("#t"), good = (t) => t.startsWith("Пирамид") && t.includes("бүрийн") && t.includes("байдаг");
  key("ctrl+alt+z"); await wait(600); const over = speak(); await wait(2500); shot("offline-listening"); await over; key("ctrl+alt+z"); const at = Date.now();
  const text = await until("the text in the field", async () => (await field()).trim()).catch((e) => { shot("offline-failed"); throw e; }); const took = Date.now() - at; await wait(400); shot("offline-written");
  assert.ok(good(text), text); assert.equal(text.split("Пирамид").length, 2, "once"); assert.equal(await page.evaluate(() => sent), 0);
  console.log(`ok   spoken without the internet, ${took} ms after the last word on this computer: ${text}`);
  await page.fill("#t", ""); await page.focus("#t"); key("ctrl+alt+z"); await wait(500); speak(); await wait(3000); key("Escape"); await wait(2500); assert.equal(await field(), ""); console.log("ok   broken off: nothing comes");
  // It is the user's own time: what was heard is counted on this computer, and when the month is gone it does not listen here either.
  const kept = () => JSON.parse(readFileSync(join(folder, "settings.json"), "utf8")), spent = kept().minutes; assert.deepEqual([spent.used, spent.owed], [5, 5], "one sentence, and not the one that was broken off");
  zev.kill(); await wait(800); writeFileSync(join(folder, "settings.json"), JSON.stringify({ ...kept(), minutes: { ...spent, used: 900, today: 60 } })); start(join(here, "target/debug/zev-voice"), "--hidden"); await wait(4000);
  await page.focus("#t"); key("ctrl+alt+z"); await wait(500); shot("offline-gone"); await speak(); key("ctrl+alt+z"); await wait(1500); assert.equal(await field(), ""); assert.equal(kept().minutes.used, 900); console.log("ok   the month is gone: nothing is heard here either"); key("Escape");
  // The window asks for prices and the way to sign in when it starts, and says nothing about anybody. That is all.
  assert.deepEqual(asked.filter((p) => p !== "/v1/config"), [], "the server was asked"); console.log("ok   nothing was sent");
} finally { await browser?.close().catch(() => {}); for (const p of running.reverse()) try { p.kill(); } catch {} await wait(500); rmSync(home, { recursive: true, force: true }); server.close(); }
}

// ---------- the page ----------
const kinds = { ".html": "text/html", ".js": "text/javascript", ".css": "text/css", ".svg": "image/svg+xml", ".webp": "image/webp" }, web = createServer((q, r) => { try { const f = join(here, "ui", new URL(q.url, "http://x").pathname), body = readFileSync(f); r.writeHead(200, { "Content-Type": kinds[extname(f)] || "application/octet-stream" }).end(body); } catch { r.writeHead(404).end(); } });
await new Promise((done) => web.listen(0, "127.0.0.1", done));
browser = await chromium.launch();
try {
  for (const theme of ["day", "night"]) {
    const page = await browser.newPage({ viewport: { width: 1060, height: 720 }, deviceScaleFactor: 2 }); page.on("pageerror", (e) => { throw e; });
    await page.addInitScript((theme) => {
      const now = { agreed: false, taken: [], configured: true, email: "a@example.mn", google: false, ready: true, shortcut: "Ctrl+Alt+Z", edit: "Ctrl+Alt+X", letters: "Ctrl+Alt+C", copied: "Ctrl+Alt+V", ask: "Ctrl+Alt+A", mic: ["", ""], script: "cyrillic", mode: "raw", hear: "auto", voice: "", sounds: false, autostart: false, words: 0, theme, loaded: true, color: "#179bfc", small: false, spot: true, style: { words: [], snippets: [], small: false, open: false, fit: true }, version: "0", update: { state: "none" } };
      const files = [{ pack: "mn", langs: ["mn"], ready: false, bytes: 38_600_000, coming: null, failed: null }, { pack: "en", langs: ["en", "ru"], ready: false, bytes: 39_200_000, coming: null, failed: null }], on = {}; window.did = [];
      window.__TAURI__ = { core: { invoke: async (what, a) => { did.push([what, a]); if (what === "state") return structuredClone(now); if (what === "voice_list") return structuredClone(files); if (what === "agree") now.agreed = a.yes; if (what === "set_hear") Object.assign(now, a); if (what === "voice_file") { const f = files.find((f) => f.pack === a.pack); if (a.action === "get") { f.coming = 42; f.failed = null; on.voices({ payload: structuredClone(files) }); } if (a.action === "stop") f.coming = null; if (a.action === "remove") f.ready = false; } return null; } }, event: { listen: async (n, f) => { on[n] = f; } } };
      window.wrong = () => { Object.assign(files[0], { coming: null, failed: "no_network" }); on.voices({ payload: structuredClone(files) }); };
      window.come = () => { for (const f of files) Object.assign(f, { ready: true, coming: null }); on.voices({ payload: structuredClone(files) }); };
    }, theme);
    await page.goto(`http://127.0.0.1:${web.address().port}/index.html`); await page.waitForTimeout(600); const shows = (t) => page.locator("#hear").getByText(t, { exact: true });
    const gets = () => page.evaluate(() => did.filter(([w, a]) => w === "voice_file" && a.action === "get").length);
    assert.ok(await page.isHidden("#better"), "first whether anything may be sent"); assert.equal(await gets(), 0); await page.click("#yes"); await page.waitForTimeout(400); assert.equal(await gets(), 1, "Mongolian comes by itself, once");
    assert.equal(await page.textContent("#betterhow"), "Татаж байна… 42%"); assert.ok(await page.isHidden("#betterrow")); await page.locator("#better").scrollIntoViewIfNeeded(); await page.screenshot({ path: join(out, `better-${theme}.png`) });
    await page.evaluate(() => wrong()); assert.equal(await gets(), 1, "no second try by itself"); assert.ok(await page.isVisible("#betteryes")); await page.screenshot({ path: join(out, `better-failed-${theme}.png`) }); await page.click("#betterno"); assert.ok(await page.isHidden("#better")); await page.evaluate(() => hearing()); assert.equal(await gets(), 1, "a no is a no");
    await page.click('#nav [value="keys"]'); await page.click('.open[value="hear"]'); await shows("Хэл татвал илүү зөв танина, интернэтгүй ч ажиллана.").waitFor(); await page.waitForTimeout(500); await page.screenshot({ path: join(out, `hear-${theme}.png`) });
    await page.locator("#voicefiles .line").first().getByRole("button").click(); await shows("Татаж байна… 42%").waitFor(); await page.locator("#hearways button", { hasText: "Зөвхөн офлайн" }).click(); await shows("Офлайн ярихын тулд дээрээс хэлээ татна уу.").waitFor();
    await page.evaluate(() => come()); await page.locator("#voicepick button", { hasText: "English" }).click(); await page.waitForTimeout(500);
    assert.deepEqual(await page.evaluate(() => did.filter(([w]) => w === "set_hear").at(-1)[1]), { hear: "offline", voice: "en" }); await page.screenshot({ path: join(out, `hear-ready-${theme}.png`) });
    await page.click('#nav [value="speak"]'); assert.ok(await page.isVisible("#use") && !(await page.isVisible("#consent")), "nothing to agree to"); await page.close();
  }
  console.log("ok   the page");
} finally { await browser.close(); web.close(); }
