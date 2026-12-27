/** The metal of the gereges: a slab with a hole, cut and polished, under the sky of the page. */
export const HOLE = 0.8, SIDE = 0.075; // where its ring is (top is 1, bottom -1), half its thickness

export const SLAB_VS = `
attribute vec3 p,n; uniform mat3 uR; uniform vec3 uAt; uniform float uS; uniform vec2 uView;
varying vec3 vN,vP,vW; varying float vF;
void main(){
  vec3 q=uR*vec3(p.x,p.y,p.z)*uS+uAt; vP=p; vN=uR*n; vW=q; vF=p.z;
  float f=1700./(1700.-q.z); vec2 c=(uAt.xy+(q.xy-uAt.xy)*f)/uView*2.; gl_Position=vec4(c,-q.z/900.,1.);
}`;
export const SLAB_FS = `
precision highp float;
varying vec3 vN,vP,vW; varying float vF; uniform sampler2D A; uniform mat3 uR; uniform float uT,uKind,uDay,uGlow,uVoice; uniform vec3 uLamp;
float h1(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
float ns(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);return mix(mix(h1(i),h1(i+vec2(1,0)),f.x),mix(h1(i+vec2(0,1)),h1(i+vec2(1,1)),f.x),f.y);}
float box(vec2 p,vec2 b,float r){vec2 q=abs(p)-b+r;return length(max(q,0.))+min(max(q.x,q.y),0.)-r;}
// the voice, alive in the metal: thirteen bars
float bars(vec2 p,float front){
  if(front<.5||abs(p.y+.535)>.11||abs(p.x)>.35) return 0.;
  float w=.05,i=floor(p.x/w+.5); if(abs(i)>6.) return 0.; float x=p.x-i*w;
  float a=abs(sin(i*.9+uT*2.3)*.5+sin(i*2.1-uT*3.4)*.32+sin(i*.4+uT*1.3)*.34); float t=.018+.072*uVoice*a*(1.-.07*abs(i));
  float d=length(vec2(x,max(abs(p.y+.535)-t,0.)))-.0145; return smoothstep(.006,-.004,d);
}
// what is cut here: x the mark itself, y its slope, z the field
vec3 cut(vec2 p,float front){
  vec2 u=vec2(p.x+.5,.5-p.y*.5); if(front<.5) u.x=1.-u.x; vec3 s=texture2D(A,vec2((u.x+1.-front)*.5,u.y)).rgb; // the face on the left, the back on the right
   float v=bars(p,front); return vec3(max(s.r,v),max(s.b,v),s.g);
}
// under the enamel the metal is turned in rings, like sound going out from the voice
float rings(vec2 p){float r=length(p-vec2(0.,-.535));return uKind<.5?0.:uKind<1.5?sin(r*150.):sin(atan(p.x,p.y+.02)*72.)*smoothstep(.0,.35,length(p-vec2(0.,-.02)));}
float relief(vec2 p,float front){
  vec3 c=cut(p,front); float r=length(p-vec2(0.,${HOLE})); float e=box(p,vec2(.5,1.),.17);
  float ring=smoothstep(.03,0.,abs(r-.112)-.008),rim=smoothstep(-.056,-.034,e)*(1.-smoothstep(-.018,0.,e));
  float ham=(ns(p*vec2(13.,13.)+uKind*9.)-.5)*(1.-c.y)*(1.-c.z); // the bare metal is beaten by hand
  return smoothstep(.05,.95,c.y)*.017+ring*.024+rim*.015+ham*.0042+rings(p)*c.z*(1.-c.y)*.00034;
}
vec3 env(vec3 r,float rough){
  float m=1.-clamp(uDay,0.,1.),e=clamp(uDay-1.,0.,1.),s=.05+rough*.6;
  vec3 top=mix(vec3(.05,.17,.5),vec3(.1,.12,.36),e),hor=mix(mix(vec3(.8,.89,1.),vec3(1.,.9,.78),m),vec3(1.,.7,.42),e),land=mix(vec3(.018,.04,.1),vec3(.07,.03,.05),e);
  vec3 c=mix(land,hor*.8,smoothstep(-.4-s,.24+s,r.y)); c=mix(c,top,smoothstep(.22,.74+s,r.y));
  float w=r.x*.86+r.y*.42; c=mix(c,c*.35,smoothstep(.26+s,.0,abs(w-.02))*.8); // a dark hill between two windows of light
  c+=hor*1.55*smoothstep(.17+s,.0,abs(w-.36))+hor*.95*smoothstep(.12+s,.0,abs(w+.4));
  vec3 L=normalize(uLamp); float k=max(dot(r,L),0.); c+=mix(vec3(1.,.97,.92),vec3(1.,.8,.52),e)*(pow(k,mix(110.,12.,rough))*(3.4-2.5*rough)+pow(k,6.)*.3);
  return c;
}
void main(){
  float r0=length(vP.xy-vec2(0.,${HOLE})),front=step(0.,vF); vec3 lN=normalize(vN*uR); float flat_=step(.97,abs(lN.z));
  float wall=step(.5,1.-smoothstep(.0,.004,abs(r0-.085)))*step(abs(lN.z),.5);
  if(r0<.0845&&wall<.5) discard;
  vec2 p=vP.xy; vec3 c=vec3(0.); float ao=1.; vec3 N=lN;
  if(flat_>.5){
    c=cut(p,front); float e=.0028,h=relief(p,front); vec2 g=vec2(relief(p+vec2(e,0.),front)-h,relief(p+vec2(0.,e),front)-h)/e;
    N=normalize(vec3(-g*1.2+p*vec2(.3,.12),lN.z)); ao=1.-.7*c.y*(1.-c.x); ao*=1.-.35*smoothstep(.05,.0,abs(r0-.15)-.004);
  }
  vec3 W=normalize(uR*N),V=normalize(vec3(-vW.xy*.8,1700.)); if(dot(W,V)<0.)W=reflect(W,V);
  vec3 R=reflect(-V,W); float field=c.z*(1.-c.x),up=c.x,old=ns(p*5.+3.)*.5+ns(p*11.)*.5;
  vec3 metal,enamel=vec3(0.); float rough,en=0.;
  if(uKind<.5){ metal=mix(vec3(.3,.37,.5),vec3(.95,.97,1.),up); rough=mix(.34,.12,up); metal=mix(metal,vec3(.075,.12,.22),field*.85); rough=mix(rough,.62,field); }
  else if(uKind<1.5){ metal=vec3(.84,.88,.95); rough=.13; en=field; enamel=vec3(.003,.075,.42); }
  else { metal=vec3(1.,.64,.2); rough=.13; en=field; enamel=vec3(.001,.01,.1); }
  rough+=.07*ns(p*vec2(120.,12.)); // fine wear
  vec3 light=env(R,rough); float fr=pow(1.-max(dot(W,V),0.),5.); vec3 L=normalize(uLamp); float dif=.5+.5*dot(W,L);
  vec3 col=light*mix(metal,vec3(1.),fr*.7)*(.84+.22*old)+metal*metal*.1*dif;
  if(en>0.){ float gui=max(dot(R,L),0.); vec3 gl=enamel*(.55+.8*dif)*(.9+.2*old)+enamel*(2.4*pow(gui,7.)+.8*light); vec3 Wf=normalize(uR*normalize(vec3(p*vec2(.3,.12),lN.z))); if(dot(Wf,V)<0.)Wf=reflect(Wf,V); vec3 Rf=reflect(-V,Wf); gl+=env(Rf,.02)*(.018+.5*fr); col=mix(col,gl,en); }
  // stones in the eyes of the scrolls
  if(flat_>.5&&uKind>.5){ vec2 q=vec2(abs(p.x)-.2754,p.y-.7617); float d=length(q)/.041; if(d<1.25){ vec3 S=normalize(uR*vec3(vec2(sign(p.x),1.)*q/.041*.85,sqrt(max(1.-d*d*.72,.02))*lN.z)); if(dot(S,V)<0.)S=-S; vec3 b=uKind>1.5?vec3(.72,.035,.02):vec3(.01,.2,.75); vec3 sr=reflect(-V,S); vec3 st=b*(.5+.8*max(dot(S,L),0.))+b*b*1.4*pow(1.-max(dot(S,V),0.),2.)+vec3(.8,.9,1.)*(.03+.5*pow(1.-max(dot(S,V),0.),4.))*smoothstep(-.2,.6,sr.y)+pow(max(dot(sr,L),0.),60.)*1.6; col=mix(st,col,smoothstep(.96,1.04,d)); } }
  col*=ao; if(wall>.5)col*=.5;
  // the chosen one: light runs through what is cut
  col+=uGlow*up*mix(vec3(.25,.6,1.),vec3(1.,.75,.35),step(1.5,uKind))*.35*smoothstep(.22,.0,abs(p.y+p.x*.35-(1.5-mod(uT*.55,3.6)*1.1)));
  col=col/(1.+col*.18)*1.1; gl_FragColor=vec4(pow(clamp(col,0.,1.),vec3(1./2.2)),1.);
}`;

