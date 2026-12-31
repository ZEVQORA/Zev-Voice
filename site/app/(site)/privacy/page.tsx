import Legal from "@/components/Legal";
import { metadataFor } from "@/lib/meta";

export const metadata = metadataFor("/privacy");

export default function Page() {
  return <Legal page="privacy" />;
}
