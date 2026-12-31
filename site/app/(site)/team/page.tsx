import Team from "@/components/team/Team";
import { metadataFor } from "@/lib/meta";

export const metadata = metadataFor("/team");

export default function Page() {
  return <Team />;
}
