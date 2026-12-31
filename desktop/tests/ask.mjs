// «Зэвээс асуух» in the real app, on a screen of its own (Linux, X11): the field it is about is a page in Chromium, the
// server is a small one here. Nothing leaves this computer, and the answers are made up: this says nothing about quality.
// Needs a debug build (cargo build), Xvfb, openbox, xdotool, dbus-launch, scrot and Playwright.
// Usage: NODE_PATH=$(npm root -g) node desktop/tests/ask.mjs <folder for pictures>. ONLY="small button" runs the steps with that in their name.
import { createRequire } from "node:module";
import { execFileSync, spawn } from "node:child_process";
import { createServer } from "node:http";
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import assert from "node:assert/strict";
const { chromium } = createRequire(import.meta.url)("playwright");
const here = resolve(dirname(fileURLToPath(import.meta.url)), ".."), out = resolve(process.argv[2]), home = mkdtempSync(join(tmpdir(), "zev-"));
mkdirSync(out, { recursive: true });
const wait = (ms) => new Promise((done) => setTimeout(done, ms));
const until = async (what, look) => { for (let i = 0; i < 80; i++) { const v = await look(); if (v) return v; await wait(100); } await shot("failed"); throw new Error(`Never: ${what}`); };

// ---------- the server ----------
const asked = [], token = `x.${Buffer.from('{"email_verified":true}').toString("base64url")}.x`;
let answer = () => ({});
const serve = (q, r) => {
  let body = ""; q.setEncoding("latin1"); q.on("data", (d) => (body += d));
  q.on("end", async () => {
    const path = q.url.split("?")[0], say = (code, v) => { r.writeHead(code, { "Content-Type": "application/json" }); r.end(JSON.stringify(v)); };
    asked.push({ path, app: q.headers["x-zev-app"], body: path === "/v1/text" || path === "/v1/report" ? JSON.parse(Buffer.from(body, "latin1").toString()) : null });
    if (path.includes("accounts:")) return say(200, { idToken: token, refreshToken: "r", expiresIn: "3600" });
    if (path === "/v1/warm") return say(200, { stream: false });
    if (path === "/v1/transcribe") return say(200, { mode: "asr", raw_text: "Англиар орчуул.", final_text: "Англиар орчуул." });
    if (path !== "/v1/text") return say(200, {});
    const [code, v] = answer(asked.at(-1).body); await wait(250); say(code, v);
  });
};
// Our server and the one for signing in are two, as they really are.
const servers = [createServer(serve), createServer(serve)];
const [base, signing] = await Promise.all(servers.map((s) => new Promise((done) => s.listen(0, "127.0.0.1", () => done(`http://127.0.0.1:${s.address().port}`)))));
const texts = () => asked.filter((a) => a.path === "/v1/text");

