"""Voice limits kept in the database, so they hold across servers and restarts.

The database call runs as the signed-in user: the server forwards the user's own
access token and holds no elevated key. If the check cannot be made the request is
refused; an outage must not turn into unlimited paid calls.
"""

from __future__ import annotations

import base64
import json
import logging
import threading
import time

import httpx

from . import errors, plans
from .errors import ApiError

log = logging.getLogger("zev.quota")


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
        raise ApiError(503, errors.AUTH_UNAVAILABLE, "Usage limit could not be checked")


class FirestoreQuota:
    """Three counters go up in one commit: the user's month, the user's day and everybody's day. The limits themselves are
    in firebase/firestore.rules, which refuse the commit when there is no room."""

    def __init__(self, project_id: str, *, base_url: str = "https://firestore.googleapis.com",
                 transport: httpx.BaseTransport | None = None) -> None:
        self._root = f"projects/{project_id}/databases/(default)/documents"
        self._http = httpx.Client(base_url=base_url, timeout=4.0, transport=transport)

    def used(self, authorization: str) -> tuple[dict, dict] | None:
        """What this user has used this month and today, or None when it cannot be read."""
        names = self._mine(_subject(authorization))
        response = self._http.post(f"/v1/{self._root}:batchGet", json={"documents": names}, headers={"Authorization": authorization})
        if response.status_code != 200:
            return None
        found = {d["found"]["name"]: d["found"].get("fields", {}) for d in response.json() if "found" in d}
        month, day = (_count(*(found.get(n, {}).get(k) for k in ("requests", "ms"))) for n in names)
        return month | {"zev": _whole(found.get(names[0], {}).get("zev"))}, day

    def _person(self, headers: dict) -> None:
        one = {"update": {"name": f"{self._root}/voice_people/{_today()}", "fields": {}}, "updateMask": {"fieldPaths": []},
               "updateTransforms": [{"fieldPath": "n", "increment": {"integerValue": "1"}}]}
        try:
            for _ in range(3):
                if self._http.post(f"/v1/{self._root}:commit", json={"writes": [one]}, headers=headers).status_code != 409:
                    return
        except httpx.HTTPError as exc:
            log.info("person_not_counted type=%s", type(exc).__name__)

    def _mine(self, user: str) -> tuple[str, str]:
        at = plans.local()
        return (f"{self._root}/voice_usage/{user}/months/{at.tm_year * 100 + at.tm_mon}",
                f"{self._root}/voice_usage/{user}/days/{_today()}")

    def consume(self, authorization: str, seconds: float, zev: int | None = None) -> tuple[dict, dict] | None:
        """Counts one request before the paid call. seconds=0 is a text request. zev, for Free only: 1 when Zev is called,
        otherwise 0, which counts nothing but tells how often it was. Returns the month and the day as they
        are now: the database says so in the same answer, so nobody waits for a second question."""
        headers = {"Authorization": authorization}
        mine = self._mine(_subject(authorization))
        body = {"writes": [_add(mine[0], seconds, zev), _add(mine[1], seconds), _add(f"{self._root}/voice_totals/{_today()}", seconds)]}
        try:
            for _ in range(3):  # 409: another request held the shared counter
                response = self._http.post(f"/v1/{self._root}:commit", json=body, headers=headers)
                status = response.status_code
                if status != 409:
                    break
            if status == 200:
                results = response.json().get("writeResults", [])
                counts = [w.get("transformResults", []) for w in results[:2]]
                if len(counts) != 2:
                    return None
                if _whole(*counts[1][:1]) == 1:  # their first today: one more person. Nobody waits for this number.
                    threading.Thread(target=self._person, args=(headers,), daemon=True).start()
                return _count(*counts[0][:2]) | ({} if zev is None else {"zev": _whole(*counts[0][2:])}), _count(*counts[1])
            # The rules say only "refused". If they let the user read the counter, they are installed: it is the limit.
            month = self._http.get(f"/v1/{mine[0]}", headers=headers) if status == 403 else None
            if month is not None and month.status_code in (200, 404):
                if zev and _whole(month.json().get("fields", {}).get("zev")) >= plans.TASTE:
                    raise ApiError(402, errors.PLAN_REQUIRED, "This month's free uses of Zev are gone")
                raise ApiError(429, errors.QUOTA_EXCEEDED, "Usage limit reached", {"Retry-After": "3600"})
            log.error("quota_unavailable status=%d", status)
        except httpx.HTTPError as exc:
            log.error("quota_unreachable type=%s", type(exc).__name__)
        raise ApiError(503, errors.AUTH_UNAVAILABLE, "Usage limit could not be checked")


def _count(requests: dict | None = None, ms: dict | None = None) -> dict:
    return {"requests": _whole(requests), "seconds": round(_whole(ms) / 1000)}


def _whole(value: dict | None = None) -> int:
    return int((value or {}).get("integerValue", 0))


def _today() -> int:
    return int((time.time() + 8 * 3600) // 86400)  # the day in Ulaanbaatar, as the rules count it


def _add(name: str, seconds: float, zev: int | None = None) -> dict:
    count = {"requests": 1, "ms": round(seconds * 1000)} | ({} if zev is None else {"zev": zev})
    return {"update": {"name": name, "fields": {}}, "updateMask": {"fieldPaths": []},
            "updateTransforms": [{"fieldPath": k, "increment": {"integerValue": str(v)}} for k, v in count.items()]}


def _subject(authorization: str) -> str:
    """User id for the path. auth.py has already verified this token, and the rules check it again."""
    part = authorization.split(".")[1]
    sub = json.loads(base64.urlsafe_b64decode(part + "=" * (-len(part) % 4)))["sub"]
    if not sub.isalnum():  # Firebase ids are letters and digits; anything else could change the path
        raise ApiError(401, errors.UNAUTHORIZED, "Invalid bearer token")
    return sub
