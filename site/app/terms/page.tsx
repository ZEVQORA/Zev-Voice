import type { Metadata } from "next";
import Legal from "@/components/Legal";
import { LangProvider } from "@/lib/i18n";
import { LEGAL } from "@/lib/legal";

export const metadata: Metadata = { title: `${LEGAL.mn.terms.title} · Zev Voice`, description: LEGAL.mn.terms.lead };

export default function Page() {
  return <LangProvider page="terms"><Legal page="terms" /></LangProvider>;
}
