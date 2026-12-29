"""Byl checkouts. Only an authenticated webhook can mark an existing order paid."""

from __future__ import annotations

import hashlib
import hmac
import json
import logging
import re
import time
import uuid

import httpx

from . import errors, plans
from .errors import ApiError
from .google import Accounts
from .orders import Orders

log = logging.getLogger("zev.pay")

BYL = "https://byl.mn/api/v1/projects/{}/checkouts"
PAGE = "https://zev-voice.xyz/paid"  # site/app/paid
DAYS = 30
FAILURES = (httpx.HTTPError, ValueError, KeyError, TypeError, AttributeError)


def extended(claims: dict, plan: str, checkout: int, now: float | None = None, code: str | None = None, amount: int = 0) -> dict:
    """The account's claims after a payment. A promo code is for one purchase: several pages opened with it before paying
    give the whole month once, and after that as many days as was paid for. Days that are left stay: on the same plan as they are, on another one as many
    days as their money buys there. A payment that is already in changes nothing."""
    now, paid = time.time() if now is None else now, claims.get("paid") or []
    if checkout in paid:
        return claims
    old = plans.of(claims)
    left = max(0.0, claims["until"] - now) * plans.PRICES[old] / plans.PRICES[plan] if old != "free" else 0.0
    again = code is not None and code in (claims.get("codes") or [])
    days = max(1, DAYS * amount // plans.PRICES[plan]) if again else DAYS
    codes = {"codes": [*(claims.get("codes") or []), code][-10:]} if code else {}
    return claims | {"plan": plan, "until": int(now + left) + days * 86400, "paid": [*paid, checkout][-10:]} | codes


class Payments(Accounts):
    #: Paid and opened, and the buyer was not written to yet: (account, plan, amount, until, number).
    done: list[tuple[str, str, int, int, int]]

    def __init__(self, project: str, account: str, byl_project: str, token: str, secret: str,
                 *, web_key: str, live: bool = False, client: httpx.Client | None = None) -> None:
        super().__init__(project, account, client=client)
        self.done = []
        self.live, self.project = live, int(byl_project)
        self.orders = Orders(project, self._account, web_key, self._http)
        self._url, self._secret = BYL.format(byl_project), secret.encode()
        self._byl = {"Authorization": "Bearer " + token, "Accept": "application/json"}

    def signed(self, body: bytes, signature: str | None) -> bool:
        return hmac.compare_digest(hmac.new(self._secret, body, hashlib.sha256).hexdigest().encode(), (signature or "").encode())

    def begin(self, uid: str, email: str | None, plan: str, amount: int, code: str | None = None) -> dict:
        reference = uuid.uuid4().hex
        key = "order_" + reference
        order = {"uid": uid, "plan": plan, "amount": amount, "code": code or "", "project": self.project,
                 "created": int(time.time()), "test": not self.live, "paid": False, "applied": False}
        item = {"price_data": {"unit_amount": amount, "product_data": {"name": f"Zev Voice {plan.title()}, {DAYS} хоног"}}, "quantity": 1}
        body = {"items": [item], "success_url": PAGE, "cancel_url": PAGE + "?no", "client_reference_id": reference}
        try:
            if code and code in (self._claims_of(uid) or {}).get("codes", []):
                raise ApiError(409, errors.CODE_USED, "This account has used the code")
            if not self.orders.commit((key, order, None)):
                raise ValueError("order")
            _, version = self.orders.get(key)
            r = self._http.post(self._url, headers=self._byl, json=body | ({"customer_email": email} if email else {}))
            if not r.is_success:
                message = str(r.json().get("message", "")).replace(self._byl["Authorization"][7:], "[hidden]")
                log.warning("checkout rejected %s", re.sub(r"\S+@\S+|\S{24,}|[\r\n]", "…", message)[:160])
            page = r.raise_for_status().json()["data"]
            checkout = int(page["id"])
            if not 0 < checkout <= 10**15 or not str(page["url"]).startswith("https://byl.mn/"):
                raise ValueError("checkout")
            if not self.orders.commit((key, order | {"checkout": checkout}, version),
                                      (f"checkout_{self.project}_{checkout}", {"order": key}, None)):
                raise ValueError("binding")
            return {"id": checkout, "url": page["url"]}
        except FAILURES as exc:
            raise _down("begin", exc) from None

    def receive(self, event: dict) -> str | None:
        """Only called after verifying the raw signed body. Store receipt and payment atomically."""
        if not isinstance(event, dict) or event.get("type") != "checkout.completed" or event.get("project_id") != self.project:
            return None
        data = event.get("data")
        obj = data.get("object") if isinstance(data, dict) else None
        if not isinstance(obj, dict) or obj.get("project_id") != self.project or obj.get("status") != "complete" or obj.get("mode") != "payment":
            return None
        event_id, checkout, ref = event.get("id"), obj.get("id"), obj.get("client_reference_id")
        if type(event_id) is not int or event_id < 1 or type(checkout) is not int or not re.fullmatch("[a-f0-9]{32}", str(ref)):
            return None
        key, receipt = "order_" + ref, f"event_{self.project}_{event_id}"
        try:
            order, version = self.orders.get(key)
            if order.get("checkout") != checkout or order.get("project") != self.project:
                return None
            if order["paid"]:  # told again: the plan may not have been opened the first time
                return key if self.live and not order["test"] and not order["applied"] and not order.get("gone") else None
            if order["test"] and self.live:
                if not self.orders.commit((key, order | {"cancelled": True}, version)):
                    raise ValueError("transition")
                return None
            if order.get("cancelled"):
                return None
            test = order["test"] or not self.live
            if not test and not re.fullmatch(str(order["amount"]) + r"(?:\.0+)?", str(obj.get("amount_total"))):
                log.warning("wrong_amount checkout=%d", checkout)
                return None
            paid = order | {"paid": True, "test": test, "event": event_id, "paid_at": int(time.time())}
            if not self.orders.commit((key, paid, version), (receipt, {"checkout": checkout}, None)):
                if not self.orders.get(receipt)[0] and not self.orders.get(key)[0].get("paid"):
                    raise ValueError("conflict")
                return None
            return None if test else key
        except FAILURES as exc:
            raise _down("receive", exc) from None

    def status(self, checkout: int, uid: str) -> dict:
        try:
            link, _ = self.orders.get(f"checkout_{self.project}_{checkout}")
            order = self.orders.get(link["order"])[0] if link else {}
            if order.get("uid") != uid or order.get("checkout") != checkout or order.get("project") != self.project:
                raise ApiError(404, errors.NOT_FOUND, "No such payment")
            applied = order["applied"]
            if order["paid"] and not order["test"] and not applied:
                applied = self.fulfil(link["order"])
            return {"paid": order["paid"], "test": order["test"], "plan": order["plan"] if applied else None}
        except FAILURES as exc:
            raise _down("status", exc) from None

    def fulfil(self, key: str) -> bool | None:
        """False: try again. None: there is nobody to give it to. Byl then tells us once more, and a buyer can also resume a verified order.
        Serialize claim changes per user. A failed write can be retried with the same checkout."""
        if not self.live:
            return False
        lock = stamp = opened = None
        try:
            order, _ = self.orders.get(key)
            if not order.get("paid") or order["test"] or order["project"] != self.project:
                return False
            if order["applied"]:
                return True
            uid, checkout = order["uid"], order["checkout"]
            name = "lock_" + hashlib.sha256(uid.encode()).hexdigest()
            held, version = self.orders.get(name)
            if held.get("until", 0) > time.time():
                return False
            lease = {"until": int(time.time()) + 60, "owner": uuid.uuid4().hex}
            if not self.orders.commit((name, lease, version)):
                return False
            held, stamp = self.orders.get(name)
            if held != lease:
                return False
            lock = name
            order, version = self.orders.get(key)
            if not order["applied"]:
                claims = self._claims_of(uid)
                if claims is None:
                    log.warning("paid_account_gone checkout=%d", checkout)
                    self.orders.commit((key, order | {"gone": True}, version), (lock, {"until": 0}, stamp))
                    return None
                after = extended(claims, order["plan"], checkout, code=order["code"] or None, amount=order["amount"])
                if after is not claims:
                    self._google("update", {"localId": uid, "customAttributes": json.dumps(after)})
                opened = after
            good = self.orders.commit((key, order | {"applied": True}, version), (lock, {"until": 0}, stamp))
            if good and opened:
                self.done.append((uid, order["plan"], order["amount"], opened["until"], checkout))
            return good
        except FAILURES as exc:
            _down("fulfil", exc)
            if lock:  # the next try does not have to wait a minute
                try:
                    self.orders.commit((lock, {"until": 0}, stamp))
                except FAILURES:
                    pass
            return False

    def tell(self, receipt) -> None:
        """A letter to each who has just paid, after the answer has gone. The plan is open already, so nothing here is tried again."""
        while self.done:
            uid, *said = self.done.pop()
            try:
                users = self._google("lookup", {"localId": [uid]}).get("users")
                if users and users[0].get("email"):
                    receipt(users[0]["email"], *said)
            except Exception as exc:  # the type only: the text of an SMTP error can hold the address
                log.warning("receipt_unsent type=%s", type(exc).__name__)

    def _claims_of(self, uid: str) -> dict | None:
        users = self._google("lookup", {"localId": [uid]}).get("users")
        return json.loads(users[0].get("customAttributes") or "{}") if users else None


def _down(step: str, exc: Exception) -> ApiError:
    status = exc.response.status_code if isinstance(exc, httpx.HTTPStatusError) else 0
    log.warning("payment_failed step=%s type=%s status=%d", step, type(exc).__name__, status)
    return ApiError(503, errors.PAYMENT_UNAVAILABLE, "Payment is not available right now")
