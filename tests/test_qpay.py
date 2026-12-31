"""Buying with QPay through qpay.asuu.app. The service is stood in for, as its guide describes it: this does not show that the real one works."""

import hashlib
import hmac
import json
import time

import httpx
import pytest

from app import plans
from app.config import Settings
from app.mail import bill
from app.main import create_app
from app.qpay import QPay
from fastapi.testclient import TestClient
from tests.test_firebase import BASE, PROJECT
from tests.test_mail import ACCOUNT
from tests.test_pay import DAY, DAYS, World, shop as _shop  # noqa: F401

HUB = {"QPAY_HUB_KEY": "ck_key", "QPAY_HUB_SECRET": "hub-secret", "ZEV_MAIL_GOOGLE_ACCOUNT": ACCOUNT}
SECRET, PNG = b"hub-secret", "iVBORw0KGgo" * 20


class Hub(World):
    """One account, our orders and the payment service."""

    def __init__(self, held=None):
        super().__init__(held)
        self.bills, self.odd, self.asked = {}, {}, []

    def __call__(self, request):
        url = str(request.url)
        if not url.startswith("https://qpay.asuu.app/"):
            return super().__call__(request)
        if self.down and self.down in url:
            return httpx.Response(502, json={"code": "QPAY_DOWN", "message": "bat@example.com"})
        path, h = url.removeprefix("https://qpay.asuu.app"), request.headers
        text = "\n".join([h["x-timestamp"], request.method, path, hashlib.sha256(request.content).hexdigest()])
        assert h["x-client-key"] == "ck_key" and h["x-signature"] == hmac.new(SECRET, text.encode(), hashlib.sha256).hexdigest()
        self.asked.append((request.method, path))
        if path == "/api/v1/invoices":
            body = json.loads(request.content)
            assert set(body) == {"order_no", "amount", "description"}, "nothing about the buyer goes along"
            assert any(k.endswith("order_" + body["order_no"][3:]) for k in self.docs), "the order is written down first"
            bill = self.bills.setdefault(body["order_no"], body | {"id": f"0199-{len(self.bills)}", "status": "pending", "currency": "MNT", "paid_amount": 0})
            return httpx.Response(200, json=bill | {"qr_image": PNG, "short_url": "https://s.qpay.mn/x", "deeplinks": [
                {"name": "Khan bank", "description": "Хаан банк", "logo": "https://qpay.mn/q/logo/khan.png", "link": "khanbank://q?qPay_QRcode=1"},
                {"name": "Bad", "logo": "http://x/y.png", "link": "javascript:alert(1)"}]} | self.odd)
        bill = next(b for b in self.bills.values() if b["id"] in path)
        return httpx.Response(200, json=bill | self.odd)

    def pay(self, n=-1):
        list(self.bills.values())[n].update(status="paid", paid_amount=list(self.bills.values())[n]["amount"], paid_at="2026-12-28T14:04:57+08:00")


@pytest.fixture
def shop(_shop, monkeypatch):  # noqa: F811
    def open_(world, live=True, mail=None, **over):
        api, head = _shop(world, **over)
        s = Settings.from_env(BASE | HUB)
        pay = QPay(PROJECT, s.google_account, *s.qpay, live=live, web_key="key", client=httpx.Client(transport=httpx.MockTransport(world)))
        return TestClient(create_app(s, auth=over_auth(api), pay=pay, mail=mail)), head
    return open_


def over_auth(api):
    """The same sign-in as the other tests use."""
    for route in api.app.routes:
        if getattr(route, "path", "") == "/v1/checkout":
            for d in route.dependant.dependencies:
                for cell in d.call.__closure__:
                    if hasattr(cell.cell_contents, "buyer"):
                        return cell.cell_contents
    raise AssertionError("auth")


def tell(api, world, n=-1, event="invoice.paid", secret=SECRET, late=0, path="/api/webhooks/qpay", **changes):
    body = json.dumps({"id": "0199", "event": event, "data": {"invoice": list(world.bills.values())[n] | changes} if world.bills else {}}, indent=1).encode()
    stamp = str(int(time.time()) - late)
    return api.post(path, content=body, headers={"X-Timestamp": stamp, "X-Signature": hmac.new(secret, stamp.encode() + b"\n" + body, hashlib.sha256).hexdigest()}).status_code


