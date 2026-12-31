"""Speech to text while the person is still speaking: gemini-transcribe-live-1 over a WebSocket.

It shows words after about two seconds and has the whole text 0.3 s after the last one. On the same clips it is as good
as the ordinary model (docs/gemini-provider.md). With the long word list it made words up out of the list, always the same
ones in the same clip, so it gets a short one; `loanwords.restore` repairs the rest by sound, as before.
"""

from __future__ import annotations

import asyncio
import base64
import json
import logging
import ssl
import time
from typing import Awaitable, Callable

from .. import loanwords, telemetry

log = logging.getLogger("zev.engine.gemini_live")

MODEL = "gemini-transcribe-live-1"
URL = ("wss://generativelanguage.googleapis.com/ws/"
       "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent")
# "анда" and "бро" were heard as "андаа" and "хандаа" without a hint (docs/gemini-provider.md).
# "Зэв ээ" calls our helper. Without the hint it came out as "За", "Заве" or "Завь" in 7 of 8 clips, with it in 1 of 12, and
# "За, маргааш…" stayed as it was in 8 of 8 (made-up voices, 2026-12-27).
# The rest is how people talk: "шдээ" came out as "шүү дээ" and "болно оо" as "болно уу". With both the statement and the
# question in the list, 14 of 38 everyday clips were wrong instead of 21, no question turned into a statement, and 60 clips
# of real people reading (FLEURS) were as good as before: 12.5% and 11.9% of the words wrong (2026-12-29).
SPOKEN = ("Зэв ээ", "анда", "бро", "байна уу", "байна аа", "шдээ", "шүү дээ", "явах уу", "явна аа", "юу", "ээ")
WORDS = (*SPOKEN, "GitHub", "Google Drive", "ChatGPT", "Claude Code", "Vercel", "Figma", "Firebase", "Slack", "Zoom", "Instagram",
         "Facebook", "Messenger", "push", "pull request", "merge", "main branch", "deploy", "review", "commit", "fix", "bug",
         "feature", "sprint", "backend", "frontend", "API key", "budget", "deadline", "meeting", "error", "app", "link",
         "share", "script", "server", "Docker", "Linux", "Windows", "Python", "refactor")
MOST_WORDS = 100  # with the user's own
# After the last word the text is whole within 0.4 s. When Google heard no words at all (one short word, silence) it never says
# that it is done, so there is nothing to wait for (2026-12-27): the ordinary model hears the same sound at once.
NOTHING_HEARD, SOMETHING_HEARD = 0.7, 2.5


class NothingHeard(RuntimeError):
    pass


class GeminiLive:
    def __init__(self, api_key: str, *, languages: tuple[str, ...] = (), url: str = URL) -> None:
        self._key, self._languages, self._url = api_key, list(languages), url
        # One for all: made anew for each person it took 4 ms and 1 MB, and everybody else who was speaking waited (2026-12-28).
        self._tls = ssl.create_default_context() if url.startswith("wss:") else None

    async def listen(self, sound: "asyncio.Queue[bytes | None]", show: Callable[[str], Awaitable[None]],
                     words: tuple[str, ...] = ()) -> str:
        """Takes 16 kHz PCM16 from the queue until None, shows the text so far, returns all of it."""
        import websockets

        started, seconds, status, usage = time.perf_counter(), 0.0, "error", None
        setup = {"setup": {
            "model": "models/" + MODEL, "generationConfig": {"responseModalities": ["TEXT"]},
            "realtimeInputConfig": {"automaticActivityDetection": {"disabled": True}},
            "inputAudioTranscription": {"mode": "VERBATIM", "languageCodes": self._languages,
                                        "customVocabulary": list(dict.fromkeys((*words, *WORDS)))[:MOST_WORDS]}}}
        try:
            # Packed, base64 is at best a quarter smaller, and it took a quarter of the processor time of a dictation.
            async with websockets.connect(self._url, additional_headers={"x-goog-api-key": self._key}, max_size=2**20,
                                          open_timeout=5, close_timeout=1, ssl=self._tls, compression=None) as ws:
                await ws.send(json.dumps(setup))
                if "setupComplete" not in json.loads(await asyncio.wait_for(ws.recv(), 5)):
                    raise RuntimeError("no_setup")

                async def speak() -> None:
                    nonlocal seconds
                    await ws.send('{"realtimeInput":{"activityStart":{}}}')
                    while (pcm := await sound.get()) is not None:
                        seconds += len(pcm) / 32_000
                        await ws.send(json.dumps({"realtimeInput": {"audio": {
                            "data": base64.b64encode(pcm).decode("ascii"), "mimeType": "audio/pcm;rate=16000"}}}))
                    await ws.send('{"realtimeInput":{"activityEnd":{}}}')

                said = shown = ""

                async def hear() -> str:
                    nonlocal said, shown, usage
                    while True:
                        message = json.loads(await ws.recv())
                        usage = message.get("usageMetadata") or usage
                        content = message.get("serverContent") or {}
                        said += (content.get("inputTranscription") or {}).get("text") or ""
                        text = (said + ((content.get("interimInputTranscription") or {}).get("text") or "")).strip()
                        if text and text != shown:
                            shown = text
                            await show(text)
                        if speaker.done() and (content.get("turnComplete") or content.get("generationComplete")):
                            return said.strip()

                speaker = asyncio.create_task(speak())
                hearer = asyncio.create_task(hear())
                try:
                    # While somebody speaks the client decides how long. If Google hangs up meanwhile, that is known at once.
                    await asyncio.wait({speaker, hearer}, return_when=asyncio.FIRST_COMPLETED)
                    if not hearer.done():
                        speaker.result()
                        await asyncio.wait({hearer}, timeout=NOTHING_HEARD)
                        if not hearer.done() and shown:
                            await asyncio.wait({hearer}, timeout=SOMETHING_HEARD - NOTHING_HEARD)
                        if not hearer.done():
                            raise asyncio.TimeoutError if shown else NothingHeard
                    text = loanwords.own_letters(hearer.result())
                    status = "ok"
                    return text
                finally:
                    speaker.cancel()
                    hearer.cancel()
        finally:
            telemetry.record(MODEL, status, (time.perf_counter() - started) * 1000, usage, audio_seconds=seconds)
