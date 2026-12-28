import type { NextConfig } from "next";

const config: NextConfig = {
  reactStrictMode: true,
  poweredByHeader: false,
  devIndicators: false,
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
        { key: "Content-Security-Policy", value: `default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; font-src 'self' data:; connect-src 'self' https://identitytoolkit.googleapis.com https://securetoken.googleapis.com ${process.env.NEXT_PUBLIC_ZEV_API ?? "https://zev-voice-api-lovat.vercel.app"}; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'` },
        { key: "X-Frame-Options", value: "DENY" },
        { key: "X-Content-Type-Options", value: "nosniff" },
        { key: "Permissions-Policy", value: "camera=(), microphone=(), geolocation=(), payment=()" },
      ],
    };
    return [
      safe,
      file("Zev-Voice-0.25-Android.apk", "application/vnd.android.package-archive"),
      file("Zev-Voice-0.14.0-Windows-Setup.exe", "application/vnd.microsoft.portable-executable"),
      file("Zev-Voice-0.14.0-Mac.dmg", "application/x-apple-diskimage"),
      file("Zev-Voice-0.14.0-Linux.deb", "application/vnd.debian.binary-package"),
      file("Zev-Voice-0.14.0-Mac.app.tar.gz", "application/gzip"),
      file("Zev-Voice-0.22-iPhone.ipa", "application/octet-stream"),
    ];
  },
};

export default config;
