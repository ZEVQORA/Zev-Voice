"""What kind of device asks and what for: two short words from closed lists, for the founders' dashboard. Never which
phone it is, nor anything that was said or written."""

from __future__ import annotations

import re
from typing import Mapping

PLATFORMS = ("android", "iphone", "windows", "mac", "linux", "computer", "other")
FEATURES = ("speech", "tidy", "translate", "letters", "zev")
_APP = re.compile(r"^(android|iphone|windows|mac|linux)/(\d{1,3}(?:\.\d{1,3}){0,2})$")
_TASKS = {"natural": "tidy", "proofread": "tidy", "translate": "translate", "mongolian": "translate", "cyrillic": "letters", "gist": "tidy", "scam": "zev", "explain": "zev", "edit": "zev", "reply": "zev"}


def app_of(headers: Mapping[str, str]) -> tuple[str, str]:
    """(platform, version). Apps from before 0.22 say no name; what their system sends by itself tells the platform."""
    if m := _APP.match(headers.get("x-zev-app", "")):
        return m[1], m[2]
    agent = headers.get("user-agent", "")
    for word, platform in (("Android", "android"), ("CFNetwork", "iphone"), ("zev-voice-desktop", "computer"), ("ureq", "computer"), ("tungstenite", "computer")):
        if word in agent:
            return platform, ""
    return "other", ""


def feature(task: str | None = None) -> str:
    return _TASKS[task] if task else "speech"
