import Anthropic from "@anthropic-ai/sdk";
import { TEMUGE } from "@/lib/temuge";

/**
 * Temuge's answers. Claude Haiku 5.5 through Vercel's AI Gateway, which knows this project by its own short-lived
 * token, so there is no key to store. The page works without it: any refusal here makes the chat use its own answers
 * (204 when the AI cannot be reached, so that a visitor's browser does not report an error).
 * Nothing a visitor writes is logged or stored.
 */
export const runtime = "nodejs";
export const maxDuration = 20;

const MODEL = "anthropic/claude-haiku-5.5"; // $0.10 in, $0.50 out per million tokens: about $0.0003 an answer
const TURNS = 7, QUESTION = 400, ANSWER = 900;
const MINUTE = 6, DAY = 40, EVERYBODY = 1500; // answers per address, and per day for one server instance
const no = (status: number) => new Response(null, { status, headers: { "Cache-Control": "no-store" } });

const seen = new Map<string, number[]>();
let today = 0, spent = 0, sleepUntil = 0;
function allowed(who: string, now: number) {
  const day = Math.floor(now / 864e5);
  if (day !== today) { today = day; spent = 0; seen.clear(); }
  if (spent >= EVERYBODY) return false;
  if (seen.size > 5000) seen.clear();
  const times = seen.get(who) ?? [];
  if (times.length >= DAY || times.filter(t => now - t < 6e4).length >= MINUTE) return false;
  seen.set(who, [...times, now]);
  spent++;
  return true;
}

type Turn = { role: "user" | "assistant"; content: string };
/** Questions and answers in turn, ending with a question. Anything else is not from our chat. */
function read(body: unknown): Turn[] | null {
  const turns = (body as { turns?: unknown })?.turns;
  if (!Array.isArray(turns) || !turns.length || turns.length > TURNS || turns.length % 2 === 0) return null;
  const out: Turn[] = [];
  for (const [i, t] of turns.entries()) {
    const text = typeof t === "string" ? t.trim() : "";
    if (!text || text.length > (i % 2 ? ANSWER : QUESTION)) return null;
    out.push({ role: i % 2 ? "assistant" : "user", content: text });
  }
  return out;
}

export async function POST(request: Request) {
  const origin = request.headers.get("origin");
  let own = false;
  try { own = !!origin && new URL(origin).host === request.headers.get("host"); } catch {}
  if (!own) return no(403); // only our own page
  const token = process.env.AI_GATEWAY_API_KEY || request.headers.get("x-vercel-oidc-token");
  if (!token || Date.now() < sleepUntil) return no(204);
  const raw = await request.text();
  if (raw.length > 12_000) return no(413);
  let turns: Turn[] | null = null;
  try { turns = read(JSON.parse(raw)); } catch {}
  if (!turns) return no(400);
  // Vercel sets this header itself; a visitor cannot forge it.
  if (!allowed(request.headers.get("x-vercel-forwarded-for") ?? "local", Date.now())) return no(429);

  const client = new Anthropic({
    apiKey: null, authToken: token, maxRetries: 0, timeout: 15_000,
    baseURL: process.env.AI_GATEWAY_URL || "https://ai-gateway.vercel.sh",
  });
  try {
    const stream = await client.messages.create({
      model: MODEL, max_tokens: 400, thinking: { type: "disabled" }, system: TEMUGE, messages: turns, stream: true,
    }, { signal: request.signal });
    const encoder = new TextEncoder();
    return new Response(new ReadableStream({
      async start(out) {
        try {
          for await (const event of stream) {
            if (event.type === "content_block_delta" && event.delta.type === "text_delta") out.enqueue(encoder.encode(event.delta.text));
            // A refused or cut answer must not look finished.
            if (event.type === "message_delta" && event.delta.stop_reason && event.delta.stop_reason !== "end_turn") throw new Error("unfinished");
          }
          out.close();
        } catch (e) { out.error(e); }
      },
      cancel() { stream.controller.abort(); },
    }), { headers: { "Content-Type": "text/plain; charset=utf-8", "Cache-Control": "no-store", "X-Content-Type-Options": "nosniff" } });
  } catch (e) {
    const status = e instanceof Anthropic.APIError ? e.status : undefined;
    console.warn("Temuge AI unavailable", status ?? "network");
    // No credit or no access: do not make every visitor wait for the same refusal.
    if (status === 401 || status === 402 || status === 403) sleepUntil = Date.now() + 10 * 6e4;
    return no(204);
  }
}
