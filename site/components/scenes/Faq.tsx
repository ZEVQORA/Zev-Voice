"use client";
import { AnimatePresence, motion } from "motion/react";
import { useState } from "react";
import { useLang } from "@/lib/i18n";
import { useBackend } from "@/lib/backend";
import { Head, T } from "../Type";

export default function Faq() {
  const { t } = useLang();
  const { live, releases } = useBackend();
  // Two answers depend on what the backend offers right now.
  const answer = (i: number, a: string) => (i === 3 && live ? t.faq.micLive : i === 5 && (releases.android || releases.ios) ? t.faq.getNow : a);
  const [open, setOpen] = useState<number | null>(0);
  return (
    <section id="faq" className="fq" data-sky="night">
      <Head lines={[t.faq.h]} className="h-m" />
      <div className="fq-list">
        {t.faq.items.map(([q, a], i) => (
          <div key={i} className="fq-item" data-open={open === i ? "" : undefined}>
            <h3><button type="button" id={`q${i}`} aria-expanded={open === i} aria-controls={`a${i}`} onClick={() => setOpen(open === i ? null : i)}>
              <T>{q}</T>
              <span className="fq-ic" aria-hidden><i /><i /><i /></span>
            </button></h3>
            <AnimatePresence initial={false}>
              {open === i && (
                <motion.div id={`a${i}`} role="region" aria-labelledby={`q${i}`} initial={{ height: 0, opacity: 0 }} animate={{ height: "auto", opacity: 1 }} exit={{ height: 0, opacity: 0 }} transition={{ height: { type: "spring", stiffness: 240, damping: 30 }, opacity: { duration: 0.25 } }}>
                  <T as="p">{answer(i, a)}</T>
                </motion.div>
              )}
            </AnimatePresence>
          </div>
        ))}
      </div>
    </section>
  );
}
