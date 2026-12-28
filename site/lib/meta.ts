import type { Metadata } from "next";
import { DICT, type Lang } from "./dict";
import { DOCS, isTopic } from "./docs";
import { LEGAL, type LegalPage } from "./legal";
import { fill } from "./price";

/** Title and description of a page in either language. The server writes the Mongolian one, the browser swaps it. */
export function pageMeta(lang: Lang, path: string): { title: string; description: string } | null {
  const t = DICT[lang], key = path.replace(/^\/|\/$/g, "") || "home";
  if (key in LEGAL[lang]) { const d = LEGAL[lang][key as LegalPage]; return { title: `${d.title} · Zev Voice`, description: d.lead }; }
  if (key in t.meta) { const [title, description] = t.meta[key as keyof typeof t.meta]; return { title, description: fill(description, t) }; }
  if (key === "docs") return { title: `${DOCS[lang].title} · Zev Voice`, description: Object.values(DOCS[lang].topics).map((d) => d.name).join(", ") };
  const topic = key.replace(/^docs\//, "");
  if (topic !== key && isTopic(topic)) { const d = DOCS[lang].topics[topic]; return { title: `${d.name} · Zev Voice`, description: `${d.short}. ${(Array.isArray(d.steps) ? d.steps : d.steps.phone).map((s) => (typeof s === "string" ? s : s.text)).join(" ")}` }; }
  return null;
}
export function metadataFor(path: string): Metadata {
  const m = pageMeta("mn", path)!;
  return { ...m, alternates: { canonical: path }, openGraph: { ...m, url: path, locale: "mn_MN", alternateLocale: "en_US", type: "website", siteName: "Zev Voice", images: [{ url: "/opengraph-image.jpg", width: 1200, height: 630, alt: "Zev Voice" }] } };
}
