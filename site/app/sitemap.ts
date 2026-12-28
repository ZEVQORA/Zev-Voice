import type { MetadataRoute } from "next";
import { SITE } from "@/lib/site";

export default function sitemap(): MetadataRoute.Sitemap {
  return ["", "/features", "/pricing", "/download", "/test", "/faq", "/team", "/iphone", "/terms", "/refund", "/privacy"].map(path => ({ url: SITE + path }));
}
