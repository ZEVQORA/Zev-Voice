import Faq from "@/components/faq/Faq";
import { metadataFor } from "@/lib/meta";

export const metadata = metadataFor("/faq");

export default function Page() {
  return <Faq />;
}
