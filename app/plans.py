"""Free, Plus and Pro: how much voice one person gets a day.

The plan is a custom claim in the Firebase ID token ({"plan": "plus", "until": <unix seconds>}). Only the project's
owner can set it (scripts/set_plan.py), Google signs it, and firebase/firestore.rules enforces the same numbers.
tests/test_plans.py keeps the two in step. When `until` has passed the account is Free again by itself.
"""

from __future__ import annotations

import time

# Somebody who uses all of it every day still costs less than they pay: docs/payments.md, tests/test_plans.py.
LIMITS = {
    "free": {"requests": 50, "seconds": 180},
    "plus": {"requests": 80, "seconds": 300},
    "pro": {"requests": 150, "seconds": 1_200},
}


def of(claims: dict) -> str:
    plan, until = claims.get("plan"), claims.get("until")
    paid = plan in ("plus", "pro") and isinstance(until, int) and not isinstance(until, bool) and until > time.time()
    return plan if paid else "free"
