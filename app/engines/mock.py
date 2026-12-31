"""Development-only fixture engines.

These return FIXED, LABELED fixture strings. They do not listen to the audio
and must never be presented as recognition, polishing or translation results.
Construction is refused unless settings allow mock mode (see config.py).
"""

from __future__ import annotations

from ..audio import AudioClip
from .base import ComponentStatus

MOCK_RAW_TEXT_MN = "[MOCK] сайн байна уу маргааш 10:00 цагт уулзъя"
MOCK_NATURAL_TEXT_MN = "[MOCK] Сайн байна уу. Маргааш 10:00 цагт уулзъя."
MOCK_TEXT_EN = "[MOCK] Hi. Let's meet tomorrow at 10."

_DETAIL = "development fixture; does not process audio"


class MockRecognizer:
    name = "mock-fixture"
    mode = "mock"

    def __init__(self, text: str = MOCK_RAW_TEXT_MN) -> None:
        self._text = text

    def status(self) -> ComponentStatus:
        return ComponentStatus(True, _DETAIL)

    def transcribe(self, clip: AudioClip) -> str:
        return self._text


class MockPolisher:
    name = "mock-polish-fixture"

    def status(self) -> ComponentStatus:
        return ComponentStatus(True, _DETAIL)

    def apply(self, text: str) -> str:
        return MOCK_NATURAL_TEXT_MN


class MockTranslator:
    name = "mock-translate-fixture"

    def status(self) -> ComponentStatus:
        return ComponentStatus(True, _DETAIL)

    def apply(self, text: str) -> str:
        return MOCK_TEXT_EN
