"use client";
import { useEffect, useRef, type ReactNode, type RefObject } from "react";
import { makeProgram } from "@/lib/gl";
import { clamp, gsap, isReduced, lerp, live, smooth, whileVisible } from "@/lib/motion";

/**
 * Orion as it really stands: right ascension in hours, declination in degrees, and how far away each star is put here.
 * The first three are its belt. Mongolians call them the Three Deer; here they are three friends.
 */
const ORION = [[5.679, -1.943, 36], [5.604, -1.202, 38.2], [5.533, -0.299, 35.2], [5.919, 7.407, 31], [5.418, 6.35, 41], [5.796, -9.67, 43], [5.242, -8.202, 39], [5.585, 9.934, 44], [5.588, -5.39, 38]];
const FIGURE = [[0, 3], [2, 4], [3, 7], [4, 7], [0, 5], [2, 6]], BELT = [[0, 1], [1, 2]];
const FAR = 36, SIZE = 0.25, LENS = 1.25; // the first view stands 36 away; a star is this big; the lens is 1.25 screens long
const P = ORION.map(([ra, dec, d]) => [((ORION[0][0] - ra) * 15 * d) / FAR, ((dec - ORION[0][1]) * d) / FAR, FAR - d] as const);
const ICE = [0.46, 0.78, 1], EMBER = [1, 0.74, 0.42];

