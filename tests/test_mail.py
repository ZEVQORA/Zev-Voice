"""Our own confirmation email. Google and Gmail are stood in for: nothing is sent from here."""

import json
import time
from urllib.parse import parse_qs

import httpx
import jwt
import pytest
from cryptography.hazmat.primitives import serialization
from fastapi.testclient import TestClient

from app.auth import FirebaseAuth
from app.config import Settings
from app.google import TOKEN
from app.mail import PAGE, ConfirmationMail
from app.main import create_app
from tests.test_firebase import BASE, KEY, PROJECT, claims

PEM = KEY.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()).decode()
ACCOUNT = json.dumps({"project_id": PROJECT, "client_email": "mail@demo.iam.gserviceaccount.com", "private_key": PEM})
MAIL = {"ZEV_MAIL_USER": "zev@example.com", "ZEV_MAIL_PASSWORD": "app-password", "ZEV_MAIL_GOOGLE_ACCOUNT": ACCOUNT}


class Outbox(ConfirmationMail):
    def __init__(self, refuse=False):
        self.asked, self.sent = [], []

        def google(request: httpx.Request) -> httpx.Response:
            self.asked.append(request)
            if str(request.url) == TOKEN:
                claims = jwt.decode(parse_qs(request.content.decode())["assertion"][0], KEY.public_key(), algorithms=["RS256"], audience=TOKEN)
                assert claims["scope"].endswith("/identitytoolkit")
                return httpx.Response(200, json={"access_token": "google-token", "expires_in": 3600})
            assert request.headers["authorization"] == "Bearer google-token" and PROJECT in str(request.url)
            return httpx.Response(400 if refuse else 200, json={"oobLink": "https://demo.firebaseapp.com/__/auth/action?mode=verifyEmail&oobCode=a%2Bb&apiKey=x"})

        super().__init__(PROJECT, ACCOUNT, "zev@example.com", "app-password", client=httpx.Client(transport=httpx.MockTransport(google)))

    def _deliver(self, m):
        self.sent.append(m)


@pytest.fixture
def ask(monkeypatch):
    auth = FirebaseAuth(PROJECT)
    monkeypatch.setattr(auth, "_jwks", type("Keys", (), {"get_signing_key_from_jwt": lambda self, token: KEY.public_key()})())

    def go(mail, **over):
        who = {"email": "bat@example.com", "email_verified": False} | over
        api = TestClient(create_app(Settings.from_env(BASE), auth=auth, mail=mail))
        return lambda: api.post("/v1/confirm-email", headers={"Authorization": "Bearer " + jwt.encode(claims(**who), KEY, algorithm="RS256")})
    return go


def test_it_goes_to_the_users_own_address_with_our_page_behind_the_button(ask):
    box = Outbox()
    post = ask(box)
    assert post().json()["sent"] is True
    [m] = box.sent
    assert m["To"] == "bat@example.com" and m["From"] == "Zev Voice <zev@example.com>"
    plain, page = (m.get_body((kind,)).get_content() for kind in ("plain", "html"))
    assert PAGE + "?mode=verifyEmail&oobCode=a%2Bb" in plain
    assert page.count(PAGE + "?mode=verifyEmail&amp;oobCode=a%2Bb") == 3 and "bat@example.com" in page and "%LINK%" not in page and "%EMAIL%" not in page
    assert post().status_code == 429 and len(box.sent) == 1, "not twice in ten seconds"


@pytest.mark.parametrize("over", [{"email_verified": True}, {"email": None}, {"email": "a@b.mn\r\nBcc: c@d.mn"}, {"email": "a@b.mn,c@d.mn"},
                                  {"firebase": {"sign_in_provider": "anonymous"}}, {"firebase": None}])
def test_nobody_else(ask, over):
    box = Outbox()
    assert ask(box, **over)().status_code == 403 and not box.sent and not box.asked


def test_when_it_cannot_be_sent_the_app_is_told_and_no_address_is_logged(ask, caplog):
    r = ask(Outbox(refuse=True))()
    assert r.status_code == 503 and r.json()["error"]["code"] == "mail_unavailable" and "bat@" not in caplog.text + r.text
    assert ask(None)().json()["error"]["code"] == "mail_unavailable"
    assert TestClient(create_app(Settings.from_env(BASE), auth=None, mail=Outbox())).post("/v1/confirm-email").status_code == 401


def test_the_google_token_is_used_again():
    box = Outbox()
    box.link("a@b.mn"), box.link("a@b.mn")
    assert [str(r.url) == TOKEN for r in box.asked] == [True, False, False]
    box._until = time.time()
    box.link("a@b.mn")
    assert str(box.asked[3].url) == TOKEN


@pytest.mark.parametrize("bad", [{"ZEV_MAIL_PASSWORD": ""}, {"ZEV_MAIL_USER": ""}, {"ZEV_MAIL_GOOGLE_ACCOUNT": "{}"}, {"ZEV_MAIL_GOOGLE_ACCOUNT": "no"},
                                 {"ZEV_MAIL_GOOGLE_ACCOUNT": "[]"}, {"ZEV_MAIL_GOOGLE_ACCOUNT": ACCOUNT.replace(PROJECT, "another-project")}])
def test_a_wrong_setting_only_turns_it_off(bad, caplog):
    ok = Settings.from_env(BASE | MAIL | {"ZEV_MAIL_PASSWORD": "abcd efgh ijkl mnop"})
    assert (ok.mail_user, ok.mail_password) == ("zev@example.com", "abcdefghijklmnop") and "efgh" not in repr(ok) and "PRIVATE" not in repr(ok)
    off = Settings.from_env(BASE | MAIL | bad)
    assert off.mail_user is None and off.mail_password is None and "confirmation_mail_off" in caplog.text and "app-password" not in caplog.text
    assert TestClient(create_app(off)).get("/readyz").json()["confirmation_email"] == "firebase"
    assert TestClient(create_app(ok)).get("/readyz").json()["confirmation_email"] == "own"
