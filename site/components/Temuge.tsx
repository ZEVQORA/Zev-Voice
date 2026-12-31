"use client";
import { useEffect, useRef, useState, type CSSProperties } from "react";
import { gsap, isReduced, live, whileVisible } from "@/lib/motion";
import { makeProgram, VS } from "@/lib/gl";

/**
 * Temuge, exactly as drawn in the brand deck, given a body.
 * A depth map puffs the flat art into a volume (pointer parallax + soft light)
 * and a sway map lets hair and sash drift while the face stays steady.
 */
export type Pose = "wink" | "listen" | "think" | "happy";
const ART: Record<Pose, { src: string; small: [string, number]; w: number; h: number }> = {
  wink: { src: "/art/temuge-wink-1968.webp", small: ["/art/temuge-wink-1100.webp", 1100], w: 1968, h: 1408 },
  listen: { src: "/art/temuge-listen-1560.webp", small: ["/art/temuge-listen-1040.webp", 1040], w: 1560, h: 1164 },
  think: { src: "/art/temuge-think-1560.webp", small: ["/art/temuge-think-1040.webp", 1040], w: 1560, h: 1164 },
  happy: { src: "/art/temuge-happy-1560.webp", small: ["/art/temuge-happy-1040.webp", 1040], w: 1560, h: 1164 },
};
const BLINK = [0.3506, 0.3693, 0.1372, 0.14205]; // where the closed eyelid sits in the wink art

const FS = `
precision mediump float;
varying vec2 v;
uniform sampler2D A,B,MA,MB,K; uniform float uT,uMix,uBlink,uVel,uSq; uniform vec2 uP; uniform vec4 uR;
vec2 bend(vec2 uv,vec4 m){
  float s=m.g;
  uv+=s*vec2(sin(uT*1.25+uv.y*5.)*.0095+uVel*.022,sin(uT*1.05+uv.x*6.)*.0085+uVel*.012);
  uv=vec2(.5,.52)+(uv-vec2(.5,.52))*(1.-m.r*(.0065*sin(uT*1.7)+.006));
  uv-=uP*(m.r-.45)*vec2(.021,.017);
  return uv;
}
vec4 pose(sampler2D t,sampler2D mp,vec2 uv,bool lid){
  vec4 m=texture2D(mp,uv); vec2 w=bend(uv,m); vec4 c=texture2D(t,w);
  if(lid&&uBlink>0.){vec2 k=(w-uR.xy)/uR.zw; if(k.x>0.&&k.x<1.&&k.y>0.&&k.y<1.){vec2 e=min(k,1.-k); c.rgb=mix(c.rgb,texture2D(K,k).rgb*c.a,uBlink*smoothstep(0.,.06,min(e.x,e.y)));}}
  float e=.012; vec2 g=vec2(texture2D(mp,uv+vec2(e,0.)).r-texture2D(mp,uv-vec2(e,0.)).r,texture2D(mp,uv+vec2(0.,e)).r-texture2D(mp,uv-vec2(0.,e)).r);
  float l=dot(-g,normalize(uP*vec2(1.,1.)+vec2(-.35,-.55)));
  c.rgb+=c.a*vec3(1.,.97,.9)*clamp(l,-.4,.5)*.17;
  return c;
}
void main(){
  vec2 uv=vec2(v.x,1.-v.y);
  uv=vec2(.5,.95)+(uv-vec2(.5,.95))*vec2(1.+uSq*.9,1.-uSq);
  vec4 a=pose(A,MA,uv,true);
  if(uMix>0.) a=mix(a,pose(B,MB,uv,false),uMix);
  gl_FragColor=a;
}`;

type Art = HTMLImageElement | ImageBitmap;
const plain = (src: string) => new Promise<Art>((ok, no) => { const i = new Image(); i.decoding = "async"; i.onload = () => ok(i); i.onerror = no; i.src = src; });
/** Unpacked away from the main thread, so that the page keeps moving while the next Temuge gets ready. */
const img = (src: string): Promise<Art> => typeof createImageBitmap !== "function" ? plain(src)
  : fetch(src).then((r) => (r.ok ? r.blob() : Promise.reject(r.status))).then((b) => createImageBitmap(b, { premultiplyAlpha: "premultiply" })).catch(() => plain(src));