const NOISE = "float h(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}float n(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);return mix(mix(h(i),h(i+vec2(1,0)),f.x),mix(h(i+vec2(0,1)),h(i+vec2(1,1)),f.x),f.y);}";
/** Dust: small stars that the camera flies through. */
const DUST_V = `
attribute vec4 p; uniform vec3 uF; uniform vec4 uS; uniform vec2 uR,uRes; uniform float uT,uPx,uK; varying float a; varying vec3 c;
void main(){
  float d=uF.z+uS.z-p.z; vec2 q=p.xy-uF.xy; q=vec2(q.x*uR.x-q.y*uR.y,q.x*uR.y+q.y*uR.x);
  vec2 s=uS.xy+vec2(q.x,-q.y)/max(d,.02)*uS.w; gl_Position=d<.12?vec4(9.,9.,0.,1.):vec4(s.x/uRes.x*2.-1.,1.-s.y/uRes.y*2.,0.,1.);
  float big=fract(p.w*7.3); gl_PointSize=clamp((1.5+2.8*pow(big,7.))*(1.+1.3/d),1.6,6.5)*uPx;
  a=uK*smoothstep(.12,1.4,d)*(.3+.7*big)*(.72+.28*sin(uT*(.6+big*1.6)+p.w*60.)); c=mix(vec3(.72,.87,1.),vec3(1.,.9,.76),step(.86,fract(p.w*13.7)));
}`;
const DUST_F = "precision mediump float;varying float a;varying vec3 c;void main(){float r=length(gl_PointCoord-.5);gl_FragColor=vec4(c*a*smoothstep(.5,.08,r),0.);}";
/** A star: seen from afar it only shines, from close by it has a voice of its own. */
const STAR_V = "attribute vec2 p;uniform vec2 uAt,uRes;uniform float uQ;varying vec2 v;void main(){v=p;vec2 s=uAt+vec2(p.x,-p.y)*uQ;gl_Position=vec4(s.x/uRes.x*2.-1.,1.-s.y/uRes.y*2.,0.,1.);}";
const STAR_F = `
precision highp float; varying vec2 v; uniform float uT,uNear,uSeed,uA,uFine; uniform vec3 uPtr,uCol; ${NOISE}
void main(){
  float r=length(v),a=atan(v.y,v.x),edge=smoothstep(1.,.6,r);
  float pulse=.5+.5*n(vec2(uT*1.6+uSeed*7.,uSeed*3.));
  float ray=n(vec2(cos(a),sin(a))*7.+uSeed*9.+uT*.05)*.6+n(vec2(cos(a),sin(a))*19.-uT*.09)*.4;
  vec3 c=vec3(1.)*exp(-r*r*mix(150.,230.-50.*pulse,uNear))*1.6;
  c+=mix(uCol,vec3(1.),.35)*exp(-r*5.6)*pow(ray,2.4)*3.2*uNear*smoothstep(.5,.36,r);
  float skin=exp(-abs(r-.205-.012*sin(a*3.+uT*.7+uSeed*9.)-.018*ray)*34.); c+=uCol*skin*.34*uNear;
  c+=mix(uCol,vec3(1.),exp(-r*10.))*(exp(-r*9.5)*mix(1.05,.85,uNear)+exp(-r*3.1)*mix(.2,.26+.1*pulse,uNear))*edge;
  c+=uCol*(exp(-abs(v.y)*70.)*exp(-abs(v.x)*6.)+exp(-abs(v.x)*70.)*exp(-abs(v.y)*6.))*(1.-uNear*.75)*.8*edge;
  if(uNear>.01){
    float N=88.,id=floor(a/6.28318*N+.5),aa=id/N*6.28318; vec2 dir=vec2(cos(aa),sin(aa));
    float word=.3+.7*smoothstep(.28,.7,n(vec2(uT*(1.3+uSeed*.6)+uSeed*5.,uSeed*31.)));
    float L=.03+.34*pow(n(dir*(3.6+uSeed*2.)+vec2(uT*(1.5+uSeed*.7),uSeed*20.)),2.3)*word+uPtr.z*.16*exp(-(1.-dot(dir,uPtr.xy))*9.);
    vec2 q=vec2(dot(v,dir),dot(v,vec2(-dir.y,dir.x))); float R=.5,b=length(vec2(q.y,q.x-clamp(q.x,R,R+min(L,.36))))-.0088;
    c+=mix(uCol,vec3(1.),.42+.4*smoothstep(R+.2,R,q.x))*smoothstep(uFine,-uFine,b)*uNear*.96;
    c+=uCol*exp(-abs(r-R)*16.)*.13*uNear;
  }
  gl_FragColor=vec4(c*uA,0.);
}`;
/** What runs between two stars: a voice, or only a thin line. */
const LINE_V = "attribute vec2 p;uniform vec2 uFrom,uTo,uRes;varying vec2 v;uniform float uH;void main(){vec2 d=uTo-uFrom;float l=length(d);d/=l;v=vec2((p.x*.5+.5)*l,p.y*uH);vec2 s=uFrom+d*v.x+vec2(-d.y,d.x)*v.y;gl_Position=vec4(s.x/uRes.x*2.-1.,1.-s.y/uRes.y*2.,0.,1.);}";
const LINE_F = `
precision highp float; varying vec2 v; uniform float uT,uAmp,uA,uLen; uniform vec2 uCut; uniform vec3 uCol;
void main(){
  float x=v.x,e=smoothstep(0.,.2,x/uLen)*smoothstep(1.,.8,x/uLen)*uAmp;
  float y=(sin(x*.041-uT*4.6)*.55+sin(x*.093-uT*7.1+1.)*.3+sin(x*.017+uT*1.7)*.5)*e,dy=(cos(x*.041-uT*4.6)*.0225+cos(x*.093-uT*7.1+1.)*.0279)*e;
  float d=abs(v.y-y)/sqrt(1.+dy*dy),k=smoothstep(1.5,.4,d)+exp(-d*.26)*.24*step(.5,uAmp);
  gl_FragColor=vec4(uCol*k*uA*smoothstep(uCut.x,uCut.x*1.3+8.,x)*smoothstep(uCut.y,uCut.y*1.3+8.,uLen-x),0.);
}`;

const TALL = "(max-width: 559px), (max-width: 899px) and (min-height: 541px)"; // the words stand under the star; team.css knows the same border
type View = { f: readonly number[]; x: number; y: number; d: number; r: number }; // looks at f, which stands at x, y on the screen, from d away, turned by r

