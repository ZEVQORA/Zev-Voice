"""Optional model-call metadata for ZEVQORA (cost, latency, errors).

Off unless ZEV_ZEVQORA_TOKEN is set. Sent after the response has gone out, so a
slow or broken ZEVQORA can never slow down or fail a user's request.
Never sent: audio, text, user ids, IP addresses.
"""

from __future__ import annotations

import logging
from contextvars import ContextVar
from datetime import datetime, timezone

import httpx

log = logging.getLogger("zev.telemetry")

# USD per 1M tokens (input, output), paid tier, ai.google.dev/pricing on 2026-12-22.
# A model that is not listed is reported without a cost rather than with a guess.
PRICES = {"gemini-3.1-flash-lite": (0.25, 1.50), "gemini-3.5-flash-lite": (0.30, 2.50),
          "gemini-transcribe-1": (1.25, 7.50)}
# Only when Google sent no token counts: its own estimate by length. Mongolian costs more, see docs/gemini-provider.md.
PRICE_PER_AUDIO_MINUTE = {"gemini-transcribe-live-1": 0.0064, "gemini-transcribe-1": 0.0032}

_events: ContextVar[list[dict] | None] = ContextVar("zev_model_calls", default=None)


def begin() -> list[dict]:
    """Start collecting for one request. Worker threads share the list through their copied context."""
    events: list[dict] = []
    _events.set(events)
    return events


def record(model: str, status: str, latency_ms: float, usage: dict | None = None,
           audio_seconds: float | None = None, operation: str = "transcription") -> None:
    events = _events.get()
    if events is None:
        return
    usage = usage or {}
    tokens_in = usage.get("promptTokenCount")
    tokens_out = (usage.get("candidatesTokenCount") or 0) + (usage.get("thoughtsTokenCount") or 0) if usage else None
    cost = None
    if model in PRICES and tokens_in is not None:
        cost = (tokens_in * PRICES[model][0] + (tokens_out or 0) * PRICES[model][1]) / 1e6
    elif status == "ok" and audio_seconds is not None and model in PRICE_PER_AUDIO_MINUTE:
        cost = PRICE_PER_AUDIO_MINUTE[model] * audio_seconds / 60
    event = {"occurred_at": datetime.now(timezone.utc).isoformat(), "provider": "google", "model": model,
             "operation": operation, "status": status, "latency_ms": round(latency_ms),
             "input_tokens": tokens_in, "output_tokens": tokens_out,
             "cost_usd": None if cost is None else round(cost, 8)}
    events.append({k: v for k, v in event.items() if v is not None})


class Zevqora:
    def __init__(self, url: str, token: str) -> None:
        self._http = httpx.Client(timeout=3.0, headers={"Authorization": f"Bearer {token}"})
        self._url = url

    def send(self, events: list[dict], trace_id: str) -> None:
        if not events:
            return
        try:
            # ZEVQORA keeps one event per span: without a span of its own the second call of a request would be dropped.
            body = [e | {"trace_id": trace_id, "span_id": f"{trace_id}-{i}"} for i, e in enumerate(events)]
            response = self._http.post(self._url, json={"events": body})
            if response.status_code >= 300:
                log.warning("zevqora_rejected status=%d", response.status_code)
        except httpx.HTTPError as exc:
            log.warning("zevqora_unreachable type=%s", type(exc).__name__)
