from __future__ import annotations

from ..config import Settings
from .base import ComponentStatus, Recognizer, TextStage, UnavailableStage
from .buzz import BuzzAsrRecognizer
from .mock import MockPolisher, MockRecognizer, MockTranslator


def build_engines(settings: Settings) -> tuple[Recognizer, TextStage, TextStage]:
    """Return (recognizer, polisher, translator) for the configured mode."""
    if settings.is_mock:
        if not settings.is_development:  # config.py already refuses this
            raise RuntimeError("mock engine requested outside development")
        return MockRecognizer(), MockPolisher(), MockTranslator()

    recognizer = BuzzAsrRecognizer(settings.asr_model_path, settings.asr_device, settings.asr_dtype)
    polisher = UnavailableStage("polish", "natural-style polishing is not built yet")
    translator = UnavailableStage("translate", "mn->en translation is not built yet")
    return recognizer, polisher, translator


__all__ = [
    "BuzzAsrRecognizer",
    "ComponentStatus",
    "MockPolisher",
    "MockRecognizer",
    "MockTranslator",
    "Recognizer",
    "TextStage",
    "UnavailableStage",
    "build_engines",
]
