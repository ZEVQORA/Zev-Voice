/** Microphone to 16 kHz mono PCM16 WAV, the format the Zev Voice backend asks for. */
const RATE = 16_000;
export const MAX_SECONDS = 28;

export type Recording = { stop: () => Promise<Blob>; cancel: () => void };

export async function record(): Promise<Recording> {
  if (!navigator.mediaDevices?.getUserMedia || typeof MediaRecorder === "undefined") throw new Error("mic_unsupported");
  const stream = await navigator.mediaDevices.getUserMedia({ audio: { channelCount: 1, echoCancellation: true, noiseSuppression: true } });
  const off = () => stream.getTracks().forEach((t) => t.stop());
  try {
    const rec = new MediaRecorder(stream), parts: Blob[] = [];
    rec.ondataavailable = (e) => { if (e.data.size) parts.push(e.data); };
    const ended = new Promise<void>((r) => { rec.onstop = () => { off(); r(); }; });
    rec.start();
    const halt = () => { if (rec.state !== "inactive") rec.stop(); off(); };
    return { cancel: halt, stop: async () => { halt(); await ended; return toWav(new Blob(parts, { type: rec.mimeType })); } };
  } catch (e) { off(); throw e; }
}

async function toWav(src: Blob) {
  // decodeAudioData resamples to the context's own rate.
  const buf = await new OfflineAudioContext(1, 1, RATE).decodeAudioData(await src.arrayBuffer());
  const n = Math.min(buf.length, RATE * 30 - 1), chans = Array.from({ length: buf.numberOfChannels }, (_, c) => buf.getChannelData(c));
  const v = new DataView(new ArrayBuffer(44 + n * 2));
  const str = (o: number, s: string) => { for (let i = 0; i < s.length; i++) v.setUint8(o + i, s.charCodeAt(i)); };
  str(0, "RIFF"); v.setUint32(4, 36 + n * 2, true); str(8, "WAVEfmt "); v.setUint32(16, 16, true);
  v.setUint16(20, 1, true); v.setUint16(22, 1, true); v.setUint32(24, RATE, true); v.setUint32(28, RATE * 2, true);
  v.setUint16(32, 2, true); v.setUint16(34, 16, true); str(36, "data"); v.setUint32(40, n * 2, true);
  for (let i = 0; i < n; i++) {
    let s = 0; for (const c of chans) s += c[i]; s = Math.max(-1, Math.min(1, s / chans.length));
    v.setInt16(44 + i * 2, s < 0 ? s * 0x8000 : s * 0x7fff, true);
  }
  return new Blob([v.buffer], { type: "audio/wav" });
}

export async function transcribe(wav: Blob, signal: AbortSignal): Promise<string> {
  const r = await fetch("/api/voice", { method: "POST", headers: { "Content-Type": "audio/wav" }, body: wav, signal });
  const j = await r.json().catch(() => null);
  if (!r.ok || typeof j?.text !== "string") throw new Error(j?.error ?? "engine_error");
  return j.text;
}
