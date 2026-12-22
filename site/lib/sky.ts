"use client";
import { clamp, smooth } from "./motion";

/**
 * One sky lives behind the whole page. Every scene names the sky it needs and
 * the journey between two scenes is interpolated from scroll position.
 */
export type SkyState = { white: number; night: number; clear: number; cloud: number; cover: number };
export const SKIES = {
  day: { white: 0, night: 0, clear: 0, cloud: 1, cover: 0 },
  veil: { white: 0, night: 0, clear: 0, cloud: 1, cover: 1 },
  white: { white: 1, night: 0, clear: 0, cloud: 0.25, cover: 0 },
  clear: { white: 0, night: 0, clear: 1, cloud: 0, cover: 0 },
  cloudy: { white: 0, night: 0, clear: 0.75, cloud: 0.9, cover: 0 },
  night: { white: 0, night: 1, clear: 0, cloud: 0.35, cover: 0 },
} satisfies Record<string, SkyState>;
export type SkyName = keyof typeof SKIES;

const KEYS = ["white", "night", "clear", "cloud", "cover"] as const;
export const mixSky = (a: SkyState, b: SkyState, t: number) => {
  const o = {} as SkyState;
  for (const k of KEYS) o[k] = a[k] + (b[k] - a[k]) * t;
  return o;
};

export const sky = { now: { ...SKIES.day } as SkyState, rise: 0, intro: 0 };
/** The pinned story writes its own sky here while it is on screen. */
export const storySky = { state: { ...SKIES.day } as SkyState };

export function computeSky(): SkyState {
  const els = document.querySelectorAll<HTMLElement>("[data-sky]");
  const vh = innerHeight;
  let cur: SkyState | null = null;
  els.forEach((el) => {
    const s = el.dataset.sky === "story" ? storySky.state : SKIES[el.dataset.sky as SkyName];
    if (!cur) { cur = s; return; }
    const top = el.getBoundingClientRect().top / vh;
    const t = 1 - smooth(0.12, 0.88, clamp(top, -1, 2));
    if (t > 0) cur = mixSky(cur, s, t);
  });
  return cur ?? SKIES.day;
}
