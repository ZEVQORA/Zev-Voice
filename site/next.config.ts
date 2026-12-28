import type { NextConfig } from "next";
import { policy } from "./lib/policy";
import { OLD, SITE } from "./lib/site";

const config: NextConfig = {
  reactStrictMode: true,
  poweredByHeader: false,
  devIndicators: false,
  // Who comes to the old address is sent here. What installed apps, sent emails and pages still open ask for stays there too.
  async redirects() {
    return [{ source: "/:path((?!(?:api|updates|downloads|email|_next)/).*)", has: [{ type: "host", value: new URL(OLD).host }], destination: SITE + "/:path", permanent: true }];
  },
  async headers() {
    const file = (name: string, type: string) => ({
      source: `/downloads/${name}`,
      headers: [
        { key: "Content-Type", value: type },
        { key: "Content-Disposition", value: `attachment; filename="${name}"` },
        { key: "X-Content-Type-Options", value: "nosniff" },
      ],
    });
    // No other site may show ours inside itself (someone could hide a button over the password page), and pages
    // talk only to us, to our server and to Google's sign-in.
    const safe = {
      source: "/:path*",
      headers: [
        { key: "Content-Security-Policy", value: policy("'unsafe-inline'") },
        { key: "X-Frame-Options", value: "DENY" },
        { key: "X-Content-Type-Options", value: "nosniff" },
        { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
        { key: "Cross-Origin-Opener-Policy", value: "same-origin" },
        { key: "Permissions-Policy", value: "camera=(), microphone=(), geolocation=(), payment=()" },
      ],
    };
    return [
      safe,
      file("Zev-Voice-0.27-Android.apk", "application/vnd.android.package-archive"),
      file("Zev-Voice-0.15.0-Windows-Setup.exe", "application/vnd.microsoft.portable-executable"),
      file("Zev-Voice-0.15.0-Mac.dmg", "application/x-apple-diskimage"),
      file("Zev-Voice-0.15.0-Linux.deb", "application/vnd.debian.binary-package"),
      file("Zev-Voice-0.15.0-Mac.app.tar.gz", "application/gzip"),
      file("Zev-Voice-0.25-iPhone.ipa", "application/octet-stream"),
    ];
  },
};

export default config;
