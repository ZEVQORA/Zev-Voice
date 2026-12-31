import type { Metadata } from "next";
import Pay from "@/components/pay/Pay";
import { LangProvider } from "@/lib/i18n";

export const metadata: Metadata = { title: "Zev Voice", robots: { index: false, follow: false }, referrer: "no-referrer" };

export default async function Page({ params }: { params: Promise<{ reference: string }> }) {
  return <LangProvider><Pay reference={(await params).reference} /></LangProvider>;
}
