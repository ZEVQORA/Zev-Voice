"""Convert a WAV (PCM 16/24/32-bit or IEEE float 32/64) to mono 16 kHz PCM16.

    python scripts/to_pcm16_wav.py INPUT.wav OUTPUT.wav

Public FLEURS clips are float32 WAV, which /v1/transcribe does not accept;
convert them with this first. Needs numpy + scipy (requirements-asr.lock).
Writes only the output path you give; keep audio out of Git.
"""

from __future__ import annotations

import struct
import sys
import wave
from math import gcd

import numpy as np
from scipy.signal import resample_poly

TARGET_SR = 16_000


def read_any_wav(path: str) -> tuple[np.ndarray, int]:
    data = open(path, "rb").read()
    if data[:4] != b"RIFF" or data[8:12] != b"WAVE":
        raise ValueError("not a RIFF/WAVE file")
    pos, fmt, payload = 12, None, None
    while pos + 8 <= len(data):
        cid, size = data[pos:pos + 4], struct.unpack("<I", data[pos + 4:pos + 8])[0]
        body = data[pos + 8:pos + 8 + size]
        if cid == b"fmt ":
            tag, ch, sr, _, _, bits = struct.unpack("<HHIIHH", body[:16])
            if tag == 0xFFFE and len(body) >= 26:  # WAVE_FORMAT_EXTENSIBLE
                tag = struct.unpack("<H", body[24:26])[0]
            fmt = (tag, ch, sr, bits)
        elif cid == b"data":
            payload = body
        pos += 8 + size + (size & 1)
    if fmt is None or payload is None:
        raise ValueError("missing fmt or data chunk")
    tag, ch, sr, bits = fmt
    if tag == 3 and bits in (32, 64):
        x = np.frombuffer(payload[: len(payload) // (bits // 8) * (bits // 8)],
                          dtype="<f4" if bits == 32 else "<f8").astype(np.float64)
    elif tag == 1 and bits == 16:
        x = np.frombuffer(payload[: len(payload) // 2 * 2], dtype="<i2") / 32768.0
    elif tag == 1 and bits == 32:
        x = np.frombuffer(payload[: len(payload) // 4 * 4], dtype="<i4") / 2147483648.0
    elif tag == 1 and bits == 24:
        b = np.frombuffer(payload[: len(payload) // 3 * 3], dtype=np.uint8).reshape(-1, 3)
        i = (b[:, 0].astype(np.int32) | (b[:, 1].astype(np.int32) << 8) | (b[:, 2].astype(np.int32) << 16))
        x = np.where(i >= 1 << 23, i - (1 << 24), i) / float(1 << 23)
    else:
        raise ValueError(f"unsupported WAV format tag={tag} bits={bits}")
    if ch > 1:
        x = x[: len(x) // ch * ch].reshape(-1, ch).mean(axis=1)
    return x, sr


def to_mono16k(x: np.ndarray, sr: int) -> np.ndarray:
    if sr != TARGET_SR:
        g = gcd(TARGET_SR, sr)
        x = resample_poly(x, TARGET_SR // g, sr // g)
    return x


def write_pcm16(path: str, x: np.ndarray) -> None:
    pcm = np.clip(np.round(x * 32767.0), -32768, 32767).astype("<i2")
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(TARGET_SR)
        w.writeframes(pcm.tobytes())


def main() -> None:
    if len(sys.argv) != 3:
        raise SystemExit(__doc__)
    x, sr = read_any_wav(sys.argv[1])
    y = to_mono16k(x, sr)
    write_pcm16(sys.argv[2], y)
    print(f"in: {sr} Hz, {len(x) / sr:.3f} s -> out: {TARGET_SR} Hz mono PCM16, {len(y) / TARGET_SR:.3f} s")


if __name__ == "__main__":
    main()
