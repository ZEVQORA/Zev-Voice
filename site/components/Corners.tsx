"use client";
import { usePathname } from "next/navigation";
import { useEffect } from "react";

/**
 * The small Temuge in the corner must never lie on something a person reads or presses.
 * It steps aside over the footer and beside the big Temuge, and on a phone also while somebody reads on
 * and on the pages where people choose and press.
 */
export default function Corners() {
  const path = usePathname();
  useEffect(() => {
    const root = document.documentElement, busy = ["/pricing", "/download", "/team", "/faq"].includes(path);
    let last = scrollY, reading = false;
    const on = () => {
      const y = scrollY, d = y - last;
      if (Math.abs(d) > 6) { reading = d > 0 && y > innerHeight * 0.35; last = y; }
      const foot = document.querySelector(".ft")?.getBoundingClientRect(), friend = document.querySelector(".mt")?.getBoundingClientRect();
      const over = !!foot && foot.top < innerHeight - 24, met = !!friend && friend.top < innerHeight * 0.6 && friend.bottom > innerHeight * 0.4;
      const plans = document.querySelector(".pl")?.getBoundingClientRect(), choosing = !!plans && plans.top < innerHeight - 24 && plans.bottom > innerHeight - 130;
      root.toggleAttribute("data-corner-away", over || met || choosing || (innerWidth < 900 && (busy || reading)));
    };
    on();
    addEventListener("scroll", on, { passive: true }); addEventListener("resize", on);
    return () => { removeEventListener("scroll", on); removeEventListener("resize", on); root.removeAttribute("data-corner-away"); };
  }, [path]);
  return null;
}
