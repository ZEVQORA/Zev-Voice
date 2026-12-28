import type { Metadata } from "next";
import GoogleReturn from "@/components/GoogleReturn";
import FirstLight from "@/components/account/FirstLight";
import { LangProvider } from "@/lib/i18n";

// The address holds a one-time code: no search engine and no other site may see it.
export const metadata: Metadata = { title: "Zev Voice", robots: { index: false, follow: false }, referrer: "no-referrer" };

export const dynamic = "force-dynamic"; // site/proxy.ts
export default function Page() {
  return <><FirstLight /><LangProvider><GoogleReturn /></LangProvider></>;
}
