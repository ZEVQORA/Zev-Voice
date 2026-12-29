// The pictures of the Microsoft Store from the one mark: `node tools/store/windows.js`. Playwright is needed.
// desktop/store/assets: what goes into the package. docs/store/windows-300.png: the logo of the store page.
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
  await b.close();
})();
