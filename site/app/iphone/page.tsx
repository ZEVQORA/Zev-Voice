import type { Metadata } from "next";
import Legal from "@/components/Legal";
import { LangProvider } from "@/lib/i18n";
import { LEGAL } from "@/lib/legal";

export const metadata: Metadata = { title: `${LEGAL.mn.iphone.title} · Zev Voice`, description: LEGAL.mn.iphone.lead };

export default function Page() {
  return <LangProvider page="iphone"><Legal page="iphone" /></LangProvider>;
}
