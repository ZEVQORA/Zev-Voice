"""Free, Plus and Pro: how much voice one person gets a day.

The plan is a custom claim in the Firebase ID token ({"plan": "plus", "until": <unix seconds>}). Only the project's
owner can set it (scripts/set_plan.py), Google signs it, and firebase/firestore.rules enforces the same numbers.
tests/test_plans.py keeps the two in step. When `until` has passed the account is Free again by itself.
"""

from __future__ import annotations

import time

LIMITS = {
    "free": {"requests": 300, "seconds": 1_800},
    "plus": {"requests": 1_000, "seconds": 7_200},
    "pro": {"requests": 3_000, "seconds": 18_000},
}


def of(claims: dict) -> str:
    plan, until = claims.get("plan"), claims.get("until")
    paid = plan in ("plus", "pro") and isinstance(until, int) and not isinstance(until, bool) and until > time.time()
    return plan if paid else "free"
