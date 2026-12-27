import Legal from "@/components/Legal";
import { metadataFor } from "@/lib/meta";

export const metadata = metadataFor("/refund");

export default function Page() {
  return <Legal page="refund" />;
}
