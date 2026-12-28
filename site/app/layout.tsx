import type { Metadata, Viewport } from "next";
import type { ReactNode } from "react";
import "@fontsource-variable/onest/wght.css";
import "./globals.css";
import { KEEP, MARKER, MEMBER } from "@/lib/entry";
import { metadataFor } from "@/lib/meta";
import { SITE } from "@/lib/site";

export const metadata: Metadata = {
  metadataBase: new URL(SITE),
  ...metadataFor("/"),
  alternates: undefined,
  applicationName: "Zev Voice",
  twitter: { card: "summary_large_image" },
};
export const viewport: Viewport = { width: "device-width", initialScale: 1, viewportFit: "cover", themeColor: "#cfe3fb" };

// Decides intro, language, motion and whether this tab is signed in before the first paint, so nothing flashes.
const boot = `(function(){var h=document.documentElement;try{
if(matchMedia('(prefers-reduced-motion: reduce)').matches)h.setAttribute('data-reduced','');
var seen=localStorage.getItem('zev-seen');
h.dataset.intro=(seen||h.hasAttribute('data-reduced')||scrollY>10||location.hash||location.pathname!=='/')?'done':'play';
if(localStorage.getItem('zev-lang')==='en')h.setAttribute('data-lang-wait','');
}catch(e){h.dataset.intro='done'}
try{if(document.cookie.split('; ').some(function(v){return v.indexOf('${MARKER}=')===0})||JSON.parse(sessionStorage.getItem('${KEEP}')).refresh)h.setAttribute('${MEMBER}','')}catch(e){}})()`;

export default function RootLayout({ children }: { children: ReactNode }) {
  return (
    <html lang="mn" data-tone="day" data-intro="done" suppressHydrationWarning>
      <head><script dangerouslySetInnerHTML={{ __html: boot }} /></head>
      <body>{children}</body>
    </html>
  );
}