/** The night the page flies through. Its stops are the `.tm-part`s inside `root`; `.tm-say` is what is read at each of them. */
export default function Stars({ root, children }: { root: RefObject<HTMLElement | null>; children: ReactNode }) {
  const cv = useRef<HTMLCanvasElement>(null), tag = useRef<HTMLSpanElement>(null);
  useEffect(() => {
    const el = root.current!, c = cv.current!, label = tag.current!, calm = isReduced(), says = [...el.querySelectorAll<HTMLElement>(".tm-say")];
    const gl = c.getContext("webgl", { alpha: true, premultipliedAlpha: true, antialias: false });
    if (!gl) return;
    const dust = makeProgram(gl, DUST_V, DUST_F), star = makeProgram(gl, STAR_V, STAR_F), line = makeProgram(gl, LINE_V, LINE_F);
    if (!dust || !star || !line) return;
    const buffer = (a: number[]) => { const b = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, b); gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(a), gl.STATIC_DRAW); return b; };
    let seed = 7; const rnd = () => { seed = (seed * 1664525 + 1013904223) >>> 0; return seed / 4294967296; };
    const near: number[] = [], NEAR = 420, WIDE = innerWidth < 900 ? 700 : 1300;
    for (let i = 0; i < NEAR; i++) near.push((rnd() - 0.5) * 11, (rnd() - 0.5) * 9, rnd() * 12 - 8, rnd());
    for (let i = 0; i < WIDE; i++) near.push((rnd() - 0.5) * 64, (rnd() - 0.5) * 44, rnd() * 62 - 30, rnd());
    const dots = buffer(near), quad = buffer([-1, -1, 1, -1, -1, 1, 1, 1]);
    const use = (p: NonNullable<typeof dust>, b: WebGLBuffer | null, n: number) => { gl.useProgram(p.p); gl.bindBuffer(gl.ARRAY_BUFFER, b); const a = gl.getAttribLocation(p.p, "p"); gl.enableVertexAttribArray(a); gl.vertexAttribPointer(a, n, gl.FLOAT, false, 0, 0); return p.u; };
    gl.enable(gl.BLEND); gl.blendFunc(gl.ONE, gl.ONE); // light only ever adds to the night

    let W = 1, H = 1, dpr = 1, tall = false, stops: number[] = [], views: View[] = [], at = -1;
    const size = () => {
      const r = c.getBoundingClientRect(), phone = matchMedia(TALL).matches, low = innerHeight <= 540; tall = phone; W = r.width; H = r.height; dpr = Math.min(devicePixelRatio || 1, phone ? 2 : 1.5);
      c.width = Math.round(W * dpr); c.height = Math.round(H * dpr); gl.viewport(0, 0, c.width, c.height);
      const half = phone ? Math.min(W * 0.5, H * 0.3) : Math.min(H * 0.43, W * 0.27), eye = phone ? 0.68 : 0.5; // where on the screen a person reads: under the star on a phone, beside it on a computer
      const tops = says.map((s) => s.getBoundingClientRect().top + scrollY), last = says.length - 1;
      stops = says.map((s, i) => { const mid = tops[i] + s.offsetHeight / 2; return i === last ? mid - innerHeight / 2 : phone ? Math.min(mid - innerHeight * eye, tops[i] - H * 0.27 - half * 0.66 - 24) : mid - innerHeight * eye; }).map((y, i, all) => (i ? Math.min(y, document.documentElement.scrollHeight - innerHeight - (all.length - 1 - i)) : 0));
      const close = (SIZE * LENS * H) / half, side = phone ? [0.5, 0.5, 0.5] : [0.722, 0.27, 0.722], up = phone ? 0.27 : low ? 0.54 : 0.49;
      const room = tops[0] - 88; // on a phone Orion stands between the menu and the words
      const high = phone ? Math.min(H * 0.36, W * 0.8, room / 1.09) : Math.min(H * (low ? 0.56 : 0.66), W * 0.42), d0 = (19.6 * LENS * H) / high;
      views = [
        { f: P[0], x: (phone ? (W < 360 ? 0.43 : 0.5) : 0.735) * W - high * 0.05, y: (phone ? 68 + high * 0.57 + (room - high * 1.09) / 2 : (low ? 0.52 : 0.435) * H) + high * 0.09, d: d0, r: 0 },
        ...[0, 1, 2].map((i) => ({ f: P[i], x: side[i] * W, y: up * H, d: close, r: [-0.5, phone ? -0.5 : 0.35, -0.3][i] })),
        { f: P[1], x: 0.5 * W, y: tops[last] - stops[last] - Math.max(56, H * 0.15), d: phone ? 11 : 8, r: -0.56 },
      ];
    };
    const spot = () => { // which stop the page is at, 0..4
      const y = calm ? stops[0] : scrollY; let i = 0; while (i < stops.length - 2 && y > stops[i + 1]) i++;
      return clamp(i + (y - stops[i]) / Math.max(1, stops[i + 1] - stops[i]), 0, stops.length - 1);
    };
    const v: View = { f: P[0], x: 0, y: 0, d: 1, r: 0 };
    const look = (u: number) => {
      const i = Math.min(views.length - 2, Math.floor(u)), a = views[i], b = views[i + 1], s = smooth(0.14, 0.86, u - i), hop = i === 1 || i === 2 ? 1 + 2.6 * Math.sin(Math.PI * s) ** 1.4 : 1;
      v.f = a.f.map((n, k) => lerp(n, b.f[k], s)); v.x = lerp(a.x, b.x, s); v.y = lerp(a.y, b.y, s); v.r = lerp(a.r, b.r, s); v.d = Math.exp(lerp(Math.log(a.d), Math.log(b.d), s)) * hop;
      const n = Math.round(u); if (tall && n < 4) v.y -= (u - n) * (stops[n + 1] - stops[n]) * (1 - smooth(0.27, 0.5, Math.abs(u - n))); // on a phone the star leaves with its words, never behind them
      v.y -= Math.max(0, scrollY - stops[4]) * smooth(3.7, 4, u);
      v.f = [v.f[0] + live.px * v.d * 0.022, v.f[1] - live.py * v.d * 0.018, v.f[2]];
    };
    const put = (p: readonly number[]) => { const d = v.f[2] + v.d - p[2], x = p[0] - v.f[0], y = p[1] - v.f[1], co = Math.cos(v.r), si = Math.sin(v.r), k = (LENS * H) / d; return [v.x + (x * co - y * si) * k, v.y - (x * si + y * co) * k, d]; };
    /** Both ends of a line, cut where it would pass behind the camera. */
    const cut = (a: readonly number[], b: readonly number[]) => {
      const z = v.f[2] + v.d - 0.22, inA = a[2] < z, inB = b[2] < z; if (!inA && !inB) return null;
      const m = (p: readonly number[], q: readonly number[]) => { const k = (z - p[2]) / (q[2] - p[2]); return p.map((n, i) => lerp(n, q[i], k)); };
      return [put(inA ? a : m(b, a)), put(inB ? b : m(a, b))];
    };
    const mouse = { x: -9999, y: -9999, here: 0, want: 0 };
    const move = (e: PointerEvent) => { if (e.pointerType === "touch" && e.type === "pointermove") return; mouse.x = e.clientX; mouse.y = e.clientY; mouse.want = 1; if (e.pointerType === "touch") setTimeout(() => { mouse.want = 0; }, 900); };
    const out = () => { mouse.want = 0; };

    const draw = (t: number, dt: number) => {
      const to = spot(); at = at < 0 ? to : at + (to - at) * (1 - Math.exp(-dt / 110)); look(at);
      mouse.here += (mouse.want - mouse.here) * (1 - Math.exp(-dt / 160));
      gl.clearColor(0, 0, 0, 0); gl.clear(gl.COLOR_BUFFER_BIT);
      let u = use(dust, dots, 4);
      gl.uniform3f(u("uF"), v.f[0], v.f[1], v.f[2]); gl.uniform4f(u("uS"), v.x, v.y, v.d, LENS * H); gl.uniform2f(u("uR"), Math.cos(v.r), Math.sin(v.r)); gl.uniform2f(u("uRes"), W, H); gl.uniform1f(u("uT"), t); gl.uniform1f(u("uPx"), dpr);
      gl.uniform1f(u("uK"), smooth(0.05, 0.9, at)); gl.drawArrays(gl.POINTS, 0, NEAR); gl.uniform1f(u("uK"), 1); gl.drawArrays(gl.POINTS, NEAR, WIDE); // the dust around the belt appears on the way there

      const open = 1 - smooth(0.12, 0.6, at), end = smooth(3.3, 4, at), all = P.map(put), half = all.map(([, , d]) => (SIZE * LENS * H) / d);
      u = use(line, quad, 2); gl.uniform2f(u("uRes"), W, H); gl.uniform1f(u("uT"), t);
      const run = (a: number, b: number, amp: number, alpha: number, h: number) => {
        const e = cut(P[a], P[b]); if (!e || alpha < 0.01) return;
        const [f, g] = e, len = Math.hypot(g[0] - f[0], g[1] - f[1]); if (len < 2) return;
        gl.uniform2f(u("uFrom"), f[0], f[1]); gl.uniform2f(u("uTo"), g[0], g[1]); gl.uniform1f(u("uLen"), len); gl.uniform1f(u("uAmp"), amp); gl.uniform1f(u("uA"), alpha); gl.uniform1f(u("uH"), h);
        gl.uniform2f(u("uCut"), Math.max(6, half[a] > 0 && P[a][2] < v.f[2] + v.d - 0.22 ? half[a] * 0.6 : 0), Math.max(6, half[b] > 0 && P[b][2] < v.f[2] + v.d - 0.22 ? half[b] * 0.6 : 0)); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
      };
      gl.uniform3f(u("uCol"), 0.5, 0.74, 1); for (const [a, b] of FIGURE) run(a, b, 0, 0.42 * open, 3);
      gl.uniform3f(u("uCol"), 0.62, 0.86, 1); const loud = Math.min(26, 5 + half[1] * 0.16 + Math.abs(live.vel) * 0.25); for (const [a, b] of BELT) run(a, b, at < 0.4 ? lerp(1.2, loud, smooth(0, 0.4, at)) : loud, lerp(0.8, 0.95, end), 60);

      u = use(star, quad, 2); gl.uniform2f(u("uRes"), W, H); gl.uniform1f(u("uT"), t);
      all.forEach(([x, y, d], i) => {
        const belt = i < 3, q = Math.max(belt ? 30 : 18, half[i]); if (d < 0.2 || x < -q || x > W + q || y < -q || y > H + q) return;
        const k = belt ? smooth(26, 110, half[i]) : 0, far = Math.hypot(mouse.x - x, mouse.y - y), warm = i === 3, col = warm ? EMBER : ICE;
        gl.uniform2f(u("uAt"), x, y); gl.uniform1f(u("uQ"), q); gl.uniform1f(u("uNear"), k); gl.uniform1f(u("uSeed"), 0.18 + (i % 3) * 0.36); gl.uniform1f(u("uFine"), 1.1 / (q * dpr)); gl.uniform3f(u("uCol"), col[0], col[1], col[2]);
        gl.uniform1f(u("uA"), (belt ? 1 : i === 8 ? 0.45 : 0.82) * smooth(0.2, 0.42, d) * (belt ? 1 : Math.max(open, 0.35)));
        gl.uniform3f(u("uPtr"), (mouse.x - x) / (far || 1), -(mouse.y - y) / (far || 1), mouse.here * smooth(q * 1.5, q * 0.5, far)); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
      });
      const [bx, by] = all[1]; label.style.transform = `translate(${bx.toFixed(1)}px,${by.toFixed(1)}px)`; label.style.opacity = (1 - smooth(0.04, 0.24, at)).toFixed(3);
      if (!calm) says.forEach((s, i) => { const o = 1 - (tall ? smooth(0.25, 0.42, Math.abs(at - i)) : smooth(0.34, 0.6, Math.abs(at - i))); s.style.opacity = o.toFixed(3); s.style.visibility = o < 0.02 ? "hidden" : ""; });
    };
    size();
    const again = () => { size(); if (calm) draw(9, 16); }, ro = new ResizeObserver(again);
    ro.observe(el); ro.observe(c);
    let stop = () => {};
    if (calm) draw(9, 16);
    else { stop = whileVisible(el, draw, "0px"); addEventListener("pointermove", move, { passive: true }); addEventListener("pointerdown", move, { passive: true }); document.documentElement.addEventListener("pointerleave", out); gsap.fromTo(c, { opacity: 0 }, { opacity: 1, duration: 1.6, ease: "power2.out" }); }
    const lost = (e: Event) => { e.preventDefault(); stop(); says.forEach((s) => { s.style.opacity = s.style.visibility = ""; }); };
    c.addEventListener("webglcontextlost", lost);
    return () => {
      stop(); ro.disconnect(); gsap.killTweensOf(c); c.removeEventListener("webglcontextlost", lost); removeEventListener("pointermove", move); removeEventListener("pointerdown", move); document.documentElement.removeEventListener("pointerleave", out);
      window.setTimeout(() => { if (!c.isConnected) gl.getExtension("WEBGL_lose_context")?.loseContext(); }, 0);
    };
  }, [root]);
  return <><canvas ref={cv} /><span ref={tag} className="tm-tag"><i />{children}</span></>;
}
