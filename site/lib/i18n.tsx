"use client";
import { createContext, useCallback, useContext, useEffect, useLayoutEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { DICT, type Dict, type Lang } from "./dict";
import { LEGAL, type LegalPage } from "./legal";

type Ctx = { lang: Lang; t: Dict; setLang: (l: Lang) => void };
const C = createContext<Ctx>({ lang: "mn", t: DICT.mn, setLang: () => {} });
export const LANG_KEY = "zev-lang";
const useIso = typeof window === "undefined" ? useEffect : useLayoutEffect;

export function LangProvider({ children, page }: { children: ReactNode; page?: LegalPage }) {
  const [lang, set] = useState<Lang>("mn");
  const timer = useRef(0);

  useIso(() => {
    let saved: string | null = null;
    try { saved = localStorage.getItem(LANG_KEY); } catch {}
    if (saved === "en") set("en");
    document.documentElement.removeAttribute("data-lang-wait");
  }, []);

  useIso(() => {
    const m = page ? { title: `${LEGAL[lang][page].title} · Zev Voice`, desc: LEGAL[lang][page].lead } : DICT[lang].meta;
    document.documentElement.lang = lang;
    document.title = m.title;
    document.querySelectorAll<HTMLMetaElement>('meta[name="description"],meta[property="og:description"]').forEach((e) => (e.content = m.desc));
    document.querySelectorAll<HTMLMetaElement>('meta[property="og:title"]').forEach((e) => (e.content = m.title));
    document.querySelectorAll<HTMLMetaElement>('meta[property="og:locale"]').forEach((m) => (m.content = lang === "mn" ? "mn_MN" : "en_US"));
  }, [lang, page]);

  const setLang = useCallback((l: Lang) => {
    const root = document.documentElement;
    root.setAttribute("data-swapping", "");
    window.clearTimeout(timer.current);
    timer.current = window.setTimeout(() => root.removeAttribute("data-swapping"), 900);
    try { localStorage.setItem(LANG_KEY, l); } catch {}
    set(l);
  }, []);

  const v = useMemo(() => ({ lang, t: DICT[lang], setLang }), [lang, setLang]);
  return <C.Provider value={v}>{children}</C.Provider>;
}
export const useLang = () => useContext(C);
