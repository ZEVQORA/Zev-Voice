"""Promo codes at our own door. The database is stood in for here; its rules are tested in tests/test_firebase.py."""

import json
import time

import httpx
import jwt
import pytest
from fastapi.testclient import TestClient

from app import plans
from app.auth import FirebaseAuth
from app.codes import FirestoreCodes, clean, price
from app.config import Settings
from app.errors import ApiError
from app.main import create_app
from app.pay import Payments
from tests.test_firebase import BASE, KEY, PROJECT, claims
from tests.test_pay import BYL, World, tell


class Store:
    """The codes, who took them, and the sale."""

    def __init__(self, sale=None, **codes):
        self.sale, self.codes, self.taken, self.sent, self.status = sale, codes, False, [], 200

    def __call__(self, r: httpx.Request) -> httpx.Response:
        number = lambda f: {k: {"stringValue": v} if isinstance(v, str) else {"integerValue": str(v)} for k, v in f.items()}  # noqa: E731
        if r.url.path.endswith("/voice_settings/sale"):
            assert "authorization" not in r.headers
            return httpx.Response(200, json={"fields": number(self.sale)}) if self.sale else httpx.Response(404)
        body = json.loads(r.content)
        if r.url.path.endswith(":commit"):
            self.sent.append(body["writes"])
            self.taken = self.taken or self.status == 200
            return httpx.Response(self.status, json={})
        name = body["documents"][0]
        code = self.codes.get(name.rsplit("/", 1)[1])
        out = [{"found": {"name": name, "fields": number({"used": 0, "uses": 5, "until": int(time.time()) + 999, "days": 0, "percent": 0} | code)}}] if code else []
        return httpx.Response(200, json=out + ([{"found": {"name": body["documents"][1]}}] if self.taken else []))


@pytest.fixture
def door(monkeypatch):
    auth = FirebaseAuth(PROJECT)
    monkeypatch.setattr(auth, "_jwks", type("Keys", (), {"get_signing_key_from_jwt": lambda self, token: KEY.public_key()})())

    def open_(store, world=None):
        s = Settings.from_env(BASE | BYL)
        pay = Payments(PROJECT, s.google_account, *s.byl, live=True, web_key="key", client=httpx.Client(transport=httpx.MockTransport(world))) if world else None
        s = s if world else Settings.from_env(BASE)
        api = TestClient(create_app(s, auth=auth, pay=pay, codes=FirestoreCodes(PROJECT, transport=httpx.MockTransport(store))))
        return api, {"Authorization": "Bearer " + jwt.encode(claims(), KEY, algorithm="RS256")}
    return open_


def test_how_a_code_is_typed():
    assert clean(" zev-2027 ") == clean("ZEV2027") == "ZEV2027"
    assert clean("КОМЕТА") == "KOMETA"  # typed on a Mongolian keyboard
    for bad in ("ABC", "A" * 21, "ZEV/2027", "../people", "ЖИШЭЭ1"):
        with pytest.raises(ApiError):
            clean(bad)
    assert price("plus", 0) == 3900 and price("plus", 15) == 3320 and price("pro", 33) == 9980


def test_free_days_work_before_anything_is_sold(door):
    store = Store(ZEVGIFT1={"plan": "plus", "days": 30})
    api, head = door(store)
    r = api.post("/v1/code", json={"code": "zev-gift1"}, headers=head).json()
    assert r["plan"] == "plus" and r["percent"] == 0 and abs(r["until"] - time.time() - 30 * 86400) < 60 and len(store.sent[0]) == 3
    assert api.post("/v1/code", json={"code": "ZEVGIFT1"}, headers=head).json()["error"]["code"] == "code_used"
    assert api.post("/v1/code", json={"code": "ZEVNONE1"}, headers=head).status_code == 404
    assert api.post("/v1/code", json={"code": "ZEVGIFT1"}).status_code == 401


def test_nobody_finds_a_code_by_trying(door):
    api, head = door(Store())
    said = [api.post("/v1/code", json={"code": f"ZEVTRY{i}"}, headers=head).status_code for i in range(8)]
    assert said[0] == 404 and said[-1] == 429


def test_a_discount_from_the_code_to_the_plan(door):
    store, world = Store(ZEV50OFF={"plan": "pro", "percent": 50}), World()
    api, head = door(store, world)
    r = api.post("/v1/code", json={"code": "ZEV50OFF"}, headers=head).json()
    assert r["prices"] == {"pro": 7450} and r["until"] is None and not store.sent, "looking takes no place"
    assert api.post("/v1/checkout", json={"plan": "plus", "code": "ZEV50OFF"}, headers=head).status_code == 404 and not world.pages, "not for Plus"
    for _ in range(2):  # opened, left, opened again: one place
        n = api.post("/v1/checkout", json={"plan": "pro", "code": "zev50off"}, headers=head).json()["id"]
    assert len(store.sent) == 1 and world.pages[n]["items"][0]["price_data"]["unit_amount"] == 7450 and "ZEV50OFF" not in world.pages[n]["client_reference_id"]
    assert tell(api, world, n) == 200
    assert api.post(f"/v1/checkout/{n}", headers=head).json()["plan"] == "pro" and world.claims["codes"] == ["ZEV50OFF"] and plans.of(world.claims) == "pro"
    again = door(store, world)[0].post("/v1/checkout", json={"plan": "pro", "code": "ZEV50OFF"}, headers=head)
    assert again.status_code == 409 and again.json()["error"]["code"] == "code_used", "paid with once"


def test_a_free_days_code_is_no_discount(door):
    store, world = Store(ZEVGIFT1={"plan": "plus", "days": 30}), World()
    api, head = door(store, world)
    assert api.post("/v1/checkout", json={"plan": "plus", "code": "ZEVGIFT1"}, headers=head).status_code == 404 and not store.sent and not world.pages


def test_a_sale_is_what_is_shown_and_what_is_charged(door):
    store, world = Store({"percent": 20, "until": int(time.time()) + 999}, ZEV10OFF={"plan": "any", "percent": 10}), World()
    api, head = door(store, world)
    assert api.get("/v1/config").json()["prices"] == {"plus": 3120, "pro": 11920}
    n = api.post("/v1/checkout", json={"plan": "plus"}, headers=head).json()["id"]
    assert world.pages[n]["items"][0]["price_data"]["unit_amount"] == 3120
    assert api.post("/v1/code", json={"code": "ZEV10OFF"}, headers=head).json()["prices"]["plus"] == 3120, "the larger one, not both"
    assert door(Store({"percent": 20, "until": 5}), world)[0].get("/v1/config").json()["prices"] == plans.PRICES


def test_when_the_database_is_away_the_price_is_the_ordinary_one(door):
    def away(request):
        raise httpx.ConnectError("no")
    api, head = door(away, World())
    assert api.get("/v1/config").json()["prices"] == plans.PRICES
    assert api.post("/v1/code", json={"code": "ZEVGIFT1"}, headers=head).status_code == 503


def test_guessing_stops_however_the_same_person_writes_the_header(door):
    api, head = door(Store())
    said = [api.post("/v1/code", json={"code": f"ZEVTRY{i}"}, headers={"Authorization": "Bearer" + " " * (i + 1) + head["Authorization"][7:]}).status_code for i in range(6)]
    assert said == [404] * 4 + [429] * 2
