"""Zev's answers and edits by Claude, when ZEV_CLAUDE_API_KEY is set. Everything else stays with Gemini.

The prompts and every check of the answer are the ones in gemini_text.py: only who writes the answer is different. When
Claude cannot be reached, is full or has no credit left, Gemini answers instead, so this can never cost more than the
credit on the account, and nobody is left without an answer.

Anthropic is called directly, as Google is, and not through its library: loading that took 2-3.5 s whenever Vercel woke a
server, longer than the answer itself (2026-12-29, one request of 6.1 s in which Claude needed 2.7).
"""

from __future__ import annotations

import logging
import re
import time

import httpx

from .. import errors, telemetry
from ..errors import ApiError
from ..net import OPEN
from .base import ComponentStatus
from .gemini_text import _TALK, PROMPTS, GeminiTextStage

log = logging.getLogger("zev.text")

_FIXED_TALK = _TALK.partition(" It is now ")[0]  # the same for everybody, so it is read from the cache
#: The instruction ends with an order to write something: "… гэж бич", "… бичээд өгөөч", "… gej bich".
_WRITE = re.compile(r"\b(бич|зохио|орчуул|хариул|найруул|bich|zohio|orchuul|hariul)(\w*\s+(өг|ug|og)\w*|ээрэй|аарай|ээч|аач|eerei|aarai|eech|aach)?\W*$", re.I)

#: Of one server. A choice costs $0.0025 (2027-01-02), and the credit is there for Zev's answers first.
CHOICES_AN_HOUR = 40


def _schema(shape: dict) -> dict:
    """The answer's shape, written for Gemini, as JSON Schema."""
    out = {k: v for k, v in shape.items() if k != "propertyOrdering"} | {"type": shape["type"].lower()}
    if "items" in shape:
        out |= {"items": _schema(shape["items"])}
    if "properties" in shape:
        out |= {"properties": {k: _schema(v) for k, v in shape["properties"].items()}, "additionalProperties": False}
    return out


