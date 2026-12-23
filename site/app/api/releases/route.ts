import { androidBeta } from "@/lib/android";
const platforms = ["android", "ios"] as const;
type Platform = typeof platforms[number];
type Release = { version: string; url: string };

async function current(project: string, platform: Platform, hosts: Set<string>): Promise<Release | undefined> {
  const name = `projects/${project}/databases/(default)/documents/app_releases/${platform}`;
  try {
    // Public metadata only. Firestore rules control access without privileged keys.
    const response = await fetch(`https://firestore.googleapis.com/v1/${name}`, {
      redirect: "error", cache: "no-store", signal: AbortSignal.timeout(4000)
    });
    if (!response.ok) {
      if (response.status !== 404) console.warn("Release read failed", platform, response.status);
      return;
    }
    const doc = await response.json();
    const f = doc?.fields;
    if (doc?.name !== name || f?.state?.stringValue !== "published") return;
    const when = Date.parse(f.published_at?.timestampValue);
    const version = f.version?.stringValue;
    const url = f.url?.stringValue;
    if (!Number.isFinite(when) || when > Date.now()) return;
    if (typeof version !== "string" || version.length > 48 || !/^\d+(?:\.\d+){1,3}$/.test(version)) return;
    if (typeof url !== "string" || url.length > 2048) return;
    const u = new URL(url);
    if (u.protocol !== "https:" || u.username || u.password || u.port || !hosts.has(u.hostname)) return;
    return { version, url: u.href };
  } catch {
    console.warn("Invalid or unavailable release", platform);
  }
}

export async function GET() {
  const project = process.env.ZEV_FIREBASE_PROJECT_ID?.trim();
  const hosts = new Set((process.env.ZEV_DOWNLOAD_HOSTS ?? "").toLowerCase().split(",").map(s => s.trim()).filter(Boolean));
  const releases: Partial<Record<Platform, Release>> = { android: androidBeta };
  if (project && /^[a-z][a-z0-9-]{4,28}[a-z0-9]$/.test(project) && hosts.size) {
    await Promise.all(platforms.map(async platform => {
      const release = await current(project, platform, hosts);
      if (release) releases[platform] = release;
    }));
  }
  return Response.json(releases, { headers: { "Cache-Control": "public, max-age=0, s-maxage=60" } });
}
