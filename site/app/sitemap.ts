import type { MetadataRoute } from "next";
import { SITE } from "@/lib/site";

export default function sitemap(): MetadataRoute.Sitemap {
  return ["", "/pricing", "/download", "/faq", "/team", "/iphone", "/terms", "/refund", "/privacy"].map(path => ({ url: SITE + path }));
}
