// «Бичлэгийг бичвэр болгох»: the real page in Chromium with real files, under the app's own CSP. How the WebView reads a
// file is real; the app behind the page is a small one here and its text is made up: this says nothing about quality.
// How a recording is cut and sent is tested in src/file.rs. Needs ffmpeg and Playwright.
// Usage: NODE_PATH=$(npm root -g) node desktop/tests/file.mjs <folder for pictures>
import { createRequire } from "node:module";
import { execFileSync } from "node:child_process";
import { createServer } from "node:http";
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, extname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import assert from "node:assert/strict";
const { chromium } = createRequire(import.meta.url)("playwright");
const here = resolve(dirname(fileURLToPath(import.meta.url)), ".."), out = resolve(process.argv[2]), home = mkdtempSync(join(tmpdir(), "zev-file-"));
mkdirSync(out, { recursive: true });

// ---------- the files: a tone of 440 Hz, only on the left where there are two channels ----------
const at = (name) => join(home, name), make = (name, seconds, ...how) => (execFileSync("ffmpeg", ["-v", "error", "-y", "-f", "lavfi", "-i", `sine=440:r=48000:d=${seconds}`, ...how, at(name)]), at(name));
const wav = make("two.wav", 185, "-ar", "44100", "-af", "pan=stereo|c0=c0|c1=0*c0"), opus = make("voice.ogg", 185, "-c:a", "libopus", "-b:a", "24k"), mp3 = make("song.mp3", 47.5);
const webm = make("unknown.webm", 21, "-c:a", "libopus", "-live", "1"), ten = make("ten.ogg", 600, "-c:a", "libopus", "-b:a", "12k"), long = make("long.ogg", 602, "-c:a", "libopus", "-b:a", "12k");
writeFileSync(at("broken.mp3"), "this is no sound"); execFileSync("truncate", ["-s", "201M", at("heavy.wav")]); writeFileSync(at("heavy.wav"), readFileSync(wav).subarray(0, 44), { flag: "r+" });

