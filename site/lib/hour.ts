/** Where the sun stands over Ulaanbaatar, in degrees: how high, and how far past the south (morning is below zero). Holds nothing from outside, so that it can also be written into the page and run before the first paint. */
export function sunOver(at: number) {
  const R = Math.PI / 180, d = at / 864e5 - 10957.5, g = (357.529 + 0.98560028 * d) * R, e = 23.439 * R, lat = 47.92 * R;
  const l = (280.459 + 0.98564736 * d + 1.915 * Math.sin(g) + 0.02 * Math.sin(2 * g)) * R, dec = Math.asin(Math.sin(e) * Math.sin(l));
  const h = ((18.697374558 + 24.06570982441908 * d) * 15 + 106.92) * R - Math.atan2(Math.cos(e) * Math.sin(l), Math.cos(l));
  const up = Math.asin(Math.sin(lat) * Math.sin(dec) + Math.cos(lat) * Math.cos(dec) * Math.cos(h));
  return { up: up / R, past: Math.atan2(Math.sin(h), Math.cos(h) * Math.sin(lat) - Math.tan(dec) * Math.cos(lat)) / R };
}

/*
 * An hour, by how high the sun is. Sky: its top, its middle, the horizon, and what the sun (or the moon) spreads around
 * itself. Cloud: from the deepest shade to the full light. Lamp: how much light comes from the left, from above, from the
 * right, from behind, and from all of the sky. Then how strong are the glow, the edge light, the stars and the northern
 * lights. The two rows at -4 are the moment the page goes over from dark ink to white.
 */
type Row = [up: number, sky: string, cloud: string, lamp: number[], glow: number, edge: number, stars: number, lights: number];
const DARK = -4;
const NIGHT: Row = [-13, "020b2c 06235f 164a95 5f9bea", "051744 0d2f76 2a5cb2 6fa3e6 d3e6ff", [0.5, 0.3, 0.02, 0.05, 0.16], 0.34, 0.12, 1, 1];
const DAY: Row = [13, "1f76e6 5aa8f4 cfe4fb fff0cf", "5b9be6 8fbff3 cfe4fb f5faff ffffff", [0.3, 0.52, 0.04, 0, 0.32], 0.5, 0, 0, 0];
const MORNING: Row[] = [NIGHT,
  [-8, "0a2364 27479c 7a62ab ff9d8a", "0d1f5c 2b428f 6a6fbb c79ac4 ffd6cf", [0.4, 0.14, 0, 0.14, 0.12], 0.4, 0.2, 0.55, 0.25],
  [DARK, "1d409b 3f58b1 86619f ff9a80", "24357c 4a57a6 8f7fc0 e3a9bf ffe0cf", [0.42, 0.12, 0, 0.2, 0.13], 0.42, 0.25, 0.15, 0],
  [DARK, "6388da b9aee4 ffc0b0 ffab86", "6d7dcc a5a0dd ecb6cb ffdccf fff4ec", [0.46, 0.12, 0, 0.2, 0.16], 0.6, 0.15, 0, 0],
  [0.5, "6a9bea c9c9ef ffd2b4 ffc67a", "7388d6 abb1e8 f1c6d2 ffe6d3 fff9f0", [0.62, 0.1, 0, 0.08, 0.17], 0.8, 0.12, 0, 0],
  [5, "4f95ec a9cdf6 ffe9cc ffe09c", "6f9be2 a6c3f0 e6dfee fff4e6 ffffff", [0.56, 0.24, 0, 0.02, 0.2], 0.75, 0.05, 0, 0], DAY];
