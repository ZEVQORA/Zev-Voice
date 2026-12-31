"use client";
import { useEffect, useRef } from "react";
import { makeProgram } from "@/lib/gl";
import { gsap, isReduced, whileVisible } from "@/lib/motion";
import { hours } from "@/lib/sky";

// The painting is measured in its own pixels: 1585 wide, from y 170 (sky) to 484 (white mist).
const PW = 1585, TOP = 170, PH = 314;
const SMALL = 900 / PW; // a phone gets the ger, the valley and the river

const VS = "attribute vec2 p;varying vec2 v;void main(){v=p*.5+.5;v.y=1.-v.y;gl_Position=vec4(p,0.,1.);}";
/** `q` is a point of the painting. Wind in the grass, light on the river, shadows of clouds, smoke from the ger. */
const LAND = `
precision highp float;
varying vec2 v; uniform sampler2D A,M; uniform vec4 uBox; uniform vec2 uC; uniform vec4 uMouse; uniform vec3 uBird; uniform float uT,uIn,uCrop,uScroll,uDay;
float h(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
float n(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);return mix(mix(h(i),h(i+vec2(1,0)),f.x),mix(h(i+vec2(0,1)),h(i+vec2(1,1)),f.x),f.y);}
float fbm(vec2 p){float s=0.,a=.5;for(int i=0;i<4;i++){s+=a*n(p);p=p*2.03+7.1;a*=.5;}return s;}
vec4 pic(vec2 q){vec2 t=vec2(q.x/${PW}.,(q.y-${TOP}.)/${PH}.);if(t.y<0.)return vec4(0.);t.y=min(t.y,.998);return texture2D(A,vec2(clamp(t.x/uCrop,.001,.999),t.y));}
void main(){
  vec2 q=uBox.xy+v*uBox.zw;
  vec2 t=vec2(q.x/${PW}.,clamp((q.y-${TOP}.)/${PH}.,0.,1.)); float low=(q.y-${TOP}.)/(uBox.y+uBox.w-${TOP}.); // 1 at the lower edge of what is seen
  vec3 m=texture2D(M,t).rgb;
  // the near ground comes up first, and answers the pointer the most
  float near=m.b;
  q.x+=uC.x*(near-.35)*15.;
  q.y-=(1.-uIn)*(26.+110.*near)-uC.y*(near-.4)*6.-uScroll*(1.-near)*20.;
  t=vec2(q.x/${PW}.,clamp((q.y-${TOP}.)/${PH}.,0.,1.)); m=texture2D(M,t).rgb;
  vec2 d=q-uMouse.xy; float by=exp(-dot(d,d)/4200.)*uMouse.z;
  float gust=n(vec2(q.x*.0062-uT*.42,q.y*.011+uT*.05));
  float sway=m.r*(sin(q.x*.085+q.y*.05-uT*2.3)*.75+sin(q.x*.21-uT*3.7+q.y*.09)*.4)*(.5+gust*1.5);
  vec2 g=q+vec2(sway*1.5,abs(sway)*.4)-m.r*by*(normalize(d+.01)*vec2(9.,4.)+vec2(uMouse.w*7.,0.));
  g.x+=m.g*sin(q.y*1.3+uT*2.2)*1.2;
  vec4 c=pic(g);
  if(uCrop<1.)c*=smoothstep(uCrop*${PW}.-2.,uCrop*${PW}.-110.,g.x);
  float land=c.a;
  // light runs over the grass with the wind, clouds pass over the hills
  c.rgb+=land*m.r*(smoothstep(.55,.95,gust)*vec3(.13,.12,.03)+by*vec3(.1,.095,.02));
  float cl=smoothstep(.5,.72,fbm(vec2(q.x*.0034-uT*.035,q.y*.012)+3.)); c.rgb*=1.-.17*cl*(1.-smoothstep(.78,1.,t.y))*step(.5,land);
  float sp=pow(n(vec2(q.x*.5,q.y*1.7-uT*1.1))*n(vec2(q.x*.33+uT*.8,q.y*1.2)),3.); c.rgb+=m.g*min(1.,sp*7.)*vec3(1.,.97,.88);
  // the eagle's shadow crosses the valley
  vec2 e=(q-uBird.xy)/vec2(58.,9.); c.rgb*=1.-.3*uBird.z*exp(-dot(e,e))*land;
  // smoke
  vec2 s=vec2(q.x-283.6,251.-q.y);
  if(s.y>-3.&&s.y<150.&&abs(s.x)<120.){
    float up=s.y/150.,wind=.5+.5*sin(uT*.31); float x=s.x-(7.*sin(s.y*.055-uT*.95)*up+up*up*(24.+46.*wind)); x-=by*normalize(d+.01).x*16.;
    float w=2.3+s.y*.17; float puff=fbm(vec2(x*.055/(.55+up),s.y*.045-uT*.62)+vec2(0.,uT*.05));
    float k=smoothstep(1.,.1,abs(x)/w/(.62+puff*.85))*smoothstep(-2.,3.,s.y)*pow(1.-up,1.15)*smoothstep(.22,.62,puff+.2*(1.-up)); k*=.94*uIn;
    vec3 col=mix(vec3(.83,.88,.95),vec3(1.),smoothstep(-.7,.5,-x/w+puff-.3)); c=mix(c,vec4(col,1.),k);
  }
  // the hour of the day lies on everything
  float morn=1.-clamp(uDay,0.,1.),eve=clamp(uDay-1.,0.,1.); vec3 tint=mix(mix(vec3(1.),vec3(1.05,1.,.92),morn),vec3(1.12,.88,.7),eve*.85); c.rgb*=mix(vec3(1.),tint,.95); c.rgb-=eve*land*.05*(1.-near); c.rgb=min(c.rgb,vec3(c.a));
  // white mist closes the picture at the bottom
  float my=fbm(vec2(q.x*.0065+uT*.03,q.y*.018-uT*.02)); float mist=smoothstep(.76,.985,low+(my-.5)*.3*smoothstep(1.,.86,low)); c=mix(c,vec4(1.),mist);
  gl_FragColor=c;
}`;
/** The eagle is a small cloth: its wings bend at the shoulders. x and y run over its drawing, 1020 by 534. */
const WING = `
attribute vec2 p; varying vec2 v; uniform vec2 uAt,uSize; uniform float uFlap,uRoll,uS;
vec2 turn(vec2 a,float r){float c=cos(r),s=sin(r);return vec2(a.x*c-a.y*s,a.x*s+a.y*c);}
void main(){
  v=p; vec2 a=p*vec2(1020.,534.);
  vec2 r=a-vec2(512.,330.); float k=smoothstep(60.,520.,dot(r,vec2(.876,-.482))); a=vec2(512.,330.)+turn(r,k*uFlap*1.02);
  vec2 l=a-vec2(425.,388.); float j=smoothstep(26.,400.,dot(l,vec2(-.99,.12))); a=vec2(425.,388.)+turn(l,-j*uFlap*.62);
  a=turn(a-vec2(500.,390.),uRoll)*uS;
  vec2 q=(uAt+a)/uSize; gl_Position=vec4(q.x*2.-1.,1.-q.y*2.,0.,1.);
}`;
const PLAIN = "precision mediump float;varying vec2 v;uniform sampler2D A;uniform float uA;void main(){gl_FragColor=texture2D(A,v)*uA;}";

