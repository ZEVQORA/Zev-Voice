"use client";
import { useBackend } from "@/lib/backend";
import { useLang } from "@/lib/i18n";
import { fill } from "@/lib/price";
import Accordion from "../Accordion";
import Footer from "../Footer";
import { Head, T } from "../Type";

/** Every question in one place, opened from the menu. The story on the first page is not interrupted by them. */
export default function Faq() {
  const { t } = useLang(), q = t.faq.q;
  const { releases } = useBackend();
  const when = [q.when[0], releases.android || releases.ios ? t.faq.getNow : q.when[1]] as const;
  return (
    <main id="main" className="fp">
      <section className="fq" data-sky="white">
        <div className="fq-side">
          <Head as="h1" lines={[t.faq.h]} className="h-m" />
          <p>
            <T>{t.faq.more}</T>{" "}
            <button type="button" className="tl" onClick={() => dispatchEvent(new Event("temuge:open"))}><T>{t.faq.temuge}</T></button>
          </p>
        </div>
        <div className="fq-groups">
          <div><T as="h2">{t.faq.about}</T><Accordion items={[q.what, q.mix, q.send, q.mic, q.voice, q.iphone, when]} /></div>
          <div id="money"><T as="h2">{t.faq.money}</T><Accordion items={[[q.cost[0], fill(q.cost[1], t)], q.used, q.pause, q.split, q.buy]} /></div>
        </div>
      </section>
      <Footer on="sky" />
    </main>
  );
}
