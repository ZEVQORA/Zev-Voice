import type { Metadata, Viewport } from "next";
import type { ReactNode } from "react";
import "@fontsource-variable/onest/wght.css";
import "./globals.css";
import { BOOT } from "@/lib/boot";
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

export default function RootLayout({ children }: { children: ReactNode }) {
  return (
    <html lang="mn" data-tone="day" data-intro="done" suppressHydrationWarning>
      <head><script dangerouslySetInnerHTML={{ __html: BOOT }} /></head>
      <body>{children}</body>
    </html>
  );
}
