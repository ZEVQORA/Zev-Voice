"use client";
import { useEffect, useRef, useState } from "react";
import { makeProgramLater, VS } from "@/lib/gl";
import { HOUR, hourOf } from "@/lib/hour";
import { isReduced } from "@/lib/motion";

/** What the cloud says: nine strokes of a voice, one shape for each thing this page can say. */
export type Say = "in" | "up" | "mail" | "done" | "used";
const WORD: Record<Say, number[]> = {
  in: [8, 25, 52, 33, 74, 47, 62, 24, 9], up: [12, 38, 22, 60, 44, 76, 34, 50, 14], mail: [10, 18, 34, 56, 70, 56, 34, 18, 10], done: [26, 48, 66, 54, 76, 54, 66, 48, 26], used: [9, 14, 26, 18, 32, 20, 24, 13, 8],
};
let hums = 0;
/** While something is on its way the wave through the clouds is a little higher. */
export function useHum(on: boolean) { useEffect(() => { if (!on) return; hums++; return () => { hums--; }; }, [on]); }

const FS = `
precision highp float; varying vec2 v;
uniform vec2 uR; uniform float uT,uHz,uTalk,uDark,uAir; uniform vec3 uSky[4],uC[5],uSun; uniform vec4 uGive,uLamp,uAt,uForm,uB[22]; uniform sampler2D uW,uWa,uS,uSa;
float h(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
float n(vec2 x){vec2 i=floor(x),f=fract(x);f=f*f*(3.-2.*f);return mix(mix(h(i),h(i+vec2(1.,0.)),f.x),mix(h(i+vec2(0.,1.)),h(i+1.),f.x),f.y);}
float fb(vec2 p){return n(p)*.52+n(p*2.03+7.1)*.27+n(p*4.1+3.7)*.14+n(p*8.3+1.3)*.07;}
vec3 ramp(float t){vec3 c=mix(uC[0],uC[1],clamp(t/.3,0.,1.));c=mix(c,uC[2],clamp((t-.3)/.28,0.,1.));c=mix(c,uC[3],clamp((t-.58)/.22,0.,1.));return mix(c,uC[4],clamp((t-.8)/.2,0.,1.));}
/* the light of the hour out of the four that were painted: from the left, from above, from the right, from behind; and the open sky */
float lit(vec3 a,vec3 b,vec4 lamp){float c=dot(vec4(a*a,b.r*b.r)*2.6,lamp)+uAir*(.15+.85*b.g);return clamp((.78-exp(-c*1.55))/.70,0.,1.);}
float curtain(vec2 q,float s,float base,float len){float w=.10*sin(q.x*2.1+s*3.+uT*.05)+.05*sin(q.x*5.3+s*7.-uT*.08),x=q.x+w,y=q.y-(base+.07*sin(q.x*1.7+s*2.2+uT*.03)+.04*sin(q.x*4.4+s-uT*.06)+.015*sin(q.x*11.+s*5.+uT*.1));
  float say=.3+.7*pow(.5+.5*sin(x*5.2+s*2.+uT*.12),1.4)*(.75+.5*uTalk),ray=mix(.42,1.,pow(.5+.5*cos(x*118.+n(vec2(x*9.,s*5.+uT*.05))*11.),2.2))*mix(.6,1.1,n(vec2(x*70.,s*9.+uT*.5))),L=len*say;
  float lo=smoothstep(-.016,.012,y);return lo*ray*(exp(-max(y,0.)/L*2.3)*(1.-smoothstep(L*.7,L*1.5,y))+.4*exp(-max(y,0.)*46.));}
/* one stroke; l and r stand beside it and take its light when the sun is low. It is carried as it is: neither stretched nor stirred */
void bar(float I,vec2 p,vec4 l,vec4 b,vec4 r,inout vec3 col){
  vec2 q=p-vec2(b.z,b.y);if(abs(q.x)>34.||abs(q.y)>b.x+42.||b.w<.01)return;
  float foot=smoothstep(b.x*.12-10.,b.x+9.,q.y),ax=length(vec2(q.x,max(abs(q.y)-b.x,0.))),z=fb(q*.05+vec2(I*3.7,uT*.02)),air=smoothstep(34.,6.,ax+z*20.-6.)*(.42+.4*foot)*b.w;/* the vapour around it, more of it at the foot */
  vec3 mist=ramp(clamp(.52+uAir*.5-q.y/(b.x+40.)*.16,0.,1.));col=mix(col,mist,air*mix(.85,.6,uDark));
  if(abs(q.x)>31.5)return;
  float m=smoothstep(-12.,12.,q.y+(n(q*.11+I)-.5)*16.),x=(I+.5+q.x/64.)/9.;vec2 up=vec2(x,.5+(q.y+b.x-78.)/224.),dn=vec2(x,.5+(q.y+78.-b.x)/224.);
  vec4 A=texture2D(uW,up),D=texture2D(uW,dn);A.a*=1.-m;D.a*=m;vec4 a=vec4(A.rgb*A.a+D.rgb*D.a,A.a+D.a);vec3 e=(texture2D(uWa,up).rgb*A.a+texture2D(uWa,dn).rgb*D.a)/(a.a+1e-3);a.rgb/=a.a+1e-3;/* what is not there has no colour */
  z=fb(q*.085+I*5.3);float al=smoothstep(z*.5-.06,z*.5+.42,a.a);al*=smoothstep(0.,.5,b.w*1.8-.30-z*.62-(1.-e.b)*.30-foot*(.55+.85*z));
  if(al<.004)return;vec4 lamp=uLamp;float t=1.-smoothstep(-20.,16.,q.x);
  lamp.x*=1.-.62*t*l.w*smoothstep(12.,-10.,abs(p.y+4.-l.y)-l.x);lamp.z*=1.-.62*(1.-t)*r.w*smoothstep(12.,-10.,abs(p.y+4.-r.y)-r.x);
  vec3 c=ramp(lit(a.rgb,e,lamp));c+=uSky[3]*uGive.y*e.r*e.r*e.r;col=mix(col,c,al);
}
void main(){
  vec2 P=vec2(v.x,1.-v.y)*uR;float A=uR.x/uR.y,y=(uHz-P.y)/uR.y;/* above the horizon */
  float form=1.-smoothstep(uForm.z-uR.x*.03,uForm.z+uR.x*.24,P.x+(fb(P/uR.y*2.6+3.)-.5)*uR.x*.12);/* where the words are the light is quieter */
  vec2 S=vec2(uSun.x*uR.x,uHz-uSun.y*uR.y);float sd=length((P-S)/uR.y*vec2(.82,1.));
  float lift=y+(v.x-.5)*.16*(1.-uDark);vec3 col=mix(uSky[2],uSky[1],smoothstep(-.02,.30,lift));col=mix(col,uSky[0],smoothstep(.18,.74,lift));
  col=mix(col,mix(uSky[2],vec3(1.),.35),(1.-uDark)*.62*smoothstep(.62,-.05,v.x)*smoothstep(.62,.0,y)*min(A,1.));
  col=mix(col,uSky[3],uGive.x*(.72*exp(-sd*2.7)+.28*exp(-sd*7.))*(1.-uDark*form*.8));float ty=(P.y-uForm.y-34.)/95.;col=mix(col,vec3(.94,.97,1.),.47*(1.-uDark)*form*exp(-ty*ty));/* and by day a thin haze is behind the title */col=mix(col,mix(uSky[3],vec3(1.,.98,.93),.8),uSun.z*min(1.,exp(-sd*13.)*1.25));
  float ci=fb(vec2(P.x*1.6-P.y*.9,P.y*6.5+P.x*1.6)/uR.y+vec2(uT*.006,0.));col=mix(col,mix(uC[3],uC[4],.5),smoothstep(.50,.86,ci)*smoothstep(.12,.42,y)*mix(.55,.10,uDark));
  if(uGive.z>.01){vec2 g=P/4.2,id=floor(g);float r=h(id);col+=vec3(.78,.89,1.)*step(.985,r)*smoothstep(.40,.0,length(fract(g)-.5-(vec2(h(id+3.),h(id+9.))-.5)*.5))*(.45+.5*sin(uT*(.5+h(id+5.)*1.4)+r*900.))*smoothstep(.02,.3,y)*uGive.z;}
  if(uGive.w>.01){float high=max(0.,(uHz-uAt.y-uAt.z*40.)/uR.y-.16),still=form*smoothstep(uForm.y-70.,uForm.y+10.,P.y);vec2 q=vec2((v.x-.5)*2.*min(A/2.2,1.),y-high);/* behind the voice, wherever that is */float a=curtain(q,1.,.13,.46)+.55*curtain(q*vec2(1.12,1.)+vec2(.3,0.),2.3,.22,.36);float t=clamp((q.y-.13)/.46,0.,1.);
    vec3 c=mix(vec3(.50,.96,.98),vec3(.10,.54,1.),smoothstep(0.,.36,t));c=mix(c,vec3(.40,.30,.98),smoothstep(.35,1.,t));col+=(1.-exp(-c*a*1.05))*uGive.w*(1.-.72*still)*.8;}
  /* the sea of cloud */
  float hz=uHz/uR.y,sw=max(uR.x*1.08,(1.-hz)*uR.y/.86/.3008*1.06),sh=sw*.3008;vec2 u=vec2((P.x-uR.x*.5)/sw+.5,(P.y-uHz)/sh+.135);
  if(u.y>0.){float near=min(u.y,1.);u.x=clamp(u.x+sin(uT*.045)*(.006+.028*near),.002,.998);u.y=min(u.y,.996);/* it drifts by, the near part more than the far */vec4 a=texture2D(uS,u);vec3 e=texture2D(uSa,u).rgb;
    float foot=smoothstep(uR.y-110.,uR.y-20.,P.y),t=lit(a.rgb,e,uLamp*vec4(1.,.6,1.,1.));t*=1.-uDark*max(.16,max(form*.80,foot*.78));vec3 c=ramp(t);c+=uSky[3]*uGive.x*exp(-length((P-vec2(S.x,uHz))/uR.y*vec2(1.,1.9))*3.)*(.25+.5*t)*mix(.35,.55*(1.-.8*form),uDark);
    c=mix(c,uSky[2],smoothstep(.10,.8,e.b)*.7);vec2 o=(P-vec2(uAt.x,mix(uAt.y+uAt.z*132.,uR.y,.12)))/vec2(uAt.z*205.,uAt.z*27.);c=mix(c,mix(uC[0],uC[1],.6),.34*uAt.w*exp(-dot(o,o)));
    c=mix(c,uC[4],(1.-uDark)*max(form*.55,foot*.75));col=mix(col,c,a.a);}
  if(uAt.z>.01){vec2 p=(P-uAt.xy)/uAt.z;if(abs(p.x)<196.&&abs(p.y)<150.)for(int i=1;i<21;i++)bar(i<11?float(i)-1.:float(i)-12.,p,uB[i-1],uB[i],uB[i+1],col);}
  col+=(h(P+fract(uT))-.5)/200.;gl_FragColor=vec4(col,1.);
}`;

