"""Firebase tokens and the Firestore daily limit. The rules run in Google's emulator: firebase/test.sh."""

import base64
import json
import os
import smtplib
import time

import httpx
import jwt
import pytest
from cryptography.hazmat.primitives.asymmetric import rsa
from fastapi.testclient import TestClient

from app import mcp, plans, waitlist
from app.auth import FirebaseAuth
from app.codes import FirestoreCodes
from app.config import ConfigError, Settings
from app.errors import ApiError
from app.main import create_app
from app.quota import FirestoreQuota
from app.waitlist import Waitlist
from app.words import FirestoreWords, merge

PROJECT = "demo-zev-voice"
KEY = rsa.generate_private_key(public_exponent=65537, key_size=2048)


def claims(**over):
    now = int(time.time())
    out = {"sub": "user123", "aud": PROJECT, "iss": f"https://securetoken.google.com/{PROJECT}", "iat": now,
           "exp": now + 600, "email_verified": True, "firebase": {"sign_in_provider": "password"}} | over
    return {k: v for k, v in out.items() if v is not None}


@pytest.fixture
def verify(monkeypatch):
    auth = FirebaseAuth(PROJECT)

    class Keys:
        def get_signing_key_from_jwt(self, token):
            return KEY.public_key()

    monkeypatch.setattr(auth, "_jwks", Keys())
    return lambda key=KEY, alg="RS256", **over: auth.verify("Bearer " + jwt.encode(claims(**over), key, algorithm=alg))


def test_confirmed_user_is_accepted(verify):
    assert len(verify().subject_hash) == 16


@pytest.mark.parametrize("over,status", [
    ({"aud": "other-project"}, 401), ({"iss": "https://securetoken.google.com/other-project"}, 401),
    ({"exp": 1}, 401), ({"exp": None}, 401), ({"sub": None}, 401), ({"sub": ""}, 401),
    ({"key": rsa.generate_private_key(public_exponent=65537, key_size=2048)}, 401),
    ({"key": "s" * 40, "alg": "HS256"}, 401), ({"key": None, "alg": "none"}, 401),
    ({"email_verified": False}, 403), ({"email_verified": None}, 403), ({"email_verified": "true"}, 403),
    ({"firebase": {"sign_in_provider": "anonymous"}}, 403), ({"firebase": None}, 403), ({"firebase": "x"}, 403)])
def test_everything_else_is_refused(verify, over, status):
    with pytest.raises(ApiError) as e:
        verify(**over)
    assert e.value.status_code == status


BASE = {"ZEV_ENV": "development", "ZEV_ENGINE": "gemini", "ZEV_GEMINI_TIER": "free", "ZEV_TLS_MODE": "proxy",
        "ZEV_AUTH_MODE": "firebase", "ZEV_QUOTA_MODE": "firebase", "ZEV_FIREBASE_PROJECT_ID": PROJECT}


@pytest.mark.parametrize("bad", [{"ZEV_FIREBASE_PROJECT_ID": ""}, {"ZEV_FIREBASE_PROJECT_ID": "a/../b"},
                                 {"ZEV_AUTH_MODE": "none"}, {"ZEV_AUTH_MODE": "supabase"}])
def test_config(bad):
    assert Settings.from_env(BASE).firebase_project_id == PROJECT
    with pytest.raises(ConfigError):
        Settings.from_env(BASE | bad)


@pytest.mark.parametrize("quota", ["firebase", "off"])
def test_vercel_entrypoint(monkeypatch, quota):
    import importlib
    import sys
    for k, v in (BASE | {"ZEV_ENV": "development", "ZEV_QUOTA_MODE": quota, "ZEV_GEMINI_API_KEY": "test-key"}).items():
        monkeypatch.setenv(k, v)
    sys.modules.pop("index", None)
    if quota == "off":
        with pytest.raises(ConfigError):
            importlib.import_module("index")
        return
    c = TestClient(importlib.import_module("index").app)
    assert c.get("/readyz").json()["auth"] == "firebase"
    assert c.get("/docs").status_code == c.get("/openapi.json").status_code == 404
    assert c.get("/v1/warm").status_code == c.get("/v1/account").status_code == 401
    assert "firebase_web_key" in c.get("/v1/config").json()
    for path in ("/v1/transcribe", "/v1/text"):
        # Sign-in answers first, also when the fields are wrong.
        for body in ({"text": "а", "task": "natural"}, {}, {"text": "а", "task": "x", "extra": 1}):
            assert c.post(path, json=body).status_code == 401


@pytest.mark.parametrize("plan,taste", [(None, 1), ("free", 1), ("gold", 1), ("plus", None), ("pro", None)])
def test_free_tastes_zev_and_plus_and_pro_have_it(monkeypatch, plan, taste):
    """Only the signed claim makes it unlimited. For Free every call is counted."""
    auth, counted = FirebaseAuth(PROJECT), []

    class Keys:
        def get_signing_key_from_jwt(self, token):
            return KEY.public_key()

    class Plain:
        def consume(self, authorization, seconds, zev=None):
            counted.append(zev)

    class Quota(Plain):
        def used(self, authorization):
            return None

    monkeypatch.setattr(auth, "_jwks", Keys())
    until = {"plan": plan, "until": int(time.time()) + 600} if plan else {}
    head = {"Authorization": "Bearer " + jwt.encode(claims(**until), KEY, algorithm="RS256")}
    ask = {"text": "за", "task": "edit", "instruction": "эелдэг болго"}
    c = TestClient(create_app(Settings(env="development", engine="asr"), auth=auth, quota=Quota()))
    assert c.post("/v1/text", json=ask | {"plan": "pro"}, headers=head).status_code == 422  # the app cannot name its own plan
    assert c.post("/v1/text", json=ask, headers=head).status_code == 200 and counted == [taste]
    c.post("/v1/text", json={"text": "за", "task": "natural"}, headers=head)
    assert counted[1:] == [None if taste is None else 0]
    # Where nobody can count it, it stays closed for Free.
    r = TestClient(create_app(Settings(env="development", engine="asr"), auth=auth, quota=Plain())).post("/v1/text", json=ask, headers=head)
    assert (r.status_code, len(counted)) == ((402, 2) if taste else (200, 3))


def test_google_button_only_when_it_is_switched_on():
    for on in (False, True):
        settings = Settings.from_env({"ZEV_ENV": "development"} | ({"ZEV_GOOGLE_SIGN_IN": "true"} if on else {}))
        assert TestClient(create_app(settings)).get("/v1/config").json()["google"] is on


def bearer(uid="user123", **over):
    """Unsigned, as the emulator expects. FirestoreQuota only ever sees tokens that auth.py has verified."""
    now = int(time.time())
    part = [{"alg": "none"}, claims(sub=uid, user_id=uid, auth_time=now, **over)]
    return "Bearer " + ".".join(base64.urlsafe_b64encode(json.dumps(p).encode()).decode().rstrip("=") for p in part) + "."


@pytest.mark.parametrize("commit,read,expected", [
    ([200], None, None), ([409, 200], None, None), ([403], 200, 503), ([403], 403, 503),
    ([409] * 6, None, 503), ([500], None, 503), ([401], None, 503)])