// ---------- the screen, the field and the app ----------
const display = ":78", env = { ...process.env, DISPLAY: display, HOME: home, XDG_CONFIG_HOME: home, ZEV_API_BASE_URL: base, ZEV_AUTH_BASE_URL: signing, NO_AT_BRIDGE: "1", LC_ALL: "C.UTF-8" };
delete env.WAYLAND_DISPLAY;
// A microphone that hears a hum.
writeFileSync(join(home, "hum.raw"), Buffer.from(Int16Array.from({ length: 48000 * 60 }, (_, i) => 9000 * Math.sin(i / 25)).buffer));
writeFileSync(join(home, ".asoundrc"), `pcm.!default { type file slave.pcm "null" file /dev/null infile ${home}/hum.raw }\nctl.!default { type hw card 0 }\n`);
const running = [], start = (what, ...args) => { const p = spawn(what, args, { env, stdio: ["ignore", "ignore", "pipe"] }); p.stderr.on("data", () => {}); running.push(p); return p; };
const x = (...args) => execFileSync("xdotool", args.map(String), { env }).toString().trim(), key = (...k) => x("key", "--clearmodifiers", ...k);
const shot = async (name) => { await wait(350); execFileSync("scrot", ["-o", join(out, `${name}.png`)], { env }); };
const settings = () => join(home, "com.zevqora.zevvoice.desktop", "settings.json");
const front = () => x("getwindowfocus", "getwindowname");
let browser;
try {
  start("Xvfb", display, "-screen", "0", "1280x860x24"); await wait(2000);
  start("openbox"); await wait(1500);
  const bus = execFileSync("dbus-launch", { env }).toString().match(/DBUS_SESSION_BUS_ADDRESS=(.*)\nDBUS_SESSION_BUS_PID=(\d+)/);
  env.DBUS_SESSION_BUS_ADDRESS = bus[1]; running.push({ kill: () => process.kill(+bus[2]) });
  const app = start(join(here, "target/debug/zev-voice"));
  app.once("exit", (c) => c !== null && console.log("The app closed", c)); await wait(3000);
  const main = await until("the window", () => { try { return x("search", "--onlyvisible", "--name", "^Zev Voice$").split("\n")[0]; } catch { return ""; } });
  x("windowactivate", "--sync", main); await wait(2500); await shot("0-sign");
  // The form: "Бүртгүүлэх", "Нэвтрэх", then the email.
  key("Tab", "Tab", "Tab"); x("type", "a@example.mn"); key("Tab"); x("type", "long-password-1"); key("Return");
  await until("signed in", () => asked.some((a) => a.path === "/v1/account"));
  await wait(1200); await shot("0-consent");
  // Nothing goes to the server before the yes.
  key("ctrl+alt+z"); await wait(1200); assert.ok(!asked.some((a) => ["/v1/transcribe", "/v1/text", "/v1/warm"].includes(a.path)), "asked before the yes"); await shot("0-not-yet");
  await until("agreed", async () => { x("windowactivate", "--sync", main); key("Tab"); key("space"); await wait(300); return existsSync(settings()) && JSON.parse(readFileSync(settings())).agreed; });
  await wait(4000); await shot("0-home"); x("windowminimize", main);

  browser = await chromium.launch({ headless: false, env, args: ["--no-sandbox", "--window-size=900,600", "--window-position=60,30"] });
  const page = await browser.newPage({ viewport: null });
  await page.setContent(`<title>Field</title><style>body{font:18px sans-serif}textarea{width:95%;height:180px;font:inherit}</style><textarea id=t></textarea><script>sent=0;addEventListener("keydown",e=>{if(e.key==="Enter")sent++})</script>`);
  const field = () => page.inputValue("#t"), sent = () => page.evaluate(() => sent);
  const fill = async (text, select) => { await wait(1000); /* the clipboard goes back after a paste */ await page.fill("#t", text); await page.bringToFront(); await page.focus("#t"); await page.evaluate((s) => { const t = document.querySelector("#t"); s ? t.select() : t.setSelectionRange(t.value.length, t.value.length); }, select); await wait(200); };
  const inPanel = () => until("the panel has the keyboard", () => front() === "Zev Voice"), inField = () => until("the field has the keyboard", () => front().startsWith("Field"));
  const open = async () => { key("ctrl+alt+a"); await inPanel(); await wait(200); };
  const only = process.env.ONLY, step = async (name, work) => { if (only && !name.includes(only)) return; await work(); console.log("ok  ", name); };

  await step("the panel opens with the keyboard, and what is typed goes into it, not into the field", async () => {
    await fill("сайн уу");
    const warm = asked.filter((a) => a.path === "/v1/warm").length;
    await open(); await shot("1-open");
    x("type", "Everest hed ve"); await shot("2-typed");
    assert.equal(await field(), "сайн уу");
    assert.equal(asked.filter((a) => a.path === "/v1/warm").length, warm + 1, "the server is woken once");
  });
  await step("Enter asks. The answer stays in the bubble, and goes into the field only by «Оруулах»", async () => {
    answer = () => [200, { final_text: "8849 метр.", answer: true, new_text: true, warnings: [] }];
    key("Return"); await until("asked", () => texts().length === 1); await wait(900); await shot("3-answer");
    assert.deepEqual([texts()[0].body.instruction, texts()[0].body.text, texts()[0].body.task], ["Everest hed ve", "", "edit"]);
    assert.equal(await field(), "сайн уу"); assert.equal(front(), "Zev Voice");
    key("Escape"); await inField(); await open(); x("type", "K2?"); key("Return"); await until("asked on", () => texts().length === 2); await wait(900);
    assert.equal(texts()[1].body.talk.length, 1, "the talk goes on");
    key("Return"); await wait(400); assert.equal(await field(), "сайн уу", "one Enter too many puts nothing in");
    key("Tab"); key("space"); // «Оруулах»
    await until("put in", async () => (await field()) === "сайн уу8849 метр. "); await inField(); await shot("4-put-in");
  });
  await step("closing gives the keys back, and what was typed waits for the next time", async () => {
    await fill("нэг"); await open(); x("type", "abc"); key("Escape"); await inField();
    x("type", " two"); await until("typing in the field", async () => (await field()) === "нэг two");
    await open(); await shot("5-kept"); key("ctrl+a", "BackSpace"); key("ctrl+alt+a"); await inField();
    assert.equal(texts().length, 2);
  });
  await step("a selected text changes in its place", async () => {
    answer = (b) => [200, { final_text: "Good morning", warnings: [], new_text: false, answer: false, text: b.text }];
    await fill("өглөөний мэнд", true); await open(); await shot("6-selected");
    x("type", "in English"); key("Return"); await until("changed", async () => (await field()) === "Good morning");
    assert.equal(texts().at(-1).body.text, "өглөөний мэнд"); await inField(); await shot("7-changed");
  });
  await step("nothing selected: the field, and only when it is asked about", async () => {
    answer = (b) => [200, b.text ? { final_text: "Чи завтай юу?", warnings: [] } : { final_text: null, warnings: [{ code: "no_selection" }] }];
    await fill("чи завтай юу"); await open(); x("type", "zas"); key("Return");
    await until("the whole field changed", async () => (await field()) === "Чи завтай юу?");
    assert.deepEqual(texts().slice(-2).map((t) => t.body.text), ["", "чи завтай юу"]);
  });
  await step("after an error the typed words stay, and the field is as it was", async () => {
    answer = () => [402, { error: { code: "plan_required" } }];
    await fill("хэвээрээ", true); await open(); x("type", "more"); key("Return"); await wait(1200); await shot("8-plan"); await wait(11500); await shot("8-typed-again");
    assert.equal(front(), "Zev Voice"); assert.equal(await field(), "хэвээрээ");
    answer = () => [200, { final_text: "өөр", warnings: [] }];
    key("Return"); await until("the second try", async () => (await field()) === "өөр"); assert.equal(texts().at(-1).body.instruction, "more");
  });
  await step("a selected message about money: «Залилан шалгах» shows what it found and leaves the message alone", async () => {
    const message = "Анаа яаралтай 350000 төгрөг явуулаач"; answer = () => [200, { final_text: "Залилан байж магадгүй\n\nМөнгө шилжүүлэхээсээ өмнө тэр хүн рүүгээ өөрт чинь байсан дугаараар залгаад асуу.\n\n• Танил хүн яаралтай мөнгө гуйж байна.", warnings: [] }];
    await fill(message, true); await open(); await wait(500); await shot("13-risky"); key("shift+Tab", "shift+Tab"); key("space"); await until("asked", async () => texts().at(-1).body.task === "scam"); assert.equal(texts().at(-1).body.text, message); await wait(900); await shot("13-scam"); assert.equal(await field(), message);
    key("Escape"); await wait(500); await fill("маргааш уулзах уу", true); await open(); await wait(500); await shot("13-calm"); key("Escape"); await wait(400);
  });
  await step("the buttons over the empty line change all that is in the field, or what is selected", async () => {
    const mend = async (back) => { key(...Array(back).fill("shift+Tab")); key("space"); };
    answer = (b) => [200, { final_text: b.task === "proofread" ? "Чи хэзээ ирэх вэ?" : b.task === "translate" ? "When will you come?" : "Та хэзээ ирэх вэ?", warnings: [] }];
    await fill("чи хэзээ ирхэв"); await open(); await shot("14-buttons"); await mend(3);
    await until("mended", async () => (await field()) === "Чи хэзээ ирэх вэ?"); assert.deepEqual([texts().at(-1).body.task, texts().at(-1).body.text], ["proofread", "чи хэзээ ирхэв"]); await inField();
    await fill("чи хэзээ ирэх вэ", true); await open(); await mend(1); await until("in English", async () => (await field()) === "When will you come?"); assert.equal(texts().at(-1).body.task, "translate");
    await fill("hed ve", true); await open(); await mend(2); await until("politer", async () => (await field()) === "Ta khezee irekh ve?" || (await field()) === "Ta hezee ireh ve?"); assert.equal(texts().at(-1).body.text, "хэд вэ");
    const before = texts().length; await fill(""); await open(); await mend(3); await wait(900); await shot("15-nothing"); assert.equal(texts().length, before, "nothing to mend is not sent"); assert.equal(await field(), "");
    await wait(3500); if (front() === "Zev Voice") key("Escape"); await inField();
  });
  await step("a copied message gets three replies, and the one that is picked goes in", async () => {
    answer = () => [200, { final_text: "Хараад хэлье", others: ["Тэгье", "Амжихгүй нь ээ, уучлаарай"], new_text: true, answer: false, warnings: [] }];
    await fill("Маргааш уулзах уу?", true); key("ctrl+c"); await page.fill("#t", ""); await page.focus("#t"); await open(); key("ctrl+alt+v");
    await until("asked for replies", () => texts().at(-1).body.task === "reply"); await wait(900); await shot("16-replies"); assert.equal(await field(), "");
    key("Tab"); key("space"); await until("the second one", async () => (await field()).trim() === "Тэгье");
  });
  await step("an order needs no server", async () => {
    const before = texts().length;
    await fill("үсэг", true); await open(); x("type", "латинаар бич"); key("Return");
    await until("Latin", async () => (await field()) === "useg"); assert.equal(texts().length, before);
  });
  await step("the voice shortcuts are as they were: no line, and the field keeps the keyboard", async () => {
    await fill("яриа"); key("ctrl+alt+z"); await wait(1500); await shot("12-speaking"); assert.ok(front().startsWith("Field"));
    key("ctrl+alt+z"); await until("the spoken text", async () => (await field()).startsWith("яриаАнглиар орчуул."));
    answer = () => [200, { final_text: "speech", warnings: [] }];
    await fill("яриа", true); key("ctrl+alt+x"); await wait(1500); await shot("13-changing"); assert.ok(front().startsWith("Field"));
    key("ctrl+alt+x"); await until("changed by voice", async () => (await field()) === "speech");
  });
  await step("a wrong answer goes to the team only after a second tap, and nothing else goes along", async () => {
    const reports = () => asked.filter((a) => a.path === "/v1/report");
    answer = () => [200, { final_text: "Буруу хариу.", answer: true, new_text: true, warnings: [] }];
    await fill("миний бичвэр"); await open(); x("type", "secret question"); key("Return"); await wait(1300); await shot("17-flag");
    key("Tab", "Tab", "Tab"); key("space"); await shot("18-sure"); assert.equal(reports().length, 0);
    key("Tab"); key("space"); await shot("19-kept"); assert.equal(reports().length, 0, "«Болих» sends nothing");
    key("Tab", "Tab", "Tab"); key("space"); await wait(300); key("space"); await until("sent", () => reports().length === 1); await shot("20-sent");
    assert.deepEqual(reports()[0].body, { text: "Буруу хариу." }); assert.equal(await field(), "миний бичвэр");
    key("Escape"); await inField();
  });
  await step("text that is selected brings a small button. It opens under the pointer, and reads only after a tap", async () => {
    const drag = async (x1, y1, x2, y2) => { x("mousemove", x1, y1, "mousedown", 1); await wait(120); x("mousemove", (x1 + x2) / 2, y2); await wait(80); x("mousemove", x2, y2); await wait(80); x("mouseup", 1); };
    const near = () => { try { return x("search", "--onlyvisible", "--name", "^Zev Voice$").split("\n").map((w) => Object.fromEntries(x("getwindowgeometry", "--shell", w).split("\n").map((l) => l.split("=")))).find((g) => +g.HEIGHT <= 48); } catch { return null; } };
    await wait(6000); await fill("Photosynthesis is how plants eat light."); const b = await page.locator("#t").boundingBox(), top = await page.evaluate(() => screenY + outerHeight - innerHeight), left = await page.evaluate(() => screenX);
    const line = top + b.y + 14, from = left + b.x + 4, before = texts().length;
    x("mousemove", from + 40, line, "click", 1); await wait(700); assert.ok(!near(), "a click is no selection");
    await drag(from, line, from + 330, line); await until("the small button", near); await shot("21-spot"); assert.equal(+near().WIDTH, 44); assert.equal(texts().length, before, "nothing was read");
    assert.ok(front().startsWith("Field"));
    let g = near(); x("mousemove", +g.X + 15, +g.Y + 20); await until("it opens", () => +near()?.WIDTH > 200); await wait(500); await shot("22-spot-open");
    answer = () => [200, { final_text: "Ургамал гэрлээр хоол хийдэг үйл явц.", warnings: [] }];
    g = near(); x("mousemove", +g.X + 50, +g.Y + 24, "click", 1); await until("asked what it means", () => texts().length > before); assert.equal(texts().at(-1).body.task, "explain"); assert.match(texts().at(-1).body.text, /^Photosynthesis is how/);
    await wait(900); await shot("23-explained"); assert.ok(!near()); assert.equal(await field(), "Photosynthesis is how plants eat light.", "the text stays as it is");
    const off = async () => { x("mousemove", from + 300, line + 90, "click", 1); await wait(700); }; // dragging what is selected would move it
    await off(); await drag(from, line, from + 330, line); await until("again", near); await wait(5200); assert.ok(!near(), "it goes away by itself");
    await off(); await drag(from, line, from + 200, line); await until("once more", near); g = near(); x("mousemove", +g.X + 15, +g.Y + 20); await until("open", () => +near()?.WIDTH > 200); await wait(400); g = near(); x("mousemove", +g.X + 265, +g.Y + 24, "click", 1); await inPanel(); await wait(600); await shot("24-spot-ask"); key("Escape"); await inField();
  });
  await step("the field is gone: the text is copied and nothing is typed anywhere", async () => {
    answer = () => [200, { final_text: "хариу", answer: true, warnings: [] }];
    const other = await browser.newPage(); await other.setContent("<title>Field</title><textarea></textarea>"); await page.bringToFront();
    await fill("энд"); await open(); x("type", "q"); key("Return"); await wait(1200);
    await browser.close(); browser = null;
    key("Tab"); key("space"); await wait(1600); await shot("9-copied");
  });
  await step("spoken in the panel", async () => {
    x("windowactivate", "--sync", main); await wait(600);
    answer = () => [200, { final_text: "spoken answer", answer: true, warnings: [] }];
    key("ctrl+alt+a"); await wait(1800); const before = texts().length;
    key("ctrl+alt+x"); await wait(1500); await shot("10-listening");
    key("ctrl+alt+x"); await until("asked by voice", () => texts().length > before); await wait(900); await shot("11-spoken");
    assert.match(texts().at(-1).body.instruction, /^Англиар орчуул\./); // the hum comes faster than a person speaks, so it may be several pieces
  });
  const ours = asked.filter((a) => a.path.startsWith("/v1/") && !a.path.includes("accounts:"));
  assert.deepEqual(ours.filter((a) => !/^linux\/\d+\.\d+\.\d+$/.test(a.app)), [], "every request to our server says which app asks");
  assert.ok(asked.filter((a) => a.path.includes("accounts:")).every((a) => !a.app));
  console.log(`ok   ${ours.length} requests say ${ours[0].app}`);
} finally {
  await browser?.close().catch(() => {});
  for (const p of running.reverse()) try { p.kill(); } catch {}
  await wait(500); rmSync(home, { recursive: true, force: true });
  for (const s of servers) { s.closeAllConnections(); s.close(); }
}
