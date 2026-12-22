from __future__ import annotations

from ..config import Settings
from .base import ComponentStatus, Recognizer, TextStage, UnavailableStage
from .buzz import BuzzAsrRecognizer
from .gemini import GeminiRecognizer
from .mock import MockPolisher, MockRecognizer, MockTranslator


def build_engines(settings: Settings) -> tuple[Recognizer, TextStage, TextStage]:
    """Return (recognizer, polisher, translator) for the configured mode."""
    if settings.is_mock:
        if not settings.is_development:  # config.py already refuses this
            raise RuntimeError("mock engine requested outside development")
        return MockRecognizer(), MockPolisher(), MockTranslator()

    recognizer: Recognizer
    if settings.engine == "gemini":
        recognizer = GeminiRecognizer(
            settings.gemini_api_key, model=settings.gemini_model,
            languages=settings.gemini_languages, vocabulary=settings.gemini_vocabulary,
            timeout_seconds=settings.request_timeout_seconds)
    else:
        recognizer = BuzzAsrRecognizer(settings.asr_model_path, settings.asr_device, settings.asr_dtype)
    polisher = UnavailableStage("polish", "natural-style polishing is not built yet")
    translator = UnavailableStage("translate", "mn->en translation is not built yet")
    return recognizer, polisher, translator


__all__ = [
    "BuzzAsrRecognizer",
    "ComponentStatus",
    "GeminiRecognizer",
    "MockPolisher",
    "MockRecognizer",
    "MockTranslator",
    "Recognizer",
    "TextStage",
    "UnavailableStage",
    "build_engines",
]
