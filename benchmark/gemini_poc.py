"""Real Gemini API measurement on public FLEURS mn_mn test clips. Never uses fixtures.

    python benchmark/gemini_poc.py batch  <dir with test.tsv, test.tar.gz> --clips 12 --mode VERBATIM
    python benchmark/gemini_poc.py live   <dir> --clips 12
    python benchmark/gemini_poc.py server <dir> --clips 3 --url http://127.0.0.1:8000

batch  = app/engines/gemini.py, the same code path as the backend
live   = gemini-transcribe-live-1 over WebSocket, audio sent at speaking speed
server = a running ZEV backend, POST /v1/transcribe

Needs requirements-dev.txt plus: pip install soundfile==0.14.0 numpy==2.5.5 websockets
Key: ZEV_GEMINI_API_KEY. The first 12 clips are the same as in the BuzzASR baseline.
Texts go to a git-ignored CSV; only counts and times go to the JSON file.
FLEURS is public read speech published by Google: it is not spontaneous or mixed
Mongolian-English speech, and Google may have trained on it.
"""

from __future__ import annotations

import argparse
import asyncio
import base64
import csv
import io
import json
import os
import statistics
import sys
import tarfile
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path[:0] = [str(HERE), str(HERE.parent)]

from app.audio import decode_audio  # noqa: E402
from app.engines.gemini import GeminiRecognizer  # noqa: E402
from benchmark import evaluate  # noqa: E402

LIVE_MODEL = "gemini-transcribe-live-1"
LIVE_URL = ("wss://generativelanguage.googleapis.com/ws/"
            "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent")
CHUNK = 3200  # 100 ms of 16 kHz mono PCM16, as Google recommends


def load_clips(root: Path, count: int) -> list[tuple[str, str, bytes]]:
    """First `count` clips in archive order with distinct reference sentences."""
    with (root / "test.tsv").open(encoding="utf-8", newline="") as f:
        refs = {r[1]: r[2] for r in csv.reader(f, delimiter="\t") if len(r) >= 3}
    out, seen = [], set()
    with tarfile.open(root / "test.tar.gz", "r|gz") as tar:
        for member in tar:
            name = Path(member.name).name
            if not member.isfile() or name not in refs or refs[name] in seen:
                continue
            seen.add(refs[name])
            out.append((name, refs[name], tar.extractfile(member).read()))
            if len(out) == count:
                break
    pilot = [m["id"] for m in json.loads((HERE / "manifest.json").read_text())]
    names = [c[0] for c in out]
    assert names[:len(pilot)] == pilot[:len(names)], "clips differ from the BuzzASR baseline"
    return out


def to_pcm(wav: bytes):
    import soundfile  # FLEURS files are float WAV; the backend and the app use PCM16
    samples, rate = soundfile.read(io.BytesIO(wav), dtype="float32")
    buf = io.BytesIO()
    soundfile.write(buf, samples, rate, format="WAV", subtype="PCM_16")
    clip = decode_audio(buf.getvalue(), max_bytes=8 << 20, max_seconds=60)
    assert clip.sample_rate == 16_000 and clip.channels == 1
    return clip


def make_batch(args, key):
    engine = GeminiRecognizer(key, languages=tuple(args.languages), vocabulary=tuple(args.vocabulary))
    engine._config["mode"] = args.mode  # the backend itself only uses VERBATIM

    def run(wav: bytes) -> dict:
        clip = to_pcm(wav)
        start = time.perf_counter()
        text = engine.transcribe(clip)
        return {"text": text, "final_s": time.perf_counter() - start}
    return run


def make_server(args, _key):
    import httpx
    http = httpx.Client(base_url=args.url, timeout=40)

    def run(wav: bytes) -> dict:
        start = time.perf_counter()
        r = http.post("/v1/transcribe", files={"audio": ("clip.wav", to_wav16(wav), "audio/wav")})
        r.raise_for_status()
        return {"text": r.json()["raw_text"], "final_s": time.perf_counter() - start}
    return run


def to_wav16(wav: bytes) -> bytes:
    from app.engines.gemini import _wav
    return _wav(to_pcm(wav))


