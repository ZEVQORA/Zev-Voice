/**
 * What is cut into a gerege, drawn flat: red stands out of the metal, green is the field inside the frame, blue is the red one softened: the slope of the cut.
 * 512 by 1024, the tablet itself filling all of it. The shader turns it into relief.
 */
export const TW = 512, TH = 1024;
const PI6 = Math.PI / 6;
const KEY = "M0 14H23V1H4V10H17V5.500H9M23 14H28"; // the same meander as /art/key.svg
const IN = 48, X0 = IN + 22, X1 = TW - X0, F0 = 206, F1 = TH - 52; // the frame

function sheet() {
  const c = document.createElement("canvas"); c.width = TW; c.height = TH; const g = c.getContext("2d", { willReadFrequently: true })!;
  g.fillStyle = "#000"; g.fillRect(0, 0, TW, TH); g.globalCompositeOperation = "lighter"; g.lineCap = "round"; g.lineJoin = "round"; return g;
}
/** The edges of a cut are slopes: the red picture, blurred, goes into blue. */
function slope(g: CanvasRenderingContext2D) {
  const { width: w, height: h } = g.canvas, c = document.createElement("canvas"); c.width = w; c.height = h; const b = c.getContext("2d", { willReadFrequently: true })!;
  if ("filter" in b) { b.filter = "blur(2.6px)"; b.drawImage(g.canvas, 0, 0); } else { const f = document.createElement("canvas"); f.width = w >> 2; f.height = h >> 2; const k = f.getContext("2d")!; k.drawImage(g.canvas, 0, 0, w >> 2, h >> 2); (b as CanvasRenderingContext2D).drawImage(f, 0, 0, w, h); }
  const A = g.getImageData(0, 0, w, h), B = b.getImageData(0, 0, w, h).data; for (let i = 0; i < B.length; i += 4) A.data[i + 2] = B[i]; g.putImageData(A, 0, 0); return g.canvas;
}
function meander(g: CanvasRenderingContext2D, y: number) {
  const n = 4, w = (X1 - X0) / n, s = w / 28, p = new Path2D(KEY); g.save(); g.beginPath(); g.rect(X0, y - 4, X1 - X0, 15 * s + 8); g.clip(); g.strokeStyle = "#f00"; g.lineCap = "butt"; g.lineJoin = "miter"; g.lineWidth = 2.3;
  for (let i = 0; i < n; i++) { g.save(); g.translate(X0 + i * w, y); g.scale(s, s); g.stroke(p); g.restore(); }
  g.restore();
}
/** Face and back side by side, so the metal reads one picture. */
export function pair(face: HTMLCanvasElement, rear: HTMLCanvasElement) {
  const c = document.createElement("canvas"); c.width = TW * 2; c.height = TH; const g = c.getContext("2d")!; g.drawImage(face, 0, 0); g.drawImage(rear, TW, 0); return c;
}
/** A horn scroll, the oldest of our ornaments: one on each side of the ring. */
function horns(g: CanvasRenderingContext2D) {
  g.strokeStyle = "#f00"; g.lineWidth = 11;
  for (const m of [1, -1]) {
    g.save(); g.translate(TW / 2, 0); g.scale(m, 1); g.beginPath(); g.moveTo(8, 186); g.bezierCurveTo(74, 188, 98, 160, 108, 122);
    for (let a = Math.PI, r = 33; r > 7; a += 0.14, r -= 0.66) g.lineTo(141 + Math.cos(a) * r, 122 + Math.sin(a) * r);
    g.stroke(); g.beginPath(); g.moveTo(66, 180); g.bezierCurveTo(112, 190, 158, 184, 186, 158); g.stroke(); g.restore();
  }
}
function frame(g: CanvasRenderingContext2D) {
  g.strokeStyle = "#f00"; g.lineWidth = 9; g.beginPath(); g.roundRect(IN, F0, TW - IN * 2, F1 - F0, 34); g.stroke();
  g.fillStyle = "#0f0"; g.beginPath(); g.roundRect(IN, F0, TW - IN * 2, F1 - F0, 34); g.fill();
}
export function front(big: string, small: string) {
  const g = sheet(), font = getComputedStyle(document.body).fontFamily; frame(g); horns(g); meander(g, F0 + 22); meander(g, F1 - 22 - 49);
  g.fillStyle = "#f00"; g.textAlign = "center"; g.textBaseline = "alphabetic";
  const fit = (t: string, size: number, wide: number, y: number, w: number) => { g.font = `${w} ${size}px ${font}`; const k = Math.min(1, wide / g.measureText(t).width); g.font = `${w} ${size * k}px ${font}`; const m = g.measureText(t); g.fillText(t, TW / 2 + (m.actualBoundingBoxLeft - m.actualBoundingBoxRight) / 2, y); };
  if ("letterSpacing" in g) g.letterSpacing = "-6px";
  fit(big, big.length > 1 ? 330 : 380, 350, 590, 800); if ("letterSpacing" in g) g.letterSpacing = "-1px"; fit(small, 108, 340, 702, 740); return slope(g);
}
export function back(script: CanvasImageSource | null) {
  const g = sheet(); frame(g); horns(g); meander(g, F0 + 22); meander(g, F1 - 22 - 49);
  if (script) { const t = document.createElement("canvas"); t.width = TW; t.height = TH; const k = t.getContext("2d")!; for (let a = 0; a < 12; a++) k.drawImage(script, TW / 2 - 87 + Math.cos(a * PI6) * 3.4, 300 + Math.sin(a * PI6) * 3.4, 166, 566); k.globalCompositeOperation = "source-in"; k.fillStyle = "#f00"; k.fillRect(0, 0, TW, TH); g.drawImage(t, 0, 0); }
  return slope(g);
}