class ClaudeTextStage(GeminiTextStage):
    """Two models. What the user wrote, wants written or has to answer goes to the fast one: 0.6-0.9 s against 1.0-1.5.
    A question about the world, or a picture, goes to the careful one: there the fast one was no faster and muddled
    the name of the highest mountain of Mongolia in six of six tries (2026-12-29, docs/claude.md)."""

    def __init__(self, task: str, gemini_key: str | None, *, model: str, claude_key: str, claude_model: str,
                 claude_fast: str | None = None, claude_url: str = "https://api.anthropic.com", **kw) -> None:
        super().__init__(task, gemini_key, model=model, **kw)
        self._claude_model, self._claude_fast, self._rest_until = claude_model, claude_fast or claude_model, 0.0
        self._chosen: list[float] = []
        self._claude = httpx.Client(base_url=claude_url, limits=OPEN, headers={
            "Authorization": f"Bearer {claude_key}", "anthropic-version": "2026-10-21"})

    def status(self) -> ComponentStatus:
        """Says who answers first, and whether Claude is resting after a refusal: without credit nobody would notice."""
        gemini = super().status()
        who = " and ".join(dict.fromkeys((self._claude_fast, self._claude_model)))
        return ComponentStatus(gemini.ready, f"{who} {'resting' if time.monotonic() < self._rest_until else 'first'}, then {gemini.detail}")

    def warm(self) -> None:
        """Opens the connection while the user is still speaking. Reads a model's description, which costs nothing."""
        if time.monotonic() >= self._rest_until:
            self._claude.get(f"/v1/models/{self._claude_fast}", timeout=3.0)

    def _ask(self, text: str, shape: dict | None = None, more: str = "", *, prompt: str = "", image: str | None = None, think: str = "minimal") -> str:
        if (prompt or self.task) in ("edit", "reply") and shape and time.monotonic() >= self._rest_until:
            out = self._ask_claude(text, shape, more, prompt or self.task, image, think)
            if out is not None:
                return out
        return super()._ask(text, shape, more, prompt=prompt, image=image, think=think)

    def choose(self, own: str, other: str, sound: str | None = None) -> str:
        """Gemini's light model first: 0.5 s and a twentieth of the price. Claude is better at it but takes 1.3 s, so it is
        asked only when Google's limit is reached, and for the two texts alone (docs/two-ears.md)."""
        try:
            return super().choose(own, other, sound)
        except ApiError as exc:
            now = time.monotonic()
            self._chosen = [t for t in self._chosen if now - t < 3600]
            if exc.code != errors.BUSY or now < self._rest_until or len(self._chosen) >= CHOICES_AN_HOUR:
                raise
            self._chosen.append(now)
            out = self._ask_claude(f"1: {other}\n2: {own}", None, "", "choose", None, "minimal")
            if out is None:
                raise
            return " ".join(out.split())

    def _who(self, text: str, prompt: str, image: str | None) -> str:
        order, _, own = text.rpartition("\n\nTEXT:\n")
        asks = image or prompt == "edit" and not own.strip() and not _WRITE.search(order)
        return self._claude_model if asks or prompt == "choose" else self._claude_fast

    def _ask_claude(self, text: str, shape: dict | None, more: str, prompt: str, image: str | None, think: str) -> str | None:
        """The answer, or None: ask Gemini. A refusal is an answer too: it is not taken to another provider."""
        fixed = _FIXED_TALK if _FIXED_TALK in more else ""
        system = [{"type": "text", "text": PROMPTS[prompt] + fixed, "cache_control": {"type": "ephemeral"}}]
        if own := more.replace(fixed, "", 1).strip() if fixed else more.strip():
            system.append({"type": "text", "text": own})
        content: list[dict] = [{"type": "text", "text": text}]
        if image:
            kind = "image/png" if image.startswith("iVBOR") else "image/jpeg"
            content.insert(0, {"type": "image", "source": {"type": "base64", "media_type": kind, "data": image}})
        model = self._who(text, prompt, image)
        fast = model.startswith("claude-haiku")
        # A careful "no" to a harmless question is asked again of another Claude. Haiku has no such spare.
        spare = {} if fast else {"fallbacks": "default"}
        started, status, usage = time.perf_counter(), "error", None
        form = {"format": {"type": "json_schema", "schema": _schema(shape["responseSchema"])}} if shape else {}
        try:
            response = self._claude.post("/v1/messages", json={
                "model": model, "max_tokens": 4096, "system": system, "messages": [{"role": "user", "content": content}],
                "output_config": {"effort": "low" if think == "minimal" or fast and not image else "medium"} | form} | spare,
                headers={"anthropic-beta": "server-side-fallback-2026-07-01"} if spare else {},
                timeout=2.5 if prompt == "choose" else 11.0 if image else 5.0 if fast else 8.0)
            if response.status_code != 200:
                # Key, credit, access or limit: asking again at once would only make the next person wait too. Any other 400 is
                # about this one question (a picture that cannot be read) and must not switch Claude off for everybody.
                code = response.status_code
                broken = code in (401, 402, 403, 404) or (code == 400 and "credit" in response.text.lower())
                pause = 300 if broken else 0 if code == 400 else 30
                self._rest_until = time.monotonic() + pause
                log.error("claude_failed status=%d pause_s=%d", code, pause)
                return None
            answer = response.json()
            usage, model, status = answer.get("usage"), answer.get("model") or model, "ok"
            log.info("claude_answered task=%s model=%s ms=%d", prompt, model, int((time.perf_counter() - started) * 1000))
        except httpx.TimeoutException:
            status = "timeout"
            log.warning("claude_timeout model=%s", model)
            return None
        except (httpx.HTTPError, ValueError) as exc:
            log.error("claude_unreachable type=%s", type(exc).__name__)
            return None
        finally:
            telemetry.record_claude(model, status, (time.perf_counter() - started) * 1000, usage, operation=prompt)
        if answer.get("stop_reason") == "refusal":
            log.warning("claude_refused task=%s", prompt)
            raise ValueError("refused")
        if answer.get("stop_reason") != "end_turn":
            log.warning("claude_unfinished reason=%s", answer.get("stop_reason"))
            return None
        return next((b["text"] for b in reversed(answer["content"]) if b.get("type") == "text"), "").strip() or None