def make_live(args, key):
    import websockets

    async def session(pcm: bytes) -> dict:
        config = {"mode": args.mode, "languageCodes": args.languages}
        if args.vocabulary:
            config["customVocabulary"] = args.vocabulary
        begin = time.perf_counter()
        async with websockets.connect(LIVE_URL, additional_headers={"x-goog-api-key": key},
                                      max_size=None) as ws:
            await ws.send(json.dumps({"setup": {
                "model": f"models/{LIVE_MODEL}",
                "generationConfig": {"responseModalities": ["TEXT"]},
                "realtimeInputConfig": {"automaticActivityDetection": {"disabled": True}},
                "inputAudioTranscription": config}}))
            assert "setupComplete" in json.loads(await asyncio.wait_for(ws.recv(), 15))
            ready = time.perf_counter()
            ended = asyncio.get_running_loop().create_future()

            async def speak():
                await ws.send(json.dumps({"realtimeInput": {"activityStart": {}}}))
                for i in range(0, len(pcm), CHUNK):
                    due = ready + min(i + CHUNK, len(pcm)) / 32_000  # a chunk exists once it was spoken
                    await asyncio.sleep(max(0.0, due - time.perf_counter()))
                    await ws.send(json.dumps({"realtimeInput": {"audio": {
                        "data": base64.b64encode(pcm[i:i + CHUNK]).decode(), "mimeType": "audio/pcm;rate=16000"}}}))
                await ws.send(json.dumps({"realtimeInput": {"activityEnd": {}}}))
                ended.set_result(time.perf_counter())

            speaker = asyncio.create_task(speak())
            finals, first, interims, last = [], None, 0, None
            try:
                while True:
                    message = json.loads(await asyncio.wait_for(ws.recv(), 45))
                    content = message.get("serverContent") or {}
                    now = time.perf_counter()
                    if (content.get("interimInputTranscription") or {}).get("text"):
                        interims += 1
                        first = first or now
                    text = (content.get("inputTranscription") or {}).get("text")
                    if text:
                        last = now
                        finals = [text] if args.mode == "SMART" else finals + [text]
                    if content.get("turnComplete") or content.get("generationComplete"):
                        if ended.done():
                            break
            finally:
                speaker.cancel()
            end = await ended
            return {"text": "".join(finals).strip(), "final_s": (last or now) - end,
                    "connect_s": ready - begin, "interims": interims,
                    "first_interim_s": first - ready if first else None}

    return lambda wav: asyncio.run(session(to_pcm(wav).pcm16))


def summary(rows: list[dict]) -> dict:
    def stats(key):
        values = sorted(r[key] for r in rows if r.get(key) is not None)
        if not values:
            return None
        return {"median": round(statistics.median(values), 3), "max": round(values[-1], 3),
                "p95": round(values[max(0, -(-95 * len(values) // 100) - 1)], 3), "n": len(values)}
    ok = [r for r in rows if not r["error"]]
    return {"accuracy": evaluate(rows)[rows[0]["engine"]], "failures": len(rows) - len(ok),
            "seconds": {k: stats(k) for k in ("final_s", "first_interim_s", "connect_s") if stats(k)}}


def main() -> None:
    p = argparse.ArgumentParser()
    p.add_argument("kind", choices=("batch", "live", "server"))
    p.add_argument("root", type=Path)
    p.add_argument("--clips", type=int, default=12)
    p.add_argument("--mode", choices=("VERBATIM", "SMART"), default="VERBATIM")
    p.add_argument("--languages", nargs="*", default=[], help="e.g. mn-MN; empty = automatic")
    p.add_argument("--vocabulary", nargs="*", default=[])
    p.add_argument("--pause", type=float, default=2.2, help="seconds between requests (free tier: 30 per minute)")
    p.add_argument("--workers", type=int, default=1, help="parallel sessions; for live only (free tier: 5)")
    p.add_argument("--url", default="http://127.0.0.1:8000")
    p.add_argument("--out", type=Path, default=HERE / "gemini-results")
    args = p.parse_args()

    key = os.environ.get("ZEV_GEMINI_API_KEY", "").strip()
    if not key and args.kind != "server":
        sys.exit("ZEV_GEMINI_API_KEY is not set. Nothing was run and no result was written.")
    run = {"batch": make_batch, "live": make_live, "server": make_server}[args.kind](args, key)
    label = "-".join([args.kind, args.mode.lower(), "+".join(args.languages) or "auto", str(args.clips)])
    args.out.mkdir(exist_ok=True)

    def measure(clip) -> dict:
        name, reference, wav = clip
        row = {"engine": label, "id": name, "attempted": "1", "reference": reference, "prediction": "", "error": ""}
        try:
            result = run(wav)
            row["prediction"] = result.pop("text")
            row.update(result)
        except Exception as exc:  # counted as a failure with empty output, never hidden
            row["error"] = f"{type(exc).__name__}: {exc}"[:200]
        print(name, f"{row.get('final_s', 0):.2f}s", row["error"] or row["prediction"], flush=True)
        time.sleep(args.pause)
        return row

    clips = load_clips(args.root, args.clips)
    rows = [measure(clips[0])]
    if rows[0]["error"]:
        sys.exit("First request failed; stopping. No result was written.")
    with ThreadPoolExecutor(args.workers) as pool:
        rows += pool.map(measure, clips[1:])

    fields = list(dict.fromkeys(k for r in rows for k in r))
    with (args.out / f"{label}.csv").open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=fields)
        writer.writeheader()
        writer.writerows(rows)
    report = {"kind": args.kind, "model": LIVE_MODEL if args.kind == "live" else "gemini-transcribe-1",
              "mode": args.mode, "languages": args.languages or "auto", "vocabulary": len(args.vocabulary),
              "measured_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()), **summary(rows)}
    (args.out / f"{label}.json").write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