def test_answers(monkeypatch, commit, read, expected):
    monkeypatch.setattr("app.quota.time.sleep", lambda s: None)
    left = list(commit)
    quota = FirestoreQuota(PROJECT, transport=httpx.MockTransport(
        lambda r: httpx.Response(left.pop(0), json={}) if r.url.path.endswith(":commit") else httpx.Response(read, json=[])))
    if expected is None:
        assert quota.consume(bearer(), 3) is None  # counted, but this answer names no numbers
        return
    with pytest.raises(ApiError) as e:
        quota.consume(bearer(), 3)
    assert e.value.status_code == expected and not left


def test_a_busy_counter_is_asked_again_a_little_later_and_then_says_busy(monkeypatch):
    """Everybody's day is one document. Asked again at once, all of them would only meet there again."""
    slept, sent = [], []
    monkeypatch.setattr("app.quota.time.sleep", slept.append)
    busy = FirestoreQuota(PROJECT, transport=httpx.MockTransport(lambda r: sent.append(r) or httpx.Response(409, json={})))
    with pytest.raises(ApiError) as e:
        busy.consume(bearer(), 3)
    # `busy` is a word the apps know: they keep the sound and offer to try again.
    assert (e.value.status_code, e.value.code, e.value.headers) == (503, "busy", {"Retry-After": "2"})
    assert len(sent) == 6 and len(slept) == 5 and slept[0] < slept[2] < slept[4] and sum(slept) < 2.5
    full = FirestoreQuota(PROJECT, transport=httpx.MockTransport(lambda r: sent.append(r) or httpx.Response(429, json={})))
    with pytest.raises(ApiError) as e:
        full.consume(bearer(), 3)  # the database's own day is used up: more questions would not help
    assert e.value.code == "busy" and len(sent) == 7


@pytest.mark.parametrize("month, day, grant, seconds, status", [
    ((3, 899_000), (0, 0), {}, 30, 503),  # room in the month: it was the ceiling for everybody
    ((3, 900_000), (2, 20_000), {}, 30, 503),  # room in today's minute
    ((3, 900_000), (2, 20_000), {}, 50, 429),
    ((3, 900_000), (20, 5_000), {}, 1, 429),
    ((900, 5_000), (20, 5_000), {}, 1, 429),
    ((3, 900_000), (20, 60_000), {"plan": {"stringValue": "plus"}, "until": {"integerValue": str(int(time.time()) + 900)}}, 30, 503),
    ((3, 0), (0, 0), {"blocked": {"booleanValue": True}}, 1, 429)])
def test_whose_limit_it_was(month, day, grant, seconds, status):
    """Told that their own time is gone, people buy what does not help them."""
    def firestore(request):
        if request.url.path.endswith(":commit"):
            return httpx.Response(403, json={})
        names = json.loads(request.content)["documents"]
        fields = [{"requests": {"integerValue": str(n)}, "ms": {"integerValue": str(ms)}} for n, ms in (month, day)] + [grant]
        return httpx.Response(200, json=[{"found": {"name": n, "fields": f}} for n, f in zip(names, fields) if f])
    with pytest.raises(ApiError) as e:
        FirestoreQuota(PROJECT, transport=httpx.MockTransport(firestore)).consume(bearer(), seconds)
    assert (e.value.status_code, e.value.code) == (status, "busy" if status == 503 else "quota_exceeded")


def test_a_deleted_account_does_not_come_back_from_another_device(monkeypatch):
    wrote = []
    quota = FirestoreQuota(PROJECT, transport=httpx.MockTransport(lambda r: wrote.append(r.method) or httpx.Response(200, json={})))
    quota._note({"Authorization": bearer()}, ("android", "0.26"), False)
    quota.forget(bearer())
    quota._note({"Authorization": bearer()}, ("iphone", "0.24"), True)
    assert wrote == ["POST", "DELETE"]
    quota._note({"Authorization": bearer("other")}, ("iphone", "0.24"), False)
    assert len(wrote) == 3


def test_what_was_read_just_now_is_not_read_again_until_something_is_counted(monkeypatch):
    now, asked = [1000.0], []
    monkeypatch.setattr("app.quota.time.monotonic", lambda: now[0])

    def firestore(request):
        asked.append(request.url.path.rpartition(":")[2])
        return httpx.Response(200, json=[] if asked[-1] == "batchGet" else {})
    quota = FirestoreQuota(PROJECT, transport=httpx.MockTransport(firestore))
    assert quota.used(bearer()) == quota.used(bearer(), just_now=True) and asked == ["batchGet"]
    quota.used(bearer("other"), just_now=True)  # nobody gets another one's
    quota.used(bearer())  # who does not say so gets the truth
    now[0] += 16
    quota.used(bearer(), just_now=True)  # too old
    assert asked == ["batchGet"] * 4
    quota.consume(bearer(), 3)
    quota.used(bearer(), just_now=True)
    assert asked == ["batchGet"] * 4 + ["commit", "batchGet"]


def test_connections_stay_open_while_somebody_speaks():
    from app.engines.gemini import GeminiRecognizer
    from app.engines.gemini_text import GeminiTextStage
    for one in (FirestoreQuota(PROJECT), GeminiRecognizer("k"), GeminiTextStage("natural", "k", model="m")):
        pool = one._http._transport._pool
        assert pool._max_keepalive_connections == 100 and pool._keepalive_expiry > Settings().max_audio_seconds


def test_unreachable_or_odd_user_fails_closed():
    def down(request):
        raise httpx.ConnectError("down")
    quota = FirestoreQuota(PROJECT, transport=httpx.MockTransport(down))
    for uid, status in (("user123", 503), ("a/../b", 401)):
        with pytest.raises(ApiError) as e:
            quota.consume(bearer(uid), 3)
        assert e.value.status_code == status


def test_what_changed_on_one_device_changes_on_the_others():
    a, b, c, new = ["А", "1"], ["б", "2"], ["в", "3"], ["а", "9"]
    assert merge(None, [a], [b]) == [b, a]  # the first time nothing is removed
    assert merge([a, b], [a], [a, b, c]) == [a, c]  # removed here, added there
    assert merge([a, b], [a, b], [b]) == [b]  # removed there
    assert merge([a], [new], [a]) == [new] and merge([a], [a], [new]) == [new]
    assert merge([a], [new], [["а", "7"]]) == [new] and merge([a], [], [new]) == [new]
    assert merge([a], [], []) == [] and merge([a], [a], [a]) == [a]


def test_the_list_is_asked_for_as_the_user_and_limits_hold():
    api = TestClient(create_app_with_words())
    assert api.post("/v1/words", json={"words": [], "snippets": []}).status_code == 503
    for bad in ({"words": [["a"]], "snippets": []}, {"words": [["a", "b"]] * 201, "snippets": []}, {"words": []}, {"words": [], "snippets": [["a", "b" * 1001]]}):
        assert api.post("/v1/words", json=bad, headers={"Authorization": bearer()}).status_code == 422
    out = api.post("/v1/words", json={"words": [["клауд", "Claude"]], "snippets": []}, headers={"Authorization": bearer()})
    assert out.json()["words"] == [["клауд", "Claude"]] and api.delete("/v1/words", headers={"Authorization": bearer()}).json()["words"] == []


def create_app_with_words():
    from app.main import create_app
    kept = {}

    def firestore(request):
        assert request.url.path.endswith(("/voice_words/user123", ":commit"))
        if request.method == "POST":
            [write] = json.loads(request.content)["writes"]
            assert write["update"]["name"].endswith("/voice_words/user123") and write["currentDocument"] == {"exists": False}
            kept["fields"] = write["update"]["fields"]
        if request.method == "DELETE":
            kept.clear()
        return httpx.Response(200, json=kept | {"updateTime": "t"}) if kept or request.method != "GET" else httpx.Response(404, json={})
    return create_app(Settings.from_env({"ZEV_ENV": "development", "ZEV_RATE_LIMIT_BURST_10S": "20"}), lists=FirestoreWords(PROJECT, transport=httpx.MockTransport(firestore)))


