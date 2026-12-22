import { MARK_H, MARK_PATH, MARK_W, WORD_H, WORD_PATH, WORD_W } from "@/lib/logo";

export function Mark({ className = "" }: { className?: string }) {
  return (
    <svg viewBox={`0 0 ${MARK_W} ${MARK_H}`} className={className} aria-hidden>
      <path d={MARK_PATH} fill="currentColor" />
    </svg>
  );
}
export function Wordmark({ className = "" }: { className?: string }) {
  return (
    <svg viewBox={`0 0 ${WORD_W} ${WORD_H}`} className={className} aria-hidden>
      <path d={WORD_PATH} fill="currentColor" fillRule="evenodd" />
    </svg>
  );
}
