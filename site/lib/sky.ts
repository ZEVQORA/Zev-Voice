"use client";
import { clamp, gsap, isReduced, smooth } from "./motion";

/**
 * One sky lives behind the whole page. Every scene names the sky it needs and
 * the journey between two scenes is interpolated from scroll position.
 */
export type SkyState = { white: number; night: number; clear: number; cloud: number; cover: number; gold: number };
export const SKIES = {
  day: { white: 0, night: 0, clear: 0, cloud: 1, cover: 0, gold: 0 },
  veil: { white: 0, night: 0, clear: 0, cloud: 1, cover: 1, gold: 0 },
  white: { white: 1, night: 0, clear: 0, cloud: 0.25, cover: 0, gold: 0 },
  clear: { white: 0, night: 0, clear: 1, cloud: 0, cover: 0, gold: 0 },
  cloudy: { white: 0, night: 0, clear: 0.75, cloud: 0.9, cover: 0, gold: 0 },
  night: { white: 0, night: 1, clear: 0, cloud: 0.35, cover: 0, gold: 0 },
} satisfies Record<string, SkyState>;
export type SkyName = keyof typeof SKIES;
/** Late in the day: the light turns to gold. */
const EVENING: SkyState = { white: 0, night: 0, clear: 0.3, cloud: 1, cover: 0, gold: 1 };

const KEYS = ["white", "night", "clear", "cloud", "cover", "gold"] as const;
export const mixSky = (a: SkyState, b: SkyState, t: number) => {
  const o = {} as SkyState;
  for (const k of KEYS) o[k] = a[k] + (b[k] - a[k]) * t;
  return o;
};

/** `from` and `blend`: the sky a visitor just left, fading. `drift`: how far the clouds have already travelled on other pages. `wind`: seconds the clouds are ahead. */
export const sky = { now: { ...SKIES.day } as SkyState, rise: 0, intro: 0, from: { ...SKIES.day } as SkyState, blend: 0, drift: 0, veil: 0, wind: 0 };
/** The pinned story writes its own sky here while it is on screen. */
export const storySky = { state: { ...SKIES.day } as SkyState };
/** The pricing page passes through a day: 0 is morning, 1 is noon, 2 is evening. The clouds hurry while the hours go by. */
export const hours = { now: 0 };
export function passHours(to: number) {
  if (isReduced()) { hours.now = to; return; }
  const far = Math.abs(to - hours.now); if (far < 0.01) return;
  gsap.to(hours, { now: to, duration: 1.1 + far * 0.5, ease: "power2.inOut", overwrite: true });
  gsap.to(sky, { wind: to * 95, duration: 1.3 + far * 0.6, ease: "power2.inOut", overwrite: "auto" });
}
const hourSky = () => (hours.now < 1 ? mixSky(SKIES.day, SKIES.cloudy, hours.now) : mixSky(SKIES.cloudy, EVENING, hours.now - 1));

/** Going to another page is a journey under one sky: day turns to night, or clouds rush by. Call right after the new page is in place. */
export function travel() {
  if (isReduced()) return;
  sky.from = { ...sky.now }; sky.blend = 1;
  sky.drift = sky.rise - (scrollY / innerHeight) * 0.42;
  gsap.killTweensOf(sky);
  gsap.to(sky, { blend: 0, duration: 1.1, ease: "power2.inOut" });
  gsap.to(sky, { drift: "+=0.5", duration: 1.5, ease: "power3.out" });
  gsap.fromTo(sky, { veil: 0 }, { veil: 0.55, duration: 0.42, ease: "sine.inOut", yoyo: true, repeat: 1 });
}

export function computeSky(): SkyState {
  const here = skyHere();
  return sky.blend > 0.001 ? mixSky(here, sky.from, sky.blend) : here;
}
function skyHere(): SkyState {
  const els = document.querySelectorAll<HTMLElement>("[data-sky]");
  const vh = innerHeight;
  let cur: SkyState | null = null;
  els.forEach((el) => {
    const s = el.dataset.sky === "story" ? storySky.state : el.dataset.sky === "hours" ? hourSky() : SKIES[el.dataset.sky as SkyName];
    if (!cur) { cur = s; return; }
    const top = el.getBoundingClientRect().top / vh;
    const t = 1 - smooth(0.12, 0.88, clamp(top, -1, 2));
    if (t > 0) cur = mixSky(cur, s, t);
  });
  return cur ?? SKIES.day;
}
