import Features from "@/components/features/Features";
import { metadataFor } from "@/lib/meta";

export const metadata = metadataFor("/features");

export default function Page() {
  return <Features />;
}
