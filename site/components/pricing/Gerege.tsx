"use client";
import { useEffect, useRef, type RefObject } from "react";
import { makeProgramLater, type Program } from "@/lib/gl";
import { clamp, isReduced, live, whileVisible } from "@/lib/motion";
import { hours } from "@/lib/sky";
import { back, front, pair } from "./engrave";
import { SHADE_FS, SHADE_VS, slab, SLAB_FS, SLAB_VS } from "./metal";

export const IDLE: Hand = { flip: () => {}, pull: () => {}, free: () => {} };
const PI = Math.PI, STILL = [0.24, 0.12, -0.2]; // how far each is turned in its still picture, /art/gerege-*.webp
/** What a hand can do to one: turn it over, pull it round, let it go. */
export type Hand = { flip: (i: number) => void; pull: (i: number, by: number) => void; free: (i: number) => void };
type One = { x: number; y: number; vy: number; turn: number; tip: number; near: number; was: number; vx: number; glow: number; voice: number };

/**
 * A gerege was the pass a messenger of the Mongol Empire carried: iron, silver or gold, and every relay station opened to it.
 * Here each plan is one. Three slabs of real relief, one in the corner of every price; a hand can turn them over.
 */
export default function Gerege({ list, at, cut, hand }: { list: RefObject<HTMLUListElement | null>; at: number; cut: [string, string][]; hand: RefObject<Hand> }) {
  const cv = useRef<HTMLCanvasElement>(null), want = useRef(at), again = useRef<() => void>(() => {}), words = cut.flat().join("|"), text = useRef(cut);
  useEffect(() => { want.current = at; again.current(); }, [at]);
  useEffect(() => { text.current = cut; }, [cut]);
  useEffect(() => {
    const c = cv.current!, box = c.closest<HTMLElement>(".pl-box")!, ul = list.current!, calm = isReduced(), spots = [...ul.querySelectorAll<HTMLElement>(".pl-hang")];
    const gl = c.getContext("webgl", { alpha: true, premultipliedAlpha: true, antialias: true });
    if (!gl) return; // the still pictures under the canvas stay
    let S: Program, H: Program; const programs = Promise.all([makeProgramLater(gl, SLAB_VS, SLAB_FS), makeProgramLater(gl, SHADE_VS, SHADE_FS)]);
    let dead = false, stop = () => {};
    const buffer = (d: Float32Array, how: number = gl.STATIC_DRAW) => { const b = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, b); gl.bufferData(gl.ARRAY_BUFFER, d, how); return b; };
    const body = slab(), mesh = buffer(body), quad = buffer(new Float32Array([-1, -1, 1, -1, -1, 1, 1, -1, 1, 1, -1, 1])), count = body.length / 6;
    const attr = (p: WebGLProgram, n: string, size: number, stride: number, off: number) => { const a = gl.getAttribLocation(p, n); gl.enableVertexAttribArray(a); gl.vertexAttribPointer(a, size, gl.FLOAT, false, stride, off); };
    const picture = (src: TexImageSource) => { const t = gl.createTexture(); gl.bindTexture(gl.TEXTURE_2D, t); gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, false); gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, src); gl.generateMipmap(gl.TEXTURE_2D); for (const [k, v] of [[gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE], [gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR], [gl.TEXTURE_MAG_FILTER, gl.LINEAR]]) gl.texParameteri(gl.TEXTURE_2D, k, v); return t; };
    gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA); gl.depthFunc(gl.LEQUAL);

    // the page, measured from the middle of the canvas, y up
    const view = { W: 1, H: 1, y: 0, tall: 300, side: false, far: 0, spare: 0 }, centre = [0, 0, 0];
    // on a phone the canvas is moved to where the cards have slid, so that the two never part, however fast the finger is; it is wider than the screen by `spare` on each side
    const slid = () => clamp(ul.scrollLeft - view.spare, 0, view.far), follow = () => { c.style.transform = view.side ? `translate3d(${slid()}px,0,0)` : ""; };
    const size = () => {
      c.style.transform = "";
      const k = c.getBoundingClientRect(), dpr = Math.min(devicePixelRatio || 1, innerWidth < 900 ? 2 : 1.6), W = Math.round(k.width * dpr), h = Math.round(k.height * dpr);
      if (c.width !== W || c.height !== h) { c.width = W; c.height = h; } gl.viewport(0, 0, W, h);
      const s = spots[0].getBoundingClientRect(); view.side = ul.scrollWidth > ul.clientWidth + 4; view.far = Math.max(0, ul.scrollWidth - k.width); view.spare = (k.width - ul.clientWidth) / 2; view.W = k.width; view.H = k.height;
      view.y = k.height / 2 - (s.top + s.height / 2 - k.top); view.tall = s.height * 0.985;
      spots.forEach((e, i) => { const r = e.getBoundingClientRect(); centre[i] = r.left + r.width / 2 - k.left - k.width / 2; }); follow();
    };
    const one = (i: number): One => ({ x: centre[i], y: STILL[i], vy: -2.2, turn: 0, tip: 0, near: 0, was: centre[i], vx: 0, glow: 0, voice: 0 });
    size(); const all = [0, 1, 2].map(one), mouse = { x: 0, y: 0, here: false }, lamp = { x: -0.45, y: 0.6 };
    if (calm) all.forEach((a, i) => { a.y = STILL[i]; a.voice = 1; });

    const step = (t: number, dt: number) => all.forEach((a, i) => {
      const chosen = want.current === i; if (!chosen) a.turn = Math.round(a.turn / (PI * 2)) * PI * 2; // left alone it shows its face
      const x = centre[i] - slid(), px = (mouse.x - x) / (view.tall * 0.5), over = mouse.here && chosen && !view.side;
      const seen = centre[i] - ul.scrollLeft, v = (seen - a.was) / dt; a.was = seen; a.x = x; a.vx += (v - a.vx) * Math.min(1, dt * 14);
      const face = a.turn + (over ? clamp(px, -1, 1) * 0.36 : Math.sin(t * 0.43 + i * 2.1) * 0.16) + clamp(-a.vx * 0.0005, -0.5, 0.5);
      a.vy += ((face - a.y) * 15 - a.vy * 3.6) * dt; a.y += a.vy * dt;
      const tip = over ? clamp((mouse.y - view.y) / view.tall, -0.6, 0.6) * -0.32 : Math.sin(t * 0.61 + i) * 0.03;
      a.tip += (tip - a.tip) * Math.min(1, dt * 6); a.near += ((chosen ? 1 : 0) - a.near) * Math.min(1, dt * 6); a.glow += ((chosen ? 1 : 0) - a.glow) * Math.min(1, dt * 3); a.voice += ((chosen ? 1 : 0.42) - a.voice) * Math.min(1, dt * 4);
    });
    let art: (WebGLTexture | null)[] = [];
    const paint = (t: number) => {
      follow();
      gl.clearColor(0, 0, 0, 0); gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT); gl.enable(gl.BLEND); gl.disable(gl.DEPTH_TEST);
      const y = view.y, put = all.map((a, i) => ({ a, i, s: (view.tall / 2) * (1 + a.near * 0.02), x: a.x })).filter((o) => Math.abs(o.x) < view.W * 0.5 + view.tall * 0.4);
      // shadows on the page
      gl.useProgram(H.p); gl.bindBuffer(gl.ARRAY_BUFFER, quad); attr(H.p, "p", 2, 8, 0); gl.uniform2f(H.u("uView"), view.W, view.H); gl.uniform1f(H.u("uK"), 0.34);
      for (const { a, s, x } of put) { const far = 1 + a.near * 0.5; gl.uniform4f(H.u("uBox"), x + s * 0.06 * far, y - s * 0.09 * far, s * (0.5 * Math.abs(Math.cos(a.y)) + 0.06), s * 0.99); gl.drawArrays(gl.TRIANGLES, 0, 6); }
      // the slabs
      gl.enable(gl.DEPTH_TEST); gl.useProgram(S.p); gl.bindBuffer(gl.ARRAY_BUFFER, mesh); attr(S.p, "p", 3, 24, 0); attr(S.p, "n", 3, 24, 12); const u = S.u; gl.uniform2f(u("uView"), view.W, view.H); gl.uniform1f(u("uDay"), hours.now);
      for (const o of put) {
        const { a, s } = o, cy = Math.cos(a.y), sy = Math.sin(a.y), cx = Math.cos(a.tip), sx = Math.sin(a.tip);
        // turned, then tipped: the columns of Rx * Ry
        gl.uniformMatrix3fv(u("uR"), false, [cy, sx * sy, -cx * sy, 0, cx, sx, sy, -sx * cy, cx * cy]); gl.uniform3f(u("uAt"), o.x, y, a.near * 20); gl.uniform1f(u("uS"), s); gl.uniform1f(u("uKind"), o.i); gl.uniform1f(u("uT"), t + o.i * 3); gl.uniform1f(u("uGlow"), a.glow); gl.uniform1f(u("uVoice"), a.voice);
        const lx = mouse.here && !view.side ? clamp((mouse.x - o.x) / (view.tall * 0.9), -1.1, 1.1) : lamp.x + Math.sin(t * 0.31) * 0.25, ly = mouse.here && !view.side ? clamp((mouse.y - y) / (view.tall * 0.7) + 0.25, -0.5, 1) : lamp.y; gl.uniform3f(u("uLamp"), lx, ly, 0.95);
        gl.bindTexture(gl.TEXTURE_2D, art[o.i]); gl.drawArrays(gl.TRIANGLES, 0, count);
      }
    };

    const redraw = () => { if (!art.length) return; paint(2.4); };
    const load = (src: string) => new Promise<HTMLImageElement | null>((ok) => { const i = new Image(); i.onload = () => ok(i); i.onerror = () => ok(null); i.src = src; });
    const ro = new ResizeObserver(() => { size(); all.forEach((a, i) => { a.x = centre[i] - slid(); a.was = centre[i] - ul.scrollLeft; a.vx = 0; }); if (calm) redraw(); });
    const font = `800 200px ${getComputedStyle(document.body).fontFamily}`;
    Promise.all([programs, load("/art/bichig-640.webp"), document.fonts.load(font, text.current.flat().join(""))]).then(async ([[s, h], script]) => {
      if (dead || !s || !h) return; S = s; H = h;
      // the cutting is heavy for a small phone: one piece at a time, the page breathes in between
      const rest = () => new Promise<void>((ok) => { setTimeout(ok, 24); }), cut: (WebGLTexture | null)[] = []; await rest(); const behind = back(script);
      for (const [a, b] of text.current) { await rest(); if (dead) return; const face = front(a, b); await rest(); if (dead) return; cut.push(picture(pair(face, behind))); }
      await rest(); if (dead) return; art = cut; size(); ro.observe(box); ro.observe(spots[0]); box.setAttribute("data-live", "");
      if (calm) { again.current = () => { all.forEach((a, i) => { a.near = a.glow = want.current === i ? 1 : 0; }); redraw(); }; again.current(); ul.addEventListener("scroll", redraw0, { passive: true }); return; }
      let clock = 0; stop = whileVisible(box, (_, ms) => { const dt = Math.min(ms, 50) / 1000, n = Math.max(1, Math.ceil(dt / 0.008)); clock += dt; for (let k = 0; k < n; k++) step(clock, dt / n); paint(clock); }, "0px");
    });
    const redraw0 = () => { all.forEach((a, i) => { a.x = centre[i] - slid(); }); redraw(); };

    if (!calm) hand.current = { flip: (i) => { want.current = i; all[i].turn += PI; all[i].vy += 5; }, pull: (i, by) => { want.current = i; all[i].turn += by; }, free: (i) => { all[i].turn = Math.round((all[i].turn + all[i].vy * 0.25) / PI) * PI; } };
    else hand.current = { flip: (i) => { all[i].y += PI; redraw(); }, pull: () => {}, free: () => {} };
    const move = (e: PointerEvent) => { if (e.pointerType === "touch") return; const o = c.getBoundingClientRect(); mouse.x = e.clientX - o.left - o.width / 2; mouse.y = o.height / 2 - (e.clientY - o.top); mouse.here = true; }, out = () => { mouse.here = false; };
    ul.addEventListener("pointermove", move, { passive: true }); ul.addEventListener("pointerleave", out);
    const lost = (e: Event) => { e.preventDefault(); stop(); box.removeAttribute("data-live"); }; c.addEventListener("webglcontextlost", lost);
    return () => {
      dead = true; stop(); again.current = () => {}; hand.current = IDLE; ro.disconnect(); ul.removeEventListener("pointermove", move); ul.removeEventListener("pointerleave", out); ul.removeEventListener("scroll", redraw0); c.removeEventListener("webglcontextlost", lost);
      window.setTimeout(() => { if (!c.isConnected) gl.getExtension("WEBGL_lose_context")?.loseContext(); }, 0);
    };
  }, [list, hand, words]);
  return <canvas ref={cv} aria-hidden />;
}
