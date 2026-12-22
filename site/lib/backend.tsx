"use client";
import { createContext, useContext, useEffect, useState, type ReactNode } from "react";

export type Platform = "android" | "ios";
type Backend = { live: boolean; releases: Partial<Record<Platform, { version: string; url: string }>> };
const OFF: Backend = { live: false, releases: {} };
const C = createContext<Backend>(OFF);

/** Asks once what the backend can do right now. Until it answers, the page is the simulation. */
export function BackendProvider({ children }: { children: ReactNode }) {
  const [v, set] = useState(OFF);
  useEffect(() => {
    const stop = new AbortController();
    const get = (p: string) => fetch(p, { signal: stop.signal }).then((r) => (r.ok ? r.json() : null)).catch(() => null);
    get("/api/voice").then((j) => { if (j?.live === true) set((s) => ({ ...s, live: true })); });
    get("/api/releases").then((j) => { if (j && !stop.signal.aborted) set((s) => ({ ...s, releases: j })); });
    return () => stop.abort();
  }, []);
  return <C.Provider value={v}>{children}</C.Provider>;
}
export const useBackend = () => useContext(C);
