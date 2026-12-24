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
    return [
      file("Zev-Voice-0.7-beta.apk", "application/vnd.android.package-archive"),
      file("Zev-Voice-0.1.0-Windows-Setup.exe", "application/vnd.microsoft.portable-executable"),
      file("Zev-Voice-0.1.0-Linux.deb", "application/vnd.debian.binary-package"),
    ];
  },
};

export default config;
