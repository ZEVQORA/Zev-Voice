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
BYL = {"ZEV_BYL_PROJECT": "7", "ZEV_BYL_TOKEN": "byl-token", "ZEV_BYL_SECRET": "byl-secret", "ZEV_MAIL_GOOGLE_ACCOUNT": ACCOUNT}


class World:
    """One Byl project and one Firebase account."""

    def __init__(self, held=None):
        self.pages, self.claims, self.writes, self.down, self.gone = {}, held or {}, 0, None, False

    def __call__(self, request: httpx.Request) -> httpx.Response:
        url = str(request.url)
        if self.down and self.down in url:
            return httpx.Response(500)
        if url == TOKEN:
            return httpx.Response(200, json={"access_token": "google-token", "expires_in": 3600})
        body = json.loads(request.content or b"{}")
        if url.startswith("https://byl.mn/api/v1/projects/7/checkouts"):
            assert request.headers["authorization"] == "Bearer byl-token"
            if request.method == "POST":
                n = 100 + len(self.pages)
                self.pages[n] = body | {"id": n, "status": "open", "url": f"https://byl.mn/h/checkout/{n}/abc"}
                return httpx.Response(201, json={"data": self.pages[n]})
            page = self.pages.get(int(url.rsplit("/", 1)[1]))
            return httpx.Response(200, json={"data": page}) if page else httpx.Response(404)
        assert request.headers["authorization"] == "Bearer google-token" and body["localId"] in ("user123", ["user123"])
        if url.endswith(":lookup"):
            return httpx.Response(200, json={} if self.gone else {"users": [{"localId": "user123", "customAttributes": json.dumps(self.claims)}]})
        self.claims, self.writes = json.loads(body["customAttributes"]), self.writes + 1
        return httpx.Response(200, json={})


@pytest.fixture
def shop(monkeypatch):
    auth = FirebaseAuth(PROJECT)
    monkeypatch.setattr(auth, "_jwks", type("Keys", (), {"get_signing_key_from_jwt": lambda self, token: KEY.public_key()})())

    def open_(world, **over):
        s = Settings.from_env(BASE | BYL)
        api = TestClient(create_app(s, auth=auth, pay=Payments(PROJECT, s.google_account, *s.byl, client=httpx.Client(transport=httpx.MockTransport(world)))))
        head = {"Authorization": "Bearer " + jwt.encode(claims(**over), KEY, algorithm="RS256")}
        return api, head
    return open_


def tell(api, number, kind="checkout.completed", secret="byl-secret"):
    body = json.dumps({"type": kind, "data": {"object": {"id": number, "client_reference_id": "user123.pro"}}}).encode()
    return api.post("/v1/byl", content=body, headers={"Byl-Signature": hmac.new(secret.encode(), body, hashlib.sha256).hexdigest()}).status_code


def test_from_the_button_to_the_plan(shop):
    world = World({"team": True})
    api, head = shop(world)
    assert api.get("/v1/config").json()["prices"] == plans.PRICES
    page = api.post("/v1/checkout", json={"plan": "plus"}, headers=head).json()
    sent = world.pages[page["id"]]
    assert page["url"] == sent["url"] and sent["client_reference_id"] == "user123.plus" and sent["items"][0]["price_data"]["unit_amount"] == 3_900
    ask = f"/v1/checkout/{page['id']}"
    assert api.post(ask, headers=head).json()["plan"] is None and world.writes == 0, "not paid yet"
    sent["status"] = "complete"
    assert api.post(ask, headers=head).json()["plan"] == "plus" and plans.of(world.claims) == "plus" and world.claims["team"]
    until = world.claims["until"]
    assert abs(until - time.time() - DAYS * DAY) < 60
    assert tell(api, page["id"]) == tell(api, page["id"]) == 200 and api.post(ask, headers=head).json()["plan"] == "plus"
    assert world.claims["until"] == until and world.writes == 1, "one payment counts once, whoever tells about it"


def test_the_webhook_alone_is_enough_and_is_not_believed(shop):
    world = World()
    api, head = shop(world)
    n = api.post("/v1/checkout", json={"plan": "plus"}, headers=head).json()["id"]
    assert tell(api, n) == 200 and world.writes == 0, "Byl itself says it is still open"
    world.pages[n]["status"] = "complete"
    assert tell(api, n, secret="guess") == 401 and api.post("/v1/byl", json={}).status_code == 401 and world.writes == 0
    assert tell(api, n, kind="checkout.expired") == 200 and world.writes == 0
    assert tell(api, n) == 200 and world.claims["plan"] == "plus", "what was bought, not what the message says"
    assert tell(api, 999) == 200, "somebody else's: nothing to try again"
    world.pages[5] = {"id": 5, "status": "complete", "client_reference_id": "order_1042"}
    assert tell(api, 5) == 200 and world.writes == 1


def test_when_something_is_down_nothing_is_lost(shop, caplog):
    world = World()
    api, head = shop(world, email="bat@example.com")
    n = api.post("/v1/checkout", json={"plan": "pro"}, headers=head).json()["id"]
    world.pages[n]["status"] = "complete"
    for down in ("byl.mn", "identitytoolkit"):
        world.down = down
        assert tell(api, n) == 503 and api.post(f"/v1/checkout/{n}", headers=head).json()["error"]["code"] == "payment_unavailable"
    world.down = None
    assert tell(api, n) == 200 and plans.of(world.claims) == "pro"
    assert "bat@" not in caplog.text and "user123" not in caplog.text and "byl-token" not in caplog.text


def test_nobody_elses_payment(shop):
    world = World()
    api, head = shop(world)
    world.pages[3] = {"id": 3, "status": "complete", "client_reference_id": "another.pro"}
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
    assert tell(api, n) == 200 and world.writes == 0 and f"paid_account_gone checkout={n}" in caplog.text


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


@pytest.mark.parametrize("bad", [{"ZEV_BYL_TOKEN": ""}, {"ZEV_BYL_SECRET": ""}, {"ZEV_BYL_PROJECT": "../x"}, {"ZEV_MAIL_GOOGLE_ACCOUNT": "{}"}])
def test_a_missing_setting_only_closes_the_shop(bad, caplog):
    assert Settings.from_env(BASE | BYL).byl and "byl-secret" not in repr(Settings.from_env(BASE | BYL))
    s = Settings.from_env(BASE | BYL | bad)
    assert s.byl is None and "payments_off" in caplog.text and "byl-token" not in caplog.text
    api = TestClient(create_app(s))
    assert api.get("/v1/config").json()["prices"] is None and tell(api, 1) == 401
