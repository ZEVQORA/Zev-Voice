"use client";
import { usePathname } from "next/navigation";
import { useEffect } from "react";
import { PAGES, source, type Beacon } from "@/lib/counts";

let waiting: Required<Omit<Beacon, "visit">> & Pick<Beacon, "visit"> = { pages: [], clicks: [] };
const click = (what: string) => { if (waiting.clicks.length < 40) waiting.clicks.push(what); };

function begin() {
  try {
    if (sessionStorage.getItem("zev-visit")) return;
    sessionStorage.setItem("zev-visit", "1");
    const before = localStorage.getItem("zev-been"); localStorage.setItem("zev-been", "1");
    waiting.visit = { new: !before, from: source(document.referrer, location.hostname), device: matchMedia("(pointer: coarse)").matches ? "phone" : "computer" };
  } catch {} // storage is closed: the page is counted, the visit is not
}
/** One message when the page is left, not one for every step: it costs the visitor nothing. */
function send() {
  if (!waiting.pages.length && !waiting.clicks.length && !waiting.visit) return;
  navigator.sendBeacon("/api/count", JSON.stringify(waiting)); waiting = { pages: [], clicks: [] };
}

/** Counts pages and the few buttons that matter (lib/counts.ts). Never who. */
export default function Count() {
  const path = usePathname();
  useEffect(() => {
    if (navigator.webdriver) return; // a robot is not a visitor
    const page = PAGES[path as keyof typeof PAGES]; if (!page) return;
    begin(); if (waiting.pages.length < 40) waiting.pages.push(page);
  }, [path]);
  useEffect(() => {
    const on = (e: MouseEvent) => {
      const at = e.target instanceof Element ? e.target : null, a = at?.closest("a, button, [role=button]"); if (!a) return;
      const file = a.getAttribute("href")?.match(/\/downloads\/.+\.(apk|ipa|exe|dmg|deb)$/)?.[1];
      const what = file ? { apk: "android", ipa: "ios", exe: "windows", dmg: "mac", deb: "linux" }[file] : a.closest<HTMLElement>("[data-count]")?.dataset.count;
      if (what) click(what);
    };
    const away = () => { if (document.visibilityState === "hidden") send(); };
    document.addEventListener("click", on, true); document.addEventListener("visibilitychange", away); addEventListener("pagehide", send);
    return () => { document.removeEventListener("click", on, true); document.removeEventListener("visibilitychange", away); removeEventListener("pagehide", send); };
  }, []);
  return null;
}
