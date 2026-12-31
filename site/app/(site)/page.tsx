import Story from "@/components/story/Story";
import Bilingual from "@/components/scenes/Bilingual";
import OwnWords from "@/components/scenes/OwnWords";
import Control from "@/components/scenes/Control";
import Devices from "@/components/scenes/Devices";
import MeetTemuge from "@/components/scenes/MeetTemuge";
import Finale from "@/components/scenes/Finale";
import { pageMeta } from "@/lib/meta";
import { SITE } from "@/lib/site";

/** The same facts as on the page, in the form search engines read (schema.org). */
const FACTS = JSON.stringify({
  "@context": "https://schema.org",
  "@graph": [
    { "@type": "Organization", "@id": SITE + "/#zevqora", name: "ZEVQORA", url: SITE + "/team", logo: SITE + "/apple-icon.png" },
    { "@type": "WebSite", name: "Zev Voice", alternateName: ["ZevVoice", "Зэв Войс", "Zev", "zev-voice.xyz"], url: SITE + "/", inLanguage: ["mn", "en"], publisher: { "@id": SITE + "/#zevqora" } },
    { "@type": "SoftwareApplication", name: "Zev Voice", description: pageMeta("mn", "/")!.description, url: SITE + "/", image: SITE + "/opengraph-image.jpg", applicationCategory: "UtilitiesApplication", operatingSystem: "Android, iOS, Windows, macOS, Linux", downloadUrl: SITE + "/download", offers: { "@type": "Offer", price: "0", priceCurrency: "MNT" }, publisher: { "@id": SITE + "/#zevqora" } },
  ],
}).replace(/</g, "\\u003c");

export const metadata = { alternates: { canonical: "/" } };

/** One day: sunrise, clouds, night, and the next morning. */
export default function Page() {
  return (
    <>
      <script type="application/ld+json" dangerouslySetInnerHTML={{ __html: FACTS }} />
      <main id="main">
        <Story />
        <Bilingual />
        <OwnWords />
        <Devices />
        <Control />
        <MeetTemuge />
        <Finale />
      </main>
    </>
  );
}
