"use client";
import { motion } from "motion/react";
import type { DeviceId } from "@/lib/devices";
import { Mark } from "../Logo";

/** Small line drawings for the picker. */
export function DeviceIcon({ id }: { id: DeviceId }) {
  return (
    <svg viewBox="0 0 32 32" aria-hidden className="di">
      {id === "android" && <><path d="M5 22.500a11 11 0 0 1 22 0zM8.300 8.200l3 4.700M23.700 8.200l-3 4.700" /><circle cx="11.500" cy="18.300" r="1.200" /><circle cx="20.500" cy="18.300" r="1.200" /></>}
      {id === "ios" && <><rect x="8.500" y="3.500" width="15" height="25" rx="4" /><path d="M14 7h4" /></>}
      {id === "windows" && <><rect x="4.500" y="4.500" width="10" height="10" rx="1.500" /><rect x="17.500" y="4.500" width="10" height="10" rx="1.500" /><rect x="4.500" y="17.500" width="10" height="10" rx="1.500" /><rect x="17.500" y="17.500" width="10" height="10" rx="1.500" /></>}
      {id === "mac" && <><rect x="6" y="6.500" width="20" height="14" rx="2.500" /><path d="M3 25h26" /></>}
      {id === "linux" && <><rect x="3.500" y="5.500" width="25" height="21" rx="4" /><path d="M9 12.500l4 3.500-4 3.500M16 20h6" /></>}
    </svg>
  );
}

// One body, in ems, that becomes whichever device is chosen.
const BODY: Record<DeviceId, { width: string; height: string; borderRadius: string }> = {
  android: { width: "6.4em", height: "12.4em", borderRadius: "1.25em" },
  ios: { width: "6.3em", height: "12.8em", borderRadius: "1.75em" },
  windows: { width: "13.6em", height: "8.7em", borderRadius: "0.8em" },
  mac: { width: "13em", height: "8.4em", borderRadius: "0.95em" },
  linux: { width: "13em", height: "8.7em", borderRadius: "0.8em" },
};
const spring = { type: "spring", stiffness: 210, damping: 24 } as const;

/** What Temuge holds: the visitor's own device, listening. */
export default function DeviceArt({ id }: { id: DeviceId }) {
  return (
    <div className="da" data-id={id}>
      <motion.div className="da-body" initial={false} animate={BODY[id]} transition={spring}>
        <span className="da-cam" />
        <span className="da-screen"><Mark /><span className="da-wave">{[0.5, 0.9, 0.62, 1, 0.45, 0.8, 0.36].map((h, i) => <i key={i} style={{ height: `${h * 100}%`, animationDelay: `${-i * 0.23}s` }} />)}</span></span>
      </motion.div>
      <span className="da-foot" />
    </div>
  );
}
