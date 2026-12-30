"""Optional model-call metadata for ZEVQORA (cost, latency, errors).

Off unless ZEV_ZEVQORA_TOKEN is set. Sent after the response has gone out, so a
slow or broken ZEVQORA can never slow down or fail a user's request.
Never sent: audio, text, user ids, IP addresses.
"""

from __future__ import annotations

import logging
import threading
import time
from contextvars import ContextVar
from datetime import datetime, timezone

import httpx

log = logging.getLogger("zev.telemetry")

# USD per 1M tokens (input, output), paid tier, ai.google.dev/pricing on 2026-12-22.
# A model that is not listed is reported without a cost rather than with a guess.
PRICES = {"gemini-3.1-flash-lite": (0.25, 1.50), "gemini-3.5-flash-lite": (0.30, 2.50),
          "gemini-transcribe-1": (1.25, 7.50), "gemini-transcribe-live-1": (2.50, 15.00)}
# Claude: input, output, written to the cache for 5 minutes, read from it. platform.claude.com/docs pricing on 2026-12-28.
CLAUDE_PRICES = {"claude-opus-5-6": (4.0, 20.0, 5.0, 0.20), "claude-sonnet-5-6": (2.0, 10.0, 2.5, 0.10),
                 "claude-haiku-5-5": (0.10, 0.50, 0.125, 0.01)}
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
    # The live model says "response" where the others say "candidates".
    tokens_out = sum(usage.get(k) or 0 for k in ("candidatesTokenCount", "responseTokenCount", "thoughtsTokenCount")) if usage else None
    cost = None
    if model in PRICES and tokens_in is not None:
        cost = (tokens_in * PRICES[model][0] + (tokens_out or 0) * PRICES[model][1]) / 1e6
    elif status == "ok" and audio_seconds is not None and model in PRICE_PER_AUDIO_MINUTE:
        cost = PRICE_PER_AUDIO_MINUTE[model] * audio_seconds / 60
    _add(events, "google", model, operation, status, latency_ms, tokens_in, tokens_out, cost)


def record_claude(model: str, status: str, latency_ms: float, usage: dict | None = None, operation: str = "edit") -> None:
    """`usage`: what Claude counted, or None when there was no answer."""
    events = _events.get()
    if events is None:
        return
    counts = [(usage or {}).get(k) or 0 for k in ("input_tokens", "output_tokens", "cache_creation_input_tokens", "cache_read_input_tokens")]
    cost = sum(n * p for n, p in zip(counts, CLAUDE_PRICES[model])) / 1e6 if usage and model in CLAUDE_PRICES else None
    _add(events, "anthropic", model, operation, status, latency_ms, counts[0] + counts[2] + counts[3] if usage else None,
         counts[1] if usage else None, cost)


def _add(events: list[dict], provider: str, model: str, operation: str, status: str, latency_ms: float,
         tokens_in: int | None, tokens_out: int | None, cost: float | None) -> None:
    event = {"occurred_at": datetime.now(timezone.utc).isoformat(), "provider": provider, "model": model,
             "operation": operation, "status": status, "latency_ms": round(latency_ms),
             "input_tokens": tokens_in, "output_tokens": tokens_out,
             "cost_usd": None if cost is None else round(cost, 8)}
    events.append({k: v for k, v in event.items() if v is not None})


#: Kept in memory while ZEVQORA does not answer, sent in one go, and seconds before it is asked again.
MOST_WAITING, AT_ONCE, REST = 500, 50, 600


class Zevqora:
    def __init__(self, url: str, token: str) -> None:
        self._http = httpx.Client(timeout=3.0, headers={"Authorization": f"Bearer {token}"})
        self._url, self._lock, self._waiting, self._rest_until = url, threading.Lock(), [], 0.0

    def send(self, events: list[dict], trace_id: str) -> None:
        """When it is refused, the counts wait here and go together later: asked again after every dictation, it only made
        every one of them longer (2026-12-30, all refused with 429 because ZEVQORA was in its attack mode)."""
        if not events:
            return
        # ZEVQORA keeps one event per span: without a span of its own the second call of a request would be dropped.
        with self._lock:
            self._waiting = (self._waiting + [e | {"trace_id": trace_id, "span_id": f"{trace_id}-{i}"} for i, e in enumerate(events)])[-MOST_WAITING:]
            if time.monotonic() < self._rest_until:
                return
            body, self._waiting = self._waiting[:AT_ONCE], self._waiting[AT_ONCE:]
        try:
            response = self._http.post(self._url, json={"events": body})
            if response.status_code < 300:
                return
            log.warning("zevqora_rejected status=%d", response.status_code)
            if response.status_code < 500 and response.status_code != 429:
                return  # these it will never take
        except httpx.HTTPError as exc:
            log.warning("zevqora_unreachable type=%s", type(exc).__name__)
        with self._lock:
            self._waiting, self._rest_until = (body + self._waiting)[-MOST_WAITING:], time.monotonic() + REST