/** The sky over Ulaanbaatar as it is now, a sea of cloud under it, and a voice made of the same cloud. It stands where `.ae-voice` stands. */
export default function Clouds({ say }: { say: Say | null }) {
  const ref = useRef<HTMLCanvasElement>(null), word = useRef(say), [born, setBorn] = useState(0); word.current = say;
  useEffect(() => {
    const cv = ref.current!, root = cv.parentElement!, gl = cv.getContext("webgl", { alpha: false, antialias: false, powerPreference: "low-power" }); if (!gl) return;
    let gone = false, raf = 0, clock = 0; const still = isReduced(), off: (() => void)[] = [];
    const on = (t: EventTarget, e: string, f: (e: Event) => void) => { t.addEventListener(e, f); off.push(() => t.removeEventListener(e, f)); };
    on(cv, "webglcontextlost", (e) => { e.preventDefault(); cancelAnimationFrame(raf); cv.removeAttribute("data-on"); }); on(cv, "webglcontextrestored", () => setBorn((n) => n + 1)); // a phone may take the picture away while it is out of sight
    const seat = root.querySelector(".ae-voice")!.getBoundingClientRect(), small = Math.min(seat.width / 372, seat.height / 214) * Math.min(devicePixelRatio, 1.5) < 1.6;
    /** One painting onto the card. A small screen gets it at half the size, which is softer there and lighter to keep. */
    const paint = (src: string, unit: number) => new Promise<void>((ok, no) => {
      const im = new Image(); im.onerror = no; im.src = src;
      im.onload = () => {
        if (gone) return; let from: TexImageSource = im;
        if (small) { const c = document.createElement("canvas"), x = c.getContext("2d"); c.width = im.width / 2; c.height = im.height / 2; if (x) { x.imageSmoothingQuality = "high"; x.drawImage(im, 0, 0, c.width, c.height); from = c; } }
        gl.activeTexture(gl.TEXTURE0 + unit); gl.bindTexture(gl.TEXTURE_2D, gl.createTexture()); gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, from);
        for (const k of [gl.TEXTURE_WRAP_S, gl.TEXTURE_WRAP_T]) gl.texParameteri(gl.TEXTURE_2D, k, gl.CLAMP_TO_EDGE); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR); ok();
      };
    });
    void Promise.all([makeProgramLater(gl, VS, FS), ...["wave-sun", "wave-air", "sea-sun", "sea-air"].map((s, i) => paint(`/art/${s}.webp`, i))]).then(([prog]) => {
      if (!prog || gone) return; const u = prog.u; gl.useProgram(prog.p); ["uW", "uWa", "uS", "uSa"].forEach((s, i) => gl.uniform1i(u(s), i));
      let W = 0, H = 0, k = 1, at = [0, 0, 0], sharp = 1, slow = 0, last = 0, drawn = 0, T = 40, talk = 0, wave = 0, came = still ? 1 : 0, turn = 1, shown: Say = "in", were: Say = "in", dirty = true;
      let asked = Date.now(), goal = hourOf(asked); const now = [...goal];
      const B = new Float32Array(88), ease = (x: number) => x * x * (3 - 2 * x), slide = (x: number, to: boolean, dt: number, s: number) => Math.max(0, Math.min(1, x + (to ? dt : -dt) / s)); // the shape there is and the one that was, each with one more at both ends, which is not there
      const size = () => {
        const r = root.getBoundingClientRect(), b = root.querySelector(".ae-voice")!.getBoundingClientRect(), f = root.querySelector(".ae-main")!.getBoundingClientRect(); W = r.width; H = r.height;
        k = Math.min(devicePixelRatio, 1.5, Math.sqrt(1.5e6 / (W * H))) * sharp; const w = Math.round(W * k), h = Math.round(H * k); if (cv.width !== w || cv.height !== h) { cv.width = w; cv.height = h; gl.viewport(0, 0, w, h); }
        at = [b.left - r.left + b.width / 2, b.top - r.top + b.height / 2, b.height ? Math.min(b.width / 372, b.height / 214) : 0]; gl.uniform2f(u("uR"), W, H); gl.uniform4f(u("uForm"), f.left - r.left, f.top - r.top, f.right - r.left, f.bottom - r.top);
        gl.uniform1f(u("uHz"), H * (W < 768 ? 1 : 0.545) - (W < 768 ? Math.min(300, H * 0.34) : 0)); dirty = true;
      };
      const ro = new ResizeObserver(size); [root, root.querySelector(".ae-voice")!, root.querySelector(".ae-main")!].forEach((e) => ro.observe(e)); off.push(() => ro.disconnect()); size();
      const light = () => {
        const of = (from: number, n: number) => now.slice(from, from + n);
        gl.uniform3fv(u("uSky"), of(HOUR.sky, 12)); gl.uniform3fv(u("uC"), of(HOUR.cloud, 15)); gl.uniform4fv(u("uGive"), of(HOUR.give, 4)); gl.uniform4fv(u("uLamp"), of(HOUR.lamp, 4)); gl.uniform1f(u("uAir"), now[HOUR.air]); gl.uniform3fv(u("uSun"), of(HOUR.sun, 3)); gl.uniform1f(u("uDark"), now[HOUR.dark]);
      };
      const frame = (ms: number) => {
        raf = still ? 0 : requestAnimationFrame(frame); if (!still && !dirty && ms - drawn < 31) return; drawn = ms;
        const raw = last ? ms - last : 16, dt = Math.min(0.05, raw / 1000); last = ms; T += dt; dirty = false;
        if (!still && raw < 400) { slow = slow * 0.95 + (raw > 46 ? 0.05 : 0); if (slow > 0.6 && sharp > 0.5) { sharp *= 0.8; slow = 0; size(); } } // a weaker machine gets a softer picture, not a slower one
        if (Date.now() - asked > 15e3) { asked = Date.now(); goal = hourOf(asked); }
        const near = still ? 1 : 1 - Math.exp(-dt * 1.3); goal.forEach((x, i) => { now[i] += (x - now[i]) * near; }); light();
        const say = word.current; came = still ? +!!say : slide(came, !!say, dt, 2.6); turn = still ? 1 : slide(turn, true, dt, 1.4);
        if (say && say !== shown && (turn === 1 || !came)) { were = shown; shown = say; turn = still || !came ? 1 : 0; } // one shape melts into the other where it stands
        talk += ((hums > 0 ? 1 : 0) - talk) * (1 - Math.exp(-dt * 1.4)); wave += dt * (0.5 + 0.9 * talk); const here = 1 - (1 - came) ** 3, fresh = ease(Math.min(1, turn / 0.85)), worn = 1 - ease(Math.max(0, (turn - 0.15) / 0.85)), sway = still ? 0 : 2.5 * Math.sin(T * 0.17);
        for (let i = 0; i < 9; i++) {
          const y = still ? 0 : (4.5 + 5.5 * talk) * Math.sin(wave - i * 0.6) + 10 * (1 - here), x = (i - 4) * 38 + sway; // one long slow wave goes through them, and they ride on it
          B.set([WORD[shown][i], y, x, here * fresh], i * 4 + 4); B.set([WORD[were][i], y, x, here * worn], i * 4 + 48);
        }
        gl.uniform4fv(u("uB"), B); gl.uniform4f(u("uAt"), at[0], at[1], at[2], here); gl.uniform1f(u("uT"), T); gl.uniform1f(u("uTalk"), talk); gl.drawArrays(gl.TRIANGLES, 0, 3);
        if (!cv.hasAttribute("data-on")) cv.setAttribute("data-on", "");
      };
      if (still) { on(root, "say", () => frame(0)); const redraw = new ResizeObserver(() => frame(0)); redraw.observe(root); off.push(() => redraw.disconnect()); clock = window.setInterval(() => frame(0), 60e3); frame(0); }
      else raf = requestAnimationFrame(frame);
    }, () => {});
    return () => { gone = true; cancelAnimationFrame(raf); clearInterval(clock); off.forEach((f) => f()); };
  }, [born]);
  useEffect(() => { ref.current?.parentElement?.dispatchEvent(new Event("say")); }, [say]);
  return <canvas ref={ref} className="ae-sky" aria-hidden />;
}
