"use client";
import Lost from "@/components/Lost";
import { LangProvider } from "@/lib/i18n";

/** A page that broke while somebody was looking at it. */
export default function PageError() {
  return <LangProvider><Lost again={() => location.reload()} /></LangProvider>;
}
