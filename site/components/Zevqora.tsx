import { LOCKUP, MARK_PATH, MARK_VIEWBOX, SOFT_BLUE, WORDMARK_PATH, WORDMARK_VIEWBOX } from "@/lib/zevqora";

/** The company's official lockup at its measured proportions. The mark is Soft Blue on every surface. `size`: pixels, or "em" to grow with the type around it. */
export default function Zevqora({ size, className = "" }: { size: number | "em"; className?: string }) {
  const of = (part: number) => (size === "em" ? `${part}em` : size * part);
  return (
    <span className={`zq ${className}`} role="img" aria-label="ZEVQORA">
      <svg viewBox={MARK_VIEWBOX} height={of(1)} fill={SOFT_BLUE} aria-hidden><path d={MARK_PATH} /></svg>
      <svg viewBox={WORDMARK_VIEWBOX} height={of(1 / LOCKUP.markToWordCapHeight)} style={{ marginLeft: of(LOCKUP.gapToMarkHeight) }} fill="currentColor" fillRule="evenodd" aria-hidden><path d={WORDMARK_PATH} /></svg>
    </span>
  );
}