// ---------- the page ----------
const csp = JSON.parse(readFileSync(join(here, "tauri.conf.json"))).app.security.csp, kinds = { ".html": "text/html", ".js": "text/javascript", ".css": "text/css", ".svg": "image/svg+xml", ".webp": "image/webp" };
const server = createServer((q, r) => { try { const f = join(here, "ui", new URL(q.url, "http://x").pathname); const body = readFileSync(f); r.writeHead(200, { "Content-Type": kinds[extname(f)] || "application/octet-stream", "Content-Security-Policy": csp }); r.end(body); } catch { r.writeHead(404); r.end(); } });
await new Promise((done) => server.listen(0, "127.0.0.1", done));
const browser = await chromium.launch();
const text = ["Сайн байна уу, Болд оо. Маргаашийн хурлыг 15:00 цагт хийхээр болсон шүү.", "Танхим нь гуравдугаар давхарт, өмнөх удаагийн өрөө. Танилцуулгаа өнөө орой илгээчихвэл би хараад санал хэлье.", "Тэгээд ирэх долоо хоногт Дархан явах ажлаа ярилцъя. Машин, буудлыг Сараа зохицуулж байгаа.", "За баярлалаа, баяртай."];
const open = async (theme = "day", wide = 1060) => {
  const page = await browser.newPage({ viewport: { width: wide, height: 720 }, deviceScaleFactor: 2 }); page.on("pageerror", (e) => { throw e; }); page.on("console", (m) => m.type() === "error" && console.log("   ", m.text()));
  await page.addInitScript(({ theme, text }) => {
    const heard = {}, app = window.app = { calls: [], sound: [], fail: null, step: null, agreed: true, hear: "auto", voice: "", tell: (name, payload) => heard[name]?.({ payload }) };
    const style = { small: false, open: false, words: [], snippets: [], fit: false, length: 0, forms: [], emoji: [], age: 0 };
    const state = () => ({ agreed: app.agreed, hear: "auto", voice: "", taken: [], configured: true, email: "bold@example.mn", google: false, ready: true, shortcut: "Ctrl+Alt+Z", edit: "Ctrl+Alt+X", letters: "Ctrl+Alt+C", copied: "Ctrl+Alt+V", ask: "Ctrl+Alt+A", mic: ["", ""], script: "cyrillic", follows: false, mode: "raw", sounds: true, autostart: false, wayland: false, words: 1204, theme, loaded: true, color: "#179bfc", small: false, moved: false, style, sync: false, took: 900, version: "0.0.0", update: null });
    const wait = () => new Promise((done) => (app.step = done));
    window.__TAURI__ = { event: { listen: async (name, f) => (heard[name] = f) }, core: { invoke: async (cmd, args, options) => {
      app.calls.push(cmd);
      if (cmd === "state") return state();
      if (cmd === "plan") return { plan: "free", left_seconds: 640, today_seconds: 0, share: 0.29, resets: "2027-01-01" };
      if (cmd === "file_open") { app.sound = []; app.turn = args.turn; if (app.no) throw app.no; }
      if (cmd === "file_sound") { if (+options.headers.turn !== app.turn) throw "another file"; app.sound.push(new Float32Array(args)); }
      if (cmd === "file_gist") { app.asked = args.text; if (!app.gist) throw "gist_failed"; return app.gist; }
      if (cmd === "set_style") return void Object.assign(style, args.style);
      if (cmd === "ask_about") return (app.who = args.who), true;
      if (cmd === "about_copied") return app.brought || null;
      if (cmd === "about_came") return app.came || null;
      if (cmd === "about_read") return void (app.came = null);
      if (cmd === "file_copy") return (app.copied = args.text), true;
      if (cmd === "file_read") {
        const all = app.sound.reduce((n, s) => n + s.length, 0) / 16000, { code = null, upto = text.length } = app.fail || {}; let said = "";
        for (let i = 0; i < upto; i++) { said = text.slice(0, i + 1).join(" "); if (!app.quick) await wait(); app.tell("file", { turn: args.turn, done: (all * (i + 1)) / text.length, text: said }); }
        if (!app.quick) await wait();
        return { text: said, failed: code, usage: null };
      }
      return null;
    } } };
  }, { theme, text });
  await page.goto(`http://127.0.0.1:${server.address().port}/index.html`); await page.click("#nav [value=keys]"); await page.waitForTimeout(700);
  return page;
};
const shot = async (page, name) => { await page.mouse.move(5, 5); await page.waitForTimeout(800); await page.screenshot({ path: join(out, `${name}.png`) }); };
const buttons = (page) => page.$$eval("#file .row button", (all) => all.filter((b) => b.offsetWidth).map((b) => b.textContent));
const say = (page) => page.$eval("#filesay", (e) => e.textContent), note = (page) => page.$eval("#filecard .note", (e) => e.textContent), words = (page) => page.$eval("#filetext", (e) => e.textContent);
const next = async (page) => { await page.waitForFunction(() => app.step); await page.evaluate(() => { const s = app.step; app.step = null; s(); }); await page.waitForTimeout(50); };
const step = async (name, work) => { const more = await work(); console.log("ok  ", name, more || ""); };
/** What came out of the WebView: samples, the loudest one and the pitch. */
const sound = (page) => page.evaluate(() => { let n = 0, loud = 0, ups = 0, last = 0; for (const s of app.sound) for (const v of s) { n++; loud = Math.max(loud, Math.abs(v)); if (last <= 0 && v > 0) ups++; last = v; } return { n, loud, hertz: (ups * 16000) / n }; });
const pick = async (page, file) => { await page.setInputFiles("#filefile", file); };

