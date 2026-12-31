"use client";
import { useEffect, useRef } from "react";
import { bindPointer, gsap, isReduced, live } from "@/lib/motion";
import { computeSky, sky } from "@/lib/sky";
import { makeProgram, VS } from "@/lib/gl";

const FS = `
precision highp float;
varying vec2 v;
uniform vec2 uRes; uniform float uT; uniform sampler2D uN;
uniform float uWhite,uNight,uClear,uCloud,uCover,uRise,uGold; uniform vec2 uP;
float n(vec2 x){vec2 i=floor(x),f=fract(x);f=f*f*(3.-2.*f);return texture2D(uN,(i+f+.5)/256.).r;}
float fbm(vec2 p){float a=.5,s=0.;for(int i=0;i<5;i++){s+=a*n(p);p=mat2(1.62,1.18,-1.18,1.62)*p+3.1;a*=.5;}return s;}
float fbm3(vec2 p){float a=.5,s=0.;for(int i=0;i<3;i++){s+=a*n(p);p=mat2(1.62,1.18,-1.18,1.62)*p+3.1;a*=.55;}return s;}
/* billows: rounded lobes stacked on a warped base, crisp tops and soft floors */
float puff(vec2 p){float a=.5,s=0.;for(int i=0;i<4;i++){float k=abs(n(p)*2.-1.);s+=a*(1.-k*k);p=mat2(1.52,1.22,-1.22,1.52)*p+5.7;a*=.5;}return s;}
float bank(vec2 p,float th){vec2 w=vec2(fbm3(p*.7+4.),fbm3(p*.7+9.))-.5;vec2 r=p*vec2(1.,1.35)+w*.5;float big=fbm3(r*.75);float lump=1.-puff(r*1.7+w*.6);float fine=fbm(r*3.2);
  float d=big*.95+lump*.36+fine*.2-.12;return smoothstep(th,th+.13,d);}
void main(){
  float asp=uRes.x/uRes.y; vec2 uv=v; vec2 q=vec2((uv.x-.5)*asp,uv.y);
  float wide=clamp(asp/1.7,.55,1.);
  /* day: warm sunrise at the lower left, endless blue at the upper right */
  float tall=(1.-wide)*.62; float gx=smoothstep(-.1+tall,1.15+tall,uv.x*mix(.6,1.,wide)+uv.y*.42-.12);
  vec3 day=mix(vec3(.905,.945,1.),vec3(.16,.50,.90),gx);
  day=mix(day,mix(vec3(.80,.90,1.),vec3(.55,.78,.98),uv.x),smoothstep(.62,.18,uv.y)*.85);
  vec2 sp=vec2(-.44*asp,.30); float sd=length((q-sp)*vec2(1.,1.25));
  day=mix(day,vec3(1.,.93,.80),exp(-sd*2.7)*.95);
  day+=vec3(.30,.20,.05)*exp(-sd*8.);
  vec3 clear=mix(vec3(.60,.845,1.),vec3(.40,.735,.985),uv.y);
  clear=mix(clear,vec3(.80,.925,1.),exp(-length(q-vec2(0.,-.1))*1.7)*.75);
  vec3 white=mix(vec3(.905,.945,.995),vec3(.975,.987,1.),smoothstep(0.,1.,uv.y));
  vec3 night=mix(vec3(.012,.165,.405),vec3(.004,.085,.235),smoothstep(-.1,.95,uv.y));
  night+=vec3(.02,.13,.27)*exp(-length((q-vec2(.18*asp,.42))*vec2(.9,1.2))*2.6);
  float dw=max(0.,1.-uWhite-uClear-uNight); vec3 col=(day*dw+clear*uClear+white*(uWhite+.0001))/(dw+uClear+uWhite+.0001);
  /* clouds: three depths, lit from the sun side */
  float vis=max(uCloud,uCover);
  if(vis>.01){
    vec2 L=vec2(-.075,.085); float T=uT*.012;
    vec3 lit=mix(vec3(1.,.995,.985),vec3(.99,.997,1.),uClear),shade=mix(vec3(.60,.755,.945),vec3(.50,.765,.965),uClear);
    for(int i=0;i<3;i++){
      float f=float(i); float z=1.+f*.85;
      vec2 p=q*(2.5/z)*mix(1.,.62,uCover); p.x+=T*(1.+f*.9)+f*7.3+uP.x*.03*(f+1.); p.y-=uRise*(.55+f*.65)-f*2.1; p.y-=uP.y*.012*(f+1.);
      float hz=smoothstep(.86,.24,uv.y+f*.06)*smoothstep(-.1,.16,uv.y);         /* gather above the horizon */
      float edge=smoothstep(.05,.62,abs(uv.x-.40))*.75+.25;                      /* leave air around the type */
      float want=mix(.74-hz*.17*edge*uCloud,.76-hz*.185*uCloud,uClear);
      float th=mix(want,-.12-f*.05,uCover);
      float d=bank(p,th); if(d<.004) continue;
      float s=bank(p+L*(1.+.3*f),th);
      float light=clamp(1.02-s*.62+(d-s)*.9,0.,1.);
      vec3 c=mix(shade,lit,mix(light,1.,uCover*.72)); c=mix(c,vec3(.95,.976,1.),uCover*.5);
      c=mix(c,vec3(1.,.93,.82),exp(-sd*2.8)*.55*dw*(1.-uCover));
      float a=d*mix(.95-f*.13,1.,uCover)*vis*(1.-uWhite*.55);
      col=mix(col,c,clamp(a,0.,1.));
    }
    /* high, thin wisps */
    vec2 cq=vec2(q.x*.9-q.y*.55,q.y*4.2+q.x*1.5-uRise*.8); cq+=.35*vec2(fbm3(cq*.8+uT*.004),0.); float ci=fbm(cq+vec2(uT*.006,0.)); ci=smoothstep(.5,.9,ci)*smoothstep(.5,.95,uv.y)*smoothstep(.3,.85,uv.x);
    col=mix(col,vec3(1.),ci*.6*uCloud*(1.-uCover)*(1.-uWhite));
  }
  if(uGold>.001){ /* the last hour of light: peach below, lilac and pale blue above, clouds lit from the side */
    vec3 g=mix(vec3(1.,.80,.60),vec3(1.,.86,.80),smoothstep(.1,.72,uv.y)); g=mix(g,vec3(.70,.80,.99),smoothstep(.70,1.08,uv.y+(uv.x-.35)*.26));
    g+=(dot(col,vec3(.4,.45,.15))-.66)*vec3(.34,.28,.22); col=mix(col,g,uGold*.94);
  }
  if(uNight>.001){
    vec2 g=gl_FragCoord.xy*(1080./uRes.y)/5.5; vec2 id=floor(g); vec4 r=texture2D(uN,(id+.5)/256.);
    float st=step(.982,r.g)*smoothstep(.42,.0,length(fract(g)-.5-(r.ba-.5)*.5));
    night+=vec3(.75,.88,1.)*st*(.35+.45*sin(uT*(.5+r.b)+r.a*40.))*smoothstep(.12,.75,uv.y)*.75;
    float h=fbm3(vec2(q.x*1.2+uT*.01,q.y*2.4-uRise*.4)); night+=vec3(.02,.09,.18)*smoothstep(.42,.9,h)*uCloud*2.;
    col=mix(col,night,uNight);
    /* between day and night: a warm line on the horizon under brand blue, never grey */
    float k=smoothstep(0.,1.,uNight*(1.-uNight)*4.);
    vec3 dusk=mix(vec3(1.,.83,.66),vec3(.42,.68,.97),smoothstep(-.04,.42,uv.y+(uv.x-.5)*.16)); dusk=mix(dusk,vec3(.05,.29,.70),smoothstep(.34,1.,uv.y));
    col=mix(col,dusk,k*.86);
  }
  col+=(texture2D(uN,gl_FragCoord.xy/256.).a-.5)/170.;   /* dither, no banding */
  gl_FragColor=vec4(col,1.);
}`;

