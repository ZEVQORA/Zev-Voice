import Legal from "@/components/Legal";
import { metadataFor } from "@/lib/meta";

export const metadata = metadataFor("/terms");

export default function Page() {
  return <Legal page="terms" />;
}
