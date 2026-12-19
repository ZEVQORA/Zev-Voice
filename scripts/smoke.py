"""Real-HTTP smoke test against a running server (stdlib only).

    python scripts/smoke.py --base http://127.0.0.1:8000 [--wav path.wav]

Without --wav it sends a synthetic 1 s 440 Hz tone (no speech, no personal
audio). Prints status and JSON for /healthz, /readyz and /v1/transcribe.
"""

from __future__ import annotations

import argparse
import io
import json
import math
import struct
import urllib.error
import urllib.request
import uuid
import wave


def synthetic_wav(seconds: float = 1.0, rate: int = 16_000) -> bytes:
    buf = io.BytesIO()
    with wave.open(buf, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(rate)
        w.writeframes(b"".join(
            struct.pack("<h", int(8000 * math.sin(2 * math.pi * 440 * i / rate)))
            for i in range(int(seconds * rate))
        ))
    return buf.getvalue()


def multipart(fields: dict[str, str], audio: bytes) -> tuple[bytes, str]:
    boundary = uuid.uuid4().hex
    out = io.BytesIO()
    for k, v in fields.items():
        out.write(f"--{boundary}\r\nContent-Disposition: form-data; name=\"{k}\"\r\n\r\n{v}\r\n".encode())
    out.write(f"--{boundary}\r\nContent-Disposition: form-data; name=\"audio\"; filename=\"clip.wav\"\r\n"
              f"Content-Type: audio/wav\r\n\r\n".encode())
    out.write(audio)
    out.write(f"\r\n--{boundary}--\r\n".encode())
    return out.getvalue(), f"multipart/form-data; boundary={boundary}"


def call(req: urllib.request.Request) -> tuple[int, dict]:
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            return r.status, json.loads(r.read())
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read())


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default="http://127.0.0.1:8000")
    ap.add_argument("--wav")
    ap.add_argument("--output-language", default="mn")
    ap.add_argument("--style", default="raw")
    args = ap.parse_args()

    for path in ("/healthz", "/readyz"):
        status, body = call(urllib.request.Request(args.base + path))
        print(f"GET {path} -> {status}\n{json.dumps(body, ensure_ascii=False, indent=2)}")

    audio = open(args.wav, "rb").read() if args.wav else synthetic_wav()
    body, ctype = multipart({"output_language": args.output_language, "style": args.style}, audio)
    req = urllib.request.Request(args.base + "/v1/transcribe", data=body, method="POST",
                                 headers={"Content-Type": ctype})
    status, resp = call(req)
    print(f"POST /v1/transcribe -> {status}\n{json.dumps(resp, ensure_ascii=False, indent=2)}")


if __name__ == "__main__":
    main()
