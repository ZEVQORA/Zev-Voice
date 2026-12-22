import { NextResponse } from "next/server";

// Reads the newest published row per platform from public.app_releases (see /supabase/README.md).
// Anything missing, failing or untrusted is left out, and the page keeps saying "Coming soon".
export const dynamic = "force-dynamic";

const PLATFORMS = ["android", "ios"] as const;
type Row = { version?: unknown; url?: unknown };

/** Only a publishable (or legacy anon) key belongs here. Elevated keys are refused. */
function isPublicKey(key: string) {
  if (key.startsWith("sb_publishable_")) return true;
  try { return JSON.parse(Buffer.from(key.split(".")[1], "base64url").toString()).role === "anon"; } catch { return false; }
}

function trusted(url: unknown, hosts: string[]): url is string {
  if (typeof url !== "string") return false;
  try {
    const u = new URL(url);
    return u.protocol === "https:" && !u.username && !u.password && !u.port && hosts.includes(u.hostname.toLowerCase());
  } catch { return false; }
}

export async function GET() {
  const base = process.env.ZEV_SUPABASE_URL?.trim(), key = process.env.ZEV_SUPABASE_PUBLISHABLE_KEY?.trim();
  const hosts = (process.env.ZEV_DOWNLOAD_HOSTS ?? "").split(",").map((h) => h.trim().toLowerCase()).filter(Boolean);
  const out: Partial<Record<(typeof PLATFORMS)[number], { version: string; url: string }>> = {};
  if (base && key && hosts.length && isPublicKey(key)) {
    await Promise.all(PLATFORMS.map(async (platform) => {
      try {
        const q = new URL("/rest/v1/app_releases", base);
        q.search = new URLSearchParams({ select: "platform,version,url,published_at", platform: `eq.${platform}`, state: "eq.published", order: "published_at.desc,version.desc", limit: "1" }).toString();
        const r = await fetch(q, { headers: { apikey: key }, signal: AbortSignal.timeout(4000), next: { revalidate: 60 } });
        if (!r.ok) throw new Error(`status ${r.status}`);
        const row = ((await r.json()) as Row[])[0];
        if (row && typeof row.version === "string" && trusted(row.url, hosts)) out[platform] = { version: row.version, url: row.url };
      } catch (e) { console.warn(`releases: ${platform} unavailable (${e instanceof Error ? e.message : "error"})`); }
    }));
  }
  return NextResponse.json(out, { headers: { "Cache-Control": "no-store" } });
}
