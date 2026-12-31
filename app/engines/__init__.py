from __future__ import annotations

from ..config import Settings
from ..loanwords import WORDS
from .base import ComponentStatus, Recognizer, TextStage, UnavailableStage
from .buzz import BuzzAsrRecognizer
from .claude_text import ClaudeTextStage
from .gemini import GeminiRecognizer
from .gemini_live import SPOKEN, GeminiLive
from .gemini_text import GeminiTextStage
from .mock import MockPolisher, MockRecognizer, MockTranslator


def build_engines(settings: Settings) -> tuple[Recognizer, TextStage, TextStage]:
    """Return (recognizer, polisher, translator) for the configured mode."""
    if settings.is_mock:
        if not settings.is_development:  # config.py already refuses this
            raise RuntimeError("mock engine requested outside development")
        return MockRecognizer(), MockPolisher(), MockTranslator()

    if settings.engine == "gemini":
        recognizer = GeminiRecognizer(
            settings.gemini_api_key, model=settings.gemini_model,
            languages=settings.gemini_languages, vocabulary=tuple(dict.fromkeys((*settings.gemini_vocabulary, *SPOKEN, *WORDS))),
            timeout_seconds=settings.request_timeout_seconds)
        return recognizer, _text_stage(settings, "natural"), _text_stage(settings, "translate")
    recognizer = BuzzAsrRecognizer(settings.asr_model_path, settings.asr_device, settings.asr_dtype)
    return (recognizer, UnavailableStage("polish", "needs ZEV_ENGINE=gemini"),
            UnavailableStage("translate", "needs ZEV_ENGINE=gemini"))


def build_live(settings: Settings) -> GeminiLive | None:
    """Shows the words while they are spoken. None: the apps send the sound the ordinary way."""
    if settings.engine == "gemini" and settings.gemini_live and settings.gemini_api_key:
        return GeminiLive(settings.gemini_api_key, languages=settings.gemini_languages)
    return None


def _text_stage(settings: Settings, task: str) -> TextStage:
    # Tidying is waited for after every sentence, and without it the text is still good: median 0.5 s, 90% within 0.8 s.
    patience = {"timeout_seconds": 3.0} if task == "natural" else {}
    return GeminiTextStage(task, settings.gemini_api_key, model=settings.gemini_text_model, **patience)


def build_latin_stage(settings: Settings) -> TextStage:
    """Mongolian typed in Latin letters to Cyrillic. The keyboards do this offline; this is the slower, better option."""
    if settings.engine == "gemini":
        return _text_stage(settings, "cyrillic")
    return UnavailableStage("cyrillic", "needs ZEV_ENGINE=gemini")


def build_editor(settings: Settings) -> TextStage:
    """Changes a chosen text the way its author says."""
    if settings.engine == "gemini" and settings.claude_api_key:
        return ClaudeTextStage("edit", settings.gemini_api_key, model=settings.gemini_text_model,
                               claude_key=settings.claude_api_key, claude_model=settings.claude_model,
                               claude_fast=settings.claude_fast_model)
    if settings.engine == "gemini":
        return _text_stage(settings, "edit")
    return UnavailableStage("edit", "needs ZEV_ENGINE=gemini")


__all__ = [
    "BuzzAsrRecognizer",
    "ClaudeTextStage",
    "ComponentStatus",
    "GeminiRecognizer",
    "GeminiTextStage",
    "MockPolisher",
    "MockRecognizer",
    "MockTranslator",
    "Recognizer",
    "TextStage",
    "UnavailableStage",
    "build_editor",
    "build_engines",
    "build_latin_stage",
    "build_live",
]
