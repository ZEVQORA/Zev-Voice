"""What makes the answer quick: getting ready early, and sound sent while the user speaks."""

import math
import struct
from array import array

from fastapi.testclient import TestClient

from app.main import create_app
from tests.conftest import FakeRecognizer, dev_mock_settings, make_wav


class Warmed(FakeRecognizer):
    warmed = 0

    def warm(self):
        self.warmed += 1
        raise RuntimeError("no connection")  # must not reach the user


def test_warm_gets_ready_and_never_fails():
    r = Warmed("Сайн уу")
    c = TestClient(create_app(dev_mock_settings(), recognizer=r))
    reply = c.get("/v1/warm")
    assert reply.status_code == 200 and reply.json()["stream"] is True
    assert r.warmed == 1 and r.calls == 0
    # It has its own limit: getting ready does not use up the requests that carry speech.
    codes = [c.get("/v1/warm").status_code for _ in range(6)]
    assert codes[-1] == 429
    assert c.post("/v1/transcribe", files={"audio": ("a.wav", make_wav(1.0), "audio/wav")}).status_code == 200


def test_sound_sent_while_speaking_has_no_length_in_its_header():
    wav = make_wav(1.5)
    assert wav[36:40] == b"data"
    unknown = struct.pack("<I", 0xFFFFFFFF)
    live = wav[:4] + unknown + wav[8:40] + unknown + wav[44:]
    c = TestClient(create_app(dev_mock_settings(), recognizer=FakeRecognizer("Сайн уу")))

    def parts():
        yield b'--x\r\nContent-Disposition: form-data; name="audio"; filename="s.wav"\r\n\r\n'
        for i in range(0, len(live), 6400):
            yield live[i:i + 6400]
        yield b"\r\n--x--\r\n"

    reply = c.post("/v1/transcribe", content=parts(), headers={"content-type": "multipart/form-data; boundary=x"})
    assert reply.status_code == 200, reply.text
    assert reply.json()["audio"]["duration_seconds"] == 1.5
    # The limit still counts what arrived.
    long = make_wav(31.0)
    long = long[:4] + unknown + long[8:40] + unknown + long[44:]
    reply = c.post("/v1/transcribe", files={"audio": ("a.wav", long, "audio/wav")})
    assert reply.json()["error"]["code"] == "audio_too_long"


def test_silence_is_neither_sent_nor_counted():
    from app.audio import AudioClip, tighten
    rate = 16000
    tone = array("h", (int(9000 * math.sin(i / 6)) for i in range(rate)))  # one second of "speech"
    quiet = lambda s: array("h", [3, -3] * int(rate * s / 2))  # noqa: E731
    clip = lambda *parts: AudioClip(b"".join(p.tobytes() for p in parts), rate, 1, sum(len(p) for p in parts) / rate)  # noqa: E731
    out = tighten(clip(quiet(3), tone, quiet(4), tone, quiet(2)))
    assert 2 + 4 * 0.3 - 0.1 <= out.duration_seconds <= 2 + 4 * 0.3 + 0.1  # both words, 300 ms around each
    assert out.pcm16.count(tone.tobytes()[2000:6000]) == 2
    short_pause = clip(tone, quiet(0.8), tone)
    assert tighten(short_pause).duration_seconds == short_pause.duration_seconds  # sentences stay apart
    noise = clip(quiet(5))
    assert tighten(noise) is noise and tighten(clip(tone[:2000])).duration_seconds == 0.125