const EVENING: Row[] = [NIGHT,
  [-8, "0a1f5e 2c3f97 8a4f97 ff8262", "0e1b57 2f3a8a 7a5aa8 d9829f ffcaa8", [0.06, 0.14, 0.42, 0.2, 0.13], 0.55, 0.22, 0.5, 0.3],
  [DARK, "1c3a93 4a50ab 9a5a98 ff7a4e", "26327a 5150a0 a272b4 f09aa0 ffd9b0", [0, 0.13, 0.5, 0.24, 0.15], 0.62, 0.26, 0.12, 0],
  [DARK, "5f86da c9a5da ffb18f ff8a4e", "6b6fc8 a897da f2a9b4 ffd2a8 fff3dc", [0, 0.1, 0.44, 0.28, 0.14], 0.85, 0.25, 0, 0],
  [0.5, "7ba4ee eebfcf ffbe8c ffa550", "7583d2 b4a4de f4b6bd ffd9b6 fff5e4", [0, 0.07, 0.62, 0.08, 0.17], 1, 0.15, 0, 0],
  [4.5, "9fbcf8 ffd9cb ffca9c ffd286", "7f8fdc b3b0e6 ecc6da ffe3d6 fffaf4", [0, 0.18, 0.6, 0.02, 0.19], 0.85, 0.08, 0, 0],
  [8.5, "4b92ec 9cc8f7 f3e3d6 ffe6b0", "6b9be2 a0c3f1 dce3f5 fff8ef ffffff", [0.04, 0.36, 0.38, 0, 0.22], 0.6, 0, 0, 0], DAY];

const rgb = (s: string) => s.split(" ").flatMap((c) => [0, 2, 4].map((i) => parseInt(c.slice(i, i + 2), 16) / 255));
/** Between which two rows an hour lies, and how far along. */
function between(rows: Row[], up: number) {
  const i = Math.max(1, rows.findIndex((r, k) => k > 0 && (up < r[0] || k === rows.length - 1))), a = rows[i - 1], b = rows[i];
  return [a, b, Math.min(1, Math.max(0, (up - a[0]) / (b[0] - a[0])))] as const;
}
/** One list of numbers for the whole hour, so that one can pass into another: HOUR says where each part of it begins. */
export function hourOf(at: number) {
  const { up, past } = sunOver(at), [a, b, k] = between(past < 0 ? MORNING : EVENING, up);
  const flat = (r: Row) => [...rgb(r[1]), ...rgb(r[2]), ...r[3], ...r.slice(4)] as number[], A = flat(a), B = flat(b);
  return [...A.map((x, j) => x + (B[j] - x) * k), 0.5 + 0.46 * Math.max(-1, Math.min(1, past / 78)), up / 34, Math.min(1, Math.max(0, (up + 2.5) / 3)), up < DARK ? 1 : 0];
}
export const HOUR = { sky: 0, cloud: 12, lamp: 27, air: 31, give: 32, sun: 36, dark: 39 };

/** Writes the hour into the page for the styles: the colours of the sky for before the picture is there, and whether it is dark. */
export function tellHour(all = hourOf(Date.now())) {
  const h = document.documentElement, c = [0, 1, 2, 4].map((i) => { const o = i < 3 ? i * 3 : HOUR.cloud + 9; return `rgb(${all.slice(o, o + 3).map((x) => Math.round(x * 255)).join(" ")})`; });
  c.forEach((x, i) => h.style.setProperty(`--sky-${i}`, x)); h.toggleAttribute("data-night", all[HOUR.dark] > 0.5);
  return c[0];
}
/** The same before the first paint, when none of our code is there yet: only the sun and the few colours it needs. */
const plain = [MORNING, EVENING].map((rows) => rows.map((r) => [r[0], ...r[1].split(" ").slice(0, 3), r[2].split(" ")[3]]));
export const FIRST_LIGHT = `(function(){try{var T=${JSON.stringify(plain)},s=(${String(sunOver)})(Date.now()),R=T[s.past<0?0:1],i=1,h=document.documentElement;while(i<R.length-1&&s.up>=R[i][0])i++;var a=R[i-1],b=R[i],k=Math.min(1,Math.max(0,(s.up-a[0])/(b[0]-a[0])));
for(var n=1;n<5;n++){for(var c=[],j=0;j<6;j+=2){var x=parseInt(a[n].substr(j,2),16),y=parseInt(b[n].substr(j,2),16);c.push(Math.round(x+(y-x)*k))}h.style.setProperty('--sky-'+(n-1),'rgb('+c.join(' ')+')')}
if(s.up<${DARK})h.setAttribute('data-night','')}catch(e){}})()`;
