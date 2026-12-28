"""Free, Plus and Pro: how much voice one person gets a month.

People speak in short pieces, some days a lot and some days not at all, so there is one amount for the month and no
daily share of it. When it is gone there is still a little every day (DAILY): nobody is left with nothing at the moment
they need it.

An admin can also give a plan in the dashboard (voice_grants, site/app/admin); whichever is more counts. Otherwise the plan is a custom claim in the Firebase ID token ({"plan": "plus", "until": <unix seconds>}). Only the project's
owner can set it (scripts/set_plan.py), Google signs it, and firebase/firestore.rules enforces the same numbers.
tests/test_plans.py keeps the two in step. When `until` has passed the account is Free again by itself.
"""

from __future__ import annotations

import json
import time

# Speaking all of it still costs less than they pay, also with words shown live: docs/payments.md, tests/test_plans.py.
LIMITS = {
    "free": {"requests": 900, "seconds": 900},
    "plus": {"requests": 1_800, "seconds": 7_200},
    "pro": {"requests": 4_500, "seconds": 32_400},
}
PRICES = {"plus": 3_900, "pro": 14_900}  # tögrög for 30 days, the same as site/lib/plans.ts
DAILY = {"requests": 20, "seconds": 60}
# Who may call Zev ("Зэв ээ, ...": change, reply, ask) as often as they like. Free gets a taste of it every month.
# What the phone does by itself, such as "Зэв ээ, буцаа", is everybody's.
ZEV = {"plus", "pro"}
TASTE = 5


def of(claims: dict) -> str:
    plan, until = claims.get("plan"), claims.get("until")
    paid = plan in ("plus", "pro") and isinstance(until, int) and not isinstance(until, bool) and until > time.time()
    return plan if paid else "free"


def claims_of(account: dict) -> dict:
    """What is written on an account of Google's sign-in service."""
    try:
        claims = json.loads(account.get("customAttributes") or "{}")
    except ValueError:
        return {}
    return claims if isinstance(claims, dict) else {}


def better(bought: tuple, given: tuple) -> tuple[str, int | None]:
    """The plan of the token or the one an admin gave: the higher one, and of two equal ones the longer."""
    all_ = [(p, u) for p, u in (bought, given) if p in ("plus", "pro") and u and u > time.time()]
    return max(all_, key=lambda x: (x[0] == "pro", x[1]), default=("free", None))


def local(now: float | None = None) -> time.struct_time:
    """The date in Ulaanbaatar, as the database rules count it."""
    return time.gmtime((time.time() if now is None else now) + 8 * 3600)


def usage(plan: str, month: dict, day: dict, now: float | None = None) -> dict:
    """What the apps draw: how full the month is, what is left, and when it starts again."""
    limit, at = LIMITS[plan], local(now)
    share = min(1.0, max(month[k] / limit[k] for k in limit))
    year, following = (at.tm_year + 1, 1) if at.tm_mon == 12 else (at.tm_year, at.tm_mon + 1)
    spare = max(0, DAILY["seconds"] - day["seconds"]) if day["requests"] < DAILY["requests"] else 0
    taste = None if plan in ZEV else max(0, TASTE - month.get("zev", 0))
    return {"plan": plan, "zev": taste != 0, "zev_left": taste, "share": round(share, 3), "left_seconds": 0 if share >= 1 else limit["seconds"] - month["seconds"],
            "today_seconds": spare, "resets": f"{year}-{following:02}-01"}
