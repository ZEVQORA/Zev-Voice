"""What was refused is counted by kind, hour and country. Google is stood in for; the rules themselves run in test_firebase.py."""

import json
from collections import Counter

import httpx
import jwt
import pytest
from fastapi.testclient import TestClient

from app import errors
from app.config import Settings
from app.alarm import passed
from app.guard import KINDS, MOST, Guard, kind
from app.main import create_app
from tests.test_firebase import KEY, PROJECT
from tests.test_mail import ACCOUNT, Outbox

NOON = 1_800_000_000 // 86400 * 86400 + 4 * 3600  # twelve o'clock in Ulaanbaatar


class Google:
    def __init__(self):
        self.commits, self.status, self.day = [], 200, Counter()

    def __call__(self, request):
        body = json.loads(request.content)
        if "signInWithCustomToken" in str(request.url):
            payload = jwt.decode(body["token"], KEY.public_key(), algorithms=["RS256"], options={"verify_aud": False})
            assert payload["uid"] == "zev-guard" and payload["claims"] == {"guard": True}
            return httpx.Response(200, json={"idToken": "guard-only", "expiresIn": "3600"})
        assert request.headers["authorization"] == "Bearer guard-only"
        self.commits.append({t["fieldPath"]: int(t["increment"]["integerValue"]) for w in body["writes"] for t in w["updateTransforms"]})
        self.day.update(self.commits[-1])
        return httpx.Response(self.status, json={"writeResults": [{"transformResults": [{"integerValue": str(self.day[k])} for k in self.commits[-1]]}]})


@pytest.fixture
def google():
    return Google()


@pytest.fixture
def guard(google):
    return Guard(PROJECT, json.loads(ACCOUNT), "key", httpx.Client(transport=httpx.MockTransport(google)))


@pytest.mark.parametrize("answer, path, what", [
    ((401, errors.UNAUTHORIZED, "Invalid bearer token"), "/v1/text", "token"),
    ((401, errors.UNAUTHORIZED, "Token expired"), "/v1/text", "expired"),
    ((401, errors.UNAUTHORIZED, "Missing bearer token"), "/v1/text", None),
    ((401, errors.UNAUTHORIZED, "Unknown sender"), "/v1/byl", "pay"),
    ((403, errors.FORBIDDEN, "Only for an admin"), "/v1/people", "role"),
    ((403, errors.FORBIDDEN, "A confirmed email is required"), "/v1/text", None),
    ((429, errors.RATE_LIMITED, "Too many requests"), "/v1/text", "limit"),
    ((429, errors.QUOTA_EXCEEDED, "Usage limit reached"), "/v1/text", None),
    ((404, errors.CODE_UNKNOWN, "No such code, or it has ended"), "/v1/code", "code"),
    ((404, errors.NOT_FOUND, "No such payment"), "/v1/checkout/5", None),
    ((404, errors.NOT_FOUND, "Not found"), "/.env", "scan"),
    ((404, errors.NOT_FOUND, "Not found"), "/favicon.ico", None),
    ((422, errors.INVALID_REQUEST, "Invalid fields: text"), "/v1/text", "odd"),
    ((400, errors.AUDIO_EMPTY, "No audio"), "/v1/transcribe", None),
    ((503, errors.BUSY, "Busy"), "/v1/text", "down"),
    ((504, errors.TIMEOUT, "Speech provider timed out"), "/v1/transcribe", "down"),
    ((503, errors.ENGINE_NOT_READY, "The ordinary way this time"), "/v1/live", None),
    ((503, errors.MAIL_UNAVAILABLE, "No mail"), "/v1/confirm-email", None),
    ((500, "", ""), "/v1/text", "crash"),
])
def test_kinds(answer, path, what):
    assert kind(*answer, path) == what and (what is None or what in KINDS)


def test_a_minute_goes_together_and_nothing_says_who(guard, google):
    for i in range(50):
        guard.note("token", "MN" if i % 2 else "ru; drop", NOON)
    guard.note("expired", "MN", NOON)
    guard.note("down", "MN", NOON)
    assert guard.due(NOON) and not guard.due(NOON)
    guard.send()
    assert google.commits == [{"token": 50, "h12": 50, "from_MN": 25, "from_XX": 25, "expired": 1, "down": 1}]  # these two are no attack
    assert not guard.due(NOON + 999)  # nothing new


