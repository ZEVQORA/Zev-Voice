"""Voice limits kept in the database, so they hold across servers and restarts.

The database call runs as the signed-in user: the server forwards the user's own
access token and holds no elevated key. If the check cannot be made the request is
refused; an outage must not turn into unlimited paid calls.
"""

from __future__ import annotations

import base64
import json
import logging
import random
import threading
import time

import httpx

from . import errors, plans
from .errors import ApiError
from .net import OPEN

log = logging.getLogger("zev.quota")

# Everybody's day is one document, and the database lets one writer at it at a time. Who was turned away waits a little,
# each a different time, so that they do not all come back together.
PAUSES = (0.05, 0.1, 0.2, 0.4, 0.8)
JUST_NOW = 15.0  # seconds


class SupabaseQuota:
    def __init__(self, url: str, publishable_key: str, *, transport: httpx.BaseTransport | None = None) -> None:
        self._http = httpx.Client(base_url=url.rstrip("/"), timeout=4.0, transport=transport,
                                  headers={"apikey": publishable_key})

    def consume(self, authorization: str, seconds: float, zev: int | None = None) -> None:
        """Counts one request before the paid call. seconds=0 is a text request."""
        try:
            response = self._http.post("/rest/v1/rpc/consume_voice_quota", json={"p_seconds": round(seconds, 2)},
                                       headers={"Authorization": authorization})
            allowed = response.json().get("allowed") if response.status_code == 200 else None
        except (httpx.HTTPError, ValueError, AttributeError) as exc:
            log.error("quota_unreachable type=%s", type(exc).__name__)
            allowed = None
        if allowed is True:
            return
        if allowed is False:
            raise ApiError(429, errors.QUOTA_EXCEEDED, "Daily limit reached", {"Retry-After": "3600"})
        log.error("quota_unavailable")
        raise ApiError(503, errors.BUSY, "Usage limit could not be checked", {"Retry-After": "5"})


