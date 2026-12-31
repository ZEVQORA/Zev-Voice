"""How often somebody was refused, for «Аюулгүй байдал» in the founders' dashboard: a kind, an hour and a country, never who.

No address, account, path or text is kept. The numbers are written together, at first after a minute and in a long attack
every ten, so that it cannot use up the database's free day. What a server still holds when it goes to sleep is lost.
"""

from __future__ import annotations

import logging
import re
import threading
import time
from collections import Counter
from collections.abc import Callable

import httpx
import jwt

from . import alarm, errors
from .orders import FIRESTORE, SIGN_IN

log = logging.getLogger("zev.guard")

#: token: a sign-in that we did not give · expired: one of ours that ran out, ordinary · role: an ordinary account at an
#: admin's door · limit: too fast · code: a promo code that does not exist · pay: a payment message with a wrong signature
#: · scan: looking for doors that are not here · odd: not what an app sends · crash: our own mistake · down: speech or Zev did
#: not work for somebody (Google, the database or the day's ceiling).
KINDS = ("token", "expired", "role", "limit", "code", "pay", "scan", "odd", "crash", "down")
QUIET = ("expired", "down")  # no attacks: not among the hours and countries
EVERY, MOST = 60, 600  # seconds between two writes of one server, at first and in a long attack
ORDINARY = ("/", "/favicon.ico", "/robots.txt")  # what a browser asks for by itself
ORDINARY_WAY = "The ordinary way this time"
COUNTRY = re.compile(r"^[A-Z]{2}$")


def kind(status: int, code: str, message: str, path: str) -> str | None:
    """What a refusal was. None: an answer that people get in ordinary use."""
    if path in ("/v1/byl", "/v1/webhooks/qpay", "/api/webhooks/qpay"):
        return "pay" if status == 401 else "crash" if status == 500 else None
    if status == 401:
        return {"Token expired": "expired", "Missing bearer token": None}.get(message, "token")  # none at all: signed out
    if status == 403:
        return "role" if message == "Only for an admin" else None  # an address that waits to be confirmed is ordinary
    if status == 429:
        return "limit" if code == errors.RATE_LIMITED else None  # used up is ordinary
    if code == errors.CODE_UNKNOWN:
        return "code"
    if message in ("Not found", "Method not allowed"):
        return None if path in ORDINARY else "scan"
    if status == 500:
        return "crash"
    if status in (503, 504) and path in ("/v1/transcribe", "/v1/live", "/v1/text"):
        return None if message == ORDINARY_WAY else "down"  # the app sends the same sound the ordinary way
    return "odd" if status in (400, 413, 415, 422) and code == errors.INVALID_REQUEST else None


class Guard:
    """Adds to voice_guard/{day}. It signs in as a writer that can do nothing else (firebase/firestore.rules)."""

    def __init__(self, project: str, account: dict, key: str, http: httpx.Client | None = None,
                 tell: Callable[[list[tuple[str, str]]], None] | None = None) -> None:
        self.root = f"projects/{project}/databases/(default)/documents"
        self.account, self.key, self.http, self.tell = account, key, http or httpx.Client(timeout=3), tell
        self.token, self.expires = "", 0.0
        self.waiting: Counter[tuple[int, str]] = Counter()
        self.next, self.every, self.lock = 0.0, EVERY, threading.Lock()

    def note(self, what: str, country: str = "", now: float | None = None) -> None:
        day, second = divmod(int(time.time() if now is None else now) + 8 * 3600, 86400)  # the dashboard's day is Ulaanbaatar's
        with self.lock:
            self.waiting[day, what] += 1
            if what not in QUIET:
                self.waiting[day, f"h{second // 3600:02d}"] += 1
                self.waiting[day, "from_" + (country if COUNTRY.match(country) else "XX")] += 1

    def due(self, now: float | None = None) -> bool:
        """Is it time to write what was counted? Says yes once."""
        now = time.time() if now is None else now
        with self.lock:
            if not self.waiting or now < self.next:
                return False
            self.every = EVERY if now > self.next + MOST else min(MOST, self.every * 2)
            self.next = now + self.every
            return True

    def send(self) -> None:
        with self.lock:
            mine, self.waiting = self.waiting, Counter()
        said: list[tuple[str, str]] = []
        try:
            for day in {d for d, _ in mine}:
                adds = [{"fieldPath": k, "increment": {"integerValue": str(n)}} for (d, k), n in sorted(mine.items()) if d == day]
                r = self.http.post(FIRESTORE + self.root + ":commit", headers={"Authorization": "Bearer " + self._sign_in()}, json={"writes": [
                    {"update": {"name": f"{self.root}/voice_guard/{day}", "fields": {}}, "updateMask": {"fieldPaths": []}, "updateTransforms": adds}]}).raise_for_status()
                now = [int(v.get("integerValue", 0)) for v in r.json()["writeResults"][0]["transformResults"]]
                said += alarm.passed({a["fieldPath"]: int(a["increment"]["integerValue"]) for a in adds}, {a["fieldPath"]: v for a, v in zip(adds, now)})
        except (httpx.HTTPError, KeyError, IndexError, ValueError) as exc:  # the count is lost, nothing else is
            self.next = time.time() + MOST
            log.warning("guard_unwritten type=%s", type(exc).__name__)
        if said and self.tell:
            try:
                self.tell(said)
            except Exception as exc:  # the type only: the text of an SMTP error can hold the address
                log.error("alarm_unsent type=%s", type(exc).__name__)

    def _sign_in(self) -> str:
        now = int(time.time())
        if now >= self.expires:
            email = self.account["client_email"]
            assertion = jwt.encode({"iss": email, "sub": email, "iat": now, "exp": now + 300, "uid": "zev-guard", "claims": {"guard": True},
                                    "aud": "https://identitytoolkit.googleapis.com/google.identity.identitytoolkit.v1.IdentityToolkit"}, self.account["private_key"], algorithm="RS256")
            got = self.http.post(SIGN_IN, params={"key": self.key}, json={"token": assertion, "returnSecureToken": True}).raise_for_status().json()
            self.token, self.expires = got["idToken"], now + int(got["expiresIn"]) - 120
        return self.token