const load = (src: string) => new Promise<HTMLImageElement>((ok, no) => { const i = new Image(); i.onload = () => ok(i); i.onerror = no; i.src = src; });

/** The living land above the plans. Without WebGL, or with calm motion, the same picture simply stands still. */
export default function Steppe() {
  const box = useRef<HTMLDivElement>(null), cv = useRef<HTMLCanvasElement>(null);
  useEffect(() => {
    const el = box.current!, c = cv.current!, still = el.querySelector<HTMLElement>(".st-land")!, area = el.parentElement!;
    if (isReduced()) return;
    const gl = c.getContext("webgl", { alpha: true, premultipliedAlpha: true, antialias: true });
    if (!gl) return;
    let dead = false, stop = () => {};
    const small = innerWidth <= 480, crop = small ? SMALL : 1;
    const land = makeProgram(gl, VS, LAND), bird = makeProgram(gl, WING, PLAIN);
    if (!land || !bird) return;
    const quad = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, quad); gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW);
    const cloth: number[] = [], NX = 34, NY = 12;
    for (let y = 0; y < NY; y++) for (let x = 0; x < NX; x++) for (const [i, j] of [[0, 0], [1, 0], [0, 1], [1, 0], [1, 1], [0, 1]]) cloth.push((x + i) / NX, (y + j) / NY);
    const wing = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, wing); gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(cloth), gl.STATIC_DRAW);
    const use = (p: typeof land, b: WebGLBuffer | null) => { gl.useProgram(p.p); gl.bindBuffer(gl.ARRAY_BUFFER, b); const a = gl.getAttribLocation(p.p, "p"); gl.enableVertexAttribArray(a); gl.vertexAttribPointer(a, 2, gl.FLOAT, false, 0, 0); };
    const tex = (i: TexImageSource, unit: number, pre: boolean) => {
      gl.activeTexture(gl.TEXTURE0 + unit); gl.bindTexture(gl.TEXTURE_2D, gl.createTexture()); gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, pre);
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, i);
      for (const [k, v] of [[gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE], [gl.TEXTURE_MIN_FILTER, gl.LINEAR], [gl.TEXTURE_MAG_FILTER, gl.LINEAR]]) gl.texParameteri(gl.TEXTURE_2D, k, v);
    };
    gl.enable(gl.BLEND); gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);

    // the canvas in the painting's own pixels: left, top, width, height
    const view = { x: 0, y: 0, w: 1, h: 1, k: 1, W: 1, H: 1 };
    const size = () => {
      const r = el.getBoundingClientRect(), s = still.getBoundingClientRect(), k = (PW * crop) / s.width, dpr = Math.min(devicePixelRatio || 1, innerWidth < 900 ? 2 : 1.5);
      Object.assign(view, { k, W: r.width, H: r.height, x: (r.left - s.left) * k, w: r.width * k, h: r.height * k, y: TOP + PH - (s.bottom - r.top) * k });
      c.width = Math.round(r.width * dpr); c.height = Math.round(r.height * dpr); gl.viewport(0, 0, c.width, c.height);
    };
    const mouse = { x: 0, y: 0, tx: 0, ty: 0, here: 0, want: 0, v: 0, cx: 0, cy: 0 }, enter = { land: 0, bird: 0 };
    const move = (e: PointerEvent) => {
      if (e.pointerType === "touch" && e.type !== "pointerdown") return;
      const r = el.getBoundingClientRect();
      mouse.tx = view.x + (e.clientX - r.left) * view.k; mouse.ty = view.y + (e.clientY - r.top) * view.k;
      if (!mouse.want && mouse.here < 0.05) { mouse.x = mouse.tx; mouse.y = mouse.ty; }
      mouse.want = 1;
      if (e.pointerType === "touch") setTimeout(() => { mouse.want = 0; }, 700);
    };
    const leave = () => { mouse.want = 0; };
    area.addEventListener("pointermove", move, { passive: true }); area.addEventListener("pointerdown", move, { passive: true }); area.addEventListener("pointerleave", leave);
    const fly = { x: 0, y: 0, vx: 0, roll: 0, flap: 0 };
    const ro = new ResizeObserver(size);

    const src = small ? "/art/steppe-price-1240.webp" : "/art/steppe-price-3170.webp";
    Promise.all([load(src), load("/art/steppe-price-map.png"), load("/art/eagle-900.webp")]).then(([a, m, e]) => {
      if (dead) return;
      tex(a, 0, true); tex(m, 1, false); tex(e, 2, true); size(); ro.observe(el);
      if (+getComputedStyle(still).opacity > 0.05) enter.land = 1; // the still picture is already there: carry on from it
      gsap.to(enter, { land: 1, duration: 1.7, ease: "power3.out" }); gsap.to(enter, { bird: 1, duration: 3.4, delay: 0.35, ease: "power2.out" });
      let ready = false;
      stop = whileVisible(el, (t, dt) => {
        const ease = 1 - Math.exp(-dt / 130), slow = 1 - Math.exp(-dt / 700);
        const ox = mouse.x; mouse.x += (mouse.tx - mouse.x) * ease; mouse.y += (mouse.ty - mouse.y) * ease; mouse.here += (mouse.want - mouse.here) * ease;
        mouse.v += (Math.max(-1, Math.min(1, (mouse.x - ox) / 14)) - mouse.v) * ease;
        const px = mouse.want ? ((mouse.tx - view.x) / view.w) * 2 - 1 : 0, py = mouse.want ? ((mouse.ty - view.y) / view.h) * 2 - 1 : 0;
        mouse.cx += (px - mouse.cx) * slow; mouse.cy += (Math.max(-1, Math.min(1, py)) - mouse.cy) * slow;

        // the eagle hangs on the wind over the valley; it leans after the pointer, and beats its wings now and then
        const W = view.W, H = view.H, wide = W >= 640, bw = wide ? Math.min(Math.max(W * 0.135, 150), 300) : Math.min(W * 0.3, 190), s = bw / 1020;
        const hx = (wide ? 0.735 : 0.71) * W, hy = wide ? Math.max(88 + bw * 0.31, H * 0.46) : Math.max(70 + bw * 0.28, H - (PH / view.k) * 0.86);
        const ax = hx + Math.sin(t * 0.23) * W * 0.035 + (mouse.want ? mouse.cx * W * 0.05 : 0), ay = Math.max(hy + Math.sin(t * 0.37 + 1) * H * 0.028 + mouse.cy * H * 0.03, (wide ? 82 : 66) + bw * 0.28); // never up into the menu
        const far = 1 - enter.bird; const nx = ax + far * W * 0.42, ny = ay - far * H * 0.22;
        fly.vx += ((nx - fly.x) / Math.max(8, dt) - fly.vx) * slow; fly.x = nx; fly.y = ny;
        const beat = (t + 2.2) % 8.5, on = beat < 2.5 ? Math.sin((beat / 2.5) * Math.PI) : 0;
        fly.flap = on * (0.5 - 0.5 * Math.cos(beat * Math.PI * 2 * 1.22)) * 0.95 + Math.sin(t * 0.9) * 0.05 + 0.03;
        fly.roll += (Math.sin(t * 0.23 + 1.2) * 0.07 + mouse.cx * 0.06 - fly.roll) * slow;
        const by = fly.y - on * 5 + fly.flap * 9;

        gl.clearColor(0, 0, 0, 0); gl.clear(gl.COLOR_BUFFER_BIT);
        use(land, quad); const u = land.u;
        gl.uniform1i(u("A"), 0); gl.uniform1i(u("M"), 1); gl.uniform4f(u("uBox"), view.x, view.y, view.w, view.h); gl.uniform1f(u("uT"), t); gl.uniform1f(u("uCrop"), crop); gl.uniform1f(u("uDay"), hours.now); gl.uniform1f(u("uIn"), enter.land);
        gl.uniform2f(u("uC"), mouse.cx, mouse.cy); gl.uniform4f(u("uMouse"), mouse.x, mouse.y, mouse.here, mouse.v); gl.uniform1f(u("uScroll"), Math.min(1, Math.max(0, scrollY / innerHeight)));
        gl.uniform3f(u("uBird"), view.x + (fly.x - W * 0.07) * view.k, 372, enter.bird);
        gl.drawArrays(gl.TRIANGLES, 0, 3);
        use(bird, wing); const b = bird.u;
        gl.uniform1i(b("A"), 2); gl.uniform2f(b("uAt"), fly.x, by); gl.uniform2f(b("uSize"), W, H); gl.uniform1f(b("uS"), s); gl.uniform1f(b("uFlap"), fly.flap); gl.uniform1f(b("uRoll"), fly.roll); gl.uniform1f(b("uA"), Math.min(1, enter.bird * 3));
        gl.drawArrays(gl.TRIANGLES, 0, NX * NY * 6);
        if (!ready) { ready = true; el.setAttribute("data-live", ""); }
      }, "0px");
    }).catch(() => {});
    const lost = (e: Event) => { e.preventDefault(); stop(); el.removeAttribute("data-live"); };
    c.addEventListener("webglcontextlost", lost);
    return () => {
      dead = true; stop(); ro.disconnect(); gsap.killTweensOf(enter); c.removeEventListener("webglcontextlost", lost);
      area.removeEventListener("pointermove", move); area.removeEventListener("pointerdown", move); area.removeEventListener("pointerleave", leave);
      window.setTimeout(() => { if (!c.isConnected) gl.getExtension("WEBGL_lose_context")?.loseContext(); }, 0);
    };
  }, []);
  return (
    <div ref={box} className="st" aria-hidden>
      <picture>
        <source media="(max-width: 480px)" srcSet="/art/steppe-price-1240.webp" />
        <img className="st-land" src="/art/steppe-price-3170.webp" alt="" draggable={false} fetchPriority="high" />
      </picture>
      {/* eslint-disable-next-line @next/next/no-img-element */}
      <img className="st-bird" src="/art/eagle-900.webp" alt="" draggable={false} />
      <canvas ref={cv} />
    </div>
  );
}
