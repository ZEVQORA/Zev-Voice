"""BuzzASR (https://huggingface.co/BuzzASR/mongolian) recognizer adapter.

STATUS: NOT YET VERIFIED. This adapter has not been run against the real
model in this repository. Only its "not ready" paths are covered by tests.

Rules:
- Loads only from a local directory (ZEV_ASR_MODEL_PATH); never downloads.
- Uses the model's own processor through the transformers ASR pipeline.
- Does not force a language/task: the model's defaults are used.
- If anything is missing, the recognizer reports not-ready and /readyz is 503.
  There is no silent fallback to fixture output.
"""

from __future__ import annotations

import logging
import os
import threading
from typing import Any

from ..audio import AudioClip
from .base import ComponentStatus

log = logging.getLogger("zev.asr")


class BuzzAsrRecognizer:
    name = "buzzasr-mongolian"
    mode = "asr"

    def __init__(self, model_path: str | None, device: str = "cpu") -> None:
        self._model_path = model_path
        self._device = device
        self._pipe: Any = None
        self._state = "not_started"
        self._detail = "model not loaded yet"
        self._lock = threading.Lock()

    def status(self) -> ComponentStatus:
        with self._lock:
            return ComponentStatus(self._state == "ready", self._detail)

    def _set(self, state: str, detail: str) -> None:
        with self._lock:
            self._state = state
            self._detail = detail

    def load(self) -> None:
        """Blocking load. Safe to call from a background thread."""
        if not self._model_path:
            self._set("failed", "ZEV_ASR_MODEL_PATH is not set")
            return
        if not os.path.isdir(self._model_path):
            self._set("failed", "ZEV_ASR_MODEL_PATH is not an existing directory")
            return
        self._set("loading", "loading model")
        try:
            from transformers import pipeline  # type: ignore[import-not-found]
        except Exception:
            self._set("failed", "transformers/torch not installed (see requirements-asr.txt)")
            return
        try:
            self._pipe = pipeline(
                "automatic-speech-recognition",
                model=self._model_path,
                device=self._device,
            )
        except Exception as exc:  # report type only
            log.error("asr_load_failed type=%s", type(exc).__name__)
            self._set("failed", f"model load failed ({type(exc).__name__})")
            return
        self._set("ready", f"loaded from local path on {self._device}")

    def transcribe(self, clip: AudioClip) -> str:
        if self._pipe is None:
            raise RuntimeError("ASR model is not loaded")
        import numpy as np  # type: ignore[import-not-found]

        mono = np.asarray(clip.mono_samples(), dtype=np.float32) / 32768.0
        result = self._pipe({"raw": mono, "sampling_rate": clip.sample_rate})
        text = result.get("text", "") if isinstance(result, dict) else ""
        return str(text).strip()
