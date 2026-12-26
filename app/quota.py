"""Voice limits kept in the database, so they hold across servers and restarts.

The database call runs as the signed-in user: the server forwards the user's own
access token and holds no elevated key. If the check cannot be made the request is
refused; an outage must not turn into unlimited paid calls.
"""

from __future__ import annotations

import base64
import json
import logging
import time

import httpx

from . import errors, plans
from .errors import ApiError

log = logging.getLogger("zev.quota")


class SupabaseQuota:
    def __init__(self, url: str, publishable_key: str, *, transport: httpx.BaseTransport | None = None) -> None:
        self._http = httpx.Client(base_url=url.rstrip("/"), timeout=4.0, transport=transport,
                                  headers={"apikey": publishable_key})

    def consume(self, authorization: str, seconds: float) -> None:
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
        return month, day

    def _mine(self, user: str) -> tuple[str, str]:
        at = plans.local()
        return (f"{self._root}/voice_usage/{user}/months/{at.tm_year * 100 + at.tm_mon}",
                f"{self._root}/voice_usage/{user}/days/{_today()}")

    def consume(self, authorization: str, seconds: float) -> tuple[dict, dict] | None:
        """Counts one request before the paid call. seconds=0 is a text request. Returns the month and the day as they
        are now: the database says so in the same answer, so nobody waits for a second question."""
        headers = {"Authorization": authorization}
        mine = self._mine(_subject(authorization))
        body = {"writes": [_add(name, seconds) for name in (*mine, f"{self._root}/voice_totals/{_today()}")]}
        try:
            for _ in range(3):  # 409: another request held the shared counter
                response = self._http.post(f"/v1/{self._root}:commit", json=body, headers=headers)
                status = response.status_code
                if status != 409:
                    break
            if status == 200:
                results = response.json().get("writeResults", [])
                counts = [_count(*w.get("transformResults", [])) for w in results[:2]]
                return (counts[0], counts[1]) if len(counts) == 2 else None
            # The rules say only "refused". If they let the user read the counter, they are installed: it is the limit.
            if status == 403 and self._http.get(f"/v1/{mine[0]}", headers=headers).status_code in (200, 404):
                raise ApiError(429, errors.QUOTA_EXCEEDED, "Usage limit reached", {"Retry-After": "3600"})
            log.error("quota_unavailable status=%d", status)
        except httpx.HTTPError as exc:
            log.error("quota_unreachable type=%s", type(exc).__name__)
        raise ApiError(503, errors.AUTH_UNAVAILABLE, "Usage limit could not be checked")


def _count(requests: dict | None = None, ms: dict | None = None) -> dict:
    number = lambda v: int((v or {}).get("integerValue", 0))  # noqa: E731
    return {"requests": number(requests), "seconds": round(number(ms) / 1000)}


def _today() -> int:
    return int((time.time() + 8 * 3600) // 86400)  # the day in Ulaanbaatar, as the rules count it


def _add(name: str, seconds: float) -> dict:
    count = {"requests": 1, "ms": round(seconds * 1000)}
    return {"update": {"name": name, "fields": {}}, "updateMask": {"fieldPaths": []},
            "updateTransforms": [{"fieldPath": k, "increment": {"integerValue": str(v)}} for k, v in count.items()]}


def _subject(authorization: str) -> str:
    """User id for the path. auth.py has already verified this token, and the rules check it again."""
    part = authorization.split(".")[1]
    sub = json.loads(base64.urlsafe_b64decode(part + "=" * (-len(part) % 4)))["sub"]
    if not sub.isalnum():  # Firebase ids are letters and digits; anything else could change the path
        raise ApiError(401, errors.UNAUTHORIZED, "Invalid bearer token")
    return sub
