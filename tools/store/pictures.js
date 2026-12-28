// The pictures of the store pages, from the app's own screens: run the Android tests first, then `node tools/store/pictures.js`.
// Google Play: icon 512x512, feature graphic 1024x500, phone 1080x1920. Out: docs/store/.
const { chromium } = require("playwright"), fs = require("fs"), path = require("path");
const root = path.join(__dirname, "../.."), out = path.join(root, "docs/store"), res = path.join(root, "android/app/src/main/res/drawable-nodpi");
const data = (f, type) => `data:${type};base64,` + fs.readFileSync(f).toString("base64"), art = (n) => data(path.join(res, n + ".webp"), "image/webp"), shot = (n) => data(path.join(root, "android/app/build/screens", n + ".png"), "image/png");
const mark = data(path.join(root, "site/app/icon.svg"), "image/svg+xml");
const css = `*{margin:0;box-sizing:border-box}body{font-family:Onest;color:#022259}` + ["Medium", "Bold"].map((w) => `@font-face{font-family:Onest;font-weight:${w === "Bold" ? 700 : 500};src:url(${data(path.join(root, "shared/fonts/Onest-" + w + ".ttf"), "font/ttf")})}`).join("");
const sky = `background:url(${art("steppe")}) center/cover`;
const keyboard = (title, field, pic) => `<div style="width:1080px;height:1920px;${sky};padding:110px 60px 0;display:flex;flex-direction:column">
  <h1 style="font-size:92px;line-height:1.05;letter-spacing:-.035em">${title}</h1>
  <div style="margin:90px auto 0;width:900px;height:1540px;background:#f2f7fc;border:14px solid #0b1a33;border-bottom:0;border-radius:84px 84px 0 0;overflow:hidden;display:flex;flex-direction:column">
    <div style="margin:60px 44px;background:#fff;border-radius:40px;padding:40px;font-size:44px;line-height:1.35;min-height:300px;font-weight:500">${field}</div><img src="${shot(pic)}" style="width:100%;margin-top:auto;margin-bottom:24px"></div></div>`;
const page = (title, pic) => `<div style="width:1080px;height:1920px;${sky};padding:110px 60px 0">
  <h1 style="font-size:92px;line-height:1.05;letter-spacing:-.035em">${title}</h1>
  <div style="margin:80px auto 0;width:800px;border:14px solid #0b1a33;border-radius:84px;overflow:hidden"><img src="${shot(pic)}" style="width:100%;display:block"></div></div>`;
const all = [
  ["icon-512", 512, 512, `<div style="width:512px;height:512px;overflow:hidden;background:linear-gradient(#56b7ff,#0a7cf5)"><img src="${mark}" style="width:512px;height:512px;display:block"></div>`],
  ["feature-1024x500", 1024, 500, `<div style="width:1024px;height:500px;${sky};padding:0 64px;display:flex;align-items:center;justify-content:space-between"><div><div style="display:flex;align-items:center;gap:18px;font-size:34px;font-weight:700"><img src="${mark}" style="width:64px;border-radius:16px">Zev Voice</div><h1 style="white-space:nowrap;font-size:62px;line-height:1.05;letter-spacing:-.035em;margin-top:26px">Чөлөөтэй ярь.<br><span style="color:#0666d6">Хялбар бич.</span></h1></div><img src="${art("temuge_happy")}" style="height:400px"></div>`],
  ["phone-1", 1080, 1920, keyboard("Ярь.<br>Бичвэр болно.", "<span style='color:#5a7199'>Мессеж бичих</span>", "voice-month")],
  ["phone-2", 1080, 1920, keyboard("Зэвээс асуугаад<br>хариу ав.", "Монголын хамгийн өндөр уул юу вэ?", "zev-answer")],
  ["phone-3", 1080, 1920, page("Хуулаад<br>хариулуул.", "app-guide-copied")],
  ["phone-4", 1080, 1920, keyboard("Гараа өөрийнхөөрөө<br>болго.", "Маргааш уулзъя", "theme-2")],
];
(async () => {
  fs.mkdirSync(out, { recursive: true }); const b = await chromium.launch(), p = await b.newPage();
  for (const [name, width, height, html] of all) { await p.setViewportSize({ width, height }); await p.setContent(`<style>${css}</style>${html}`); await p.evaluate(() => document.fonts.ready); await p.screenshot({ path: path.join(out, name + ".png") }); }
  await b.close();
})();