class FirestoreQuota:
    """Three counters go up in one commit: the user's month, the user's day and everybody's day. The limits themselves are
    in firebase/firestore.rules, which refuse the commit when there is no room."""

    def __init__(self, project_id: str, *, base_url: str = "https://firestore.googleapis.com",
                 transport: httpx.BaseTransport | None = None) -> None:
        self._root = f"projects/{project_id}/databases/(default)/documents"
        # A connection that does not open is tried again; a request that was sent never is, or it would count twice.
        self._http = httpx.Client(base_url=base_url, timeout=httpx.Timeout(4.0, connect=1.5), transport=transport or httpx.HTTPTransport(retries=2, limits=OPEN))
        self._grants: dict[str, tuple[float, dict]] = {}
        self._seen: set[tuple] = set()
        self._gone: dict[str, float] = {}  # deleted accounts: another device's sign-in is good for up to an hour more
        self._used: dict[str, tuple[float, tuple[dict, dict]]] = {}

    def grant(self, authorization: str) -> dict:
        """What an admin gave this account in the dashboard ({"plan", "until", "blocked"}), or {}. Remembered for two minutes."""
        user = _subject(authorization)
        at, grant = self._grants.get(user, (0.0, {}))
        if time.monotonic() - at < 120 and at:
            return grant
        try:
            r = self._http.get(f"/v1/{self._root}/voice_grants/{user}", headers={"Authorization": authorization})
        except httpx.HTTPError as exc:
            log.info("grant_unreadable type=%s", type(exc).__name__)
            return {}
        return self._granted(user, r.json().get("fields")) if r.status_code in (200, 404) else {}

    def report(self, authorization: str, text: str) -> None:
        """An answer of Zev this person found wrong or offensive, for an admin to read. It stands nowhere else."""
        user, hour = _subject(authorization), int(time.time() // 3600)
        body = {"writes": [{"update": {"name": f"{self._root}/voice_reports/{user}_{hour}", "fields": {"text": {"stringValue": text}}},
                            "currentDocument": {"exists": False}, "updateTransforms": [{"fieldPath": "at", "setToServerValue": "REQUEST_TIME"}]}]}
        try:
            status = self._http.post(f"/v1/{self._root}:commit", json=body, headers={"Authorization": authorization}).status_code
        except httpx.HTTPError:
            status = 0
        if status == 409:
            raise ApiError(429, errors.RATE_LIMITED, "One report an hour", {"Retry-After": "3600"})
        if status != 200:
            log.warning("report_failed status=%d", status)
            raise ApiError(503, errors.BUSY, "Try again", {"Retry-After": "3"})

    def renew(self, authorization: str) -> None:
        """The account was just given something: ask again."""
        self._grants.pop(_subject(authorization), None)

    def _granted(self, user: str, fields: dict | None) -> dict:
        f = fields or {}
        grant = {"plan": f.get("plan", {}).get("stringValue", "free"), "until": _whole(f.get("until")),
                 "blocked": f.get("blocked", {}).get("booleanValue", False)} if f else {}
        if len(self._grants) > 5_000:
            self._grants.clear()
        self._grants[user] = (time.monotonic(), grant)
        return grant

    def _commit(self, body: dict, headers: dict) -> httpx.Response:
        """409: another request held the shared counter, and nothing was counted."""
        for pause in (*PAUSES, None):
            response = self._http.post(f"/v1/{self._root}:commit", json=body, headers=headers)
            if response.status_code != 409 or pause is None:
                return response
            time.sleep(pause * random.uniform(0.5, 1.5))

    def used(self, authorization: str, just_now: bool = False) -> tuple[dict, dict] | None:
        """What this user has used this month and today, or None when it cannot be read. `just_now`: an answer from a few
        seconds ago will do, if nothing was counted here since. Only for looking: `consume` always asks the database."""
        user = _subject(authorization)
        at, counts = self._used.get(user, (0.0, None))
        if just_now and counts and time.monotonic() - at < JUST_NOW:
            return counts
        names = [*self._mine(user), f"{self._root}/voice_grants/{user}"]
        response = self._http.post(f"/v1/{self._root}:batchGet", json={"documents": names}, headers={"Authorization": authorization})
        if response.status_code != 200:
            return None
        found = {d["found"]["name"]: d["found"].get("fields", {}) for d in response.json() if "found" in d}
        self._granted(user, found.get(names[2]))
        month, day = (_count(*(found.get(n, {}).get(k) for k in ("requests", "ms"))) for n in names[:2])
        counts = month | {"zev": _whole(found.get(names[0], {}).get("zev"))}, day
        if len(self._used) > 5_000:
            self._used.clear()
        self._used[user] = (time.monotonic(), counts)
        return counts

    def _note(self, headers: dict, app: tuple[str, str], first: bool) -> None:
        """For the dashboard, after the answer is on its way: one more person today, and who it is with which app."""
        claims, today = _claims(headers["Authorization"]), _today()
        if time.monotonic() < self._gone.get(claims["sub"], 0):
            return
        writes = [{"update": {"name": f"{self._root}/voice_people/{today}", "fields": {}}, "updateMask": {"fieldPaths": []},
                   "updateTransforms": [{"fieldPath": "n", "increment": {"integerValue": "1"}}]}] if first else []
        paid = claims.get("paid")
        writes.append({"update": {"name": f"{self._root}/voice_users/{claims['sub']}", "fields": {
                           "email": {"stringValue": claims.get("email", "")}, "plan": {"stringValue": plans.of(claims)},
                           "until": {"integerValue": str(claims.get("until") or 0)}, "last": {"integerValue": str(today)},
                           "paid": {"integerValue": str(len(paid) if isinstance(paid, list) else 0)},
                           "apps": {"mapValue": {"fields": {app[0]: {"stringValue": app[1]}}}}}},
                       "updateMask": {"fieldPaths": ["email", "plan", "until", "last", "paid", f"apps.{app[0]}"]},
                       "updateTransforms": [{"fieldPath": "since", "minimum": {"integerValue": str(today)}}]})
        for write in writes:  # apart, so that one that is refused does not take the other with it
            try:
                status = self._commit({"writes": [write]}, headers).status_code
                if status != 200:
                    log.info("note_refused status=%d", status)
            except httpx.HTTPError as exc:
                log.info("note_lost type=%s", type(exc).__name__)

    def forget(self, authorization: str) -> None:
        """Before an account is deleted: the address and the devices go."""
        user = _subject(authorization)
        self._seen = {s for s in self._seen if s[0] != user}
        now = time.monotonic()
        self._gone = {u: until for u, until in self._gone.items() if until > now} | {user: now + 3700}
        answer = self._http.delete(f"/v1/{self._root}/voice_users/{user}", headers={"Authorization": authorization})
        if answer.status_code not in (200, 404):
            log.error("person_undeleted status=%d", answer.status_code)
            raise ApiError(503, errors.BUSY, "The account's entry could not be deleted", {"Retry-After": "5"})

    def _room(self, authorization: str, month: dict, day: dict, seconds: float) -> bool:
        """The same question as room() in firebase/firestore.rules."""
        claims, grant = _claims(authorization), self.grant(authorization)
        limit = plans.LIMITS[plans.better((plans.of(claims), claims.get("until")), (grant.get("plan"), grant.get("until")))[0]]
        return not grant.get("blocked") and (all(month[k] < limit[k] for k in limit)
                                             or day["requests"] < plans.DAILY["requests"] and day["seconds"] + seconds <= plans.DAILY["seconds"])

    def _mine(self, user: str) -> tuple[str, str]:
        at = plans.local()
        return (f"{self._root}/voice_usage/{user}/months/{at.tm_year * 100 + at.tm_mon}",
                f"{self._root}/voice_usage/{user}/days/{_today()}")

    def near(self, authorization: str, seconds: int) -> None:
        """What a device heard by itself: the user's own time, but nothing of everybody's day. No room for it is no error: it
        was said already."""
        user = _subject(authorization)
        mine = self._mine(user)
        self._used.pop(user, None)
        body = {"writes": [_add(mine[0], seconds, near=True), _add(mine[1], seconds)]}
        try:
            status = self._commit(body, {"Authorization": authorization}).status_code
        except httpx.HTTPError as exc:
            log.error("quota_unreachable type=%s", type(exc).__name__)
            status = 0
        if status not in (200, 403):
            raise ApiError(503, errors.BUSY, "The time could not be counted", {"Retry-After": "5"})

    def consume(self, authorization: str, seconds: float, zev: int | None = None,
                app: tuple[str, str] = ("other", ""), feature: str = "speech") -> tuple[dict, dict] | None:
        """Counts one request before the paid call. seconds=0 is a text request. zev, for Free only: 1 when Zev is called,
        otherwise 0, which counts nothing but tells how often it was. Returns the month and the day as they
        are now: the database says so in the same answer, so nobody waits for a second question."""
        headers = {"Authorization": authorization}
        user = _subject(authorization)
        mine, use = self._mine(user), f"{app[0]}_{feature}"
        self._used.pop(user, None)
        body = {"writes": [_add(mine[0], seconds, zev, use), _add(mine[1], seconds), _add(f"{self._root}/voice_totals/{_today()}", seconds, None, use)]}
        try:
            response = self._commit(body, headers)
            status = response.status_code
            if status == 200:
                results = response.json().get("writeResults", [])
                counts = [w.get("transformResults", []) for w in results[:2]]
                if len(counts) != 2:
                    return None
                first, seen = _whole(*counts[1][:1]) == 1, (user, *app, _today())
                if first or seen not in self._seen:  # nobody waits for this
                    if len(self._seen) > 5_000:
                        self._seen.clear()
                    self._seen.add(seen)
                    threading.Thread(target=self._note, args=(headers, app, first), daemon=True).start()
                return _count(*counts[0][:2]) | ({} if zev is None else {"zev": _whole(*counts[0][2:3])}), _count(*counts[1])
            # The rules say only "refused". What this person has used tells whose limit it was.
            now = self.used(authorization) if status == 403 else None
            if now is not None:
                if zev and now[0]["zev"] >= plans.TASTE:
                    raise ApiError(402, errors.PLAN_REQUIRED, "This month's free uses of Zev are gone")
                if self._room(authorization, *now, seconds):
                    log.error("day_full")  # everybody's day is full, or an admin stopped it: nobody's own time is gone
                    raise ApiError(503, errors.BUSY, "Everybody together has used today's amount", {"Retry-After": "60"})
                raise ApiError(429, errors.QUOTA_EXCEEDED, "Usage limit reached", {"Retry-After": "3600"})
            log.error("quota_unavailable status=%d", status)
            if status == 409:  # too many at once, nothing else: the apps offer to try again, with the sound they still have
                raise ApiError(503, errors.BUSY, "Too many people at once, retry shortly", {"Retry-After": "2"})
        except httpx.HTTPError as exc:
            log.error("quota_unreachable type=%s", type(exc).__name__)
        raise ApiError(503, errors.BUSY, "Usage limit could not be checked", {"Retry-After": "5"})  # the apps keep the sound


def _count(requests: dict | None = None, ms: dict | None = None) -> dict:
    return {"requests": _whole(requests), "seconds": round(_whole(ms) / 1000)}


def _whole(value: dict | None = None) -> int:
    return int((value or {}).get("integerValue", 0))


def _today() -> int:
    return int((time.time() + 8 * 3600) // 86400)  # the day in Ulaanbaatar, as the rules count it


def _add(name: str, seconds: float, zev: int | None = None, use: str | None = None, near: bool = False) -> dict:
    count = {"requests": 1, "ms": round(seconds * 1000)} | ({"near": round(seconds * 1000)} if near else {}) | ({} if zev is None else {"zev": zev}) | ({f"use.{use}": 1} if use else {})
    return {"update": {"name": name, "fields": {}}, "updateMask": {"fieldPaths": []},
            "updateTransforms": [{"fieldPath": k, "increment": {"integerValue": str(v)}} for k, v in count.items()]}


def _claims(authorization: str) -> dict:
    """auth.py has already verified this token, and the rules check it again."""
    part = authorization.split(".")[1]
    return json.loads(base64.urlsafe_b64decode(part + "=" * (-len(part) % 4)))


def _subject(authorization: str) -> str:
    """User id for the path."""
    sub = _claims(authorization)["sub"]
    if not sub.isalnum():  # Firebase ids are letters and digits; anything else could change the path
        raise ApiError(401, errors.UNAUTHORIZED, "Invalid bearer token")
    return sub
