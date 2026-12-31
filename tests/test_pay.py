"""Buying a plan. Byl and Google are stood in for: no payment is made from here, and none of this shows that a real one works."""

import hashlib
import hmac
import json
import time

import httpx
import jwt
import pytest
from fastapi.testclient import TestClient

from app import plans
from app.auth import FirebaseAuth
from app.config import Settings
from app.google import TOKEN
from app.main import create_app
from app.pay import DAYS, Payments, extended
from tests.test_firebase import BASE, KEY, PROJECT, claims
from tests.test_mail import ACCOUNT

DAY = 86400
BYL = {"BYL_PROJECT_ID": "7", "BYL_TOKEN": "byl-token", "BYL_WEBHOOK_SECRET": "byl-secret", "ZEV_MAIL_GOOGLE_ACCOUNT": ACCOUNT}


class World:
    """One Byl project and one Firebase account."""

    def __init__(self, held=None):
        self.docs = {}
        self.pages, self.claims, self.writes, self.down, self.gone = {}, held or {}, 0, None, False

    def __call__(self, request: httpx.Request) -> httpx.Response:
        url = str(request.url)
        if self.down and self.down in url:
            return httpx.Response(500)
        if url == TOKEN:
            return httpx.Response(200, json={"access_token": "google-token", "expires_in": 3600})
        body = json.loads(request.content or b"{}")
        if "signInWithCustomToken" in url:
            payload = jwt.decode(body["token"], KEY.public_key(), algorithms=["RS256"], options={"verify_aud": False})
            assert payload["uid"] == "zev-byl-orders" and payload["claims"] == {"byl_writer": True}
            return httpx.Response(200, json={"idToken": "orders-only", "expiresIn": "3600"})
        if "firestore.googleapis.com" in url:
            assert request.headers["authorization"] == "Bearer orders-only"
            if request.method == "GET":
                doc = self.docs.get(url.split("/v1/")[1])
                return httpx.Response(200, json=doc) if doc else httpx.Response(404)
            batch = {}
            for write in body["writes"]:
                doc, condition = write["update"], write["currentDocument"]
                old = self.docs.get(doc["name"], {})
                if (old and "exists" in condition) or old.get("updateTime") != condition.get("updateTime"):
                    return httpx.Response(409, json={"error": {"status": "FAILED_PRECONDITION"}})
                batch[doc["name"]] = doc | {"updateTime": str(int(old.get("updateTime", 0)) + 1)}
            self.docs.update(batch)
            return httpx.Response(200, json={})
        if url.startswith("https://byl.mn/api/v1/projects/7/checkouts"):
            assert request.headers["authorization"] == "Bearer byl-token"
            if request.method == "POST":
                reference = body["client_reference_id"]
                assert any(k.endswith("order_" + reference) and not d["fields"]["paid"]["booleanValue"] for k, d in self.docs.items())
                n = 100 + len(self.pages)
                self.pages[n] = body | {"id": n, "status": "open", "url": f"https://byl.mn/h/checkout/{n}/abc"}
                return httpx.Response(201, json={"data": self.pages[n]})
            page = self.pages.get(int(url.rsplit("/", 1)[1]))
            return httpx.Response(200, json={"data": page}) if page else httpx.Response(404)
        assert request.headers["authorization"] == "Bearer google-token" and body["localId"] in ("user123", ["user123"])
        if url.endswith(":lookup"):
            return httpx.Response(200, json={} if self.gone else {"users": [{"localId": "user123", "email": "bat@example.com", "customAttributes": json.dumps(self.claims)}]})
        self.claims, self.writes = json.loads(body["customAttributes"]), self.writes + 1
        return httpx.Response(200, json={})


@pytest.fixture
def shop(monkeypatch):
    auth = FirebaseAuth(PROJECT)
    monkeypatch.setattr(auth, "_jwks", type("Keys", (), {"get_signing_key_from_jwt": lambda self, token: KEY.public_key()})())

    def open_(world, live=True, **over):
        s = Settings.from_env(BASE | BYL)
        api = TestClient(create_app(s, auth=auth, pay=Payments(PROJECT, s.google_account, *s.byl, live=live, web_key="key", client=httpx.Client(transport=httpx.MockTransport(world)))))
        head = {"Authorization": "Bearer " + jwt.encode(claims(**over), KEY, algorithm="RS256")}
        return api, head
    return open_