HOST = os.environ.get("FIRESTORE_EMULATOR_HOST")
DOCS = f"projects/{PROJECT}/databases/(default)/documents"
ADMIN = bearer("chief", admin=True, email="chief@b.mn")


@pytest.mark.skipif(not HOST, reason="run firebase/test.sh")
class TestRules:
    @pytest.fixture(autouse=True)
    def clean(self):
        self.http = httpx.Client(base_url=f"http://{HOST}", timeout=20)
        self.http.delete(f"/emulator/v1/{DOCS}")
        self.quota = FirestoreQuota(PROJECT, base_url=f"http://{HOST}")
        self.day = int((time.time() + 8 * 3600) // 86400)
        at = plans.local()
        self.month = at.tm_year * 100 + at.tm_mon

    def put(self, path, owner="Bearer owner", **fields):
        kinds = {int: "integerValue", str: "stringValue"}
        body = {"fields": {k: v if isinstance(v, dict) else {kinds[type(v)]: str(v)} for k, v in fields.items()}}
        return self.http.patch(f"/v1/{DOCS}/{path}", json=body, headers={"Authorization": owner}).status_code

    def read(self, path, who="Bearer owner"):
        r = self.http.get(f"/v1/{DOCS}/{path}", headers={"Authorization": who} if who else {})
        return {k: int(v["integerValue"]) for k, v in r.json()["fields"].items() if "integerValue" in v} if r.status_code == 200 else r.status_code

    def refused(self, who, seconds=1.0, zev=None):
        with pytest.raises(ApiError) as e:
            self.quota.consume(who, seconds, zev)
        return e.value.status_code

    def spent(self, month=(0, 0), day=(0, 0), total=None, uid="user123"):
        """Sets the counters: (requests, milliseconds)."""
        for path, (requests, ms) in ((f"voice_usage/{uid}/months/{self.month}", month), (f"voice_usage/{uid}/days/{self.day}", day),
                                     (f"voice_totals/{self.day}", total or day)):
            self.put(path, requests=requests, ms=ms)

    def test_only_the_api_can_read_or_write_orders(self):
        path = "voice_byl/order_123"
        writer = bearer("zev-byl-orders", firebase={"sign_in_provider": "custom"}, byl_writer=True)
        assert self.put(path, writer, amount=3900) == 200
        assert self.read(path, writer) == {"amount": 3900}
        for other in (ADMIN, bearer(), bearer("zev-byl-orders"), bearer(byl_writer=True, firebase={"sign_in_provider": "custom"}),
                      bearer("zev-byl-orders", firebase={"sign_in_provider": "password"}, byl_writer=True)):
            assert self.put(path, other, amount=1) == self.read(path, other) == 403
        assert self.read(path, None) == 403

    def test_payment_receipt_and_order_commit_together(self, monkeypatch):
        from app import orders

        monkeypatch.setattr(orders, "FIRESTORE", f"http://{HOST}/v1/")
        ledger = orders.Orders(PROJECT, {}, "", self.http)
        ledger.token = bearer("zev-byl-orders", firebase={"sign_in_provider": "custom"}, byl_writer=True)[7:]
        ledger.expires = time.time() + 60
        row = {"amount": 3900, "test": True, "paid": False, "plan": "plus"}
        assert ledger.commit(("order_x", row, None))
        original, version = ledger.get("order_x")
        assert original == row
        assert ledger.commit(("order_x", row | {"paid": True}, version), ("event_1", {"checkout": 1}, None))
        assert not ledger.commit(("order_y", row, None), ("event_1", {"checkout": 2}, None))
        assert ledger.get("order_y") == ({}, None)
        assert ledger.get("order_x")[0]["paid"] and ledger.get("event_1")[0]["checkout"] == 1

    def test_counts_all_three_and_says_so(self):
        for who, seconds in ((bearer(), 2.345), (bearer(), 0), (bearer("other"), 30)):
            counts = self.quota.consume(who, seconds)
        assert counts == ({"requests": 1, "seconds": 30}, {"requests": 1, "seconds": 30})
        assert self.read(f"voice_usage/user123/days/{self.day}") == {"requests": 2, "ms": 2345}
        assert self.read(f"voice_usage/user123/months/{self.month}") == {"requests": 2, "ms": 2345}
        assert self.read(f"voice_totals/{self.day}") == {"requests": 3, "ms": 32345}
        assert self.quota.used(bearer()) == ({"requests": 2, "seconds": 2, "zev": 0}, {"requests": 2, "seconds": 2})
        assert self.quota.used(bearer("new")) == ({"requests": 0, "seconds": 0, "zev": 0}, {"requests": 0, "seconds": 0})

    def ask(self, method, path, who, **fields):
        body = {"json": {"fields": fields}} if fields else {}
        return self.http.request(method, f"/v1/{DOCS}/{path}", headers={"Authorization": who} if who else {}, **body)

    def test_the_dashboard_learns_who_and_on_what_but_only_from_the_person(self):
        me = bearer(email="a@b.mn")
        self.quota.consume(me, 3, 0, ("android", "0.22"), "speech")
        self.quota.consume(me, 0, 1, ("windows", "0.12.0"), "zev")
        wait = time.time() + 10
        while time.time() < wait:
            r = self.ask("GET", "voice_users/user123", ADMIN)
            if r.status_code == 200 and len(r.json()["fields"]["apps"]["mapValue"]["fields"]) == 2:
                break
            time.sleep(0.1)
        f = r.json()["fields"]
        assert f["email"] == {"stringValue": "a@b.mn"} and f["plan"] == {"stringValue": "free"} and f["since"] == f["last"] == {"integerValue": str(self.day)}
        assert f["apps"]["mapValue"]["fields"] == {"android": {"stringValue": "0.22"}, "windows": {"stringValue": "0.12.0"}}
        month = self.ask("GET", f"voice_usage/user123/months/{self.month}", ADMIN).json()["fields"]
        used = {"mapValue": {"fields": {"android_speech": {"integerValue": "1"}, "windows_zev": {"integerValue": "1"}}}}
        assert month["use"] == used == self.ask("GET", f"voice_totals/{self.day}", ADMIN).json()["fields"]["use"]
        for who in (me, bearer("other"), bearer("chief", admin="true"), bearer("chief", admin=True, email_verified=False), None):
            assert self.ask("GET", "voice_users/user123", who).status_code == 403 and self.ask("GET", "voice_users", who).status_code == 403
        assert self.ask("GET", f"voice_usage/user123/months/{self.month}", bearer("other")).status_code == 403
        assert self.ask("GET", "voice_users", ADMIN).status_code == 200
        lies = {"email": {"stringValue": "boss@b.mn"}, "plan": {"stringValue": "pro"}, "last": {"integerValue": "1"}, "since": {"integerValue": "1"},
                "paid": {"integerValue": "3"}, "until": {"integerValue": "9999999999"}, "more": {"stringValue": "x"},
                "apps": {"mapValue": {"fields": {"android": {"stringValue": "a long text that has no place here"}}}}}
        assert self.ask("PATCH", "voice_users/user123", me, **f).status_code == 200
        for k, v in lies.items():
            assert self.ask("PATCH", "voice_users/user123", me, **(f | {k: v})).status_code == 403, k
        assert self.ask("PATCH", "voice_users/other", me, **f).status_code == 403
        assert self.ask("DELETE", "voice_users/user123", bearer("other")).status_code == 403
        self.quota.forget(me)
        assert self.ask("GET", "voice_users/user123", ADMIN).status_code == 404

    def test_only_known_uses_one_at_a_time(self):
        self.quota.consume(bearer(), 1, None, ("iphone", ""), "speech")
        with pytest.raises(ApiError):
            self.quota.consume(bearer(), 1, None, ("fridge", ""), "speech")
        self.quota.consume(bearer(), 1)
        assert self.ask("GET", f"voice_totals/{self.day}", ADMIN).json()["fields"]["requests"] == {"integerValue": "2"}

    def give(self, uid="user123", who=None, **over):
        """What the dashboard sends: a grant with the hour of the database."""
        fields = {"plan": {"stringValue": "plus"}, "until": {"integerValue": str(int(time.time()) + 86400)}, "blocked": {"booleanValue": False},
                  "by": {"stringValue": "chief@b.mn"}} | over
        return self.commit(f"voice_grants/{uid}", fields, who or ADMIN)

    def commit(self, path, fields, who):
        write = {"update": {"name": f"{DOCS}/{path}", "fields": fields}, "updateTransforms": [{"fieldPath": "at", "setToServerValue": "REQUEST_TIME"}]}
        return self.http.post(f"/v1/{DOCS}:commit", json={"writes": [write]}, headers={"Authorization": who}).status_code

    def test_an_admin_gives_a_plan_and_stops_an_account(self):
        free, busy = plans.LIMITS["free"], (plans.DAILY["requests"], plans.DAILY["seconds"] * 1000)
        self.spent((free["requests"], free["seconds"] * 1000), busy)
        assert self.refused(bearer()) == 429 and self.quota.grant(bearer()) == {}
        assert self.give() == 200
        self.quota.consume(bearer(), 1)
        assert self.quota.used(bearer()) and self.quota.grant(bearer())["plan"] == "plus"  # remembered with it
        assert self.give(until={"integerValue": "5"}) == 200 and self.refused(bearer()) == 429  # it ended
        self.spent()
        self.quota.consume(bearer(), 1)
        assert self.give(blocked={"booleanValue": True}) == 200 and self.refused(bearer()) == 429
        assert self.refused(bearer(plan="pro", until=int(time.time()) + 600)) == 429
        self.quota.consume(bearer("other"), 1)
        for who in (bearer(email="chief@b.mn"), bearer("chief", email="chief@b.mn", admin="yes")):
            assert self.give(who=who) == 403
        for over in ({"plan": {"stringValue": "gold"}}, {"by": {"stringValue": "someone@b.mn"}}, {"until": {"integerValue": str(int(time.time()) + 10**9)}}, {"more": {"stringValue": "x"}}):
            assert self.give(**over) == 403
        assert self.ask("GET", "voice_grants/user123", bearer()).status_code == 200 and self.ask("GET", "voice_grants/user123", bearer("other")).status_code == 403
        assert self.ask("GET", "voice_grants", bearer()).status_code == 403 and self.ask("DELETE", "voice_grants/user123", bearer()).status_code == 403
        assert self.ask("DELETE", "voice_grants/user123", ADMIN).status_code == 200

    def test_an_admin_moves_the_ceiling_for_everybody(self):
        def set(requests, ms, who=ADMIN):
            return self.commit("voice_settings/limits", {"requests": {"integerValue": str(requests)}, "ms": {"integerValue": str(ms)}, "by": {"stringValue": "chief@b.mn"}}, who)
        self.spent(total=(20000, 36_000_000))
        assert self.refused(bearer()) == 503
        assert set(40000, 72_000_000, bearer(email="chief@b.mn")) == 403 and set(200001, 0) == set(1, 360_000_001) == set(-1, 0) == 403
        assert set(40000, 72_000_000) == 200
        self.quota.consume(bearer(), 1)
        assert set(0, 0) == 200 and self.refused(bearer()) == 503  # stops at once
        assert self.ask("GET", "voice_settings/limits", bearer()).status_code == 403

    def code(self, name="ZEVTEST1", who=None, **over):
        fields = {"plan": "plus", "days": 30, "percent": 0, "uses": 2, "used": 0, "until": int(time.time()) + 86400} | over
        return self.commit(f"voice_codes/{name}", {k: {"stringValue": v} if isinstance(v, str) else {"integerValue": str(v)} for k, v in fields.items()}, who or ADMIN)

    def take(self, codes, who, name="ZEVTEST1"):
        """What one person gets for the code: (plan, days), or the error."""
        try:
            plan, until = codes.gift(who, codes.look(who, name))
            return plan, round((until - time.time()) / 86400, 1)
        except ApiError as e:
            return e.code

    def test_a_code_opens_free_days_once_for_each_and_ends(self):
        codes = FirestoreCodes(PROJECT, base_url=f"http://{HOST}")
        assert self.take(codes, bearer()) == "code_unknown" and self.code() == 200
        free = plans.LIMITS["free"]
        self.spent((free["requests"], free["seconds"] * 1000), (plans.DAILY["requests"], plans.DAILY["seconds"] * 1000), (1, 1))
        assert self.take(codes, bearer(), " zev-test 1") == ("plus", 30.0)
        self.quota.consume(bearer(), 1)  # the database counts it as Plus
        assert self.quota.grant(bearer())["plan"] == "plus"
        assert self.take(codes, bearer()) == "code_used"
        assert self.take(codes, bearer("two")) == ("plus", 30.0) and self.take(codes, bearer("three")) == "code_unknown"  # two uses, both gone
        assert self.read("voice_codes/ZEVTEST1")["used"] == 2
        assert self.code("ZEVLATE1", until=int(time.time()) - 5) == 200 and self.take(codes, bearer("three"), "ZEVLATE1") == "code_unknown"

    def test_free_days_come_after_what_is_left(self):
        codes, now = FirestoreCodes(PROJECT, base_url=f"http://{HOST}"), int(time.time())
        for name, over in (("PLUSTEN", {"days": 10}), ("PLUSTWO", {"days": 10}), ("PROWEEK", {"plan": "pro", "days": 7}), ("YEARLONG", {"days": 365}), ("YEARMORE", {"days": 365})):
            assert self.code(name, **({"uses": 9} | over)) == 200
        assert self.take(codes, bearer(), "PLUSTEN") == ("plus", 10.0) and self.take(codes, bearer(), "PLUSTWO") == ("plus", 20.0)
        assert self.take(codes, bearer(), "PROWEEK") == ("pro", round(7 + 20 * 3900 / 14900, 1))
        assert self.take(codes, bearer(), "YEARLONG") == "code_lower"
        payer = bearer("payer", plan="plus", until=now + 5 * 86400)
        assert self.take(codes, payer, "PLUSTEN") == ("plus", 15.0)
        assert self.take(codes, bearer("payer2", plan="pro", until=now + 86400), "PLUSTEN") == "code_lower"
        assert self.take(codes, bearer("long"), "YEARLONG") == ("plus", 365.0) and self.take(codes, bearer("long"), "YEARMORE") == ("plus", 400.0)

    def test_nobody_gives_themselves_more_than_the_code(self):
        codes, now = FirestoreCodes(PROJECT, base_url=f"http://{HOST}"), int(time.time())
        assert self.code() == self.code("CUT20OFF", days=0, percent=20, plan="any") == 200
        for bad in ({"days": 0}, {"days": 366}, {"percent": 20}, {"days": 0, "percent": 91}, {"plan": "any"}, {"uses": 0}, {"used": 1}, {"until": now + 401 * 86400}, {"plan": "gold"}, {"by": "x"}):
            assert self.code("ZEVBAD11", **bad) == 403, bad
        assert self.code("short") == self.code("ZEVBAD11", bearer(email="chief@b.mn")) == 403
        docs, mine = f"{DOCS}/voice_codes", f"{DOCS}/voice_grants/user123"

        def grant(**over):
            f = {"plan": {"stringValue": "plus"}, "until": {"integerValue": str(now + 30 * 86400)}, "blocked": {"booleanValue": False}, "by": {"stringValue": "code"}, "code": {"stringValue": "ZEVTEST1"}} | over
            return {"update": {"name": mine, "fields": f}, "updateTransforms": [{"fieldPath": "at", "setToServerValue": "REQUEST_TIME"}]}

        def use(code="ZEVTEST1", n=1):
            return {"update": {"name": f"{docs}/{code}", "fields": {}}, "updateMask": {"fieldPaths": []}, "updateTransforms": [{"fieldPath": "used", "increment": {"integerValue": str(n)}}]}

        def name(code="ZEVTEST1", uid="user123"):
            return {"update": {"name": f"{docs}/{code}/people/{uid}", "fields": {}}, "updateTransforms": [{"fieldPath": "at", "setToServerValue": "REQUEST_TIME"}]}

        def send(*writes, who=None):
            return self.http.post(f"/v1/{DOCS}:commit", json={"writes": list(writes)}, headers={"Authorization": who or bearer()}).status_code
        until = {"integerValue": str(now + 31 * 86400)}
        for lie in ([grant()], [use(), grant()], [name(), grant()], [use(), name()], [use()], [name()], [use(n=2), name(), grant()], [use(n=-1), name(), grant()],
                    [use(), name(), grant(until=until)], [use(), name(), grant(plan={"stringValue": "pro"})], [use(), name(), grant(by={"stringValue": "chief@b.mn"})],
                    [use("CUT20OFF"), name("CUT20OFF"), grant(code={"stringValue": "CUT20OFF"})], [use(), name(uid="other"), grant()]):
            assert send(*lie) == 403, lie
        assert send(use(), name(), grant(), who=bearer(email_verified=False)) == 403
        assert self.give(blocked={"booleanValue": True}, plan={"stringValue": "free"}) == 200 and send(use(), name(), grant()) == 403  # a stopped account stays stopped
        assert self.ask("DELETE", "voice_grants/user123", ADMIN).status_code == 200 and send(use(), name(), grant()) == 200
        assert send(use(), name(), grant()) == 403 and self.ask("DELETE", "voice_codes/ZEVTEST1/people/user123", bearer()).status_code == 403
        assert self.ask("GET", "voice_codes", bearer()).status_code == self.ask("GET", "voice_codes/ZEVTEST1/people", bearer()).status_code == 403
        assert self.ask("GET", "voice_codes/ZEVTEST1", None).status_code == 403 and self.ask("GET", "voice_codes", ADMIN).status_code == 200
        # a discount: one place each, and the same person may come back with it
        for _ in range(2):
            codes.reserve(bearer(), codes.look(bearer(), "CUT20OFF"))
        assert self.read("voice_codes/CUT20OFF")["used"] == 1 and codes.look(bearer(), "cut 20 off")["percent"] == 20

    def test_a_sale_is_read_by_all_and_set_by_an_admin(self):
        def set(percent, until=int(time.time()) + 86400, who=ADMIN):
            return self.commit("voice_settings/sale", {"percent": {"integerValue": str(percent)}, "until": {"integerValue": str(until)}}, who)
        codes = lambda: FirestoreCodes(PROJECT, base_url=f"http://{HOST}")  # noqa: E731
        assert codes().sale() == {} and codes().prices() == plans.PRICES
        assert set(20, who=bearer(email="chief@b.mn")) == set(91) == set(-1) == set(20, int(time.time()) + 401 * 86400) == 403
        assert set(20) == 200 and codes().prices() == {"plus": 3120, "pro": 11920} and codes().prices(50) == {"plus": 1950, "pro": 7450} and codes().prices(10)["plus"] == 3120
        assert set(20, 5) == 200 and codes().sale() == {}

    def test_a_wrong_answer_reaches_an_admin_and_nobody_else(self):
        self.quota.report(bearer(), "Буруу хариу")
        with pytest.raises(ApiError) as e:
            self.quota.report(bearer(), "Дахиад нэг")
        assert e.value.status_code == 429
        self.quota.report(bearer("other"), "x" * 4000)
        r = self.ask("GET", "voice_reports", ADMIN)
        assert r.status_code == 200 and len(r.json()["documents"]) == 2 and self.ask("GET", "voice_reports", bearer()).status_code == 403
        name = [d["name"].rsplit("/", 1)[1] for d in r.json()["documents"] if d["fields"]["text"]["stringValue"] == "Буруу хариу"][0]
        assert name.startswith("user123_") and self.ask("GET", "voice_reports/" + name, bearer()).status_code == self.ask("DELETE", "voice_reports/" + name, bearer()).status_code == 403
        for who, text in ((bearer("new"), "x" * 4001), (bearer("new", email_verified=False), "x")):
            with pytest.raises(ApiError) as e:
                self.quota.report(who, text)
            assert e.value.status_code == 503
        assert self.ask("DELETE", "voice_reports/" + name, ADMIN).status_code == 200

    def wait(self, name="a" * 64, who=None, **over):
        """The page of the waiting list writes with an account of its own."""
        fields = {"email": "a@b.mn", "language": "mn", "joined_utc": {"timestampValue": "2026-12-28T02:00:00Z"}, "notified_utc": {"nullValue": None}} | over
        return self.put(f"waitlist/{name}", who or bearer("4glElujtzSTYwJ1zPPaYzLfXvbw1", email_verified=False), **fields)

    def test_the_waiting_list_is_for_its_page_and_the_admins(self):
        page = bearer("4glElujtzSTYwJ1zPPaYzLfXvbw1", email_verified=False)
        assert self.wait() == 200 and self.wait(email="other@b.mn") == 403, "the first entry stays"
        assert [self.wait("b" * 64, bearer()), self.wait("b" * 64, ADMIN), self.wait("x"), self.wait("b" * 64, language="de"), self.wait("b" * 64, age=15)] == [403] * 5
        assert [self.ask("GET", "waitlist", w).status_code for w in (ADMIN, page, bearer(), None)] == [200, 403, 403, 403]
        mark = lambda who, fields, mask="notified_utc": self.http.post(f"/v1/{DOCS}:commit", headers={"Authorization": who}, json={"writes": [
            {"update": {"name": f"{DOCS}/waitlist/{'a' * 64}", "fields": fields}, "updateMask": {"fieldPaths": [mask]}}]}).status_code
        assert mark(ADMIN, {"email": {"stringValue": "c@d.mn"}}, "email") == mark(ADMIN, {"notified_utc": {"timestampValue": "2020-01-01T00:00:00Z"}}) == 403
        assert mark(page, {"notified_utc": {"nullValue": None}}) == 403 and mark(ADMIN, {"notified_utc": {"nullValue": None}}) == 200
        assert self.ask("DELETE", "waitlist/" + "a" * 64, page).status_code == 403 and self.ask("DELETE", "waitlist/" + "a" * 64, ADMIN).status_code == 200

    def test_everybody_on_the_waiting_list_is_told_once(self):
        for i in range(12):
            assert self.wait(f"{i:064x}", email=f"p{i}@b.mn", language="en" if i == 11 else "mn") == 200

        class Mail:
            sent, trouble = [], {}

            def notice(self, email, *rest):
                if email in self.trouble:
                    raise self.trouble[email]
                self.sent.append(email)

        mail, words = Mail(), ("Нээгдлээ", "Сайн уу", "mn")
        waiting = Waitlist(PROJECT, mail, base_url=f"http://{HOST}")
        for who in (bearer(), bearer("chief", admin=True, email_verified=False)):
            with pytest.raises(ApiError) as e:
                waiting.send(who, *words)
            assert e.value.status_code == 403
        mail.trouble = {f"p{i}@b.mn": OSError() for i in range(12)}
        with pytest.raises(ApiError) as e:
            waiting.send(ADMIN, *words)
        assert e.value.status_code == 503 and not mail.sent
        mail.trouble = {f"p{i}@b.mn": smtplib.SMTPRecipientsRefused({"x": (451, b"too many this hour")}) for i in range(12)}
        with pytest.raises(ApiError):
            waiting.send(ADMIN, *words)
        mail.trouble = {"p3@b.mn": smtplib.SMTPRecipientsRefused({"x": (550, b"nobody")})}
        assert waiting.send(ADMIN, *words) == {"sent": 9, "bad": 1, "left": 1, "wait": 0}
        assert waiting.send(ADMIN, *words) == {"sent": 1, "bad": 0, "left": 0, "wait": 0} == waiting.send(ADMIN, *words) | {"sent": 1}
        assert sorted(mail.sent) == sorted(f"p{i}@b.mn" for i in range(11) if i != 3), "once each, and not in the other language"
        waitlist.AN_HOUR, hour = 11, waitlist.AN_HOUR
        assert waiting.send(ADMIN, "Open", "Hello", "en") == {"sent": 0, "bad": 0, "left": 1, "wait": waitlist.WAIT}, "the hour is full: they wait, nobody is lost"
        waitlist.AN_HOUR = hour
        waitlist.A_DAY, before = 11, waitlist.A_DAY
        try:
            with pytest.raises(ApiError) as e:
                waiting.send(ADMIN, "Open", "Hello", "en")
            assert e.value.status_code == 429
        finally:
            waitlist.A_DAY = before

    def join(self, name, who, email="a@b.mn", **over):
        fields = {"email": {"stringValue": email}, "phone": {"stringValue": "Samsung A54"}, "mail": {"stringValue": ""}, "mailed_utc": {"nullValue": None}} | over
        return self.http.post(f"/v1/{DOCS}:commit", headers={"Authorization": who}, json={"writes": [{"update": {"name": f"{DOCS}/voice_testers/{name}", "fields": fields},
            "currentDocument": {"exists": False}, "updateTransforms": [{"fieldPath": "joined_utc", "setToServerValue": "REQUEST_TIME"}]}]}).status_code

    def test_testers_join_and_leave_through_the_site_and_get_each_email_once(self):
        site = bearer("site", counter=True)
        ids = [f"{i:064x}" for i in range(12)]
        assert [self.join(i, site, f"t{n}@b.mn") for n, i in enumerate(ids)] == [200] * 12
        assert self.join(ids[0], site) in (403, 409), "the first entry stays"
        assert [self.join("f" * 64, bearer()), self.join("f" * 64, ADMIN), self.join("f", site), self.join("f" * 64, site, age={"integerValue": "15"})] == [403] * 4
        assert [self.ask("GET", "voice_testers", w).status_code for w in (ADMIN, site, bearer(), None)] == [200, 403, 403, 403]
        assert self.ask("DELETE", "voice_testers/" + ids[11], bearer()).status_code == 403 and self.ask("DELETE", "voice_testers/" + ids[11], site).status_code == 200

        class Mail:
            sent, trouble = [], None

            def notice(self, email, subject, text, language, tester):
                if self.trouble:
                    raise self.trouble
                self.sent.append((email, subject, tester))

        mail = Mail()
        waiting = Waitlist(PROJECT, mail, base_url=f"http://{HOST}")
        assert waiting.send(ADMIN, "1-р өдөр", "Сайн уу", "mn", "testers") == {"sent": 10, "bad": 0, "left": 1, "wait": 0}
        mail.trouble = OSError()
        with pytest.raises(ApiError):
            waiting.send(ADMIN, "1-р өдөр", "Сайн уу", "mn", "testers")
        mail.trouble = None
        assert [waiting.send(ADMIN, "1-р өдөр", "Сайн уу", "mn", "testers")["sent"] for _ in range(2)] == [1, 0], "who did not get it still waits"
        assert sorted(mail.sent) == sorted((f"t{n}@b.mn", "1-р өдөр", i) for n, i in enumerate(ids[:11]))
        assert waiting.send(ADMIN, "2-р өдөр", "Сайн уу", "mn", "testers") == {"sent": 4, "bad": 0, "left": 7, "wait": waitlist.WAIT}, "fifteen an hour"
        waitlist.AN_HOUR, hour = 100, waitlist.AN_HOUR
        try:
            assert waiting.send(ADMIN, "2-р өдөр", "Сайн уу", "mn", "testers") == {"sent": 7, "bad": 0, "left": 0, "wait": 0}, "the next day's news goes to all again"
        finally:
            waitlist.AN_HOUR = hour

    def test_own_words_are_the_owners_only(self):
        phone = laptop = FirestoreWords(PROJECT, base_url=f"http://{HOST}")
        first = phone.sync(bearer(), {"words": [["клауд", "Claude"]], "snippets": [["миний хаяг", "Дархан\n5-р баг"]]}, None)
        both = laptop.sync(bearer(), {"words": [["гитхаб", "GitHub"]], "snippets": []}, None)
        assert both == {"words": [["клауд", "Claude"], ["гитхаб", "GitHub"]], "snippets": first["snippets"]}
        assert laptop.sync(bearer(), {"words": both["words"], "snippets": []}, both)["snippets"] == []  # removed on one
        assert phone.sync(bearer(), first, first) == {"words": both["words"], "snippets": []}  # and so on the other
        path = f"/v1/{DOCS}/voice_words/user123"
        for who in (bearer("other"), bearer(email_verified=False), None):
            head = {"Authorization": who} if who else {}
            assert self.http.get(path, headers=head).status_code == 403 and self.http.delete(path, headers=head).status_code == 403
            assert self.http.patch(path, json={"fields": {"list": {"stringValue": "x"}}}, headers=head).status_code == 403
        assert self.http.get(f"/v1/{DOCS}/voice_words", headers={"Authorization": bearer()}).status_code == 403
        assert self.put("voice_words/user123", bearer(), list="x" * 200001) == 403 and self.put("voice_words/user123", bearer(), more="x") == 403
        phone.forget(bearer()); phone.forget(bearer())
        assert self.http.get(path, headers={"Authorization": bearer()}).status_code == 404

    def test_what_the_device_heard_is_the_users_time_but_not_everybodys_day(self):
        month, day, total = f"voice_usage/user123/months/{self.month}", f"voice_usage/user123/days/{self.day}", f"voice_totals/{self.day}"
        self.quota.consume(bearer(), 10)
        self.quota.near(bearer(), 600)
        assert self.read(month) == {"requests": 2, "ms": 610_000, "near": 600_000} and self.read(day) == {"requests": 2, "ms": 610_000}
        assert self.read(total) == {"requests": 1, "ms": 10_000}
        assert self.quota.used(bearer())[0]["seconds"] == 610
        self.quota.near(bearer(), 400)  # said already: it goes in whole
        self.quota.near(bearer(), 30)   # nothing is left: refused, and no error for the app
        assert self.read(month)["ms"] == 1_010_000 and self.refused(bearer(), 1) == 429
        self.quota.consume(bearer("payer", plan="plus", until=int(time.time()) + 600), 5)  # the next request goes on as before
        self.quota.near(bearer("payer", plan="plus", until=int(time.time()) + 600), 3600)
        self.quota.consume(bearer("payer", plan="plus", until=int(time.time()) + 600), 5)
        assert self.read(f"voice_usage/payer/months/{self.month}") == {"requests": 3, "ms": 3_610_000, "near": 3_600_000}

    def test_heard_by_the_device_cannot_hide_what_we_heard(self):
        month, day = f"{DOCS}/voice_usage/user123/months/{self.month}", f"{DOCS}/voice_usage/user123/days/{self.day}"
        self.quota.consume(bearer(), 10)

        def commit(*writes):
            body = {"writes": [{"update": {"name": n, "fields": {}}, "updateMask": {"fieldPaths": []}, "updateTransforms": [
                {"fieldPath": k, "increment": {"integerValue": str(v)}} for k, v in up.items()]} for n, up in writes]}
            return self.http.post(f"/v1/{DOCS}:commit", json=body, headers={"Authorization": bearer()}).status_code
        ms = {"requests": 1, "ms": 5000}
        total = f"{DOCS}/voice_totals/{self.day}"
        assert commit((month, ms | {"near": 4000}), (day, ms)) == 403      # all of it or none
        assert commit((month, ms | {"near": -5000}), (day, ms)) == 403
        assert commit((month, ms), (day, ms)) == 403                       # ours, without everybody's day
        assert commit((month, ms | {"near": 5000}), (day, {"requests": 1, "ms": 1000})) == 403
        assert commit((month, {"requests": 1, "ms": 120_001}), (day, {"requests": 1, "ms": 120_001}), (total, {"requests": 1, "ms": 120_001})) == 403
        assert commit((month, {"requests": 1, "ms": 3_600_001, "near": 3_600_001}), (day, {"requests": 1, "ms": 3_600_001})) == 403
        assert commit((month, ms | {"near": 5000}), (day, ms)) == 200

    def test_a_whole_month_may_go_in_one_day(self):
        limit = plans.LIMITS["free"]
        self.spent((limit["requests"] - 1, limit["seconds"] * 1000 - 1000), (limit["requests"] - 1, limit["seconds"] * 1000 - 1000))
        self.quota.consume(bearer(), 20)  # longer than what is left: the last words go in whole
        assert self.refused(bearer(), 0) == 429

    def test_free_calls_zev_a_few_times(self):
        self.quota.consume(bearer(), 3)  # a month that began before this was counted
        for n in range(1, plans.TASTE + 1):
            month, _ = self.quota.consume(bearer(), 0, 1)
            assert month["zev"] == n
        assert self.refused(bearer(), 0, 1) == 402
        month, day = self.quota.consume(bearer(), 4, 0)  # speaking and tidying go on
        assert month == {"requests": plans.TASTE + 2, "seconds": 7, "zev": plans.TASTE} and "zev" not in day
        assert self.quota.used(bearer())[0] == month and self.quota.used(bearer("new"))[0]["zev"] == 0
        assert self.quota.consume(bearer(plan="pro", until=int(time.time()) + 600), 0)[0]["requests"] == plans.TASTE + 3
        path = f"voice_usage/user123/months/{self.month}"
        assert self.put(path, bearer(), requests=plans.TASTE + 4, ms=7000, zev=0) == 403
        self.spent((900, 900_000), (20, 0))
        assert self.refused(bearer(), 0, 1) == 429  # everything is gone, not just Zev

    def test_a_little_is_left_every_day(self):
        full = (5, plans.LIMITS["free"]["seconds"] * 1000)
        self.spent(full, (0, 0))
        self.quota.consume(bearer(), 40)
        assert self.refused(bearer(), 21) == 429
        self.quota.consume(bearer(), 20)
        assert self.refused(bearer(), 1) == 429
        self.quota.consume(bearer(), 0)  # a text costs no seconds
        self.spent(full, (plans.DAILY["requests"], 0))
        assert self.refused(bearer(), 0) == 429

    @pytest.mark.parametrize("total", [(20000, 0), (9, 35_999_500)])
    def test_everybody_together(self, total):
        self.spent(total=total)
        assert self.refused(bearer()) == 503
        assert self.read(f"voice_totals/{self.day}") == {"requests": total[0], "ms": total[1]}

    def test_free_accounts_cannot_close_the_door_on_who_pays(self):
        self.spent(total=(50, 25_190_000))  # 70% of 600 minutes less ten seconds
        self.quota.consume(bearer(), 10)
        assert self.refused(bearer("another"), 1) == 503
        self.quota.consume(bearer("payer", plan="plus", until=int(time.time()) + 600), 60)
        assert self.read(f"voice_totals/{self.day}")["ms"] == 25_260_000

    @pytest.mark.parametrize("plan", ["plus", "pro"])
    def test_plans(self, plan):
        soon, limit, free = int(time.time()) + 600, plans.LIMITS[plan], plans.LIMITS["free"]
        busy = (plans.DAILY["requests"], plans.DAILY["seconds"] * 1000)
        self.spent((free["requests"], free["seconds"] * 1000), busy)
        for claims in ({}, {"plan": plan}, {"plan": plan, "until": 1}, {"plan": "gold", "until": soon}):
            assert self.refused(bearer(**claims)) == 429
        self.quota.consume(bearer(plan=plan, until=soon), 1)
        for month in ((limit["requests"], 0), (1, limit["seconds"] * 1000)):
            self.spent(month, busy)
            assert self.refused(bearer(plan=plan, until=soon)) == 429

    def test_who(self):
        assert self.refused(bearer(email_verified=False)) == 503  # auth.py answers 403 before this point
        assert self.refused(bearer(firebase={"sign_in_provider": "anonymous"})) == 503
        assert self.read(f"voice_totals/{self.day}") == 404
        assert self.refused(bearer(), 121) == 503

    def test_a_user_cannot_cheat_directly(self):
        self.quota.consume(bearer(), 5)
        me, other = f"voice_usage/user123/days/{self.day}", f"voice_usage/other/days/{self.day}"
        assert self.put(me, bearer(), requests=0, ms=0) == 403
        assert self.put(me, bearer(), requests=2, ms=5000) == 403  # without the total
        assert self.put(f"voice_totals/{self.day}", bearer(), requests=2, ms=5000) == 403  # without their own
        assert self.put(other, bearer(), requests=1, ms=0) == 403
        month = f"voice_usage/user123/months/{self.month}"
        assert self.put(month, bearer(), requests=0, ms=0) == self.put(month, bearer(), requests=2, ms=5000) == 403
        assert self.put(f"voice_usage/user123/months/{self.month + 1}", bearer(), requests=1, ms=0) == 403
        assert self.read(month, bearer("other")) == 403 and self.read(month, bearer()) == {"requests": 1, "ms": 5000}
        assert self.put(f"voice_usage/user123/days/{self.day - 1}", bearer(), requests=1, ms=0) == 403
        assert self.http.delete(f"/v1/{DOCS}/{me}", headers={"Authorization": bearer()}).status_code == 403
        assert self.read(me, bearer("other")) == 403 and self.read(f"voice_totals/{self.day}", bearer()) == 403
        assert self.read(me, bearer()) == {"requests": 1, "ms": 5000}

    def test_simultaneous_requests_are_all_counted(self):
        from concurrent.futures import ThreadPoolExecutor
        with ThreadPoolExecutor(8) as pool:
            list(pool.map(lambda i: self.quota.consume(bearer(f"u{i % 4}"), 1), range(24)))
        assert self.read(f"voice_totals/{self.day}") == {"requests": 24, "ms": 24000}

    def test_people_are_counted_once_a_day(self):
        path, me = f"voice_people/{self.day}", bearer()
        head = {"Authorization": me}
        assert self.put(path, me, n=1) == 403  # nobody who has not used it
        for who, people in ((me, 1), (me, 1), (bearer("other"), 2)):
            self.quota.consume(who, 1)
            for _ in range(100):  # it is counted in the background
                if self.read(path) == {"n": people}:
                    break
                time.sleep(0.05)
            assert self.read(path) == {"n": people}
        assert self.put(path, me, n=3) == 403 and self.put(path, bearer("other"), n=9) == 403
        assert self.http.get(f"/v1/{DOCS}/{path}", headers=head).status_code == 403

    def test_only_an_admin_sees_the_amounts(self):
        self.quota.consume(bearer(), 5)
        self.put(f"site_stats/{self.day}", n=1, page_home=1)
        self.put(f"voice_people/{self.day}", n=1)
        boss = bearer("boss", admin=True)
        for kind in ("voice_totals", "voice_people", "site_stats"):
            assert self.read(f"{kind}/{self.day}", boss) != 403
            for who in (bearer(), bearer("boss", admin="true"), bearer("boss", admin=True, email_verified=False), bearer("c", counter=True), None):
                assert self.read(f"{kind}/{self.day}", who) == 403
            assert self.put(f"{kind}/{self.day}", boss, n=2) == 403  # reads, never writes
        assert self.read(f"voice_usage/user123/days/{self.day}", boss) == 403 and self.read("voice_words/user123", boss) == 403

    def test_the_site_counts_with_an_account_that_can_do_nothing_else(self):
        day, site = f"site_stats/{self.day}", bearer("counter", counter=True, email_verified=False)
        assert self.put(day, site, n=1, page_home=2, visits=1) == 200 and self.put(day, site, n=2, page_home=3, visits=1) == 200
        assert self.put(day, site, n=2) == self.put(day, site, n=4) == self.put(f"site_stats/{self.day - 1}", site, n=1) == 403
        for who in (bearer(), bearer("boss", admin=True)):
            assert self.put(day, who, n=3) == 403
        assert self.http.patch(f"/v1/{DOCS}/{day}", json={"fields": {"n": {"integerValue": "3"}}}).status_code == 403
        assert self.put(day, n=5000) == 200 and self.put(day, site, n=5001) == 403  # speech needs the database too
        assert self.put(f"voice_totals/{self.day}", site, requests=1, ms=0) == 403 and self.refused(site) == 503

    def test_what_was_refused_is_written_by_the_api_and_read_by_an_admin(self):
        day, api = f"voice_guard/{self.day}", bearer("zev-guard", firebase={"sign_in_provider": "custom"}, guard=True, email_verified=False)
        adds = [{"fieldPath": k, "increment": {"integerValue": "2"}} for k in ("token", "h12", "from_MN")]
        for n in (2, 4):
            r = self.http.post(f"/v1/{DOCS}:commit", headers={"Authorization": api}, json={"writes": [
                {"update": {"name": f"{DOCS}/{day}", "fields": {}}, "updateMask": {"fieldPaths": []}, "updateTransforms": adds}]})
            assert r.status_code == 200 and r.json()["writeResults"][0]["transformResults"] == [{"integerValue": str(n)}] * 3, "app/alarm.py goes by these"
        assert self.read(day, ADMIN) == {"token": 4, "h12": 4, "from_MN": 4}
        for who in (bearer(), bearer("zev-guard"), bearer("zev-guard", guard=True), bearer("other", firebase={"sign_in_provider": "custom"}, guard=True), ADMIN):
            assert self.put(day, who, token=0) == 403
        assert self.read(day, api) == self.read(day, bearer()) == self.read(day, None) == 403
        assert self.put("voice_guard/other", api, token=1) == self.put("voice_settings/limits", api, requests=1) == self.put(f"voice_totals/{self.day}", api, requests=1, ms=0) == 403

    def test_what_an_assistant_wrote_is_for_the_server_and_deleted_by_its_owner(self, monkeypatch):
        monkeypatch.setattr(mcp, "FIRESTORE", f"http://{HOST}/v1/")
        inbox = mcp.Inbox(PROJECT, {"client_email": "x", "private_key": "y"}, "key")
        inbox.token, inbox.expires = bearer("zev-mcp", firebase={"sign_in_provider": "custom"}, mcp=True, email_verified=False)[7:], time.time() + 600
        url = inbox.link("user123")
        token = url.rsplit("/", 1)[1]
        assert inbox.whose(token) == "user123" and inbox.put("user123", "Би сурагч") and inbox.waiting("user123")["text"] == "Би сурагч"
        assert inbox.whose("user123-" + "a" * 32) is None and not inbox.put("nobody", "x")
        for who in (bearer(), bearer("user123"), ADMIN, bearer("zev-mcp", mcp=True), bearer("zev-mcp", firebase={"sign_in_provider": "custom"}), bearer("other", firebase={"sign_in_provider": "custom"}, mcp=True)):
            assert self.read("voice_about/user123", who) == 403 and self.put("voice_about/user123", who, link="a" * 64, text="", at=0) == 403
        inbox.clear("user123")
        assert inbox.waiting("user123") == {"linked": True, "text": None, "at": None} and inbox.whose(token) == "user123"
        gone = lambda who: self.http.delete(f"/v1/{DOCS}/voice_about/user123", headers={"Authorization": who}).status_code
        assert gone(bearer("other")) == 403 and gone(bearer("user123")) == 200 and inbox.whose(token) is None
        inbox.drop("user123")
        assert self.put("voice_totals/1", "Bearer " + inbox.token, requests=1, ms=0) == 403

    def test_releases(self):
        past, future = {"timestampValue": "2026-01-01T00:00:00Z"}, {"timestampValue": "2099-01-01T00:00:00Z"}
        good, other = "https://play.google.com/store/apps/details?id=x", "https://example.com/zev.apk"
        for state, when, url, status in (("published", past, good, 200), ("draft", past, good, 403), ("published", future, good, 403), ("published", past, other, 403)):
            self.put("app_releases/android", state=state, published_at=when, version="1.0", url=url)
            assert self.http.get(f"/v1/{DOCS}/app_releases/android").status_code == status
        assert self.http.get(f"/v1/{DOCS}/app_releases/ios").status_code == 404
        assert self.http.get(f"/v1/{DOCS}/app_releases/windows").status_code == 403
        assert self.put("app_releases/android", bearer(), state="published") == 403
        assert self.read("anything/else", bearer()) == 403
