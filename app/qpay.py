"""QPay through qpay.asuu.app, the payment service of our partner Асуу Цэг Апп ХХК. The orders, the codes and the plan work as with Byl (app/pay.py).

Our own page, /pay/{reference} on the site, shows the QR and the banks. A plan opens only when the service itself says "paid":
in a signed message, or when our server asks. What the buyer's browser says is never taken for it.
"""

from __future__ import annotations

import hashlib
import hmac
import json
import re
import secrets
import time
import uuid

import httpx

from . import errors
from .errors import ApiError
from .google import Accounts
from .orders import Orders
from .pay import DAYS, FAILURES, Payments, _down, log

HOSTS = ("https://qpay.asuu.app", "https://staging.qpay.asuu.app")
PAGE = "https://zev-voice.vercel.app/pay/"  # site/app/pay. The apps open only this address; it sends people on to zev-voice.xyz
OURS, SHOWN, TRY, REST = 0, 86400, 100, 20  # Byl's projects are above 0 · seconds a page can be opened again · what a test payment costs, for real with the real key · seconds between two questions about one order (the service takes 120 a minute from us)
LINK = re.compile(r"(?!(?:javascript|data|vbscript|file|blob|about):)[a-z][a-z0-9+.-]{1,40}:[^\s\"'<>\\]{1,3000}", re.I)


