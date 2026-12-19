from __future__ import annotations

import io
import math
import struct
import time
import wave

import pytest
from fastapi.testclient import TestClient

from app.config import Settings
from app.engines.base import ComponentStatus, UnavailableStage
from app.main import create_app


def make_wav(seconds: float = 1.0, rate: int = 16_000, channels: int = 1,
             amplitude: int = 8_000, freq: float = 440.0, sample_width: int = 2) -> bytes:
    """Synthetic tone. No real speech or personal audio is used in tests."""
    frames = int(seconds * rate)
    buf = io.BytesIO()
    with wave.open(buf, "wb") as w:
        w.setnchannels(channels)
        w.setsampwidth(sample_width)
        w.setframerate(rate)
        if sample_width == 2:
            out = bytearray()
            for i in range(frames):
                s = int(amplitude * math.sin(2 * math.pi * freq * i / rate))
                out += struct.pack("<h", s) * channels
            w.writeframes(bytes(out))
        else:
            w.writeframes(b"\x80" * frames * channels * sample_width)
    return buf.getvalue()


def dev_mock_settings(**kw) -> Settings:
    return Settings(env="development", engine="mock", **kw)


def asr_settings(**kw) -> Settings:
    return Settings(env="production", engine="asr", **kw)


class FakeRecognizer:
    """Ready recognizer with controllable output, for ASR-mode tests."""

    name = "fake"
    mode = "asr"

    def __init__(self, text: str = "fake text", delay: float = 0.0, ready: bool = True,
                 raises: Exception | None = None) -> None:
        self.text = text
        self.delay = delay
        self.ready = ready
        self.raises = raises
        self.calls = 0

    def status(self) -> ComponentStatus:
        return ComponentStatus(self.ready, "fake")

    def transcribe(self, clip) -> str:
        self.calls += 1
        if self.delay:
            time.sleep(self.delay)
        if self.raises:
            raise self.raises
        return self.text


def unavailable_stages():
    return (UnavailableStage("polish", "not built"), UnavailableStage("translate", "not built"))


@pytest.fixture
def wav_bytes() -> bytes:
    return make_wav()


@pytest.fixture
def mock_client():
    with TestClient(create_app(dev_mock_settings())) as client:
        yield client


def post_audio(client: TestClient, audio: bytes | None, filename: str = "clip.wav",
               mime: str = "audio/wav", **fields):
    if audio is None:
        # Multipart body with text fields only (no audio part).
        return client.post("/v1/transcribe",
                           headers={"content-type": "multipart/form-data; boundary=xyz"},
                           content=_multipart_text_only(fields, "xyz"))
    return client.post("/v1/transcribe", files={"audio": (filename, audio, mime)}, data=fields)


def _multipart_text_only(data: dict, boundary: str) -> bytes:
    out = b""
    for k, v in data.items():
        out += (f"--{boundary}\r\nContent-Disposition: form-data; name=\"{k}\"\r\n\r\n{v}\r\n").encode()
    out += f"--{boundary}--\r\n".encode()
    return out
