"""Makes the apps' sounds from sine waves. Nothing is sampled, so nothing needs a licence.

    python tools/make_sfx.py

The voice sounds follow the mark: three strokes, low, high, middle.
"""
import math
import random
import struct
import wave
from pathlib import Path

RATE = 44100
OUT = Path(__file__).resolve().parents[1] / "shared" / "sfx"


def note(freq: float, at: float, length: float, level: float) -> tuple:
    return freq, at, length, level


def tone(notes: list, total: float) -> list[float]:
    """Soft mallet: a quick rise, a natural fall, a quiet octave and a trace of the fourth partial."""
    out = [0.0] * int(RATE * total)
    for freq, at, length, level in notes:
        first = int(at * RATE)
        for i in range(int(length * RATE)):
            if first + i >= len(out):
                break
            t = i / RATE
            rise, fall = min(1.0, t / 0.004), math.exp(-5.5 * t / length)
            body = math.sin(2 * math.pi * freq * t) + 0.22 * math.sin(4 * math.pi * freq * t) * math.exp(-9 * t / length)
            tick = 0.10 * math.sin(8 * math.pi * freq * t) * math.exp(-30 * t / length)
            out[first + i] += level * rise * fall * (body + tick)
    return out


def tap(freq: float, length: float, level: float) -> list[float]:
    """A short key tap: a falling thump under a breath of noise."""
    rng, out, low = random.Random(7), [], 0.0
    for i in range(int(RATE * length)):
        t = i / RATE
        low += 0.35 * (rng.uniform(-1, 1) - low)
        rise = min(1.0, t / 0.0006)
        out.append(level * rise * (0.8 * math.sin(2 * math.pi * freq * t * (1 - 6 * t)) * math.exp(-t / 0.0045) + 0.5 * low * math.exp(-t / 0.0022)))
    return out


def save(name: str, samples: list[float]) -> None:
    edge = int(RATE * 0.004)
    for i in range(edge):  # no click at the end
        samples[-1 - i] *= i / edge
    assert max(map(abs, samples)) < 1.0, name
    with wave.open(str(OUT / f"{name}.wav"), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(b"".join(struct.pack("<h", round(s * 32767)) for s in samples))


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    save("key", tap(1450, 0.028, 0.42))
    save("key_low", tap(880, 0.034, 0.46))  # space, delete, return
    save("voice_start", tone([note(587.33, 0, .09, .22), note(880.00, .035, .10, .26)], .13))
    save("voice_stop", tone([note(880.00, 0, .12, .24), note(587.33, .06, .16, .22)], .22))
    save("voice_ready", tone([note(587.33, 0, .22, .18), note(1174.66, .07, .26, .20), note(880.00, .14, .34, .20)], .48))
    for f in sorted(OUT.glob("*.wav")):
        print(f.name, f.stat().st_size)