class QPay(Payments):
    def __init__(self, project: str, account: str, url: str, key: str, secret: str,
                 *, web_key: str, live: bool = False, client: httpx.Client | None = None) -> None:
        Accounts.__init__(self, project, account, client=client)
        self.done = []
        self.live, self.project = live, OURS
        self.orders = Orders(project, self._account, web_key, self._http)
        self._url, self._key, self._secret = url, key, secret.encode()
        self._asked: dict[str, float] = {}

    def signed(self, body: bytes, stamp: str | None, signature: str | None) -> bool:
        if not stamp or not signature or not re.fullmatch("[0-9]{1,12}", stamp) or abs(time.time() - int(stamp)) > 300:
            return False
        return hmac.compare_digest(hmac.new(self._secret, stamp.encode() + b"\n" + body, hashlib.sha256).hexdigest().encode(), signature.encode())

    def _hub(self, method: str, path: str, payload: dict | None = None) -> dict:
        body, stamp = b"" if payload is None else json.dumps(payload, ensure_ascii=False).encode(), str(int(time.time()))
        text = "\n".join([stamp, method, path, hashlib.sha256(body).hexdigest()])
        r = self._http.request(method, self._url + path, content=body, timeout=20, headers={
            "Accept": "application/json", "Content-Type": "application/json", "X-Client-Key": self._key, "X-Timestamp": stamp,
            "X-Signature": hmac.new(self._secret, text.encode(), hashlib.sha256).hexdigest()})
        if not r.is_success:
            try:
                code = str(r.json().get("code"))
            except (ValueError, AttributeError):
                code = ""
            log.warning("qpay_refused status=%d code=%s", r.status_code, code if re.fullmatch("[A-Z_]{1,40}", code) else "?")
        out = r.raise_for_status().json()
        if not isinstance(out, dict):
            raise ValueError("answer")
        return out

    def _invoice(self, ref: str, order: dict) -> dict:
        """The same order number gives the same invoice, however often it is asked."""
        out = self._hub("POST", "/api/v1/invoices", {"order_no": "ZV-" + ref, "amount": order["amount"], "description": f"Zev Voice {order['plan'].title()}, {DAYS} хоног"})
        if not re.fullmatch("[A-Za-z0-9-]{1,64}", str(out["id"])) or not _same(out, ref, order):
            raise ValueError("invoice")
        return out

    def begin(self, uid: str, email: str | None, plan: str, amount: int, code: str | None = None) -> dict:
        ref, checkout = uuid.uuid4().hex, secrets.randbelow(10**15) + 1
        key = "order_" + ref
        order = {"uid": uid, "plan": plan, "amount": amount if self.live else TRY, "code": code or "", "project": OURS, "checkout": checkout, "invoice": "",
                 "created": int(time.time()), "test": not self.live, "paid": False, "applied": False}
        try:
            if code and code in (self._claims_of(uid) or {}).get("codes", []):
                raise ApiError(409, errors.CODE_USED, "This account has used the code")
            # Written down before the service is asked: money that comes in always has an owner.
            if not self.orders.commit((key, order, None), (f"checkout_{OURS}_{checkout}", {"order": key}, None)):
                raise ValueError("order")
            invoice = self._invoice(ref, order)
            _, version = self.orders.get(key)
            if not self.orders.commit((key, order | {"invoice": str(invoice["id"])}, version)):
                raise ValueError("binding")
            return {"id": checkout, "url": PAGE + ref}
        except FAILURES as exc:
            raise _down("begin", exc) from None

    def page(self, ref: str) -> dict:
        """What our payment page shows. The reference is as hard to guess as a password, and nothing here says who is paying."""
        key = "order_" + ref
        try:
            order = self.orders.get(key)[0]
            if not order or order.get("project") != OURS or not order["paid"] and order["created"] < time.time() - SHOWN:
                raise ApiError(404, errors.NOT_FOUND, "No such payment")
            out = {"plan": order["plan"], "amount": order["amount"], "test": order["test"], "paid": order["paid"], "qr": None, "link": None, "banks": []}
            if order["paid"]:
                return out
            invoice = self._invoice(ref, order)
            if invoice.get("status") == "paid":
                self._open(invoice)
                return out | {"paid": True}
            qr = str(invoice.get("qr_image") or "").removeprefix("data:image/png;base64,")
            banks = [{"name": str(b.get("description") or b.get("name") or "")[:60], "link": b["link"], "logo": b["logo"] if str(b.get("logo")).startswith("https://qpay.mn/") else None}
                     for b in invoice.get("deeplinks") or [] if isinstance(b, dict) and LINK.fullmatch(str(b.get("link")))]
            link = str(invoice.get("short_url"))
            return out | {"qr": qr if re.fullmatch("[A-Za-z0-9+/=\\s]{100,400000}", qr) else None, "link": link if link.startswith("https://") and LINK.fullmatch(link) else None, "banks": banks[:40]}
        except FAILURES as exc:
            raise _down("page", exc) from None

    def look(self, ref: str, hard: bool = False) -> bool:
        """Has it been paid? `hard`: the buyer pressed the button, so the service asks QPay itself."""
        try:
            order = self.orders.get("order_" + ref)[0]
            if not order or order.get("project") != OURS:
                raise ApiError(404, errors.NOT_FOUND, "No such payment")
            if order["paid"] or not order["invoice"]:
                return order["paid"]
            now = time.monotonic()
            if not hard and now - self._asked.get(ref, -REST) < REST:
                return False  # its message changes the order, and that is read every time
            if len(self._asked) > 2000:
                self._asked = {k: at for k, at in self._asked.items() if now - at < REST}
            self._asked[ref] = now
            path = "/api/v1/invoices/" + order["invoice"]
            invoice = self._hub("POST", path + "/check") if hard else self._hub("GET", path)
            if invoice.get("status") != "paid":
                return False
            self._open(invoice)
            return bool(self.orders.get("order_" + ref)[0].get("paid"))
        except FAILURES as exc:
            raise _down("look", exc) from None

    def status(self, checkout: int, uid: str) -> dict:
        out = super().status(checkout, uid)
        if out["paid"]:
            return out
        try:
            key = self.orders.get(f"checkout_{OURS}_{checkout}")[0]["order"]
        except FAILURES as exc:
            raise _down("status", exc) from None
        return super().status(checkout, uid) if self.look(key.removeprefix("order_")) else out

    def receive(self, event: dict) -> str | None:
        """Only called after verifying the raw signed body. The order whose plan is still to be opened, if there is one."""
        data = event.get("data") if isinstance(event, dict) and event.get("event") == "invoice.paid" else None
        return self._settle(data["invoice"]) if isinstance(data, dict) and isinstance(data.get("invoice"), dict) else None

    def _open(self, invoice: dict) -> None:
        if key := self._settle(invoice):
            self.fulfil(key)

    def _settle(self, invoice: dict) -> str | None:
        """Once for one order, whoever tells about it and however often: the order changes only from the version that was read."""
        ref = str(invoice.get("order_no")).removeprefix("ZV-")
        if invoice.get("status") != "paid" or not re.fullmatch("[a-f0-9]{32}", ref):
            return None
        key = "order_" + ref
        try:
            order, version = self.orders.get(key)
            if not order or order.get("project") != OURS or order["invoice"] and order["invoice"] != str(invoice.get("id")):
                return None
            if not _same(invoice, ref, order):
                log.warning("wrong_amount checkout=%d", order["checkout"])
                return None
            if not order["paid"]:
                if not self.orders.commit((key, order | {"paid": True, "invoice": str(invoice.get("id")), "paid_at": int(time.time())}, version)):
                    if not self.orders.get(key)[0].get("paid"):
                        raise ValueError("conflict")
                    return None
            return None if order["test"] or order["applied"] or order.get("gone") else key
        except FAILURES as exc:
            raise _down("receive", exc) from None


def _same(invoice: dict, ref: str, order: dict) -> bool:
    """Our order, our price, and all of it paid when it says it is paid."""
    try:
        paid = float(invoice.get("paid_amount") or 0) if invoice.get("status") == "paid" and "paid_amount" in invoice else order["amount"]
        return invoice.get("order_no") == "ZV-" + ref and invoice.get("currency") in (None, "MNT") and float(invoice["amount"]) == order["amount"] <= paid
    except (KeyError, TypeError, ValueError):
        return False
