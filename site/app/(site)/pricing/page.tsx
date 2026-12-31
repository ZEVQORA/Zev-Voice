import Pricing from "@/components/pricing/Pricing";
import { metadataFor } from "@/lib/meta";

export const metadata = metadataFor("/pricing");

export default function Page() {
  return <Pricing />;
}
