import type { Metadata, Viewport } from "next";
import type { ReactNode } from "react";
import "@fontsource-variable/onest/wght.css";
import "./globals.css";
import { DICT } from "@/lib/dict";
import { SITE } from "@/lib/site";

const m = DICT.mn.meta;
export const metadata: Metadata = {
  metadataBase: new URL(SITE),
  title: m.title,
  description: m.desc,
  applicationName: "Zev Voice",
  openGraph: { title: m.title, description: m.desc, locale: "mn_MN", alternateLocale: "en_US", type: "website", siteName: "Zev Voice", url: "/" },
  twitter: { card: "summary_large_image" },
};
export const viewport: Viewport = { width: "device-width", initialScale: 1, viewportFit: "cover", themeColor: "#cfe3fb" };

// Decides intro, language and motion before the first paint, so nothing flashes.
const boot = `(function(){var h=document.documentElement;try{
if(matchMedia('(prefers-reduced-motion: reduce)').matches)h.setAttribute('data-reduced','');
var seen=localStorage.getItem('zev-seen');
h.dataset.intro=(seen||h.hasAttribute('data-reduced')||scrollY>10||location.hash||location.pathname!=='/')?'done':'play';
if(localStorage.getItem('zev-lang')==='en')h.setAttribute('data-lang-wait','');
}catch(e){h.dataset.intro='done'}})()`;

export default function RootLayout({ children }: { children: ReactNode }) {
  return (
    <html lang="mn" data-tone="day" data-intro="done" suppressHydrationWarning>
      <head><script dangerouslySetInnerHTML={{ __html: boot }} /></head>
      <body>{children}</body>
    </html>
  );
}
