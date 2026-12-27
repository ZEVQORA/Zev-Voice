import Story from "@/components/story/Story";
import Bilingual from "@/components/scenes/Bilingual";
import OwnWords from "@/components/scenes/OwnWords";
import Control from "@/components/scenes/Control";
import Devices from "@/components/scenes/Devices";
import MeetTemuge from "@/components/scenes/MeetTemuge";
import Finale from "@/components/scenes/Finale";

/** One day: sunrise, clouds, night, and the next morning. */
export default function Page() {
  return (
    <main id="main">
      <Story />
      <Bilingual />
      <OwnWords />
      <Devices />
      <Control />
      <MeetTemuge />
      <Finale />
    </main>
  );
}