def test_from_the_button_to_the_plan(shop):
    world = Hub({"team": True})
    api, head = shop(world)
    assert api.get("/v1/config").json()["prices"] == plans.PRICES
    begun = api.post("/v1/checkout", json={"plan": "plus"}, headers=head).json()
    assert begun["url"].startswith("https://zev-voice.vercel.app/pay/") and 0 < begun["id"] <= 10**15
    ref, ask = begun["url"].rsplit("/", 1)[1], f"/v1/checkout/{begun['id']}"
    page = api.get(f"/v1/pay/{ref}").json()
    assert page["amount"] == 3900 and page["qr"] == PNG and page["link"] == "https://s.qpay.mn/x" and not page["paid"]
    assert page["banks"] == [{"name": "Хаан банк", "link": "khanbank://q?qPay_QRcode=1", "logo": "https://qpay.mn/q/logo/khan.png"}]
    assert "user123" not in json.dumps(page) and len(world.bills) == 1
    seen = len(world.asked)
    assert [api.post(f"/v1/pay/{ref}").json()["paid"] for _ in range(5)] == [False] * 5 and len(world.asked) == seen + 1, "the service is asked seldom"
    assert api.post(ask, headers=head).json()["paid"] is False and not world.writes
    world.pay()
    assert tell(api, world) == 204 and plans.of(world.claims) == "plus" and world.claims["team"]
    until = world.claims["until"]
    assert abs(until - time.time() - DAYS * DAY) < 60
    assert tell(api, world) == tell(api, world, path="/v1/webhooks/qpay") == 204
    assert api.post(ask, headers=head).json() | {"request_id": 0} == {"request_id": 0, "paid": True, "test": False, "plan": "plus"}
    assert api.post(f"/v1/pay/{ref}?check=true").json()["paid"] and api.get(f"/v1/pay/{ref}").json()["paid"]
    assert world.claims["until"] == until and world.writes == 1, "one payment counts once, whoever tells about it"


class Post:
    """Letters that were written, or a mail server that is away."""

    def __init__(self, away=False):
        self.sent, self.away = [], away

    def alarm(self, said):
        raise AssertionError("nothing happened")

    def receipt(self, email, *said):
        self.sent.append((email, *said))
        if self.away:
            raise OSError(email)


@pytest.mark.parametrize("away", [False, True])
def test_who_paid_gets_one_letter_and_the_plan_does_not_wait_for_it(shop, away, caplog):
    world, post = Hub(), Post(away)
    api, head = shop(world, mail=post)
    begun = api.post("/v1/checkout", json={"plan": "plus"}, headers=head).json()
    assert api.post(f"/v1/checkout/{begun['id']}", headers=head).status_code == 200 and not post.sent
    world.pay()
    assert tell(api, world) == tell(api, world) == 204 and plans.of(world.claims) == "plus"
    assert api.post(f"/v1/checkout/{begun['id']}", headers=head).json()["paid"]
    assert post.sent == [("bat@example.com", "plus", 3900, world.claims["until"], begun["id"])] and "bat@" not in caplog.text


def test_the_letter_says_what_was_paid_and_until_when():
    m = bill("info@zev-voice.xyz", "bat@example.com", "pro", 14900, 1801000000, 77)
    plain, page = (m.get_body((k,)).get_content() for k in ("plain", "html"))
    assert m["Subject"] == "Zev Voice: Pro нээгдлээ"
    for text in (plain, page):
        assert "14,900₮" in text and "2027.01.27" in text and "77" in text and "https://zev-voice.xyz/account" in text and "%" not in text.replace("100%", "")


@pytest.mark.parametrize("way", ["page", "button", "app", "opened again"])
def test_without_a_message_our_server_asks(shop, way):
    world = Hub()
    api, head = shop(world)
    begun = api.post("/v1/checkout", json={"plan": "pro"}, headers=head).json()
    path = "/v1/pay/" + begun["url"].rsplit("/", 1)[1]
    world.pay()
    r = {"page": lambda: api.post(path), "button": lambda: api.post(path + "?check=true"), "app": lambda: api.post(f"/v1/checkout/{begun['id']}", headers=head), "opened again": lambda: api.get(path)}[way]()
    assert r.json()["paid"] and world.claims["plan"] == "pro" and world.writes == 1
    assert (("POST", "/api/v1/invoices/0199-0/check") in world.asked) == (way == "button")
    assert tell(api, world) == 204 and world.writes == 1


def test_only_a_signed_message_about_our_order_and_price(shop, caplog):
    world = Hub()
    api, head = shop(world)
    assert tell(api, world, event="ping") == 204
    api.post("/v1/checkout", json={"plan": "plus"}, headers=head)
    assert tell(api, world) == 204 and not world.writes, "not paid yet"
    world.pay()
    assert tell(api, world, secret=b"wrong") == tell(api, world, late=400) == tell(api, world, late=-400) == api.post("/api/webhooks/qpay", json={}).status_code == 401
    assert api.post("/api/webhooks/qpay", content=b"{}", headers={"X-Timestamp": "x", "X-Signature": "y"}).status_code == 401
    for change in ({"amount": 100}, {"paid_amount": 100}, {"amount": None}, {"currency": "USD"}, {"id": "other"}, {"order_no": "ZV-" + "0" * 32}, {"order_no": "x"}, {"status": "cancelled"}):
        assert tell(api, world, **change) == 204 and not world.writes, change
    assert tell(api, world, event="invoice.cancelled") == 204 and not world.writes
    assert api.post("/v1/byl", content=b"{}", headers={"Byl-Signature": "x"}).status_code == 401
    assert tell(api, world) == 204 and world.writes == 1 and "wrong_amount" in caplog.text


