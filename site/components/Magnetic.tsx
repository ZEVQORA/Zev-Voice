"use client";
import { sfx } from "@/lib/sfx";
import { motion, useMotionValue, useSpring } from "motion/react";
import type { ReactNode } from "react";

export default function Magnetic({ children, onClick, className = "", label, kind = "solid" }: {
  children: ReactNode; onClick?: () => void; className?: string; label?: string; kind?: "solid" | "line";
}) {
  const x = useMotionValue(0), y = useMotionValue(0);
  const cfg = { stiffness: 260, damping: 20, mass: 0.6 };
  const sx = useSpring(x, cfg), sy = useSpring(y, cfg);
  const ix = useSpring(useMotionValue(0), cfg), iy = useSpring(useMotionValue(0), cfg);
  return (
    <motion.button
      type="button" aria-label={label} onClick={onClick} className={`btn btn-${kind} ${className}`}
      style={{ x: sx, y: sy }} whileTap={{ scale: 0.955 }} transition={{ type: "spring", stiffness: 500, damping: 28 }}
      onPointerDown={() => sfx.play("pop", 5)}
      onPointerEnter={(e) => { if (e.pointerType === "mouse") sfx.play("tick", 2); }}
      onPointerMove={(e) => {
        if (e.pointerType !== "mouse") return;
        const r = e.currentTarget.getBoundingClientRect();
        const dx = e.clientX - r.left - r.width / 2, dy = e.clientY - r.top - r.height / 2;
        x.set(dx * 0.18); y.set(dy * 0.28); ix.set(dx * 0.07); iy.set(dy * 0.1);
        e.currentTarget.style.setProperty("--mx", `${((e.clientX - r.left) / r.width) * 100}%`);
      }}
      onPointerLeave={() => { x.set(0); y.set(0); ix.set(0); iy.set(0); }}
    >
      <motion.span className="btn-in" style={{ x: ix, y: iy }}>{children}</motion.span>
    </motion.button>
  );
}

export const Arrow = ({ down = false }: { down?: boolean }) => (
  <span className={`arrow ${down ? "down" : ""}`} aria-hidden>
    <svg viewBox="0 0 20 20"><path d="M4 10h11M10.5 5.2 15.3 10l-4.8 4.8" /></svg>
    <svg viewBox="0 0 20 20"><path d="M4 10h11M10.5 5.2 15.3 10l-4.8 4.8" /></svg>
  </span>
);
