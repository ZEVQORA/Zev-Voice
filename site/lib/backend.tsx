"use client";
import { createContext, useContext, useEffect, useState, type ReactNode } from "react";

export type Platform = "android" | "ios";
type Backend = { releases: Partial<Record<Platform, { version: string; url: string }>> };
const OFF: Backend = { releases: {} };
const C = createContext<Backend>(OFF);

export function BackendProvider({ children }: { children: ReactNode }) {
  const [v, set] = useState(OFF);
  useEffect(() => {
    const stop = new AbortController();
    fetch("/api/releases", { signal: stop.signal })
      .then(r => r.ok ? r.json() : null)
      .then(releases => { if (releases && !stop.signal.aborted) set({ releases }); })
      .catch(() => {}); // Show the release notice when the store is unavailable.
    return () => stop.abort();
  }, []);
  return <C.Provider value={v}>{children}</C.Provider>;
}
export const useBackend = () => useContext(C);
