"""Buying Plus or Pro inside the app, through Byl (QPay, SocialPay, Pocket): docs/payments.md.

The app asks for a payment page and opens it. That it was paid is only ever learned from Byl itself: their webhook and
the app's "I am back" both end in `settle`, which asks Byl again and then writes the plan into the account. Paying gives
30 days. No card, bank or phone number passes through here, and none is logged.
"""

from __future__ import annotations

import hashlib
import hmac
import json
import logging
import re
import time

import httpx

from . import errors, plans
from .errors import ApiError
from .google import Accounts

log = logging.getLogger("zev.pay")

BYL = "https://byl.mn/api/v1/projects/{}/checkouts"
PAGE = "https://zev-voice.vercel.app/paid"  # site/app/paid
DAYS = 30
_REFERENCE = re.compile(r"^([A-Za-z0-9]{1,40})\.(plus|pro)(?:\.([A-Z0-9]{6,20}))?$")  # who, what, and the promo code (app/codes.py)


def extended(claims: dict, plan: str, checkout: int, now: float | None = None, code: str | None = None) -> dict:
    """The account's claims after a payment. Days that are left stay: on the same plan as they are, on another one as many
    days as their money buys there. A payment that is already in changes nothing."""
    now, paid = time.time() if now is None else now, claims.get("paid") or []
    if checkout in paid:
        return claims
    old = plans.of(claims)
    left = max(0.0, claims["until"] - now) * plans.PRICES[old] / plans.PRICES[plan] if old != "free" else 0.0
    codes = {"codes": [*(claims.get("codes") or []), code][-10:]} if code else {}
    return claims | {"plan": plan, "until": int(now + left) + DAYS * 86400, "paid": [*paid, checkout][-10:]} | codes


class Payments(Accounts):
    def __init__(self, project: str, account: str, byl_project: str, token: str, secret: str, *, client: httpx.Client | None = None) -> None:
        super().__init__(project, account, client=client)
        self._url, self._byl, self._secret = BYL.format(byl_project), {"Authorization": "Bearer " + token, "Accept": "application/json"}, secret.encode()

    def signed(self, body: bytes, signature: str | None) -> bool:
        return hmac.compare_digest(hmac.new(self._secret, body, hashlib.sha256).hexdigest().encode(), (signature or "").encode())

    def begin(self, uid: str, email: str | None, plan: str, amount: int | None = None, code: str | None = None) -> dict:
        """A payment page for this user and this plan: {"id", "url"}. A code that this account has paid with is over."""
        reference = f"{uid}.{plan}" + (f".{code}" if code else "")
        if not _REFERENCE.match(reference):
            raise ApiError(503, errors.PAYMENT_UNAVAILABLE, "This account cannot pay here")
        item = {"price_data": {"unit_amount": plans.PRICES[plan] if amount is None else amount, "product_data": {"name": f"Zev Voice {plan.title()}, {DAYS} хоног"}}, "quantity": 1}
        body = {"items": [item], "success_url": PAGE, "cancel_url": PAGE + "?no", "client_reference_id": reference}
        try:
            if code and code in (self._claims_of(uid) or {}).get("codes", []):
                raise ApiError(409, errors.CODE_USED, "This account has used the code")
            r = self._http.post(self._url, headers=self._byl, json=body | ({"customer_email": email} if email else {}))
            r.raise_for_status()
            page = r.json()["data"]
            if not str(page["url"]).startswith("https://byl.mn/"):
                raise ValueError("url")
            return {"id": int(page["id"]), "url": page["url"]}
        except (httpx.HTTPError, ValueError, KeyError, TypeError) as exc:
            raise _down("begin", exc) from None

    def settle(self, checkout: int, uid: str | None = None) -> str | None:
        """The plan that was paid for, or None when it is not paid yet. With `uid`, only that user's own payment is looked at."""
        try:
            r = self._http.get(f"{self._url}/{checkout}", headers=self._byl)
            page = None if r.status_code == 404 else r.raise_for_status().json()["data"]
            found = _REFERENCE.match(str(page.get("client_reference_id"))) if page else None
            if not found or uid not in (None, found[1]):
                raise ApiError(404, errors.NOT_FOUND, "No such payment")
            if page["status"] != "complete":
                return None
            plan = found[2]
            claims = self._claims_of(found[1])
            if claims is None:
                log.warning("paid_account_gone checkout=%d", checkout)  # deleted after paying: a person has to look at it
                return None
            after = extended(claims, plan, checkout, code=found[3])
            if after is not claims:
                self._google("update", {"localId": found[1], "customAttributes": json.dumps(after)})
                log.info("paid plan=%s checkout=%d", plan, checkout)
            return plan
        except (httpx.HTTPError, ValueError, KeyError, TypeError) as exc:
            raise _down("settle", exc) from None


    def _claims_of(self, uid: str) -> dict | None:
        users = self._google("lookup", {"localId": [uid]}).get("users")
        return json.loads(users[0].get("customAttributes") or "{}") if users else None


def _down(step: str, exc: Exception) -> ApiError:
    status = exc.response.status_code if isinstance(exc, httpx.HTTPStatusError) else 0
    log.warning("payment_failed step=%s type=%s status=%d", step, type(exc).__name__, status)
    return ApiError(503, errors.PAYMENT_UNAVAILABLE, "Payment is not available right now")
