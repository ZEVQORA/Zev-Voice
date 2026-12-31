"""Promo codes and the sale for everybody: made in the dashboard (site/app/admin), kept in Firestore, docs/payments.md.

A code gives days of a plan for nothing, or takes a percentage off one purchase. The server asks as the signed-in person and
has no rights of its own: firebase/firestore.rules count the uses, let a person use a code once and allow no more days than
the code says.
"""

from __future__ import annotations

import logging
import re
import threading
import time

import httpx

from . import errors, plans
from .errors import ApiError
from .quota import _claims, _subject, _whole

log = logging.getLogger("zev.codes")

CODE = re.compile(r"^[A-Z0-9]{6,20}$")
# Read off a poster and typed on a Mongolian keyboard, these look the same.
_ALIKE = str.maketrans("АВЕЁКМНОӨРСТУҮХ", "ABEEKMHOOPCTYYX", " -\t\n")
LONGEST = 400 * 86400  # as far ahead as a plan may be given, as in the rules


def clean(typed: str) -> str:
    code = typed.upper().translate(_ALIKE)
    if not CODE.match(code):
        raise _unknown()
    return code


def price(plan: str, percent: int) -> int:
    """Whole tens of tögrög."""
    return round(plans.PRICES[plan] * (100 - percent) / 1000) * 10


def _unknown() -> ApiError:
    return ApiError(404, errors.CODE_UNKNOWN, "No such code, or it has ended")


class FirestoreCodes:
    def __init__(self, project_id: str, *, base_url: str = "https://firestore.googleapis.com", transport: httpx.BaseTransport | None = None) -> None:
        self._root = f"projects/{project_id}/databases/(default)/documents"
        self._http = httpx.Client(base_url=base_url, timeout=httpx.Timeout(4.0, connect=1.5), transport=transport or httpx.HTTPTransport(retries=2))
        self._sale, self._until, self._lock = {}, 0.0, threading.Lock()

    def sale(self) -> dict:
        """What everybody pays less now ({"percent", "until"}), or {}. Read once a minute. If it cannot be read, there is none."""
        with self._lock:
            if time.monotonic() >= self._until:
                self._until = time.monotonic() + 60
                try:
                    r = self._http.get(f"/v1/{self._root}/voice_settings/sale", timeout=2.0)
                    f = r.json().get("fields", {}) if r.status_code == 200 else {}
                    self._sale = {"percent": _whole(f.get("percent")), "until": _whole(f.get("until"))}
                except (httpx.HTTPError, ValueError) as exc:
                    log.info("sale_unreadable type=%s", type(exc).__name__)
                    self._sale = {}
            now = self._sale
        return now if now.get("percent") and now["until"] > time.time() else {}

    def prices(self, percent: int = 0) -> dict[str, int]:
        """For this person: the sale or their code, whichever takes off more, never both."""
        return {p: price(p, max(percent, self.sale().get("percent", 0))) for p in plans.PRICES}

    def look(self, authorization: str, typed: str) -> dict:
        """What the code is worth to this person: {"code", "plan", "days", "percent", "taken", "grant"}."""
        code, user = clean(typed), _subject(authorization)
        names = [f"{self._root}/voice_codes/{code}", f"{self._root}/voice_codes/{code}/people/{user}", f"{self._root}/voice_grants/{user}"]
        r = self._send(":batchGet", {"documents": names}, authorization)
        if r.status_code != 200:
            raise _down("look", r.status_code)
        found = {d["found"]["name"]: d["found"].get("fields", {}) for d in r.json() if "found" in d}
        c, taken, g = found.get(names[0]), names[1] in found, found.get(names[2], {})
        if c is None or _whole(c.get("until")) <= time.time() or (_whole(c.get("used")) >= _whole(c.get("uses")) and not taken):
            raise _unknown()
        return {"code": code, "plan": c["plan"]["stringValue"], "days": _whole(c.get("days")), "percent": _whole(c.get("percent")), "taken": taken,
                "grant": {"plan": g.get("plan", {}).get("stringValue", "free"), "until": _whole(g.get("until"))}}

    def gift(self, authorization: str, code: dict) -> tuple[str, int]:
        """Opens the days this code gives: (plan, until). They come after what is left of the same plan."""
        if code["taken"]:
            raise ApiError(409, errors.CODE_USED, "This account has used the code")
        now, claims, had, plan = time.time(), _claims(authorization), code["grant"], code["plan"]
        bought = plans.of(claims)
        given = had["plan"] if had["until"] > now else "free"
        if plan == "plus" and "pro" in (bought, given):
            raise ApiError(409, errors.CODE_LOWER, "The account already has more than this code gives")
        left = max(claims["until"] - now if bought == plan else 0,
                   0 if given == "free" else (had["until"] - now) * (1 if given == plan else plans.PRICES[given] / plans.PRICES[plan]))
        until = int(now + min(left + code["days"] * 86400, LONGEST - 60))
        fields = {"plan": {"stringValue": plan}, "until": {"integerValue": str(until)}, "blocked": {"booleanValue": False},
                  "by": {"stringValue": "code"}, "code": {"stringValue": code["code"]}}
        self._take(authorization, code["code"], [{"update": {"name": f"{self._root}/voice_grants/{_subject(authorization)}", "fields": fields},
                                                  "updateTransforms": [{"fieldPath": "at", "setToServerValue": "REQUEST_TIME"}]}])
        return plan, until

    def reserve(self, authorization: str, code: dict) -> None:
        """One place among the uses of a discount, when the payment page is made. The same person may try again with it."""
        if not code["taken"]:
            self._take(authorization, code["code"], [])

    def _take(self, authorization: str, code: str, more: list[dict]) -> None:
        name = f"{self._root}/voice_codes/{code}"
        writes = [{"update": {"name": name, "fields": {}}, "updateMask": {"fieldPaths": []},
                   "updateTransforms": [{"fieldPath": "used", "increment": {"integerValue": "1"}}]},
                  {"update": {"name": f"{name}/people/{_subject(authorization)}", "fields": {}}, "currentDocument": {"exists": False},
                   "updateTransforms": [{"fieldPath": "at", "setToServerValue": "REQUEST_TIME"}]}, *more]
        for _ in range(4):  # 409: somebody else took a place at the same moment
            r = self._send(":commit", {"writes": writes}, authorization)
            if r.status_code != 409 or "ALREADY_EXISTS" in r.text:
                break
        if r.status_code == 200:
            return
        if r.status_code == 409 and "ALREADY_EXISTS" in r.text:
            raise ApiError(409, errors.CODE_USED, "This account has used the code")
        if r.status_code == 403:  # the last place went, it ended just now, or the account was stopped
            raise _unknown()
        raise _down("take", r.status_code)

    def _send(self, what: str, body: dict, authorization: str) -> httpx.Response:
        try:
            return self._http.post(f"/v1/{self._root}{what}", json=body, headers={"Authorization": authorization})
        except httpx.HTTPError as exc:
            log.warning("codes_unreachable type=%s", type(exc).__name__)
            raise ApiError(503, errors.BUSY, "Try again", {"Retry-After": "3"}) from None


def _down(step: str, status: int) -> ApiError:
    log.warning("code_failed step=%s status=%d", step, status)
    return ApiError(503, errors.BUSY, "Try again", {"Retry-After": "3"})
