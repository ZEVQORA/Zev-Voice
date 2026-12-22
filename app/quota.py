"""Daily voice limits kept in Supabase, so they hold across servers and restarts.

The database function runs as the signed-in user: the server forwards the user's own
access token and holds no elevated key. If the check cannot be made the request is
refused; an outage must not turn into unlimited paid calls.
"""

from __future__ import annotations

import logging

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
