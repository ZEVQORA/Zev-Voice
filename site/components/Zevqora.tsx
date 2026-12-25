import { LOCKUP, MARK_PATH, MARK_VIEWBOX, SOFT_BLUE, WORDMARK_PATH, WORDMARK_VIEWBOX } from "@/lib/zevqora";

/** The company's official lockup at its measured proportions. The mark is Soft Blue on every surface. */
export default function Zevqora({ size, className = "" }: { size: number; className?: string }) {
  return (
    <span className={`zq ${className}`} role="img" aria-label="ZEVQORA">
      <svg viewBox={MARK_VIEWBOX} height={size} fill={SOFT_BLUE} aria-hidden><path d={MARK_PATH} /></svg>
      <svg viewBox={WORDMARK_VIEWBOX} height={size / LOCKUP.markToWordCapHeight} style={{ marginLeft: size * LOCKUP.gapToMarkHeight }} fill="currentColor" fillRule="evenodd" aria-hidden><path d={WORDMARK_PATH} /></svg>
    </span>
  );
}
