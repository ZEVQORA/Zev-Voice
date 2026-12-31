"""In-memory sliding-window rate limiter (per process).

Keys are the authenticated subject hash, or the client IP when auth is off.
Single-process only: with several workers/replicas use a shared store or the
reverse proxy's limiter instead.
"""

from __future__ import annotations

import threading
import time
from collections import deque

from . import errors
from .errors import ApiError


class RateLimiter:
    def __init__(self, per_minute: int, burst_per_10s: int, max_keys: int = 10_000) -> None:
        self.per_minute = per_minute
        self.burst = burst_per_10s
        self._hits: dict[str, deque[float]] = {}
        self._lock = threading.Lock()
        self._max_keys = max_keys

    def full(self, key: str) -> bool:
        """Is this key over its limit, without counting anything?"""
        now = time.monotonic()
        with self._lock:
            q = self._hits.get(key) or ()
            return sum(1 for t in q if now - t < 60.0) >= self.per_minute or sum(1 for t in q if now - t < 10.0) >= self.burst

    def check(self, key: str, now: float | None = None) -> None:
        now = time.monotonic() if now is None else now
        with self._lock:
            q = self._hits.get(key)
            if q is None:
                if len(self._hits) >= self._max_keys:
                    self._evict(now)
                q = self._hits[key] = deque()
            while q and now - q[0] >= 60.0:
                q.popleft()
            recent = sum(1 for t in q if now - t < 10.0)
            if len(q) >= self.per_minute:
                retry = max(1, int(60.0 - (now - q[0])) + 1)
                raise ApiError(429, errors.RATE_LIMITED, "Too many requests", {"Retry-After": str(retry)})
            if recent >= self.burst:
                raise ApiError(429, errors.RATE_LIMITED, "Too many requests", {"Retry-After": "10"})
            q.append(now)

    def _evict(self, now: float) -> None:
        for k in [k for k, q in self._hits.items() if not q or now - q[-1] >= 60.0]:
            del self._hits[k]
        if len(self._hits) >= self._max_keys:  # still full: drop oldest-touched
            oldest = sorted(self._hits.items(), key=lambda kv: kv[1][-1] if kv[1] else 0)
            for k, _ in oldest[: len(oldest) // 10 + 1]:
                del self._hits[k]