/** Its body: a rounded outline, a bevel in four steps, two faces, and the wall of the hole. Position and normal. */
export function slab() {
  const ring: [number, number, number, number][] = [], R = 0.17, N = 9; // x, y, outward normal
  for (const [cx, cy, a0] of [[0.5 - R, 1 - R, 0], [-0.5 + R, 1 - R, 1], [-0.5 + R, -1 + R, 2], [0.5 - R, -1 + R, 3]] as const) for (let i = 0; i <= N; i++) { const a = ((a0 + i / N) * Math.PI) / 2, x = Math.cos(a), y = Math.sin(a); ring.push([cx + x * R, cy + y * R, x, y]); }
  const v: number[] = [], b = 0.026, rows: [number, number, number][] = []; // inset, z, how much the normal looks up
  for (let i = 0; i <= 5; i++) { const a = (i / 5) * Math.PI * 0.5; rows.push([b * (1 - Math.sin(a)), SIDE - b * (1 - Math.cos(a)), Math.cos(a)]); }
  const all = [...rows, ...rows.map(([i, z, u]) => [i, -z, -u] as [number, number, number]).reverse()], at = (k: number, r: (typeof all)[number]) => { const [x, y, nx, ny] = ring[k % ring.length], s = Math.sqrt(1 - r[2] * r[2]); return [x - nx * r[0], y - ny * r[0], r[1], nx * s, ny * s, r[2]]; };
  for (let j = 0; j < all.length - 1; j++) for (let k = 0; k < ring.length; k++) { const A = at(k, all[j]), B = at(k + 1, all[j]), C = at(k, all[j + 1]), D = at(k + 1, all[j + 1]); v.push(...A, ...C, ...B, ...B, ...C, ...D); }
  for (const s of [1, -1]) for (let k = 0; k < ring.length; k++) { const A = at(k, [b, SIDE * s, s]), B = at(k + 1, [b, SIDE * s, s]); v.push(0, 0, SIDE * s, 0, 0, s, ...A, ...B); }
  for (let k = 0; k < 32; k++) { const q = (i: number, z: number) => { const a = (i / 32) * Math.PI * 2, x = Math.cos(a), y = Math.sin(a); return [x * 0.085, HOLE + y * 0.085, z, -x, -y, 0]; }; v.push(...q(k, SIDE), ...q(k + 1, SIDE), ...q(k, -SIDE), ...q(k + 1, SIDE), ...q(k + 1, -SIDE), ...q(k, -SIDE)); }
  return new Float32Array(v);
}

/** The soft shadow of a slab on the page. */
export const SHADE_VS = "attribute vec2 p;varying vec2 v;uniform vec4 uBox;uniform vec2 uView;uniform float uA;void main(){v=p*uBox.zw*1.7;float c=cos(uA),s=sin(uA);vec2 q=uBox.xy+mat2(c,s,-s,c)*v;gl_Position=vec4(q/uView*2.,.9,1.);}";
export const SHADE_FS = "precision highp float;varying vec2 v;uniform vec4 uBox;uniform float uK;void main(){vec2 q=abs(v)-uBox.zw+uBox.z*.4;float d=length(max(q,0.))+min(max(q.x,q.y),0.)-uBox.z*.4;float s=uBox.w*.2;float a=smoothstep(s,-s,d);gl_FragColor=vec4(vec3(.01,.1,.28),1.)*a*a*uK;}";