def tell(api, world, number, kind="checkout.completed", secret="byl-secret", project=7, event=55, **changes):
    page = world.pages.get(number, {})
    amount = page["items"][0]["price_data"]["unit_amount"] if page else 0
    obj = {"project_id": 7, "status": "complete", "mode": "payment", "amount_total": f"{amount}.000000000000",
           "id": number, "client_reference_id": page.get("client_reference_id")} | changes
    body = json.dumps({"id": event, "project_id": project, "type": kind, "data": {"object": obj}}, indent=2).encode()
    return api.post("/v1/byl", content=body, headers={"Byl-Signature": hmac.new(secret.encode(), body, hashlib.sha256).hexdigest()}).status_code


def test_from_the_button_to_the_plan(shop):
    world = World({"team": True})
    api, head = shop(world)
    assert api.get("/v1/config").json()["prices"] == plans.PRICES
    page = api.post("/v1/checkout", json={"plan": "plus"}, headers=head).json()
    sent = world.pages[page["id"]]
    assert page["url"] == sent["url"] and len(sent["client_reference_id"]) == 32 and sent["items"][0]["price_data"]["unit_amount"] == 3_900
    ask = f"/v1/checkout/{page['id']}"
    assert api.post(ask, headers=head).json()["plan"] is None and world.writes == 0, "not paid yet"
    sent["status"] = "complete"
    assert api.post(ask, headers=head).json()["paid"] is False and world.writes == 0
    assert tell(api, world, page["id"]) == 200
    assert api.post(ask, headers=head).json()["plan"] == "plus" and plans.of(world.claims) == "plus" and world.claims["team"]
    until = world.claims["until"]
    assert abs(until - time.time() - DAYS * DAY) < 60
    assert tell(api, world, page["id"]) == tell(api, world, page["id"]) == 200 and api.post(ask, headers=head).json()["plan"] == "plus"
    assert world.claims["until"] == until and world.writes == 1, "one payment counts once, whoever tells about it"


def test_webhook_requires_signature_amount_and_both_project_and_checkout(shop):
    world = World()
    api, head = shop(world)
    n = api.post("/v1/checkout", json={"plan": "plus"}, headers=head).json()["id"]
    assert tell(api, world, n, secret="wrong") == api.post("/v1/byl", json={}).status_code == 401
    for change in ({"kind": "checkout.expired"}, {"project": 8}, {"project_id": 8}, {"amount_total": "100"},
                   {"client_reference_id": "0" * 32}, {"id": 888}, {"status": "open"}, {"mode": "subscription"}):
        assert tell(api, world, n, **change) == 200 and world.writes == 0
    assert tell(api, world, n) == 200 and world.claims["plan"] == "plus"
    second = api.post("/v1/checkout", json={"plan": "pro"}, headers=head).json()["id"]
    assert tell(api, world, second) == 200 and world.writes == 1
    assert tell(api, world, n, event=56) == 200 and world.writes == 1
    assert tell(api, world, 999) == 200
    assert api.post(f"/v1/checkout/{second}", headers=head).json()["paid"] is False


def test_test_orders_never_buy_access(shop):
    assert not Settings.from_env(BASE | BYL).byl_live
    assert Settings.from_env(BASE | BYL | {"BYL_LIVE": "true"}).byl_live
    world = World()
    api, head = shop(world, live=False)
    config = api.get("/v1/config").json()
    assert config["byl_test"] and not config["prices"]
    assert api.post("/v1/checkout", json={"plan": "pro"}, headers=head).status_code == 409
    assert api.post("/v1/checkout", json={"plan": "pro", "test": True, "amount": 1}, headers=head).status_code == 422
    n, m = [api.post("/v1/checkout", json={"plan": "pro", "test": True}, headers=head).json()["id"] for _ in range(2)]
    assert tell(api, world, n, amount_total="100.00") == 200
    for active in (api, shop(world)[0]):
        result = active.post(f"/v1/checkout/{n}", headers=head).json()
        assert result["paid"] and result["test"] and result["plan"] is None
    assert tell(active, world, m, event=56) == 200
    assert not active.post(f"/v1/checkout/{m}", headers=head).json()["paid"] and not world.writes


def test_when_the_database_is_down_and_retry(shop, caplog):
    world = World()
    api, head = shop(world, email="bat@example.com")
    world.down = "firestore.googleapis.com"
    assert api.post("/v1/checkout", json={"plan": "pro"}, headers=head).status_code == 503 and not world.pages
    world.down = None
    n = api.post("/v1/checkout", json={"plan": "pro"}, headers=head).json()["id"]
    world.down = "firestore.googleapis.com"
    assert tell(api, world, n) == 503
    world.down = None
    assert tell(api, world, n) == 200 and plans.of(world.claims) == "pro"
    assert "bat@" not in caplog.text and "user123" not in caplog.text and "byl-token" not in caplog.text


