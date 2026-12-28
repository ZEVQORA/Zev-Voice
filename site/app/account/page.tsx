import type { Metadata } from "next";
import Account from "@/components/account/Account";
import FirstLight from "@/components/account/FirstLight";
import { LangProvider } from "@/lib/i18n";

export const metadata: Metadata = { title: "Миний бүртгэл · Zev Voice", robots: { index: false, follow: false }, referrer: "no-referrer" };

export const dynamic = "force-dynamic"; // site/proxy.ts
export default function Page() {
  return <><FirstLight /><LangProvider><Account /></LangProvider></>;
}
