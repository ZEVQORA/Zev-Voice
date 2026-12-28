"""Zev's answers and edits by Claude, when ZEV_CLAUDE_API_KEY is set. Everything else stays with Gemini.

The prompts and every check of the answer are the ones in gemini_text.py: only who writes the answer is different. When
Claude cannot be reached, is full or has no credit left, Gemini answers instead, so this can never cost more than the
credit on the account, and nobody is left without an answer.
"""

from __future__ import annotations

import logging
import threading
import time

from .. import telemetry
from .base import ComponentStatus
from .gemini_text import _TALK, PROMPTS, GeminiTextStage

log = logging.getLogger("zev.text")

_FIXED_TALK = _TALK.partition(" It is now ")[0]  # the same for everybody, so it is read from the cache


def _schema(shape: dict) -> dict:
    """The answer's shape, written for Gemini, as JSON Schema."""
    out = {k: v for k, v in shape.items() if k != "propertyOrdering"} | {"type": shape["type"].lower()}
    if "items" in shape:
        out |= {"items": _schema(shape["items"])}
    if "properties" in shape:
        out |= {"properties": {k: _schema(v) for k, v in shape["properties"].items()}, "additionalProperties": False}
    return out


class ClaudeTextStage(GeminiTextStage):
    def __init__(self, task: str, gemini_key: str | None, *, model: str, claude_key: str, claude_model: str,
                 claude_url: str | None = None, **kw) -> None:
        super().__init__(task, gemini_key, model=model, **kw)
        self._claude_key, self._claude_model, self._claude_url = claude_key, claude_model, claude_url
        self._client, self._lock, self._rest_until = None, threading.Lock(), 0.0

    def status(self) -> ComponentStatus:
        """Says who answers first, and whether Claude is resting after a refusal: without credit nobody would notice."""
        gemini = super().status()
        claude = f"{self._claude_model} {'resting' if time.monotonic() < self._rest_until else 'first'}"
        return ComponentStatus(gemini.ready, f"{claude}, then {gemini.detail}")

    def _claude(self):
        with self._lock:
            if self._client is None:  # the library takes a second to load: not at the start, where it would hold up speech
                import anthropic
                self._client = anthropic.Anthropic(api_key=self._claude_key, base_url=self._claude_url, max_retries=0)
            return self._client

    def _ask(self, text: str, shape: dict | None = None, more: str = "", *, prompt: str = "", image: str | None = None, think: str = "minimal") -> str:
        if (prompt or self.task) in ("edit", "reply") and shape and time.monotonic() >= self._rest_until:
            out = self._ask_claude(text, shape, more, prompt or self.task, image, think)
            if out is not None:
                return out
        return super()._ask(text, shape, more, prompt=prompt, image=image, think=think)

    def _ask_claude(self, text: str, shape: dict, more: str, prompt: str, image: str | None, think: str) -> str | None:
        """The answer, or None: ask Gemini. A refusal is an answer too: it is not taken to another provider."""
        client = self._claude()
        import anthropic

        fixed = _FIXED_TALK if _FIXED_TALK in more else ""
        system = [{"type": "text", "text": PROMPTS[prompt] + fixed, "cache_control": {"type": "ephemeral"}}]
        if own := more.replace(fixed, "", 1).strip() if fixed else more.strip():
            system.append({"type": "text", "text": own})
        content: list[dict] = [{"type": "text", "text": text}]
        if image:
            kind = "image/png" if image.startswith("iVBOR") else "image/jpeg"
            content.insert(0, {"type": "image", "source": {"type": "base64", "media_type": kind, "data": image}})
        extra = {} if self._claude_model.startswith("claude-haiku") else {
            "fallbacks": "default", "betas": ["server-side-fallback-2026-07-01"]}  # a careful "no" to a harmless question
        started, status, usage, model = time.perf_counter(), "error", None, self._claude_model
        try:
            answer = client.beta.messages.create(
                model=model, max_tokens=4096, system=system, messages=[{"role": "user", "content": content}],
                output_config={"effort": "low" if think == "minimal" else "medium",
                               "format": {"type": "json_schema", "schema": _schema(shape["responseSchema"])}},
                timeout=11.0 if image or think != "minimal" else 8.0, **extra)
            usage, model, status = answer.usage, answer.model, "ok"
            log.info("claude_answered task=%s model=%s ms=%d", prompt, model, int((time.perf_counter() - started) * 1000))
        except anthropic.APITimeoutError:
            status = "timeout"
            log.warning("claude_timeout")
            return None
        except anthropic.APIStatusError as exc:
            # Key, credit, access or limit: asking again at once would only make the next person wait too. Any other 400 is
            # about this one question (a picture that cannot be read) and must not switch Claude off for everybody.
            broken = exc.status_code in (401, 402, 403, 404) or (exc.status_code == 400 and "credit" in str(exc).lower())
            pause = 300 if broken else 0 if exc.status_code == 400 else 30
            self._rest_until = time.monotonic() + pause
            log.error("claude_failed status=%d pause_s=%d", exc.status_code, pause)
            return None
        except anthropic.APIConnectionError as exc:
            log.error("claude_unreachable type=%s", type(exc).__name__)
            return None
        finally:
            telemetry.record_claude(model, status, (time.perf_counter() - started) * 1000, usage, operation=prompt)
        if answer.stop_reason == "refusal":
            log.warning("claude_refused task=%s", prompt)
            raise ValueError("refused")
        if answer.stop_reason != "end_turn":
            log.warning("claude_unfinished reason=%s", answer.stop_reason)
            return None
        return next((b.text for b in reversed(answer.content) if b.type == "text"), "").strip() or None
