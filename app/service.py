"""Transcription pipeline: recognize -> (polish) -> (translate).

Holds the concurrency limit and the per-request deadline. A slot is released
only when the worker thread really finishes, even if the client already got
a timeout, so a stuck model cannot pile up unlimited threads.
"""

from __future__ import annotations

import asyncio
import base64
import contextvars
import logging
import time
from concurrent.futures import ThreadPoolExecutor
from contextlib import contextmanager
from dataclasses import dataclass, field
from functools import partial
from typing import Iterator

from . import ears, errors
from .audio import AudioClip
from .config import Settings
from .engines.base import FOREIGN_LETTER, Recognizer, TextStage, UnavailableStage
from .engines.gemini import wav
from .engines.gemini_text import NeedsText
from .errors import ApiError
from .loanwords import restore
from .numbers import write_digits
from .spoken import called, signs

log = logging.getLogger("zev.service")

OUTPUT_LANGUAGES = ("mn", "en")
STYLES = ("raw", "natural")
TEXT_TASKS = ("natural", "translate", "cyrillic", "mongolian", "proofread", "edit", "reply", "scam", "gist", "explain")
#: Longer sound than this is not sent once more with the two texts: it would take too long.
LISTENED = 30.0
MOCK_SCENARIOS = ("ok", "empty_result", "stage_unavailable", "timeout", "busy", "not_ready")


def warning(code: str, message: str) -> dict:
    return {"code": code, "message": message}


@dataclass
class TranscriptionResult:
    raw_text: str
    final_text: str | None
    warnings: list[dict] = field(default_factory=list)
    #: Only for an edit: a new text (a reply, a draft), not a change of the given one.
    new_text: bool = False
    #: Zev's own answer to the person. It belongs in no field and no chat.
    answer: bool = False
    #: Only for a reply: other replies the person can pick instead of final_text.
    others: list[str] = field(default_factory=list)