def test_a_test_payment_gives_nothing(shop):
    world = Hub()
    api, head = shop(world, live=False)
    assert api.get("/v1/config").json()["byl_test"] and api.get("/v1/config").json()["prices"] is None
    assert api.post("/v1/checkout", json={"plan": "pro"}, headers=head).status_code == 409
    begun = api.post("/v1/checkout", json={"plan": "pro", "test": True}, headers=head).json()
    assert list(world.bills.values())[0]["amount"] == 100
    world.pay()
    assert tell(api, world) == 204
    for one in (api, shop(world)[0]):
        got = one.post(f"/v1/checkout/{begun['id']}", headers=head).json()
        assert got["paid"] and got["test"] and got["plan"] is None and tell(one, world) == 204 and not world.writes


def test_when_something_is_down(shop, caplog):
    world = Hub()
    api, head = shop(world, email="bat@example.com")
    world.down = "qpay.asuu.app"
    assert api.post("/v1/checkout", json={"plan": "pro"}, headers=head).status_code == 503 and "code=QPAY_DOWN" in caplog.text
    world.down = None
    begun = api.post("/v1/checkout", json={"plan": "pro"}, headers=head).json()
    world.pay()
    for down in ("firestore.googleapis.com", "identitytoolkit"):
        world.down = down
        assert tell(api, world) == 503 and not world.writes, "it is told again"
    world.down = None
    assert tell(api, world) == 204 and world.claims["plan"] == "pro" and world.writes == 1
    assert "bat@" not in caplog.text and "user123" not in caplog.text and "hub-secret" not in caplog.text and "ck_key" not in caplog.text
    world.gone = True
    api.post("/v1/checkout", json={"plan": "pro"}, headers=head)
    world.pay()
    assert tell(api, world) == 204 and "paid_account_gone" in caplog.text and begun


def test_an_invoice_that_is_not_ours_is_refused(shop):
    world = Hub()
    api, head = shop(world)
    for odd in ({"amount": 1}, {"order_no": "ZV-1"}, {"id": "../x"}):
        world.odd = odd
        assert api.post("/v1/checkout", json={"plan": "plus"}, headers=head).status_code == 503


def test_nobody_elses_page(shop):
    world = Hub()
    api, head = shop(world)
    begun = api.post("/v1/checkout", json={"plan": "plus"}, headers=head).json()
    assert api.post(f"/v1/checkout/{begun['id']}", headers=shop(world, sub="another")[1]).status_code == 404
    assert api.get("/v1/pay/" + "0" * 32).status_code == api.post("/v1/pay/" + "0" * 32).status_code == 404
    assert api.get("/v1/pay/x").status_code in (400, 422)
    ref = begun["url"].rsplit("/", 1)[1]
    order = next(d for k, d in world.docs.items() if k.endswith("order_" + ref))
    order["fields"]["created"] = {"integerValue": str(int(time.time()) - 90000)}
    assert api.get("/v1/pay/" + ref).status_code == 404, "a page of yesterday"
    world.pay()
    assert tell(api, world) == 204 and world.writes == 1, "money that came late still counts"


def test_settings(caplog):
    s = Settings.from_env(BASE | HUB)
    assert s.qpay == ("https://qpay.asuu.app", "ck_key", "hub-secret") and not s.qpay_live and "hub-secret" not in repr(s)
    assert Settings.from_env(BASE | HUB | {"QPAY_LIVE": "true"}).qpay_live
    assert Settings.from_env(BASE | HUB | {"QPAY_HUB_URL": "https://staging.qpay.asuu.app/"}).qpay[0] == "https://staging.qpay.asuu.app"
    for bad in ({"QPAY_HUB_URL": "https://evil.example"}, {"QPAY_HUB_SECRET": ""}, {"ZEV_MAIL_GOOGLE_ACCOUNT": ""}):
        assert Settings.from_env(BASE | HUB | bad).qpay is None
    assert "payments_off" in caplog.text and "ck_key" not in caplog.text
    api = TestClient(create_app(Settings.from_env(BASE)))
    assert api.post("/api/webhooks/qpay", content=b"{}").status_code == 401 and api.get("/v1/pay/" + "0" * 32).status_code == 404
