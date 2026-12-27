import Download from "@/components/download/Download";
import { metadataFor } from "@/lib/meta";

export const metadata = metadataFor("/download");

export default function Page() {
  return <Download />;
}
