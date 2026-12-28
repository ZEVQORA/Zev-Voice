import type { MetadataRoute } from "next";
import { TOPICS } from "@/lib/docs";
import { SITE } from "@/lib/site";

export default function sitemap(): MetadataRoute.Sitemap {
  return ["", "/features", "/pricing", "/download", "/test", "/faq", "/docs", ...TOPICS.map((t) => "/docs/" + t), "/team", "/iphone", "/terms", "/refund", "/privacy"].map(path => ({ url: SITE + path }));
}
