"use client";
import { useLang } from "@/lib/i18n";
import { CONTACT, TEAM } from "@/lib/team";
import { Head, T } from "../Type";
import Zevqora from "../Zevqora";

export default function Team() {
  const { t, lang } = useLang();
  return (
    <section id="team" className="tm" data-sky="white">
      <div className="tm-copy">
        <Zevqora size={54} />
        <Head lines={[t.team.a, t.team.b]} className="h-l" />
        <T as="p" className="lead">{t.team.p}</T>
        <a className="tm-mail" href={`mailto:${CONTACT}`}>{CONTACT}</a>
      </div>
      <ul className="tm-list">
        {TEAM.map((m) => (
          <li key={m.id}>
            <T as="h3">{m[lang]}</T>
            <T as="p">{t.team.role[m.id]}</T>
            {m.links.length > 0 && <div className="tm-links">{m.links.map(([name, url]) => <a key={name} href={url} target="_blank" rel="noopener" aria-label={`${m[lang]}, ${name}`}>{name}</a>)}</div>}
          </li>
        ))}
      </ul>
    </section>
  );
}
