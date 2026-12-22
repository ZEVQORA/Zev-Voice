import { NextResponse, type NextRequest } from "next/server";

// Bridge to the Zev Voice backend (docs/api-contract.md). Off unless ZEV_API_BASE_URL is set.
// Audio and text pass through memory only: nothing here stores or logs them.
export const dynamic = "force-dynamic";
export const maxDuration = 40;

const MAX_BYTES = 1_000_000; // 30 s of 16 kHz mono PCM16 is 960 KB
const base = () => process.env.ZEV_API_BASE_URL?.trim().replace(/\/+$/, "") || null;
const reply = (body: object, status = 200) => NextResponse.json(body, { status, headers: { "Cache-Control": "no-store" } });
const fail = (code: string, status: number) => reply({ error: code }, status);

export async function GET() {
  const b = base();
  if (!b) return reply({ live: false });
  try {
    const r = await fetch(`${b}/readyz`, { cache: "no-store", signal: AbortSignal.timeout(3000) });
    // Mock mode returns fixed text, so it never counts as live.
    return reply({ live: r.ok && (await r.json()).mode === "asr" });
  } catch { return reply({ live: false }); }
}

function sameOrigin(req: NextRequest) {
  const site = req.headers.get("sec-fetch-site");
  if (site) return site === "same-origin";
  try { return new URL(req.headers.get("origin")!).host === (req.headers.get("x-forwarded-host") ?? req.headers.get("host")); } catch { return false; }
}

export async function POST(req: NextRequest) {
  const b = base();
  if (!b) return fail("engine_not_ready", 503);
  if (!sameOrigin(req)) return fail("invalid_request", 403);
  if (Number(req.headers.get("content-length") ?? NaN) > MAX_BYTES) return fail("audio_too_large", 413);
  const audio = await req.arrayBuffer();
  if (!audio.byteLength) return fail("audio_empty", 422);
  if (audio.byteLength > MAX_BYTES) return fail("audio_too_large", 413);

  const form = new FormData();
  form.set("audio", new Blob([audio], { type: "audio/wav" }), "clip.wav");
  form.set("output_language", "mn");
  form.set("style", "raw");
  try {
    const r = await fetch(`${b}/v1/transcribe`, { method: "POST", body: form, cache: "no-store", signal: AbortSignal.any([req.signal, AbortSignal.timeout(32_000)]) });
    const j = await r.json();
    if (!r.ok) return fail(typeof j?.error?.code === "string" ? j.error.code : "engine_error", r.status);
    if (j.mode !== "asr") return fail("engine_not_ready", 503);
    const text = String(j.final_text ?? j.raw_text ?? "").trim();
    return text ? reply({ text }) : fail("no_speech_recognized", 422);
  } catch (e) {
    return e instanceof Error && e.name === "TimeoutError" ? fail("timeout", 504) : fail("engine_not_ready", 503);
  }
}