export default function Temuge({ pose = "wink", alt, className = "", style, eager = false, dense = false, preload = [] }: {
  pose?: Pose; alt: string; className?: string; style?: CSSProperties; eager?: boolean; dense?: boolean; preload?: Pose[];
}) {
  const wrap = useRef<HTMLDivElement>(null);
  const cv = useRef<HTMLCanvasElement>(null);
  const go = useRef<(p: Pose) => void>(() => {});
  const first = useRef(pose);
  const [flat, setFlat] = useState(false); // reduced motion: swap plain images instead
  const art = ART[flat ? pose : first.current];

  useEffect(() => {
    const el = wrap.current!, c = cv.current!;
    if (isReduced()) { setFlat(true); return; }
    const gl = c.getContext("webgl", { alpha: true, premultipliedAlpha: true, antialias: false });
    const prog = gl && makeProgram(gl, VS, FS);
    if (!gl || !prog) return;
    let dead = false, stop = () => {};
    const small = innerWidth < 768;
    const tex: Partial<Record<Pose, [WebGLTexture, WebGLTexture]>> = {};
    const up = (i: Art) => {
      const t = gl.createTexture()!;
      gl.activeTexture(gl.TEXTURE7);
      gl.bindTexture(gl.TEXTURE_2D, t);
      gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, true);
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, i);
      for (const [k, val] of [[gl.TEXTURE_MIN_FILTER, gl.LINEAR], [gl.TEXTURE_MAG_FILTER, gl.LINEAR], [gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE]]) gl.texParameteri(gl.TEXTURE_2D, k, val);
      if ("close" in i) i.close();
      return t;
    };
    const load = async (p: Pose) => {
      if (tex[p]) return;
      const [i, m] = await Promise.all([img(small ? ART[p].small[0] : ART[p].src), img(`/art/temuge-${p}-map.png`)]);
      if (!dead) tex[p] = [up(i), up(m)];
    };
    const s = { mix: 0, blink: 0, sq: 0, vel: 0 };
    let cur = first.current, next: Pose = cur, lid: WebGLTexture | null = null, blinkAt = 2.4;

    go.current = (p) => {
      if (p === next && p === cur) return;
      load(p).then(() => {
        if (dead) return;
        if (next !== cur && s.mix > 0.5) cur = next;
        next = p;
        gsap.killTweensOf(s, "mix,sq");
        gsap.timeline()
          .fromTo(s, { mix: 0 }, { mix: 1, duration: 0.26, ease: "power1.inOut", onComplete: () => { cur = next; s.mix = 0; } }, 0.05)
          .to(s, { sq: 0.055, duration: 0.13, ease: "power2.out" }, 0)
          .to(s, { sq: 0, duration: 0.9, ease: "elastic.out(1,.45)" }, 0.13);
      });
    };

    const size = () => {
      const d = Math.max(dense ? 2 : 1, Math.min(devicePixelRatio || 1, 2)); // dense: small on the page, so draw it at 2x to stay smooth
      c.width = Math.round(c.clientWidth * d); c.height = Math.round(c.clientHeight * d);
      gl.viewport(0, 0, c.width, c.height);
    };
    const ro = new ResizeObserver(size);
    const seed = Math.random() * 4;
    const draw = (t: number) => {
      const a = tex[cur]; if (!a) return;
      if (cur === "wink" && t > blinkAt) {
        blinkAt = t + 3.2 + Math.random() * 3.6;
        gsap.timeline().to(s, { blink: 1, duration: 0.07 }).to(s, { blink: 0, duration: 0.11 }, "+=.07");
      }
      s.vel += (gsap.utils.clamp(-1, 1, live.vel / 38) - s.vel) * 0.08;
      const b = tex[next] ?? a;
      [a[0], b[0], a[1], b[1], lid ?? a[0]].forEach((tx, i) => { gl.activeTexture(gl.TEXTURE0 + i); gl.bindTexture(gl.TEXTURE_2D, tx); });
      const u = prog.u;
      gl.uniform1i(u("A"), 0); gl.uniform1i(u("B"), 1); gl.uniform1i(u("MA"), 2); gl.uniform1i(u("MB"), 3); gl.uniform1i(u("K"), 4);
      gl.uniform1f(u("uT"), t + seed); gl.uniform1f(u("uMix"), s.mix); gl.uniform1f(u("uBlink"), cur === "wink" && lid ? s.blink : 0);
      gl.uniform1f(u("uVel"), s.vel); gl.uniform1f(u("uSq"), s.sq);
      gl.uniform2f(u("uP"), live.px, live.py);
      gl.uniform4f(u("uR"), BLINK[0], BLINK[1], BLINK[2], BLINK[3]);
      gl.clearColor(0, 0, 0, 0); gl.clear(gl.COLOR_BUFFER_BIT);
      gl.drawArrays(gl.TRIANGLES, 0, 3);
    };
    const begin = async () => {
      await load(first.current).catch(() => {});
      if (dead || !tex[first.current]) return;
      if (first.current === "wink") img("/art/temuge-blink.webp").then((i) => { if (!dead) lid = up(i); }).catch(() => {});
      size(); ro.observe(c);
      stop = whileVisible(el, (t) => { draw(t); if (!el.dataset.live) el.dataset.live = "1"; });
      preload.forEach((p) => load(p).catch(() => {}));
    };
    if (eager) begin();
    else {
      const io = new IntersectionObserver((es) => { const e = es[es.length - 1];  if (e.isIntersecting) { io.disconnect(); begin(); } }, { rootMargin: "120%" });
      io.observe(el);
      const s0 = stop; stop = () => { io.disconnect(); s0(); };
    }
    return () => {
      dead = true; stop(); ro.disconnect();
      // Browsers allow only a few drawing contexts: give this one back once the page it stood on is gone.
      window.setTimeout(() => { if (!c.isConnected) gl.getExtension("WEBGL_lose_context")?.loseContext(); }, 0);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => go.current(pose), [pose]);

  return (
    <div ref={wrap} className={`temuge ${className}`} style={{ aspectRatio: `${art.w}/${art.h}`, ...style }}>
      {/* eslint-disable-next-line @next/next/no-img-element */}
      <img src={art.src} srcSet={`${art.small[0]} ${art.small[1]}w, ${art.src} ${art.w}w`} sizes="(max-width:767px) 100vw, 55vw" width={art.w} height={art.h} alt={alt} draggable={false} loading={eager ? "eager" : "lazy"} fetchPriority={eager ? "high" : "auto"} />
      <canvas ref={cv} aria-hidden />
    </div>
  );
}
