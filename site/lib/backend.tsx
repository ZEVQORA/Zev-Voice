"use client";
import { androidBeta } from "./android";
import { createContext, useContext, useEffect, useState, type ReactNode } from "react";

export type Platform = "android" | "ios";
type Backend = { releases: Partial<Record<Platform, { version: string; url: string }>> };
const BUNDLED: Backend = { releases: { android: androidBeta } };
const C = createContext<Backend>(BUNDLED);

export function BackendProvider({ children }: { children: ReactNode }) {
  const [v, set] = useState(BUNDLED);
  useEffect(() => {
    const stop = new AbortController();
    fetch("/api/releases", { signal: stop.signal })
      .then(r => r.ok ? r.json() : null)
      .then(releases => { if (releases && !stop.signal.aborted) set({ releases: { ...BUNDLED.releases, ...releases } }); })
      .catch(() => {}); // The bundled APK remains available.
    return () => stop.abort();
  }, []);
  return <C.Provider value={v}>{children}</C.Provider>;
}
export const useBackend = () => useContext(C);