def test_a_long_attack_does_not_use_up_the_database(guard, google):
    for second in range(NOON, NOON + 12 * 3600):
        guard.note("scan", "", second)
        if guard.due(second):
            guard.send()
    assert len(google.commits) <= 12 * 3600 / MOST + 6 and sum(c["scan"] for c in google.commits) > 12 * 3600 - MOST - 1


def test_a_database_that_says_no_never_reaches_the_person(guard, google):
    google.status = 403
    api = TestClient(create_app(Settings(env="development", engine="mock"), guard=guard))
    assert api.get("/.env", headers={"x-vercel-ip-country": "NL"}).status_code == 404 and api.get("/wp-login.php").status_code == 404
    assert api.get("/healthz").status_code == 200
    assert google.commits == [{"scan": 1, next(k for k in google.commits[0] if k[0] == "h"): 1, "from_NL": 1}]  # asked once, then left alone


def test_a_crash_is_counted(guard, google):
    app = create_app(Settings(env="development", engine="mock"), guard=guard)

    @app.get("/broken")
    def broken():
        raise RuntimeError("x")

    api = TestClient(app, raise_server_exceptions=False)
    assert api.get("/broken").status_code == 500 and google.commits[0]["crash"] == 1


def test_a_level_is_told_once_and_by_one_server():
    assert passed({"crash": 1}, {"crash": 1})[0][0] == "Серверт алдаа гарлаа" and not passed({"crash": 1}, {"crash": 2})
    assert not passed({"down": 4}, {"down": 4}) and passed({"down": 3}, {"down": 7})[0][1].startswith("Өнөөдөр 7 удаа")
    assert not passed({"h00": 346, "scan": 364, "from_US": 9_000}, {"h00": 346, "scan": 364, "from_US": 9_000}), "robots of an ordinary day"
    assert "1'200 хүсэлт" in passed({"h09": 300}, {"h09": 1_200})[0][1]


def test_admins_hear_about_it_at_once_and_nobody_else(google):
    box = Outbox()
    box.people = [{"localId": "a", "email": "chief@example.com", "emailVerified": True, "customAttributes": json.dumps({"admin": True, "plan": "pro"})},
                  {"localId": "b", "email": "unproved@example.com", "customAttributes": json.dumps({"admin": True})},
                  {"localId": "c", "email": "bat@example.com", "emailVerified": True}, {"localId": "d", "email": "x@example.com", "emailVerified": True, "customAttributes": json.dumps({"admin": "true"})}]
    guard = Guard(PROJECT, json.loads(ACCOUNT), "key", httpx.Client(transport=httpx.MockTransport(google)), tell=box.alarm)
    guard.note("crash", "MN", NOON)
    for _ in range(6):
        guard.note("down", "MN", NOON)
    guard.send()
    [m] = box.sent
    page = m.get_body(("html",)).get_content()
    assert (m["To"], m["Subject"]) == ("chief@example.com", "Zev Voice: Серверт алдаа гарлаа, бас 1") and "https://zev-voice.xyz/admin" in page and "Өнөөдөр 6 удаа" in page
    assert "%" not in page.replace("100%", "") and "нэг удаа явууллаа" not in page and "download" not in page and "welcome.jpg" not in page
    guard.note("crash", "MN", NOON)
    guard.send()
    assert len(box.sent) == 1


def test_a_mailbox_that_says_no_never_reaches_the_person(google, caplog):
    box = Outbox(broken=OSError("chief@example.com"))
    box.people = [{"localId": "a", "email": "chief@example.com", "emailVerified": True, "customAttributes": json.dumps({"admin": True})}]
    guard = Guard(PROJECT, json.loads(ACCOUNT), "key", httpx.Client(transport=httpx.MockTransport(google)), tell=box.alarm)
    guard.note("crash", "MN", NOON)
    guard.send()
    assert "alarm_unsent type=OSError" in caplog.text and "chief@" not in caplog.text
