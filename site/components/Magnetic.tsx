"use client";
import { motion, useMotionValue, useSpring } from "motion/react";
import type { MouseEvent, PointerEvent, ReactNode } from "react";
import { useGo } from "./Go";

/**
 * The one main button of a screen. On a desktop it leans a little towards the pointer; nothing else on the page does.
 * With `href` it is a real link; `file` makes it a download.
 */
export default function Magnetic({ children, onClick, href, file = false, className = "", label, kind = "solid" }: {
  children: ReactNode; onClick?: () => void; href?: string; file?: boolean; className?: string; label?: string; kind?: "solid" | "line";
}) {
  const go = useGo();
  const x = useMotionValue(0), y = useMotionValue(0);
  const cfg = { stiffness: 260, damping: 24, mass: 0.6 };
  const sx = useSpring(x, cfg), sy = useSpring(y, cfg);
  const lean = kind === "solid";
  const common = {
    "aria-label": label, className: `btn btn-${kind} ${className}`,
    style: { x: sx, y: sy }, whileTap: { scale: 0.965 }, transition: { duration: 0.18, ease: "easeOut" as const },
    onPointerMove: (e: PointerEvent<HTMLElement>) => {
      if (e.pointerType !== "mouse" || !lean) return;
      const r = e.currentTarget.getBoundingClientRect(), dx = e.clientX - r.left - r.width / 2, dy = e.clientY - r.top - r.height / 2;
      x.set(dx * 0.1); y.set(dy * 0.18);
      e.currentTarget.style.setProperty("--mx", `${((e.clientX - r.left) / r.width) * 100}%`);
    },
    onPointerLeave: () => { x.set(0); y.set(0); },
  };
  const inside = <span className="btn-in">{children}</span>;
  if (!href) return <motion.button type="button" onClick={onClick} {...common}>{inside}</motion.button>;
  const ours = href.startsWith("/") && !file;
  return (
    <motion.a href={href} download={file || undefined} rel={ours || file ? undefined : "noopener"} {...common}
      onClick={(e: MouseEvent) => {
        onClick?.();
        if (!ours || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey || e.button) return;
        e.preventDefault(); go(href);
      }}>{inside}</motion.a>
  );
}

export const Arrow = ({ down = false }: { down?: boolean }) => (
  <span className={`arrow ${down ? "down" : ""}`} aria-hidden>
    <svg viewBox="0 0 20 20"><path d="M4 10h11M10.5 5.2 15.3 10l-4.8 4.8" /></svg>
    <svg viewBox="0 0 20 20"><path d="M4 10h11M10.5 5.2 15.3 10l-4.8 4.8" /></svg>
  </span>
);
