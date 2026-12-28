import { notFound } from "next/navigation";
import Docs from "@/components/docs/Docs";
import { isTopic, TOPICS } from "@/lib/docs";
import { metadataFor } from "@/lib/meta";

export const dynamicParams = false;
export const generateStaticParams = () => TOPICS.map((topic) => ({ topic }));
export const generateMetadata = async ({ params }: { params: Promise<{ topic: string }> }) => metadataFor(`/docs/${(await params).topic}`);

export default async function Page({ params }: { params: Promise<{ topic: string }> }) {
  const { topic } = await params;
  if (!isTopic(topic)) notFound();
  return <Docs topic={topic} />;
}
