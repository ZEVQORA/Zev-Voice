"use client";
import { androidBeta } from "./android";
import { useBackend } from "./backend";
import { desktopBeta } from "./desktop";
import { iphoneBeta } from "./iphone";

export type DeviceId = "android" | "ios" | "windows" | "mac" | "linux";
export const DEVICES: { id: DeviceId; name: string }[] = [
  { id: "android", name: "Android" }, { id: "ios", name: "iPhone" }, { id: "windows", name: "Windows" }, { id: "mac", name: "Mac" }, { id: "linux", name: "Linux" },
];
export const nameOf = (id: DeviceId) => DEVICES.find((d) => d.id === id)!.name;
export const isDevice = (s: string | null): s is DeviceId => DEVICES.some((d) => d.id === s);
export const isPhone = (id: DeviceId | null) => id === "android" || id === "ios";

/** What the visitor is holding. An iPad calls itself a Mac, but a Mac has no touch screen. */
export function detect(): DeviceId | null {
  const ua = navigator.userAgent;
  if (/Android/.test(ua)) return "android";
  if (/iPhone|iPad|iPod/.test(ua) || (/Macintosh/.test(ua) && navigator.maxTouchPoints > 1)) return "ios";
  return /Windows/.test(ua) ? "windows" : /Mac/.test(ua) ? "mac" : /Linux/.test(ua) ? "linux" : null;
}

/** `own`: the file lies on this site. `sideload`: it goes onto the iPhone through a computer. */
export type Offer = { version: string; url: string; own: boolean; sideload?: boolean };
/** The same order as always: a release published in Firestore first, otherwise the file that ships with the site. */
export function useOffers(): Record<DeviceId, Offer | null> {
  const { releases: { android, ios } } = useBackend();
  const desk = (id: "windows" | "mac" | "linux") => ({ version: desktopBeta.version, url: desktopBeta[id].url, own: true });
  return {
    android: android ? { ...android, own: android.url === androidBeta.url } : null,
    ios: ios ? { ...ios, own: false } : { version: iphoneBeta.version, url: iphoneBeta.url, own: true, sideload: true },
    windows: desk("windows"), mac: desk("mac"), linux: desk("linux"),
  };
}
