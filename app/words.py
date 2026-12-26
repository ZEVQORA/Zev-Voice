"""The user's own words and short phrases on all of their devices. Only for who turned it on in the app.

One document per user, voice_words/{uid}, which no other user can read (firebase/firestore.rules). The API asks Firestore
as the signed-in user, so it needs no service account and can read nobody's list by itself. Nothing of it is logged.
"""

from __future__ import annotations

import json
import logging

import httpx

from . import errors
from .errors import ApiError
from .quota import _subject

log = logging.getLogger("zev.words")

KINDS = ("words", "snippets")
MOST = {"words": 200, "snippets": 100}


def merge(before: list | None, mine: list, theirs: list) -> list:
    """`before` is what this device and the account had in common last time; None the first time. What one side added,
    changed or removed since then holds; when both changed the same word, this device's does."""
    key = lambda p: p[0].casefold()  # noqa: E731
    b, m, t = ({key(p): list(p) for p in side} for side in (before or [], mine, theirs))
    out = []
    for k in dict.fromkeys((*t, *m)):
        one = t.get(k) if m.get(k) == b.get(k) or (k not in m and t.get(k) != b.get(k)) else m.get(k)
        if one:
            out.append(one)
    return out


class FirestoreWords:
    def __init__(self, project_id: str, *, base_url: str = "https://firestore.googleapis.com",
                 transport: httpx.BaseTransport | None = None) -> None:
        self._root = f"projects/{project_id}/databases/(default)/documents"
        self._http = httpx.Client(base_url=base_url, timeout=4.0, transport=transport)

    def _ask(self, method: str, path: str, authorization: str, **more) -> httpx.Response:
        try:
            return self._http.request(method, f"/v1/{self._root}{path}", headers={"Authorization": authorization}, **more)
        except httpx.HTTPError as exc:
            log.error("words_unreachable type=%s", type(exc).__name__)
            raise ApiError(503, errors.BUSY, "The list could not be reached", {"Retry-After": "5"}) from None

    def sync(self, authorization: str, mine: dict, before: dict | None) -> dict:
        path = "/voice_words/" + _subject(authorization)
        for _ in range(3):  # another device wrote in between
            found = self._ask("GET", path, authorization)
            if found.status_code == 200:
                doc = found.json()
                theirs = json.loads(doc["fields"]["list"]["stringValue"])
                only = {"updateTime": doc["updateTime"]}
            elif found.status_code == 404:  # the first device, or somebody turned it off elsewhere
                theirs, only = before or {}, {"exists": False}
            else:
                break
            all_ = {k: merge(before.get(k, []) if before else None, mine[k], theirs.get(k, []))[:MOST[k]] for k in KINDS}
            if found.status_code == 200 and all_ == {k: theirs.get(k, []) for k in KINDS}:
                return all_
            fields = {"list": {"stringValue": json.dumps(all_, ensure_ascii=False, separators=(",", ":"))}}
            wrote = self._ask("POST", ":commit", authorization, json={
                "writes": [{"update": {"name": self._root + path, "fields": fields}, "currentDocument": only}]})
            if wrote.status_code == 200:
                return all_
            if wrote.status_code not in (400, 404, 409, 412):
                found = wrote
                break
        log.error("words_unavailable status=%d", found.status_code)
        raise ApiError(503, errors.BUSY, "The list could not be saved", {"Retry-After": "5"})

    def forget(self, authorization: str) -> None:
        answer = self._ask("DELETE", "/voice_words/" + _subject(authorization), authorization)
        if answer.status_code not in (200, 404):
            log.error("words_undeleted status=%d", answer.status_code)
            raise ApiError(503, errors.BUSY, "The list could not be deleted", {"Retry-After": "5"})
