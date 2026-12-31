"use client";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useCallback, useEffect, useLayoutEffect, useRef, type ComponentProps } from "react";
import { isAccount } from "@/lib/entry";
import { isReduced, jumpToId, live, scrollToId, scrollToY, ScrollTrigger } from "@/lib/motion";
import { travel } from "@/lib/sky";

const LEAVE = 200; // ms the old page needs to let go; together with the arrival about half a second
const MOVED: Record<string, string> = { get: "/download", price: "/pricing", faq: "/faq", team: "/team" }; // sections that have become pages
const useIso = typeof window === "undefined" ? useEffect : useLayoutEffect;
let lost = 0; // the timer that gives the page back if the next one never comes
let left = 0; // when a page was left on purpose, so that arriving can tell it from Back and Forward

/** Sent when only the part after "?" changed: the page itself decides what that means. */
export const ADDRESS = "zev:address";

/** Goes to a page, or to a place on this page, with the site's own transition. */
export function useGo() {
  const router = useRouter();
  return useCallback((href: string) => {
    if (isAccount(href)) return location.assign(href); // outside the shell: nothing here could bring the page back in
    const to = new URL(href, location.href), id = to.hash.slice(1), root = document.documentElement;
    if (to.pathname === location.pathname) {
      if (id && document.getElementById(id)) { history.replaceState(null, "", to.hash); scrollToId(id); return; }
      if (to.search !== location.search) { history.pushState(null, "", to.pathname + to.search); dispatchEvent(new Event(ADDRESS)); }
      else if (location.hash) history.replaceState(null, "", to.pathname + to.search);
      scrollToY(0);
      return;
    }
    if (left) return; // one journey at a time
    left = performance.now();
    if (isReduced()) return router.push(href);
    root.dataset.leaving = "";
    live.lenis?.scrollTo(scrollY, { immediate: true });
    window.setTimeout(() => router.push(href), LEAVE);
    lost = window.setTimeout(() => { left = 0; delete root.dataset.leaving; }, 4000);
  }, [router]);
}

export default function Go({ href, onNavigate, ...rest }: Omit<ComponentProps<typeof Link>, "href"> & { href: string }) {
  const go = useGo();
  return <Link href={href} onNavigate={(e) => { onNavigate?.(e); e.preventDefault(); go(href); }} {...rest} />;
}

/** Lives in the shell. Every arrival: the sky travels, the scroll starts over and the page rises into place. */
export function Arrive() {
  const path = usePathname(), first = useRef(true), router = useRouter();
  useIso(() => {
    const id = location.hash.slice(1), root = document.documentElement, meant = left > 0;
    if (path === "/" && MOVED[id]) { router.replace(MOVED[id]); return; }
    if (first.current) { first.current = false; return; }
    left = 0; clearTimeout(lost);
    delete root.dataset.leaving;
    root.dataset.arriving = "";
    if (meant && !id) window.scrollTo(0, 0);
    live.lenis?.reset(); // ends a ride the wheel began on the old page, or it would go on here
    live.lenis?.resize();
    travel();
    const land = window.setTimeout(() => { live.lenis?.resize(); ScrollTrigger.refresh(); if (meant && id) jumpToId(id); }, 120);
    const calm = window.setTimeout(() => { delete root.dataset.arriving; }, 1100);
    return () => { clearTimeout(land); clearTimeout(calm); };
  }, [path, router]);
  return null;
}
