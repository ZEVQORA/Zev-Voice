import type { Metadata } from "next";
import Tester from "@/components/test/Tester";
import FirstLight from "@/components/account/FirstLight";
import { LangProvider } from "@/lib/i18n";
import { TEST } from "@/lib/test";

const { title, text } = TEST.mn;
export const metadata: Metadata = { title: `${title} · Zev Voice`, description: text, alternates: { canonical: "/test" }, referrer: "no-referrer" };

export default function Page() {
  return <><FirstLight /><LangProvider><Tester /></LangProvider></>;
}
