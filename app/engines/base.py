"""Engine interfaces.

Recognition (audio -> text), polishing (raw text -> natural text) and
translation (mn text -> en text) are separate stages so each can be built,
measured and replaced on its own.
"""

from __future__ import annotations

import re
from dataclasses import dataclass
from typing import Protocol

from ..audio import AudioClip

# Letters that belong to neither Mongolian Cyrillic nor Latin.
FOREIGN_LETTER = re.compile(r"[^\W\d_A-Za-zÀ-ɏА-Яа-яЁёӨөҮү]")


@dataclass(frozen=True)
class ComponentStatus:
    ready: bool
    detail: str

    def as_dict(self) -> dict:
        return {"ready": self.ready, "detail": self.detail}


class Recognizer(Protocol):
    name: str
    mode: str  # "mock" or "asr"

    def status(self) -> ComponentStatus: ...

    def transcribe(self, clip: AudioClip) -> str: ...


class TextStage(Protocol):
    name: str

    def status(self) -> ComponentStatus: ...

    def apply(self, text: str) -> str: ...


class UnavailableStage:
    """Placeholder for a stage that has not been built yet."""

    def __init__(self, name: str, reason: str) -> None:
        self.name = name
        self._reason = reason

    def status(self) -> ComponentStatus:
        return ComponentStatus(False, self._reason)

    def apply(self, text: str) -> str:  # pragma: no cover - guarded by status()
        raise RuntimeError(f"{self.name} is not available")
