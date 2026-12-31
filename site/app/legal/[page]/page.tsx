import type { Metadata } from "next";
import { notFound } from "next/navigation";
import Legal from "@/components/Legal";
import { LangProvider } from "@/lib/i18n";
import { LEGAL, type StorePage } from "@/lib/legal";

/** Terms, privacy and how to delete an account, for the App Store and Google Play: no menu, no prices, no way to them. docs/stores.md */
const PAGES: StorePage[] = ["privacy", "terms", "delete"];
type Props = { params: Promise<{ page: string }> };
export const dynamicParams = false;
export const generateStaticParams = () => PAGES.map((page) => ({ page }));
const known = async (p: Props["params"]) => { const { page } = await p; return PAGES.find((x) => x === page) ?? notFound(); };

export async function generateMetadata({ params }: Props): Promise<Metadata> {
  const d = LEGAL.mn[await known(params)];
  return { title: `${d.title} · Zev Voice`, description: d.lead, robots: { index: false } };
}
export default async function Page({ params }: Props) {
  return <LangProvider><Legal page={await known(params)} plain /></LangProvider>;
}
