"""Transcription pipeline: recognize -> (polish) -> (translate).

Holds the concurrency limit and the per-request deadline. A slot is released
only when the worker thread really finishes, even if the client already got
a timeout, so a stuck model cannot pile up unlimited threads.
"""

from __future__ import annotations

import asyncio
import contextvars
import logging
import time
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass, field

from . import errors
from .audio import AudioClip
from .config import Settings
from .engines.base import FOREIGN_LETTER, Recognizer, TextStage, UnavailableStage
from .errors import ApiError
from .loanwords import restore
from .numbers import write_digits

log = logging.getLogger("zev.service")

OUTPUT_LANGUAGES = ("mn", "en")
STYLES = ("raw", "natural")
TEXT_TASKS = ("natural", "translate", "cyrillic")
MOCK_SCENARIOS = ("ok", "empty_result", "stage_unavailable", "timeout", "busy", "not_ready")


def warning(code: str, message: str) -> dict:
    return {"code": code, "message": message}


@dataclass
class TranscriptionResult:
    raw_text: str
    final_text: str | None
    warnings: list[dict] = field(default_factory=list)


class TranscriptionService:
    def __init__(self, settings: Settings, recognizer: Recognizer,
                 polisher: TextStage, translator: TextStage,
                 latin: TextStage | None = None) -> None:
        self.settings = settings
        self.recognizer = recognizer
        self.polisher = polisher
        self.translator = translator
        self.latin = latin or UnavailableStage("cyrillic", "not configured")
        self._in_flight = 0
        # asyncio's own pool has only a few threads on a small server; waiting requests would queue behind each other.
        self._threads = ThreadPoolExecutor(max_workers=settings.max_concurrency, thread_name_prefix="zev")

    @property
    def mode(self) -> str:
        return self.recognizer.mode

    def readiness(self) -> tuple[bool, dict]:
        components = {
            "asr": self.recognizer.status().as_dict(),
            "polish": self.polisher.status().as_dict(),
            "translate": self.translator.status().as_dict(),
            "cyrillic": self.latin.status().as_dict(),
        }
        return components["asr"]["ready"], components

    def _run_sync(self, clip: AudioClip, output_language: str, style: str,
                  scenario: str) -> TranscriptionResult:
        warnings: list[dict] = []
        if self.mode == "mock":
            warnings.append(warning(
                "mock_output",
                "Development fixture: text is fixed and was NOT recognized from the audio.",
            ))

        raw = "" if scenario == "empty_result" else self.recognizer.transcribe(clip)
        raw = write_digits(restore(raw.strip()))
        if not raw:
            warnings.append(warning("no_speech_recognized", "The recognizer returned no text."))
            return TranscriptionResult(raw_text="", final_text=None, warnings=warnings)

        if FOREIGN_LETTER.search(raw):
            warnings.append(warning("unexpected_script", "Some letters are not Mongolian or Latin; check the text."))

        text: str | None = raw
        if style == "natural":
            text = self._apply(self.polisher, text, "polish", warnings, force_off=scenario == "stage_unavailable")
            text = text and write_digits(text)
        if output_language == "en" and text is not None:
            text = self._apply(self.translator, text, "translation", warnings,
                               force_off=scenario == "stage_unavailable")
        return TranscriptionResult(raw_text=raw, final_text=text, warnings=warnings)

    @staticmethod
    def _apply(stage: TextStage, text: str, label: str, warnings: list[dict],
               *, force_off: bool) -> str | None:
        status = stage.status()
        if force_off or not status.ready:
            warnings.append(warning(f"{label}_unavailable",
                                    f"{label.capitalize()} is not available; raw_text is kept."))
            return None
        try:
            out = stage.apply(text).strip()
        except Exception as exc:
            log.error("%s_failed type=%s", label, type(exc).__name__)
            warnings.append(warning(f"{label}_failed", f"{label.capitalize()} failed; raw_text is kept."))
            return None
        if not out:
            warnings.append(warning(f"{label}_empty", f"{label.capitalize()} returned no text; raw_text is kept."))
            return None
        return out

    async def transcribe(self, clip: AudioClip, *, output_language: str, style: str,
                         scenario: str = "ok") -> TranscriptionResult:
        if scenario != "ok" and self.mode != "mock":
            raise ApiError(400, errors.INVALID_REQUEST, "mock_scenario is only accepted in mock mode")
        if scenario == "not_ready":
            raise ApiError(503, errors.ENGINE_NOT_READY, "Recognizer is not ready (mock scenario)")
        if scenario == "busy":
            raise ApiError(503, errors.BUSY, "Server is busy (mock scenario)", {"Retry-After": "1"})
        if scenario == "timeout":
            raise ApiError(504, errors.TIMEOUT, "Processing timed out (mock scenario)")

        if not self.recognizer.status().ready:
            raise ApiError(503, errors.ENGINE_NOT_READY, "Recognizer is not ready")

        return await self._run(self._run_sync, clip, output_language, style, scenario)

    async def rewrite(self, text: str, task: str) -> TranscriptionResult:
        """One text step the user asked for. The original always comes back as raw_text."""
        stage = {"natural": self.polisher, "translate": self.translator, "cyrillic": self.latin}[task]
        label = {"natural": "polish", "translate": "translation", "cyrillic": "cyrillic"}[task]

        def run() -> TranscriptionResult:
            warnings: list[dict] = []
            return TranscriptionResult(text, self._apply(stage, text, label, warnings, force_off=False), warnings)

        return await self._run(run)

    async def _run(self, fn, *args) -> TranscriptionResult:
        if self._in_flight >= self.settings.max_concurrency:
            raise ApiError(503, errors.BUSY, "Server is busy, retry shortly", {"Retry-After": "1"})
        self._in_flight += 1
        context = contextvars.copy_context()  # telemetry follows the request into the thread
        task = asyncio.ensure_future(asyncio.get_running_loop().run_in_executor(self._threads, lambda: context.run(fn, *args)))

        def _release(fut: asyncio.Future) -> None:
            # Runs on the event loop when the worker thread really ends.
            self._in_flight -= 1
            if not fut.cancelled():
                fut.exception()  # mark retrieved; it is logged below if awaited

        task.add_done_callback(_release)

        started = time.perf_counter()
        try:
            return await asyncio.wait_for(asyncio.shield(task), timeout=self.settings.request_timeout_seconds)
        except asyncio.TimeoutError:
            log.warning("transcribe_timeout after_ms=%d", int((time.perf_counter() - started) * 1000))
            raise ApiError(504, errors.TIMEOUT, "Processing timed out") from None
        except ApiError:
            raise
        except Exception as exc:
            log.error("recognizer_failed type=%s", type(exc).__name__)
            raise ApiError(500, errors.ENGINE_ERROR, "Recognizer failed") from None
