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
import time
import wave

import httpx

from .. import errors, loanwords, telemetry
from ..audio import AudioClip
from ..errors import ApiError
from ..net import OPEN
from .base import FOREIGN_LETTER, ComponentStatus

log = logging.getLogger("zev.asr")

BASE_URL = "https://generativelanguage.googleapis.com"
SPARE = "gemini-3.5-transcribe"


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
    return loanwords.own_letters(" ".join(texts))


class GeminiRecognizer:
    mode = "asr"
    takes_words = True

    def __init__(self, api_key: str | None, *, model: str = "gemini-transcribe-1",
                 languages: tuple[str, ...] = (), vocabulary: tuple[str, ...] = (),
                 timeout_seconds: float = 20.0, base_url: str = BASE_URL) -> None:
        self.name = model
        self._api_key = api_key
        self._config: dict = {"mode": "VERBATIM", "languageCodes": list(languages)}
        if vocabulary:
            self._config["customVocabulary"] = list(vocabulary)[:loanwords.MAX_WORDS]
        # One client per process: keeps the TLS connection warm between requests.
        self._http = httpx.Client(base_url=base_url, timeout=timeout_seconds, limits=OPEN,
                                  headers={"x-goog-api-key": api_key} if api_key else {})

    def status(self) -> ComponentStatus:
        if not self._api_key:
            return ComponentStatus(False, "ZEV_GEMINI_API_KEY is not set")
        # Configuration only: probing Google on every /readyz would spend daily quota.
        return ComponentStatus(True, f"{self.name} configured (remote, checked on first request)")

    def warm(self) -> None:
        """Opens the connection to Google by reading the model's description. Uses no quota for speech."""
        if self._api_key:
            self._http.get(f"/v1beta/models/{self.name}")

    def transcribe(self, clip: AudioClip, words: tuple[str, ...] = ()) -> str:
        """About 4% of FLEURS clips came back with a Thai, Arabic or similar letter inside a Mongolian word.
        Naming the language on a second try repaired 3 of 5 of them (2026-12-22), so it is tried only then.
        `words`: names and terms of this user, a hint for this one request."""
        config = self._config
        if words:
            config = config | {"customVocabulary": [*words, *config.get("customVocabulary", [])][:loanwords.MAX_WORDS]}
        text = self._request(clip, config)
        if FOREIGN_LETTER.search(text) and config["languageCodes"] != ["mn-MN"]:
            try:
                second = self._request(clip, config | {"languageCodes": ["mn-MN"]})
            except (ApiError, RuntimeError, ValueError):
                return text
            if second and not FOREIGN_LETTER.search(second):
                return second
        return text

    def _request(self, clip: AudioClip, config: dict) -> str:
        """Every model has a limit of its own. When this one is full or down, the spare one hears the sound: a little worse
        (10.5% of letters wrong against 6.8%, 2026-12-27), but nobody has to say it again."""
        try:
            return self._hear(self.name, clip, config)
        except ApiError as exc:
            if exc.code == errors.TIMEOUT or self.name == SPARE:
                raise
            log.warning("gemini_spare model=%s", SPARE)
            return self._hear(SPARE, clip, config)

    def _hear(self, model: str, clip: AudioClip, config: dict) -> str:
        if not self._api_key:
            raise RuntimeError("Gemini API key is not configured")
        payload = {
            "contents": [{"parts": [{"inlineData": {
                "mimeType": "audio/wav", "data": base64.b64encode(_wav(clip)).decode("ascii")}}]}],
            "generationConfig": {"audioTranscriptionConfig": config},
        }
        started, status, usage = time.perf_counter(), "error", None
        try:
            response = self._http.post(f"/v1beta/models/{model}:generateContent", json=payload)
            if response.status_code == 200:
                status, usage = "ok", response.json().get("usageMetadata")
        except httpx.TimeoutException:
            status = "timeout"
            raise ApiError(504, errors.TIMEOUT, "Speech provider timed out") from None
        except httpx.HTTPError as exc:
            log.error("gemini_unreachable type=%s", type(exc).__name__)
            raise ApiError(503, errors.ENGINE_NOT_READY, "Speech provider is unreachable") from None
        finally:
            telemetry.record(model, status, (time.perf_counter() - started) * 1000, usage,
                             audio_seconds=clip.duration_seconds)

        if response.status_code == 429:
            log.warning("gemini_rate_limited")
            raise ApiError(503, errors.BUSY, "Speech provider limit reached, retry later", {"Retry-After": "30"})
        if response.status_code >= 500:
            log.error("gemini_failed status=%d", response.status_code)
            raise ApiError(503, errors.ENGINE_NOT_READY, "Speech provider is unavailable")
        if response.status_code in (401, 403, 404):  # the key or the model: ours to fix; the spare one may still answer
            log.error("gemini_refused status=%d", response.status_code)
            raise ApiError(503, errors.ENGINE_NOT_READY, "Speech provider refused us")
        if response.status_code != 200:  # a bad request
            log.error("gemini_failed status=%d", response.status_code)
            raise RuntimeError(f"Gemini returned HTTP {response.status_code}")
        return parse_transcript(response.json())
