import { createHash, randomUUID } from "node:crypto";
import { NextResponse, type NextRequest } from "next/server";
import { BOOT } from "./lib/boot";
import { FIRST_LIGHT } from "./lib/hour";
import { policy } from "./lib/policy";

/**
 * Where people sign in, pay and steer, only our own scripts run: each answer names its scripts anew, so that a script
 * somebody managed to put into the page does nothing. These pages are made for each visit and no cache keeps them.
 */
const ours = [BOOT, FIRST_LIGHT].map((s) => `'sha256-${createHash("sha256").update(s).digest("base64")}'`).join(" ");
const dev = process.env.NODE_ENV === "development" ? " 'unsafe-eval'" : "";

export function proxy(request: NextRequest) {
  const csp = policy(`'nonce-${Buffer.from(randomUUID()).toString("base64")}' ${ours}${dev}`), headers = new Headers(request.headers);
  headers.set("Content-Security-Policy", csp); // Next puts the same name on its own scripts
  const response = NextResponse.next({ request: { headers } });
  response.headers.set("Content-Security-Policy", csp);
  return response;
}
export const config = { matcher: ["/account", "/admin", "/auth", "/auth/:path*"] };
