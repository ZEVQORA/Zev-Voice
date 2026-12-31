import type { Metadata } from "next";
import Admin from "@/components/admin/Admin";

export const metadata: Metadata = { title: "Самбар · Zev Voice", robots: { index: false, follow: false }, referrer: "no-referrer" };

export const dynamic = "force-dynamic"; // site/proxy.ts
export default function Page() {
  return <Admin />;
}
