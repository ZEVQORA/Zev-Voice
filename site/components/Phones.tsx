import { PHONES } from "@/lib/team";

/** The numbers, each a link that calls. */
export default function Phones({ className = "tl" }: { className?: string }) {
  return PHONES.map((n) => <a key={n} className={className} href={`tel:+976${n}`}>{n.slice(0, 4)} {n.slice(4)}</a>);
}
