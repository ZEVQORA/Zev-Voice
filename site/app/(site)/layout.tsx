import type { ReactNode } from "react";
import { BackendProvider } from "@/lib/backend";
import { LangProvider } from "@/lib/i18n";
import Corners from "@/components/Corners";
import Count from "@/components/Count";
import { Arrive } from "@/components/Go";
import Intro from "@/components/Intro";
import Nav from "@/components/Nav";
import ProgressWave from "@/components/ProgressWave";
import Sky from "@/components/Sky";
import SmoothScroll from "@/components/SmoothScroll";
import TemugeChat from "@/components/TemugeChat";

/** One sky, one navigation and one companion stay in place while the pages change underneath. */
export default function Layout({ children }: { children: ReactNode }) {
  return (
    <LangProvider><BackendProvider>
      <SmoothScroll />
      <Sky />
      <Nav />
      {children}
      <ProgressWave />
      <TemugeChat />
      <Intro />
      <Corners />
      <Arrive />
      <Count />
    </BackendProvider></LangProvider>
  );
}
