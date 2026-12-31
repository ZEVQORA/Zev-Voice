import Docs from "@/components/docs/Docs";
import { metadataFor } from "@/lib/meta";

export const metadata = metadataFor("/docs");

export default function Page() {
  return <Docs />;
}
