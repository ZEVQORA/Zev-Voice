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
import time
from typing import Awaitable, Callable

from .. import telemetry

log = logging.getLogger("zev.engine.gemini_live")

MODEL = "gemini-transcribe-live-1"
URL = ("wss://generativelanguage.googleapis.com/ws/"
       "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent")
# "анда" and "бро" were heard as "андаа" and "хандаа" without a hint (docs/gemini-provider.md).
# "Зэв ээ" calls our helper. Without the hint it came out as "За", "Заве" or "Завь" in 7 of 8 clips, with it in 1 of 12, and
# "За, маргааш…" stayed as it was in 8 of 8 (made-up voices, 2026-12-27).
SPOKEN = ("Зэв ээ", "анда", "бро")
WORDS = (*SPOKEN, "GitHub", "Google Drive", "ChatGPT", "Claude Code", "Vercel", "Figma", "Firebase", "Slack", "Zoom", "Instagram",
         "Facebook", "Messenger", "push", "pull request", "merge", "main branch", "deploy", "review", "commit", "fix", "bug",
         "feature", "sprint", "backend", "frontend", "API key", "budget", "deadline", "meeting", "error", "app", "link",
         "share", "script", "server", "Docker", "Linux", "Windows", "Python", "refactor")
MOST_WORDS = 100  # with the user's own


class GeminiLive:
    def __init__(self, api_key: str, *, languages: tuple[str, ...] = (), url: str = URL) -> None:
        self._key, self._languages, self._url = api_key, list(languages), url

    async def listen(self, sound: "asyncio.Queue[bytes | None]", show: Callable[[str], Awaitable[None]],
                     words: tuple[str, ...] = ()) -> str:
        """Takes 16 kHz PCM16 from the queue until None, shows the text so far, returns all of it."""
        import websockets

        started, seconds, status = time.perf_counter(), 0.0, "error"
        setup = {"setup": {
            "model": "models/" + MODEL, "generationConfig": {"responseModalities": ["TEXT"]},
            "realtimeInputConfig": {"automaticActivityDetection": {"disabled": True}},
            "inputAudioTranscription": {"mode": "VERBATIM", "languageCodes": self._languages,
                                        "customVocabulary": list(dict.fromkeys((*words, *WORDS)))[:MOST_WORDS]}}}
        try:
            async with websockets.connect(self._url, additional_headers={"x-goog-api-key": self._key}, max_size=2**20,
                                          open_timeout=5, close_timeout=1) as ws:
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

                speaker = asyncio.create_task(speak())
                said, shown = "", ""
                try:
                    while True:
                        # While somebody speaks the client decides how long; after the last word Google has four seconds.
                        answer = json.loads(await asyncio.wait_for(ws.recv(), 4 if speaker.done() else 40))
                        content = answer.get("serverContent") or {}
                        said += (content.get("inputTranscription") or {}).get("text") or ""
                        text = (said + ((content.get("interimInputTranscription") or {}).get("text") or "")).strip()
                        if text and text != shown:
                            shown = text
                            await show(text)
                        if speaker.done() and (content.get("turnComplete") or content.get("generationComplete")):
                            speaker.result()
                            status = "ok"
                            return said.strip()
                finally:
                    speaker.cancel()
        finally:
            telemetry.record(MODEL, status, (time.perf_counter() - started) * 1000, None, audio_seconds=seconds)
