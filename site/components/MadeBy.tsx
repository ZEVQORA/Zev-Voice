"use client";
import { useLang } from "@/lib/i18n";
import { T } from "./Type";
import Zevqora from "./Zevqora";

/** "ZEVQORA бүтээв", "Made by ZEVQORA": the name stands where each language puts it. */
export default function MadeBy({ size, className = "" }: { size: number; className?: string }) {
  const [before, after] = useLang().t.hero.by;
  return <span className={className}>{before && <T>{before}</T>}<Zevqora size={size} />{after && <T>{after}</T>}</span>;
}
