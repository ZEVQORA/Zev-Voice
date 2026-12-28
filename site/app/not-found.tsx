import type { Metadata } from "next";
import Lost from "@/components/Lost";
import { LangProvider } from "@/lib/i18n";

export const metadata: Metadata = { title: "Хуудас олдсонгүй · Zev Voice", robots: { index: false } };

export default function NotFound() {
  return <LangProvider><Lost /></LangProvider>;
}
