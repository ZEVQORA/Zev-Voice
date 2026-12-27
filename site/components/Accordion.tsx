"use client";
import { AnimatePresence, motion } from "motion/react";
import { useId, useState } from "react";
import { EASE, TIME } from "@/lib/motion";
import { T } from "./Type";

/** Questions that open one at a time. The three bars speak up when theirs is open. */
export default function Accordion({ items }: { items: readonly (readonly string[])[] }) {
  const id = useId();
  const [open, setOpen] = useState<number | null>(null);
  return (
    <div className="fq-list">
      {items.map(([q, a], i) => (
        <div key={i} className="fq-item" data-open={open === i ? "" : undefined}>
          <h3><button type="button" id={`${id}q${i}`} aria-expanded={open === i} aria-controls={`${id}a${i}`} onClick={() => setOpen(open === i ? null : i)}>
            <T>{q}</T>
            <span className="fq-ic" aria-hidden><i /><i /><i /></span>
          </button></h3>
          <AnimatePresence initial={false}>
            {open === i && (
              <motion.div id={`${id}a${i}`} role="region" aria-labelledby={`${id}q${i}`} initial={{ height: 0, opacity: 0 }} animate={{ height: "auto", opacity: 1 }} exit={{ height: 0, opacity: 0 }} transition={{ height: { duration: TIME.panel, ease: EASE.out }, opacity: { duration: TIME.button } }}>
                <T as="p">{a}</T>
              </motion.div>
            )}
          </AnimatePresence>
        </div>
      ))}
    </div>
  );
}