def test_paid_but_not_opened_is_told_again_and_opens_at_once(shop):
    world = World()
    api, head = shop(world)
    n = api.post("/v1/checkout", json={"plan": "plus"}, headers=head).json()["id"]
    world.down = "identitytoolkit"  # the payment is written down, the plan cannot be opened
    assert tell(api, world, n) == 503 and not world.writes
    world.down = None
    assert tell(api, world, n) == 200 and world.claims["plan"] == "plus" and world.writes == 1  # no minute to wait for the lock
    assert tell(api, world, n) == 200 and world.writes == 1


def test_nobody_elses_payment(shop):
    world = World()
    api, head = shop(world)
    n = api.post("/v1/checkout", json={"plan": "plus"}, headers=head).json()["id"]
    _, other = shop(world, sub="another")
    assert api.post(f"/v1/checkout/{n}", headers=other).status_code == 404
    assert api.post("/v1/checkout/3", headers=head).status_code == api.post("/v1/checkout/4", headers=head).status_code == 404 and world.writes == 0
    assert api.post("/v1/checkout", json={"plan": "plus"}).status_code == 401 and api.post("/v1/checkout/3").status_code == 401
    assert api.post("/v1/checkout", json={"plan": "free"}, headers=head).status_code in (400, 422)
    api, head = shop(world, email_verified=False)
    assert api.post("/v1/checkout", json={"plan": "plus"}, headers=head).status_code == 403


def test_an_account_that_was_deleted_after_paying(shop, caplog):
    world = World()
    api, head = shop(world)
    n = api.post("/v1/checkout", json={"plan": "plus"}, headers=head).json()["id"]
    world.pages[n]["status"], world.gone = "complete", True
    assert tell(api, world, n) == 200 and world.writes == 0 and f"paid_account_gone checkout={n}" in caplog.text
    assert tell(api, world, n) == 200 and caplog.text.count("paid_account_gone") == 1


def test_days_that_are_left_stay():
    now = 1_800_000_000
    days = lambda c: round((c["until"] - now) / DAY, 2)  # noqa: E731
    held = {"plan": "plus", "until": int(time.time()) + 400 * DAY, "paid": [1]}
    now = held["until"] - 10 * DAY
    assert days(extended(held, "plus", 2, now)) == 40
    assert days(extended(held, "pro", 2, now)) == round(10 * 3_900 / 14_900 + 30, 2)
    assert days(extended(held | {"plan": "pro"}, "plus", 2, now)) == round(10 * 14_900 / 3_900 + 30, 2)
    assert extended(held, "pro", 1, now) is held
    assert days(extended({"plan": "pro", "until": 5}, "plus", 2, now)) == 30 and len(extended({"paid": list(range(1, 30))}, "plus", 40, now)["paid"]) == 10


@pytest.mark.parametrize("bad", [{"BYL_TOKEN": ""}, {"BYL_WEBHOOK_SECRET": ""}, {"BYL_PROJECT_ID": "../x"}, {"ZEV_MAIL_GOOGLE_ACCOUNT": "{}"}])
def test_a_missing_setting_only_closes_the_shop(bad, caplog):
    assert Settings.from_env(BASE | BYL).byl and "byl-secret" not in repr(Settings.from_env(BASE | BYL))
    s = Settings.from_env(BASE | BYL | bad)
    assert s.byl is None and "payments_off" in caplog.text and "byl-token" not in caplog.text
    api = TestClient(create_app(s))
    assert api.get("/v1/config").json()["prices"] is None and tell(api, World(), 1) == 401


def test_one_code_is_one_cheap_month():
    now, days = time.time(), lambda c: round((c["until"] - now) / DAY)
    first = extended({}, "pro", 1, now=now, code="ZEV90", amount=1490)
    assert days(first) == DAYS and first["codes"] == ["ZEV90"]
    # another page, opened before the first was paid: what was paid for is a tenth of a month
    assert days(extended(first, "pro", 2, now=now, code="ZEV90", amount=1490)) == DAYS + 3
    assert days(extended(first, "pro", 3, now=now, amount=14900)) == 2 * DAYS
