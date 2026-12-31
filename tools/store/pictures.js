// The pictures of the store pages, from the app's own screens: run the Android tests first, then `node tools/store/pictures.js`.
// Google Play: icon 512x512, feature graphic 1024x500, phone 1080x1920. Out: docs/store/.
// App Store, 1320x2868: `node tools/store/pictures.js <folder>`, the folder "shots" of the file "iphone" that .github/workflows/ios.yml makes.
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
// A question that came in a chat: copied, then «Хариулах».
const asked = "<div style='width:fit-content;background:#dcebfb;border-radius:.8em;padding:.5em .8em'>Монголын хамгийн өндөр уул юу вэ?</div><div style='color:#5a7199;margin-top:1em'>Мессеж бичих</div>";
const page = (title, pic) => `<div style="width:1080px;height:1920px;${sky};padding:110px 60px 0">
  <h1 style="font-size:92px;line-height:1.05;letter-spacing:-.035em">${title}</h1>
  <div style="margin:80px auto 0;width:800px;border:14px solid #0b1a33;border-radius:84px;overflow:hidden"><img src="${shot(pic)}" style="width:100%;display:block"></div></div>`;
const all = [
  ["icon-512", 512, 512, `<div style="width:512px;height:512px;overflow:hidden;background:linear-gradient(#56b7ff,#0a7cf5)"><img src="${mark}" style="width:512px;height:512px;display:block"></div>`],
  ["feature-1024x500", 1024, 500, `<div style="width:1024px;height:500px;${sky};padding:0 64px;display:flex;align-items:center;justify-content:space-between"><div><div style="display:flex;align-items:center;gap:18px;font-size:34px;font-weight:700"><img src="${mark}" style="width:64px;border-radius:16px">Zev Voice</div><h1 style="white-space:nowrap;font-size:62px;line-height:1.05;letter-spacing:-.035em;margin-top:26px">Чөлөөтэй ярь.<br><span style="color:#0666d6">Хялбар бич.</span></h1></div><img src="${art("temuge_happy")}" style="height:400px"></div>`],
  ["phone-1", 1080, 1920, keyboard("Ярь.<br>Бичвэр болно.", "<span style='color:#5a7199'>Мессеж бичих</span>", "voice-month")],
  ["phone-2", 1080, 1920, keyboard("Зэвээс асуугаад<br>хариу ав.", asked, "zev-answer")],
  ["phone-3", 1080, 1920, page("Хуулаад<br>хариулуул.", "app-guide-copied")],
  ["phone-4", 1080, 1920, keyboard("Гараа өөрийнхөөрөө<br>болго.", "Сайн", "theme-2")],
];
// The iPhone's own keyboard, as the simulator drew it. Its answer stands under the first 46 points, like in the app.
const from = process.argv[2], ios = (n) => data(path.join(from, n + ".png"), "image/png");
const iphone = (title, field, keys, card) => `<div style="width:1320px;height:2868px;${sky};padding:170px 80px 0;display:flex;flex-direction:column">
  <h1 style="font-size:112px;line-height:1.05;letter-spacing:-.035em">${title}</h1>
  <div style="margin:120px auto 0;width:1160px;height:2400px;background:#f7f9fc;border:18px solid #0b1a33;border-bottom:0;border-radius:150px 150px 0 0;overflow:hidden;display:flex;flex-direction:column">
    <div style="margin:150px 56px 0;background:#fff;border-radius:48px;padding:52px;font-size:60px;line-height:1.35;min-height:380px;font-weight:500">${field}</div>
    <div style="margin-top:auto;background:${keys.includes("theme") ? "#d6d6d6" : "#d1d4db"};padding-bottom:70px;position:relative"><img src="${ios(keys)}" style="width:100%;display:block">${card ? `<div style="position:absolute;left:0;right:0;top:132px;bottom:0;background:#d1d4db"></div>` : ""}${card ? `<img src="${ios(card)}" style="position:absolute;left:0;width:100%;top:132px">` : ""}</div></div></div>`;
if (from) all.push(
  ["iphone-1.jpg", 1320, 2868, iphone("Ярь.<br>Бичвэр болно.", "<span style='color:#5a7199'>Мессеж бичих</span>", "keys-speaking-light")],
  ["iphone-2.jpg", 1320, 2868, iphone("Цэгцлээд<br>орчуул.", "Маргаашийн уулзалт 10 цагт", "keys-said-light")],
  ["iphone-3.jpg", 1320, 2868, iphone("Зэвээс асуугаад<br>хариу ав.", asked, "keys-mn-light", "answer-light")],
  ["iphone-4.jpg", 1320, 2868, iphone("Латинаар бичээд<br>кириллээр сонго.", "Сайн baina", "keys-en-light")],
  ["iphone-5.jpg", 1320, 2868, iphone("Гараа өөрийнхөөрөө<br>болго.", "Маргааш", "keys-theme3")]);
(async () => {
  fs.mkdirSync(out, { recursive: true }); const b = await chromium.launch(), p = await b.newPage();
  for (const [name, width, height, html] of all) { await p.setViewportSize({ width, height }); await p.setContent(`<style>${css}</style>${html}`); await p.evaluate(() => document.fonts.ready); await p.screenshot({ path: path.join(out, name.includes(".") ? name : name + ".png"), ...(name.includes(".") && { quality: 92 }) }); }
  await b.close();
})();
