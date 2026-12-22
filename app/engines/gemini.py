"""Google Gemini speech-to-text adapter (gemini-transcribe-1, `generateContent`).

Rules:
- Audio goes to Google inline over HTTPS. `generateContent` is used rather than the
  Interactions or Files API so that no stored object is created on the way.
- VERBATIM mode only. SMART mode always applies spoken editing commands ("delete
  the second sentence") and cannot be told not to, so it may change the meaning.
- The key is sent in a header, never in a URL, and is never logged.
- Errors never carry the provider's response body. There is no silent fallback to
  another engine or to fixture output.
"""

from __future__ import annotations

import base64
import io
import logging
import wave

import httpx

from .. import errors
from ..audio import AudioClip
from ..errors import ApiError
from .base import ComponentStatus

log = logging.getLogger("zev.asr")

BASE_URL = "https://generativelanguage.googleapis.com"


def _wav(clip: AudioClip) -> bytes:
    buf = io.BytesIO()
    with wave.open(buf, "wb") as out:
        out.setnchannels(clip.channels)
        out.setsampwidth(2)
        out.setframerate(clip.sample_rate)
        out.writeframes(clip.pcm16)
    return buf.getvalue()


def parse_transcript(body: dict) -> str:
    """Text of a finished response. Raises ValueError unless the model finished normally."""
    candidates = body.get("candidates") or []
    if not candidates:
        raise ValueError("no_candidates")
    reason = candidates[0].get("finishReason")
    if reason != "STOP":  # a cut-off or blocked transcript must not look complete
        raise ValueError(f"finish_{reason}")
    texts = []
    for part in (candidates[0].get("content") or {}).get("parts") or []:
        text = (part.get("audioTranscription") or {}).get("text") or part.get("text") or ""
        if text.strip():
            texts.append(text.strip())
    return " ".join(texts)


class GeminiRecognizer:
    mode = "asr"

    def __init__(self, api_key: str | None, *, model: str = "gemini-transcribe-1",
                 languages: tuple[str, ...] = (), vocabulary: tuple[str, ...] = (),
                 timeout_seconds: float = 20.0, base_url: str = BASE_URL) -> None:
        self.name = model
        self._api_key = api_key
        self._config: dict = {"mode": "VERBATIM", "languageCodes": list(languages)}
        if vocabulary:
            self._config["customVocabulary"] = list(vocabulary)
        self._path = f"/v1beta/models/{model}:generateContent"
        # One client per process: keeps the TLS connection warm between requests.
        self._http = httpx.Client(base_url=base_url, timeout=timeout_seconds,
                                  headers={"x-goog-api-key": api_key} if api_key else {})

    def status(self) -> ComponentStatus:
        if not self._api_key:
            return ComponentStatus(False, "ZEV_GEMINI_API_KEY is not set")
        # Configuration only: probing Google on every /readyz would spend daily quota.
        return ComponentStatus(True, f"{self.name} configured (remote, checked on first request)")

    def transcribe(self, clip: AudioClip) -> str:
        if not self._api_key:
            raise RuntimeError("Gemini API key is not configured")
        payload = {
            "contents": [{"parts": [{"inlineData": {
                "mimeType": "audio/wav", "data": base64.b64encode(_wav(clip)).decode("ascii")}}]}],
            "generationConfig": {"audioTranscriptionConfig": self._config},
        }
        try:
            response = self._http.post(self._path, json=payload)
        except httpx.TimeoutException:
            raise ApiError(504, errors.TIMEOUT, "Speech provider timed out") from None
        except httpx.HTTPError as exc:
            log.error("gemini_unreachable type=%s", type(exc).__name__)
            raise ApiError(503, errors.ENGINE_NOT_READY, "Speech provider is unreachable") from None

        if response.status_code == 429:
            log.warning("gemini_rate_limited")
            raise ApiError(503, errors.BUSY, "Speech provider limit reached, retry later", {"Retry-After": "30"})
        if response.status_code >= 500:
            log.error("gemini_failed status=%d", response.status_code)
            raise ApiError(503, errors.ENGINE_NOT_READY, "Speech provider is unavailable")
        if response.status_code != 200:  # bad key, model or request: ours to fix, not the client's
            log.error("gemini_failed status=%d", response.status_code)
            raise RuntimeError(f"Gemini returned HTTP {response.status_code}")
        return parse_transcript(response.json())
