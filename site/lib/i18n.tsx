"use client";
import { usePathname } from "next/navigation";
import { createContext, useCallback, useContext, useEffect, useLayoutEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { DICT, type Dict, type Lang } from "./dict";
import { pageMeta } from "./meta";

type Ctx = { lang: Lang; t: Dict; setLang: (l: Lang) => void };
const C = createContext<Ctx>({ lang: "mn", t: DICT.mn, setLang: () => {} });
export const LANG_KEY = "zev-lang";
const useIso = typeof window === "undefined" ? useEffect : useLayoutEffect;

export function LangProvider({ children }: { children: ReactNode }) {
  const [lang, set] = useState<Lang>("mn");
  const timer = useRef(0);
  const path = usePathname();

  useIso(() => {
    let saved: string | null = null;
    try { saved = localStorage.getItem(LANG_KEY); } catch {}
    if (saved === "en") set("en");
    document.documentElement.removeAttribute("data-lang-wait");
  }, []);

  useIso(() => {
    document.documentElement.lang = lang;
    const m = pageMeta(lang, path);
    if (!m) return;
    const put = () => {
      if (document.title !== m.title) document.title = m.title;
      const each = (q: string, v: string) => document.querySelectorAll<HTMLMetaElement>(q).forEach((e) => { if (e.content !== v) e.content = v; });
      each('meta[name="description"],meta[property="og:description"]', m.description);
      each('meta[property="og:title"]', m.title);
      each('meta[property="og:locale"]', lang === "mn" ? "mn_MN" : "en_US");
    };
    put();
    // The pages are written in Mongolian first: when Next puts a new page's head in, say it again in this language.
    const mo = new MutationObserver(put);
    mo.observe(document.head, { childList: true, subtree: true, characterData: true });
    return () => mo.disconnect();
  }, [lang, path]);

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
