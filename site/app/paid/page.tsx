import type { Metadata } from "next";
import Paid from "@/components/Paid";
import { LangProvider } from "@/lib/i18n";

export const metadata: Metadata = { title: "Zev Voice", robots: { index: false, follow: false }, referrer: "no-referrer" };

export default function Page() {
  return <LangProvider><Paid /></LangProvider>;
}
