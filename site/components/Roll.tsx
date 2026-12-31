"use client";
import { AnimatePresence, motion } from "motion/react";
import { EASE, TIME } from "@/lib/motion";

/** A word or a number that rolls to its next value behind a mask. `dir` 1 comes from below, -1 from above. */
export default function Roll({ children, dir = 1, className = "" }: { children: string; dir?: number; className?: string }) {
  return (
    <span className={`roll ${className}`}>
      <AnimatePresence mode="popLayout" initial={false} custom={dir}>
        <motion.span key={children} custom={dir}
          variants={{ from: (d: number) => ({ y: `${d * 105}%` }), here: { y: "0%" }, to: (d: number) => ({ y: `${d * -105}%` }) }}
          initial="from" animate="here" exit="to" transition={{ duration: TIME.panel, ease: EASE.out }}>{children}</motion.span>
      </AnimatePresence>
    </span>
  );
}