export default function Sky() {
  const ref = useRef<HTMLCanvasElement>(null);
  useEffect(() => {
    const cv = ref.current!;
    bindPointer();
    const root = document.documentElement;
    const gl = cv.getContext("webgl", { antialias: false, alpha: false, powerPreference: "low-power" });
    const prog = gl && makeProgram(gl, VS, FS);
    let W = 0, H = 0, acc = 0, dirty = true, wind = 0;

    if (gl && prog) {
      const N = 256, px = new Uint8Array(N * N * 4);
      let s = 1337;
      for (let i = 0; i < px.length; i++) { s = (s * 1664525 + 1013904223) >>> 0; px[i] = s >>> 24; }
      gl.bindTexture(gl.TEXTURE_2D, gl.createTexture());
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, N, N, 0, gl.RGBA, gl.UNSIGNED_BYTE, px);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    }
    const size = () => {
      const k = innerWidth < 768 ? 0.55 : Math.min(0.6, 1100 / innerWidth);
      W = cv.width = Math.round(innerWidth * k);
      H = cv.height = Math.round(cv.clientHeight * k);
      gl?.viewport(0, 0, W, H);
      dirty = true;
    };
    size();
    let tone = "";
    const tick = (t: number, dt: number) => {
      const s = computeSky();
      const moving = Math.abs(s.white - sky.now.white) + Math.abs(s.night - sky.now.night) + Math.abs(s.clear - sky.now.clear) + Math.abs(s.cover - sky.now.cover) + Math.abs(s.cloud - sky.now.cloud) + Math.abs(s.gold - sky.now.gold) > 0.0004 || Math.abs(sky.wind - wind) > 0.01;
      sky.now = s;
      const nt = s.night > 0.52 ? "night" : "day";
      if (nt !== tone) { tone = nt; root.dataset.tone = nt; document.querySelector('meta[name="theme-color"]')?.setAttribute("content", nt === "night" ? "#04194a" : "#cfe3fb"); }
      acc += dt;
      if (!gl || !prog || document.hidden) return;
      const rise = (scrollY / innerHeight) * 0.42 + sky.drift;
      const idle = isReduced() ? !dirty && !moving : acc < 32 && !moving && !dirty && !sky.blend; // drift at ~30fps, scroll at full rate
      if (idle && Math.abs(rise - sky.rise) < 0.0005) return;
      acc = 0; dirty = false; wind = sky.wind; sky.rise = rise;
      const u = prog.u;
      gl.uniform2f(u("uRes"), W, H);
      gl.uniform1f(u("uT"), isReduced() ? 40 : t + 40 + sky.wind);
      gl.uniform1f(u("uWhite"), s.white);
      gl.uniform1f(u("uNight"), s.night);
      gl.uniform1f(u("uClear"), s.clear);
      gl.uniform1f(u("uCloud"), s.cloud);
      gl.uniform1f(u("uGold"), s.gold);
      gl.uniform1f(u("uCover"), Math.max(s.cover, sky.intro, sky.veil));
      gl.uniform1f(u("uRise"), rise);
      gl.uniform2f(u("uP"), live.px, live.py);
      gl.drawArrays(gl.TRIANGLES, 0, 3);
    };
    gsap.ticker.add(tick);
    addEventListener("resize", size);
    return () => { gsap.ticker.remove(tick); removeEventListener("resize", size); };
  }, []);
  return <canvas ref={ref} aria-hidden className="sky" />;
}
