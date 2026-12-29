// The pictures of the Microsoft Store from the one mark: `node tools/store/windows.js`. Playwright is needed.
// desktop/store/assets: what goes into the package. docs/store: the logo of the store page, windows-300.png, and its pictures
// (1920x1080), which are the app's own pages with made-up settings behind them. Run `cargo build` in desktop/ first: it brings ui/gen.
const { chromium } = require("playwright"), fs = require("fs"), path = require("path");
const root = path.join(__dirname, "../.."), mark = fs.readFileSync(path.join(root, "site/app/icon.svg"), "utf8");
const all = [["docs/store/windows-300", 300, 1]];
const inside = (name, size, part) => all.push([`desktop/store/assets/${name}`, size, part]);
for (const [scale, by] of [[100, 1], [200, 2], [400, 4]]) {
  inside(`StoreLogo.scale-${scale}`, 50 * by, 1);
  inside(`Square44x44Logo.scale-${scale}`, 44 * by, 1);
  inside(`Square150x150Logo.scale-${scale}`, 150 * by, 0.6); // a tile leaves air around the mark
}
for (const size of [16, 24, 32, 48, 256]) inside(`Square44x44Logo.targetsize-${size}`, size, 1);
(async () => {
  const b = await chromium.launch(), p = await b.newPage();
  for (const [name, size, part] of all) {
    await p.setViewportSize({ width: size, height: size });
    await p.setContent(`<style>*{margin:0}body{width:${size}px;height:${size}px;display:grid;place-items:center}svg{width:${size * part}px;height:${size * part}px;display:block}</style>${mark}`);
    fs.mkdirSync(path.dirname(path.join(root, name)), { recursive: true });
    await p.screenshot({ path: path.join(root, `${name}.png`), omitBackground: true });
  }
  // ---------- the pictures ----------
  const ui = path.join(root, "desktop/ui"), kinds = { ".html": "text/html", ".js": "text/javascript", ".css": "text/css", ".svg": "image/svg+xml", ".webp": "image/webp" };
  const server = require("http").createServer((q, r) => { const f = path.join(ui, new URL(q.url, "http://x").pathname); fs.readFile(f, (no, body) => { r.writeHead(no ? 404 : 200, { "Content-Type": kinds[path.extname(f)] || "application/octet-stream" }); r.end(body); }); });
  await new Promise((done) => server.listen(0, "127.0.0.1", done));
  const open = async (page, width, height) => {
    const p = await b.newPage({ viewport: { width, height }, deviceScaleFactor: 2 });
    await p.addInitScript(() => {
      const style = { small: false, open: false, words: ["ZEVQORA", "Тэмүгэ"], snippets: [["миний имэйл", "bold@example.mn"]], fit: true, length: 0, forms: [], emoji: [], age: 0 };
      const state = { agreed: true, taken: [], configured: true, email: "bold@example.mn", google: false, ready: true, shortcut: "Ctrl+Alt+Z", edit: "Ctrl+Alt+X", letters: "Ctrl+Alt+C", copied: "Ctrl+Alt+V", ask: "Ctrl+Alt+A", mic: ["", ""], script: "cyrillic", follows: true, mode: "raw", sounds: true, autostart: true, wayland: false, words: 1240, theme: "day", loaded: null, color: "#179bfc", small: false, moved: false, style, sync: false, took: null, version: "", update: { state: "store" } };
      window.__TAURI__ = { event: { listen: async () => {} }, core: { invoke: async (c) => (c === "state" ? state : c === "plan" ? { plan: "plus", left_seconds: 5400, today_seconds: 0, share: 0.25, resets: "2027-01-28" } : null) } };
    });
    await p.goto(`http://127.0.0.1:${server.address().port}/${page}`); await p.waitForTimeout(900);
    return p;
  };
  const shot = async (p, more) => `data:image/png;base64,${(await p.screenshot(more)).toString("base64")}`;
  const main = await open("index.html", 1060, 720), pages = [];
  for (const page of ["speak", "keys"]) { await main.click(`#nav [value=${page}]`); await main.mouse.move(5, 700); await main.waitForTimeout(1200); pages.push(await shot(main)); }
  const small = await open("bubble.html", 380, 96);
  await small.evaluate(() => show({ phase: "cyrillic", text: "сайн байна уу, маргааш уулзъя" })); await small.waitForTimeout(1200);
  const pill = await shot(small, { omitBackground: true });
  const data = (f, type) => `data:${type};base64,` + fs.readFileSync(path.join(root, f)).toString("base64");
  const font = ["Medium", "Bold"].map((w) => `@font-face{font-family:Onest;font-weight:${w === "Bold" ? 700 : 500};src:url(${data(`shared/fonts/Onest-${w}.ttf`, "font/ttf")})}`).join("");
  const frame = (inside, own = true) => `<div style="width:1190px;border-radius:14px;overflow:hidden;background:#f3f6fa;box-shadow:0 0 0 1px #02225922,0 30px 60px #02225933"><div style="height:42px;display:flex;align-items:center;gap:10px;padding:0 16px;font-size:16px;font-weight:500">${own ? `<span style="width:20px;height:20px" class="mark">${mark}</span>Zev Voice` : "Чат"}<span style="margin-left:auto;letter-spacing:22px;color:#5a7199">–□×</span></div>${inside}</div>`;
  const note = `<div style="background:#fff;height:560px;padding:60px 64px;font-size:46px;line-height:1.45;font-weight:500;position:relative"><div style="color:#5a7199;text-decoration:line-through #5a719966">sain bnuu, margaash uulzii</div><div style="margin-top:14px">сайн байна уу, маргааш уулзъя</div><img src="${pill}" style="position:absolute;width:760px;left:50%;bottom:24px;transform:translateX(-50%)"></div>`;
  const all3 = [["windows-1", "Ярь.<br>Бичвэр болно.", `<img src="${pages[0]}" style="width:100%;display:block">`], ["windows-2", "Латинаар бич.<br>Кирилл болно.", note], ["windows-3", "Хаана ч нэг<br>товчоор.", `<img src="${pages[1]}" style="width:100%;display:block">`]];
  await p.setViewportSize({ width: 1920, height: 1080 });
  for (const [name, title, inside] of all3) {
    await p.setContent(`<style>${font}*{margin:0;box-sizing:border-box}body{font-family:Onest;color:#022259;width:1920px;height:1080px;padding:0 70px;display:flex;align-items:center;justify-content:space-between;background:url(${data("android/app/src/main/res/drawable-nodpi/steppe.webp", "image/webp")}) center/cover}.mark svg{width:20px;height:20px}h1{font-size:74px;line-height:1.06;letter-spacing:-.035em;white-space:nowrap}</style><h1>${title}</h1>${frame(inside, name !== "windows-2")}`);
    await p.evaluate(() => document.fonts.ready); await p.waitForTimeout(200);
    await p.screenshot({ path: path.join(root, `docs/store/${name}.png`) });
  }
  server.close(); await b.close();
})();
