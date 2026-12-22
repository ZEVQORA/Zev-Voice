"""BuzzASR (https://huggingface.co/BuzzASR/mongolian) recognizer adapter.

Rules:
- Loads only from a local directory (ZEV_ASR_MODEL_PATH); never downloads.
- Uses the model's own processor and local generation configuration.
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

    def __init__(self, model_path: str | None, device: str = "cpu", dtype: str = "float16") -> None:
        self._model_path = model_path
        self._device = device
        self._dtype = dtype
        self._components: Any = None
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
            import torch
            from scipy.signal import resample_poly
            from transformers import GenerationConfig, WhisperForConditionalGeneration, WhisperProcessor
        except Exception:
            self._set("failed", "transformers/torch/scipy not installed (see requirements-asr.txt)")
            return
        if self._device.startswith("cuda") and not torch.cuda.is_available():
            # Never fall back to CPU silently when a GPU was requested.
            self._set("failed", "ZEV_ASR_DEVICE requests CUDA but torch.cuda is not available")
            return
        try:
            path = self._model_path
            processor = WhisperProcessor.from_pretrained(path, local_files_only=True)
            config = GenerationConfig.from_pretrained(path, local_files_only=True)
            model = WhisperForConditionalGeneration.from_pretrained(
                path, local_files_only=True, dtype=getattr(torch, self._dtype), use_safetensors=True,
            ).to(self._device).eval()
            self._components = processor, config, model, resample_poly
        except Exception as exc:  # report type only
            log.error("asr_load_failed type=%s", type(exc).__name__)
            self._set("failed", f"model load failed ({type(exc).__name__})")
            return
        self._set("ready", f"loaded from local path on {self._device} ({self._dtype})")

    def transcribe(self, clip: AudioClip) -> str:
        if not self.status().ready or self._components is None:
            raise RuntimeError("ASR model is not loaded")
        import numpy as np  # type: ignore[import-not-found]

        import torch

        processor, config, model, resample = self._components
        mono = np.asarray(clip.mono_samples(), dtype=np.float32) / 32768.0
        rate = processor.feature_extractor.sampling_rate
        if clip.sample_rate != rate:
            mono = resample(mono, rate, clip.sample_rate)
        with torch.inference_mode():
            features = processor(
                mono, sampling_rate=rate, return_tensors="pt", return_attention_mask=True,
            )
            tokens = model.generate(
                features.input_features.to(device=model.device, dtype=model.dtype),
                attention_mask=features.attention_mask.to(model.device),
                generation_config=config,
            )
            return processor.batch_decode(tokens, skip_special_tokens=True)[0].strip()
