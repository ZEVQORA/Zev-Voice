import { LangProvider } from "@/lib/i18n";
import { BackendProvider } from "@/lib/backend";
import Intro from "@/components/Intro";
import Nav from "@/components/Nav";
import ProgressWave from "@/components/ProgressWave";
import Sky from "@/components/Sky";
import SmoothScroll from "@/components/SmoothScroll";
import Story from "@/components/story/Story";
import Bilingual from "@/components/scenes/Bilingual";
import FinalWord from "@/components/scenes/FinalWord";
import Control from "@/components/scenes/Control";
import MeetTemuge from "@/components/scenes/MeetTemuge";
import Devices from "@/components/scenes/Devices";
import Pricing from "@/components/scenes/Pricing";
import Faq from "@/components/scenes/Faq";
import Team from "@/components/scenes/Team";
import Download from "@/components/scenes/Download";
import Sound from "@/components/Sound";
import TemugeChat from "@/components/TemugeChat";

export default function Page() {
  return (
    <LangProvider><BackendProvider>
      <SmoothScroll />
      <Sky />
      <Nav />
      <main id="main">
        <Story />
        <Bilingual />
        <FinalWord />
        <Control />
        <MeetTemuge />
        <Devices />
        <Pricing />
        <Faq />
        <Team />
        <Download />
      </main>
      <ProgressWave />
      <Sound />
      <TemugeChat />
      <Intro />
    </BackendProvider></LangProvider>
  );
}