try {
  let page = await open();
  await step("the row stands in «Гар» and opens the page", async () => { await shot(page, "0-row-day"); await page.click(".open[value=file]"); await shot(page, "1-empty-day"); assert.deepEqual(await buttons(page), ["Файл сонгох"]); assert.equal(await say(page), "Дуут мессеж эсвэл бичлэгээ сонгоно уу. 10 минут хүртэл."); });
  await page.evaluate(() => (app.quick = true));
  for (const [file, seconds, loud] of [[wav, 185, 0.0625], [opus, 185, 0.125], [mp3, 47.5, 0.125], [webm, 21, 0.125], [ten, 600, 0.125]]) await step(`${file.split("/").pop()} becomes 16 kHz, one channel`, async () => {
    const t = Date.now(); await pick(page, file); await page.waitForFunction(() => document.querySelector("#filecopy").offsetWidth, null, { timeout: 60000 });
    const s = await sound(page); assert.ok(Math.abs(s.n - seconds * 16000) < 1600, `${s.n} samples`); assert.ok(Math.abs(s.hertz - 440) < 1, `${s.hertz} Hz`); assert.ok(Math.abs(s.loud / loud - 1) < 0.25, `loud ${s.loud}`);
    assert.deepEqual(await buttons(page), ["Хуулах", ...(text.join(" ").length < 400 ? [] : ["Гол санааг нь харах"]), "Өөр файл"]); return `${s.n} samples, ${Math.round(s.hertz)} Hz, ${Date.now() - t} ms`;
  });
  for (const [file, sentence] of [[long, "Бичлэг 10 минутаас урт байна. Богино хэсгийг нь сонгоно уу."], [at("broken.mp3"), "Энэ файлыг уншиж чадсангүй. Өөр файл сонгоно уу."], [at("heavy.wav"), "Энэ файлыг уншиж чадсангүй. Өөр файл сонгоно уу."]]) await step(`${file.split("/").pop()} is refused and nothing goes out`, async () => {
    await page.evaluate(() => (app.calls = [])); await pick(page, file); await page.waitForFunction(() => document.querySelector("#filecard .note").textContent, null, { timeout: 15000 });
    assert.equal(await note(page), sentence); assert.deepEqual(await buttons(page), ["Файл сонгох"]); assert.ok(!(await page.evaluate(() => app.calls)).some((c) => ["file_sound", "file_read"].includes(c)));
    if (file === at("broken.mp3")) await shot(page, "4-unread-day");
  });
  await step("a long one in a few lines and back, asked for once", async () => {
    const long = text.join(" ") + " " + "Дараа нь тайлангаа хамт харъя. ".repeat(15).trim();
    await page.evaluate((long) => paper("done", { text: long }), long); assert.deepEqual(await buttons(page), ["Хуулах", "Гол санааг нь харах", "Өөр файл"]);
    await page.click("#fileless"); await page.waitForFunction(() => document.querySelector("#filecard .note").textContent); assert.equal(await note(page), "Товчилж чадсангүй. Дахин оролдоорой"); assert.equal(await words(page), long);
    await page.evaluate(() => (app.gist = "• Хурал 15:00 цагт.\n\nХийх зүйл: Танилцуулгаа өнөө орой илгээх.")); await page.click("#fileless"); await page.waitForFunction(() => document.querySelector("#fileless").textContent === "Бүтнээр нь харах"); assert.ok((await words(page)).startsWith("• Хурал")); assert.equal(await note(page), ""); assert.equal(await page.evaluate(() => app.asked), long); await shot(page, "7-gist-day");
    await page.click("#filecopy"); assert.ok((await page.evaluate(() => app.copied)).startsWith("• Хурал")); await page.click("#fileless"); assert.equal(await words(page), long); await page.evaluate(() => (app.calls = [])); await page.click("#fileless"); assert.ok((await words(page)).startsWith("• Хурал")); assert.deepEqual(await page.evaluate(() => app.calls), []);
  });
  await step("copied, and says so for two seconds", async () => { await pick(page, mp3); await page.click("#filecopy"); assert.equal(await page.textContent("#filecopy"), "Хуулсан"); assert.equal(await page.evaluate(() => app.copied), text.join(" ")); await page.waitForTimeout(2200); assert.equal(await page.textContent("#filecopy"), "Хуулах"); });
  await step("nobody speaks; the month is over; not agreed yet", async () => {
    await page.evaluate(() => (app.fail = { code: "no_speech_recognized", upto: 0 })); await pick(page, mp3); await page.waitForFunction(() => document.querySelector("#filecard .note").textContent === "Яриа олдсонгүй.");
    await page.evaluate(() => (app.fail = { code: "quota_exceeded", upto: 2 })); await pick(page, mp3); await page.waitForFunction(() => document.querySelector("#filecopy").offsetWidth);
    assert.equal(await note(page), "Өнөөдрийнх дууслаа. Маргааш 1 минут нэмэгдэнэ"); assert.deepEqual(await buttons(page), ["Хуулах", "Өөр файл"]); assert.equal(await words(page), text.slice(0, 2).join(" ")); await shot(page, "5-month-day");
    await page.evaluate(() => { app.calls = []; app.no = "not_agreed"; }); await pick(page, mp3); await page.waitForFunction(() => document.body.dataset.page === "speak"); assert.ok(!(await page.evaluate(() => app.calls)).includes("file_sound"));
  });
  await step("a file dropped on the page is taken, on another page it is not", async () => {
    await page.evaluate(() => { app.no = app.fail = null; app.calls = []; });
    const drop = () => page.evaluate(async (b) => { const d = new DataTransfer(); d.items.add(new File([Uint8Array.from(atob(b), (c) => c.charCodeAt(0))], "a.mp3")); const e = new DragEvent("drop", { dataTransfer: d, bubbles: true, cancelable: true }); document.body.dispatchEvent(e); return e.defaultPrevented; }, readFileSync(mp3).toString("base64"));
    assert.ok(await drop()); await page.waitForTimeout(500); assert.ok(!(await page.evaluate(() => app.calls)).includes("file_open"));
    await page.click("#nav [value=keys]"); await page.click(".open[value=file]"); assert.ok(await drop()); await page.waitForFunction(() => document.querySelector("#filecopy").offsetWidth);
  });
  await page.close();
  for (const theme of ["day", "night"]) await step(`«Миний тухай»: asked elsewhere, brought back and kept only by a tap, ${theme}`, async () => {
    const page = await open(theme), seen = () => page.$$eval("#about button", (all) => all.filter((b) => b.offsetWidth && !b.matches(".back")).map((b) => b.textContent)), me = "Хэн бэ: Тэмүүлэн, 10-р ангийн сурагч\nЯаж бичдэг: найздаа товч, багшдаа хүндэтгэлтэй\nСүүлийн үед: робот хийж байгаа";
    await page.click("#nav [value=mine]"); await shot(page, `8-style-${theme}`); await page.click(".open[value=about]"); assert.deepEqual(await seen(), ["ChatGPT", "Gemini", "Claude"]); await shot(page, `8-about-empty-${theme}`);
    await page.click("#aboutwho button"); assert.equal(await page.evaluate(() => app.who), "ChatGPT"); assert.deepEqual(await seen(), ["Хариуг буулгах"]); await shot(page, `8-about-asked-${theme}`);
    await page.click("#aboutpaste"); assert.equal(await page.textContent("#about .note"), "Эхлээд хариугаа хуулаарай");
    await page.evaluate((me) => (app.brought = me), me); await page.click("#aboutpaste"); assert.deepEqual(await seen(), ["Хадгалах"]); assert.equal(await page.inputValue("#abouttext"), me); await page.click("#aboutkeep"); assert.deepEqual(await seen(), ["Устгах"]); await shot(page, `8-about-kept-${theme}`);
    await page.click("#about .back"); assert.equal(await page.textContent("#isabout"), "✓"); await page.click(".open[value=about]"); await page.click("#aboutdrop"); assert.equal(await page.inputValue("#abouttext"), ""); assert.deepEqual(await seen(), ["ChatGPT", "Gemini", "Claude"]);
    // Sent by the assistant through the link: shown, and kept only by a tap. Then it is gone from the server.
    const come = async (text) => { await page.click("#about .back"); await page.evaluate((t) => (app.came = t), text); await page.click(".open[value=about]"); }, left = () => page.evaluate(() => app.came);
    await come(me); assert.deepEqual(await seen(), ["Хадгалах", "Болих"]); assert.equal(await page.inputValue("#abouttext"), me); assert.match(await page.textContent("#aboutsay"), /ирлээ/); assert.equal(await page.evaluate(() => style.about || ""), ""); await shot(page, `8-about-came-${theme}`);
    await page.click("#aboutnot"); assert.deepEqual([await seen(), await page.inputValue("#abouttext"), await left()], [["ChatGPT", "Gemini", "Claude"], "", null]);
    await come(me); await page.click("#aboutkeep"); assert.deepEqual([await seen(), await left()], [["Устгах"], null]); await come(me); assert.deepEqual([await seen(), await left()], [["Устгах"], null], "the same again says nothing"); await page.close();
  });
  for (const theme of ["day", "night"]) await step(`the way from the file to the text, ${theme}`, async () => {
    page = await open(theme); await page.click(".open[value=file]"); if (theme === "night") await shot(page, "1-empty-night");
    await pick(page, opus); await next(page); assert.equal(await say(page), "Сонсож байна… 0:46 / 3:05"); await next(page); await shot(page, `2-working-${theme}`);
    assert.equal(await say(page), "Сонсож байна… 1:32 / 3:05"); assert.equal(await words(page), text.slice(0, 2).join(" ")); assert.deepEqual(await buttons(page), ["Болих"]);
    for (let i = 0; i < 3; i++) await next(page); await shot(page, `3-done-${theme}`); assert.deepEqual(await buttons(page), ["Хуулах", "Өөр файл"]);
    await page.evaluate(() => (app.fail = { code: "no_network", upto: 2 })); await pick(page, opus); for (let i = 0; i < 3; i++) await next(page); await shot(page, `4-error-${theme}`);
    assert.deepEqual(await buttons(page), ["Дахин оролдох", "Хуулах", "Өөр файл"]); assert.equal(await note(page), "Сүлжээний холболт алга");
    await page.evaluate(() => { app.fail = null; app.calls = []; }); await page.click("#fileagain"); assert.equal(await say(page), "Сонсож байна… 1:32 / 3:05"); assert.deepEqual(await page.evaluate(() => app.calls), ["file_read"], "the file is not read again");
    await page.click("#filestop"); assert.deepEqual([await buttons(page), await words(page)], [["Файл сонгох"], ""]); await next(page); assert.equal(await words(page), "", "what comes back late is thrown away");
    await pick(page, mp3); await next(page); await page.click("#file .back"); assert.equal(await words(page), ""); assert.equal((await page.evaluate(() => app.calls)).at(-1), "file_close"); await page.close();
  });
  await step("a narrow window", async () => { page = await open("day", 400); await page.click(".open[value=file]"); await page.evaluate(() => { app.quick = true; app.fail = { code: "no_network", upto: 3 }; }); await pick(page, mp3); await page.waitForFunction(() => document.querySelector("#filecopy").offsetWidth); await shot(page, "6-narrow-day"); });
} finally { await browser.close(); server.close(); rmSync(home, { recursive: true, force: true }); }
