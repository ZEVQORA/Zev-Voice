"use client";
/**
 * The sounds of the page's motion, made in the browser: no files to load. Off with one tap, and then for good.
 * Browsers let no page make a sound before the person has tapped or pressed a key, so everything waits for that.
 */
type Name = "whoosh" | "boom" | "pop" | "bim" | "tick" | "rise" | "swipe" | "down";
const KEY = "zev-sound", SCALE = [0, 2, 4, 7, 9, 12, 14, 16, 19, 21]; // five notes that never sound wrong together
const GAP: Record<Name, number> = { whoosh: 0.3, boom: 0.6, pop: 0.05, bim: 0.12, tick: 0.045, rise: 0.8, swipe: 0.2, down: 0.12 };

let ctx: AudioContext | null = null;
let wanted = true, ready = false;
const last: Partial<Record<Name, number>> = {}, watchers = new Set<() => void>();
const tell = () => watchers.forEach((f) => f());

/** Everything that sounds goes through here. Also used by the check that measures the sounds. */
export function build(c: BaseAudioContext) {
  const n = c.createBuffer(2, c.sampleRate * 1.5, c.sampleRate);
  for (let ch = 0; ch < 2; ch++) { const d = n.getChannelData(ch); for (let i = 0; i < d.length; i++) d[i] = Math.random() * 2 - 1; }
  const hall = c.createBuffer(2, c.sampleRate * 1.6, c.sampleRate);
  for (let ch = 0; ch < 2; ch++) { const d = hall.getChannelData(ch); for (let i = 0; i < d.length; i++) d[i] = (Math.random() * 2 - 1) * Math.pow(1 - i / d.length, 3.2); }
  const master = c.createGain(), wet = c.createGain(), echo = c.createConvolver(), squeeze = c.createDynamicsCompressor();
  master.gain.value = 1.15; wet.gain.value = 0.34; echo.buffer = hall; squeeze.threshold.value = -16; squeeze.ratio.value = 5;
  wet.connect(echo).connect(master); master.connect(squeeze).connect(c.destination);
  return { master, wet, noise: n };
}
type Desk = ReturnType<typeof build>;

function tone(c: BaseAudioContext, d: Desk, t: number, from: number, to: number, long: number, loud: number, kind: OscillatorType = "sine", wet = 0.35, rise = 0.006) {
  const o = c.createOscillator(), g = c.createGain(), s = c.createGain();
  o.type = kind; o.frequency.setValueAtTime(from, t); o.frequency.exponentialRampToValueAtTime(Math.max(20, to), t + long * 0.7);
  g.gain.setValueAtTime(0.0001, t); g.gain.exponentialRampToValueAtTime(loud, t + rise); g.gain.exponentialRampToValueAtTime(0.0001, t + long);
  s.gain.value = wet; o.connect(g); g.connect(d.master); g.connect(s).connect(d.wet); o.start(t); o.stop(t + long + 0.05);
}
function air(c: BaseAudioContext, d: Desk, t: number, from: number, top: number, to: number, long: number, loud: number, q = 1.1, across = 0) {
  const s = c.createBufferSource(), f = c.createBiquadFilter(), g = c.createGain(), p = c.createStereoPanner(), w = c.createGain();
  s.buffer = d.noise; s.loop = true; f.type = "bandpass"; f.Q.value = q;
  f.frequency.setValueAtTime(from, t); f.frequency.exponentialRampToValueAtTime(top, t + long * 0.45); f.frequency.exponentialRampToValueAtTime(to, t + long);
  g.gain.setValueAtTime(0.0001, t); g.gain.exponentialRampToValueAtTime(loud, t + long * 0.42); g.gain.exponentialRampToValueAtTime(0.0001, t + long);
  p.pan.setValueAtTime(-across, t); p.pan.linearRampToValueAtTime(across, t + long); w.gain.value = 0.4;
  s.connect(f).connect(g).connect(p); p.connect(d.master); p.connect(w).connect(d.wet); s.start(t, (t * 0.37) % 1); s.stop(t + long + 0.05);
}
export function sound(c: BaseAudioContext, d: Desk, name: Name, t: number, step = 0) {
  const note = (base: number) => base * Math.pow(2, SCALE[Math.abs(step) % SCALE.length] / 12);
  switch (name) {
    case "whoosh": air(c, d, t, 180, 1500, 260, 0.75, 0.5, 0.9, 0.6); air(c, d, t + 0.04, 700, 4200, 900, 0.55, 0.12, 0.7, 0.8); break;
    case "swipe": air(c, d, t, 900, 5200, 2200, 0.24, 0.24, 1.2, 0.5); break;
    case "rise": air(c, d, t, 160, 1400, 5200, 0.95, 0.5, 1.6, 0.3); tone(c, d, t, 130, 523, 0.95, 0.12, "triangle", 0.8, 0.5); break;
    case "boom": tone(c, d, t, 128, 34, 1.15, 0.95, "sine", 0.5); tone(c, d, t, 210, 52, 0.28, 0.35, "triangle", 0.2); air(c, d, t, 420, 240, 90, 0.3, 0.32, 0.6); break;
    case "pop": tone(c, d, t, note(392), note(392) * 1.6, 0.16, 0.42, "sine", 0.25, 0.004); break;
    case "bim": { const f = note(659.25); tone(c, d, t, f, f, 0.95, 0.3); tone(c, d, t, f * 2.76, f * 2.76, 0.42, 0.055, "sine", 0.7); tone(c, d, t, f * 5.4, f * 5.4, 0.16, 0.022, "sine", 0.7); break; }
    case "down": tone(c, d, t, 587, 294, 0.32, 0.32, "sine", 0.5); break;
    case "tick": tone(c, d, t, note(1174), note(1174) * 0.8, 0.05, 0.16, "triangle", 0.2, 0.002);
  }
}

let desk: Desk;
function open() {
  if (!wanted || ready) return;
  try {
    ctx ??= new AudioContext({ latencyHint: "interactive" });
    if (!desk) desk = build(ctx);
    ctx.resume().then(() => { ready = ctx!.state === "running"; tell(); });
  } catch { wanted = false; }
}
export const sfx = {
  /** `step` walks up the five notes, so that things that come one after another make a melody. */
  play(name: Name, step = 0, after = 0) {
    if (!wanted || !ready || !ctx || document.hidden) return;
    const now = ctx.currentTime;
    if (now - (last[name] ?? -9) < GAP[name]) return;
    last[name] = now; sound(ctx, desk, name, now + 0.004 + after, step);
  },
  get on() { return wanted; },
  /** False until the person has touched the page. */
  get awake() { return ready; },
  set(on: boolean) {
    wanted = on; try { localStorage.setItem(KEY, on ? "1" : "0"); } catch {}
    if (on) open(); else { ready = false; ctx?.suspend(); }
    tell();
  },
  watch(f: () => void) { watchers.add(f); return () => { watchers.delete(f); }; },
  start() {
    try { const kept = localStorage.getItem(KEY); wanted = kept ? kept === "1" : !document.documentElement.hasAttribute("data-reduced"); } catch {}
    const go = () => open();
    for (const e of ["pointerdown", "pointerup", "keydown", "touchend"]) addEventListener(e, go, { passive: true });
    const hush = () => { if (document.hidden) ctx?.suspend(); else if (wanted && ready) ctx?.resume(); };
    document.addEventListener("visibilitychange", hush); tell();
    return () => { for (const e of ["pointerdown", "pointerup", "keydown", "touchend"]) removeEventListener(e, go); document.removeEventListener("visibilitychange", hush); };
  },
};