class TranscriptionService:
    def __init__(self, settings: Settings, recognizer: Recognizer,
                 polisher: TextStage, translator: TextStage,
                 latin: TextStage | None = None, editor=None) -> None:
        self.settings = settings
        self.recognizer = recognizer
        self.polisher = polisher
        self.translator = translator
        self.latin = latin or UnavailableStage("cyrillic", "not configured")
        self.editor = editor or UnavailableStage("edit", "not configured")
        self._in_flight = self._coming = 0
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
            "edit": self.editor.status().as_dict(),
        }
        return components["asr"]["ready"], components

    def _run_sync(self, clip: AudioClip, output_language: str, style: str,
                  scenario: str, words: tuple[str, ...] = (), heard: str | None = None, own: str = "") -> TranscriptionResult:
        warnings: list[dict] = []
        if self.mode == "mock":
            warnings.append(warning(
                "mock_output",
                "Development fixture: text is fixed and was NOT recognized from the audio.",
            ))

        # A letter of another alphabet inside a word: the ordinary model hears it again, naming the language.
        live = heard if heard and not FOREIGN_LETTER.search(heard) else None
        raw = live if live else "" if scenario == "empty_result" else (
            self.recognizer.transcribe(clip, words) if words and getattr(self.recognizer, "takes_words", False)
            else self.recognizer.transcribe(clip))
        raw = signs(write_digits(called(restore(raw.strip()))))
        if not raw:
            warnings.append(warning("no_speech_recognized", "The recognizer returned no text."))
            return TranscriptionResult(raw_text="", final_text=None, warnings=warnings)
        if own:
            raw = self._both(own, raw, clip)

        if FOREIGN_LETTER.search(raw):
            warnings.append(warning("unexpected_script", "Some letters are not Mongolian or Latin; check the text."))

        text: str | None = raw
        if style == "natural" and getattr(self.polisher, "wanted", bool)(text):
            text = self._apply(self.polisher, text, "polish", warnings, force_off=scenario == "stage_unavailable")
            text = text and write_digits(text)
        if output_language == "en" and text is not None:
            text = self._apply(self.translator, text, "translation", warnings,
                               force_off=scenario == "stage_unavailable")
        return TranscriptionResult(raw_text=raw, final_text=text, warnings=warnings)

    def _both(self, own: str, other: str, clip: AudioClip | None = None) -> str:
        """One text out of what our model and Gemini heard. Whatever goes wrong, what Gemini heard is an answer too."""
        try:
            if ears.unsure(own, other) and self.editor.status().ready:
                try:
                    sound = base64.b64encode(wav(clip)).decode("ascii") if clip and clip.duration_seconds <= LISTENED else None
                    text = self.editor.choose(own, other, sound)
                    if ears.heard(text, own, other):
                        return signs(write_digits(text))
                    log.warning("choice_refused")
                except Exception as exc:
                    log.warning("choice_failed type=%s", type(exc).__name__)
            return ears.join(own, other)
        except Exception as exc:
            log.error("join_failed type=%s", type(exc).__name__)
            return other

    @staticmethod
    def _apply(stage: TextStage, text: str, label: str, warnings: list[dict],
               *, force_off: bool, work=None) -> str | None:
        status = stage.status()
        if force_off or not status.ready:
            warnings.append(warning(f"{label}_unavailable",
                                    f"{label.capitalize()} is not available; raw_text is kept."))
            return None
        try:
            out = (work or stage.apply)(text).strip()
        except NeedsText:
            warnings.append(warning("no_selection", "The instruction is about a text, but none was given."))
            return None
        except Exception as exc:
            log.error("%s_failed type=%s", label, type(exc).__name__)
            warnings.append(warning(f"{label}_failed", f"{label.capitalize()} failed; raw_text is kept."))
            return None
        if not out:
            warnings.append(warning(f"{label}_empty", f"{label.capitalize()} returned no text; raw_text is kept."))
            return None
        return out

    async def transcribe(self, clip: AudioClip, *, output_language: str, style: str,
                         scenario: str = "ok", words: tuple[str, ...] = (), heard: str | None = None, own: str = "") -> TranscriptionResult:
        """`heard`: what was already recognized while the person spoke. Without it the whole clip is recognized now.
        `own`: what our model on the person's device heard of the same sound, already with digits and signs (ears.py)."""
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

        return await self._run(self._run_sync, clip, output_language, style, scenario, words, heard, own)

    async def rewrite(self, text: str, task: str, image: str | None = None) -> TranscriptionResult:
        """One text step the user asked for. The original always comes back as raw_text."""
        work = getattr(self.editor, task) if task in ("mongolian", "proofread", "scam", "gist", "explain") else None
        if image:
            work = partial(work, image=image)
        stage = {"mongolian": self.editor, "proofread": self.editor, "scam": self.editor, "gist": self.editor, "explain": self.editor, "natural": self.polisher, "translate": self.translator, "cyrillic": self.latin}[task]
        label = {"mongolian": "translation", "proofread": "polish", "scam": "scam", "gist": "gist", "explain": "explain", "natural": "polish", "translate": "translation", "cyrillic": "cyrillic"}[task]

        def run() -> TranscriptionResult:
            warnings: list[dict] = []
            return TranscriptionResult(text, self._apply(stage, text, label, warnings, force_off=False, work=work), warnings)

        return await self._run(run)

    async def edit(self, text: str, instruction: str | None, style: dict | None = None,
                   talk: list[dict] | None = None, image: str | None = None, about: str | None = None) -> TranscriptionResult:
        """Changes a text the user chose the way they said. Refused or failed: the original stays. Without an
        instruction: what to answer to what they copied."""
        def run() -> TranscriptionResult:
            seen: list[tuple] = []

            def change(source: str) -> str:
                more = {k: v for k, v in (("style", style), ("talk", talk if instruction else None), ("image", image), ("about", about)) if v is not None}
                out, *flags = self.editor.edit(source, instruction, **more) if instruction else self.editor.reply(source, **more)
                seen.append(tuple(flags))
                return out

            warnings: list[dict] = []
            out = self._apply(self.editor, text, "edit", warnings, force_off=False, work=change)
            look, new, answer, *others = seen[0] if out else (False, False, False)
            if look:
                warnings.append(warning("check_meaning", "A number or a negation changed: the author should read it again."))
            return TranscriptionResult(text, out, warnings, new, answer, others[0] if others else [])

        return await self._run(run)

    def _full(self) -> None:
        if self._in_flight + self._coming >= self.settings.max_concurrency:
            raise ApiError(503, errors.BUSY, "Server is busy, retry shortly", {"Retry-After": "1"})

    @contextmanager
    def place(self) -> Iterator[None]:
        """Keeps a slot while the use is counted: who is turned away has used nothing. The work must follow at once."""
        self._full()
        self._coming += 1
        try:
            yield
        finally:
            self._coming -= 1

    async def _run(self, fn, *args) -> TranscriptionResult:
        self._full()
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
