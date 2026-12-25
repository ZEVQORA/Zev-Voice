"""Daily voice limits kept in the database, so they hold across servers and restarts.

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

from . import errors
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
    """Two counters go up in one commit: the user's and everybody's. The limits themselves are in
    firebase/firestore.rules, which refuse the commit when either counter would pass its limit."""

    def __init__(self, project_id: str, *, base_url: str = "https://firestore.googleapis.com",
                 transport: httpx.BaseTransport | None = None) -> None:
        self._root = f"projects/{project_id}/databases/(default)/documents"
        self._http = httpx.Client(base_url=base_url, timeout=4.0, transport=transport)

    def warm(self, authorization: str) -> None:
        """Opens the connection. Reads the user's own counter and counts nothing."""
        self.used(authorization)

    def used(self, authorization: str) -> dict | None:
        """What this user has used today, or None when it cannot be read."""
        url = f"/v1/{self._root}/voice_usage/{_subject(authorization)}/days/{_today()}"
        response = self._http.get(url, headers={"Authorization": authorization})
        if response.status_code == 404:
            return {"requests": 0, "seconds": 0}
        if response.status_code != 200:
            return None
        count = {k: int(v.get("integerValue", 0)) for k, v in response.json().get("fields", {}).items()}
        return {"requests": count.get("requests", 0), "seconds": round(count.get("ms", 0) / 1000)}

    def consume(self, authorization: str, seconds: float) -> None:
        """Counts one request before the paid call. seconds=0 is a text request."""
        user, headers = _subject(authorization), {"Authorization": authorization}
        day = _today()
        mine = f"{self._root}/voice_usage/{user}/days/{day}"
        body = {"writes": [_add(mine, seconds), _add(f"{self._root}/voice_totals/{day}", seconds)]}
        try:
            for _ in range(3):  # 409: another request held the shared counter
                status = self._http.post(f"/v1/{self._root}:commit", json=body, headers=headers).status_code
                if status != 409:
                    break
            if status == 200:
                return
            # The rules say only "refused". If they let the user read the counter, they are installed: it is the limit.
            if status == 403 and self._http.get(f"/v1/{mine}", headers=headers).status_code in (200, 404):
                raise ApiError(429, errors.QUOTA_EXCEEDED, "Daily limit reached", {"Retry-After": "3600"})
            log.error("quota_unavailable status=%d", status)
        except httpx.HTTPError as exc:
            log.error("quota_unreachable type=%s", type(exc).__name__)
        raise ApiError(503, errors.AUTH_UNAVAILABLE, "Usage limit could not be checked")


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
