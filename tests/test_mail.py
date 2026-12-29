"""Our own two emails. Google and Gmail are stood in for: nothing is sent from here."""

import json
import smtplib
import time
from urllib.parse import parse_qs

import httpx
import jwt
import pytest
from cryptography.hazmat.primitives import serialization
from fastapi.testclient import TestClient

from app.auth import FirebaseAuth
from app.config import Settings
from app.errors import ApiError
from app.google import TOKEN
from app.mail import PAGE, Allowance, OwnMail, server
from app.main import create_app
from tests.test_firebase import BASE, KEY, PROJECT, claims

PEM = KEY.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()).decode()
ACCOUNT = json.dumps({"project_id": PROJECT, "client_email": "mail@demo.iam.gserviceaccount.com", "private_key": PEM})
MAIL = {"ZEV_MAIL_USER": "zev@example.com", "ZEV_MAIL_PASSWORD": "app-password", "ZEV_MAIL_GOOGLE_ACCOUNT": ACCOUNT}


class Outbox(OwnMail):
    LEAST = 0.0

    def __init__(self, refuse=False, says="", broken=None):
        self.asked, self.sent, self.broken, self.people = [], [], broken, []

        def google(request: httpx.Request) -> httpx.Response:
            self.asked.append(request)
            if str(request.url) == TOKEN:
                claims = jwt.decode(parse_qs(request.content.decode())["assertion"][0], KEY.public_key(), algorithms=["RS256"], audience=TOKEN)
                assert claims["scope"].endswith("/identitytoolkit")
                return httpx.Response(200, json={"access_token": "google-token", "expires_in": 3600})
            assert request.headers["authorization"] == "Bearer google-token" and PROJECT in str(request.url)
            if str(request.url).endswith("accounts:query"):
                return httpx.Response(200, json={"userInfo": self.people})
            if says:
                return httpx.Response(400, json={"error": {"message": says}})
            return httpx.Response(400 if refuse else 200, json={"oobLink": "https://demo.firebaseapp.com/__/auth/action?mode=verifyEmail&oobCode=a%2Bb&apiKey=x"})

        super().__init__(PROJECT, ACCOUNT, "zev@example.com", "app-password", client=httpx.Client(transport=httpx.MockTransport(google)))

    def _deliver(self, make):
        if self.broken:
            raise self.broken
        self.sent.append(make())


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
    assert m["To"] == "bat@example.com" and m["From"] == "Zev Voice <zev@example.com>" and m["Date"] and m["Message-ID"].endswith("@example.com>")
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


def test_the_link_is_made_only_after_gmail_lets_us_in(monkeypatch):
    done = []

    class Gmail:
        def __init__(self, host, port, **_): done.append(host)
        def __enter__(self): return self
        def __exit__(self, *_): done.append("bye")
        def login(self, *_): done.append("in")
        def send_message(self, m): done.append(m)

    monkeypatch.setattr(smtplib, "SMTP_SSL", Gmail)
    OwnMail._deliver(Outbox(), lambda: done.append("made") or "letter")
    assert done == ["mail.privateemail.com", "in", "made", "letter", "bye"]


class Quick(Outbox):
    """Resend is stood in for too."""

    def __init__(self, status=200, **over):
        super().__init__(**over)
        self._quick, google, self.posted = "re_test", self._http, []

        def web(request: httpx.Request) -> httpx.Response:
            if request.url.host != "api.resend.com":
                assert "re_test" not in str(request.headers)
                return google.send(request)
            self.posted.append(request)
            return httpx.Response(status, json={"id": "1"})
        self._http = httpx.Client(transport=httpx.MockTransport(web))


def test_the_quick_way_first_and_our_mailbox_when_it_fails(ask, caplog):
    box = Quick()
    assert ask(box)().status_code == 200 and reset(box).status_code == 200 and not box.sent
    first, second = (json.loads(r.content) for r in box.posted)
    assert first["to"] == ["bat@example.com"] and first["from"] == "Zev Voice <zev@example.com>" and "mode=verifyEmail" in first["text"] and "mode=verifyEmail" in first["html"]
    assert "mode=resetPassword" in second["html"] and box.posted[0].headers["authorization"] == "Bearer re_test"
    box = Quick(status=429)
    assert ask(box)().status_code == 200 and len(box.sent) == 1 and "bat@" not in caplog.text
    assert sum("sendOobCode" in str(r.url) for r in box.asked) == 1, "the same link: Google would refuse a second one"
    box = Quick(says="EMAIL_NOT_FOUND")
    assert reset(box).status_code == 200 and not box.posted and not box.sent


def test_send_again_sends_the_same_link_for_a_minute(monkeypatch):
    box = Outbox()
    box.send("a@b.mn"), box.send("A@b.mn")
    assert len(box.sent) == 2 and sum("sendOobCode" in str(r.url) for r in box.asked) == 1
    monkeypatch.setattr(time, "time", lambda now=time.time(): now + 80)
    box.send("a@b.mn")
    assert sum("sendOobCode" in str(r.url) for r in box.asked) == 2


def test_a_password_goes_only_to_the_server_of_its_mailbox():
    assert server("zev.voice@gmail.com") == "smtp.gmail.com" and server("info@zev-voice.xyz") == server("a@gmail.com.evil.mn") == "mail.privateemail.com"


def reset(box, email="bat@example.com", times=1):
    api = TestClient(create_app(Settings.from_env(BASE), auth=FirebaseAuth(PROJECT), mail=box))
    return [api.post("/v1/reset-password", json={"email": email}) for _ in range(times)][-1]


def test_a_new_password_without_signing_in():
    box = Outbox()
    assert reset(box).json()["sent"] is True
    [m] = box.sent
    assert m["To"] == "bat@example.com" and m["Subject"] == "Zev Voice: нууц үгээ солих"
    assert json.loads(box.asked[-1].content) == {"requestType": "PASSWORD_RESET", "email": "bat@example.com", "returnOobLink": True}
    plain, page = (m.get_body((kind,)).get_content() for kind in ("plain", "html"))
    assert PAGE + "?mode=resetPassword&oobCode=a%2Bb" in plain and page.count(PAGE + "?mode=resetPassword&amp;oobCode=a%2Bb") == 3
    assert "%LINK%" not in page and "%EMAIL%" not in page and "баталгаажуул" not in page
    assert reset(Outbox(), times=2).status_code == 429, "not twice in ten seconds"


@pytest.mark.parametrize("says", ["EMAIL_NOT_FOUND", "USER_DISABLED : off"])
def test_nobody_learns_who_has_an_account(says, caplog):
    box, known = Outbox(says=says), reset(Outbox())
    r = reset(box)
    assert (r.status_code, r.json()["sent"], set(r.json())) == (known.status_code, True, set(known.json())) and not box.sent and "bat@" not in caplog.text


def test_as_long_for_an_unknown_address(monkeypatch):
    monkeypatch.setattr(Outbox, "LEAST", 0.3)
    for box in (Outbox(), Outbox(says="EMAIL_NOT_FOUND")):
        start = time.monotonic()
        assert reset(box).status_code == 200 and time.monotonic() - start >= 0.3


@pytest.mark.parametrize("broken", [OSError("bat@example.com refused"), smtplib.SMTPAuthenticationError(535, b"bat@example.com")])
def test_firebase_writes_when_gmail_does_not(ask, caplog, broken):
    box = Outbox(broken=broken)
    assert reset(box).status_code == 200 and "bat@" not in caplog.text
    assert [json.loads(r.content) for r in box.asked[1:]] == [{"requestType": "PASSWORD_RESET", "email": "bat@example.com"}], "no link of ours before it: Google would refuse this one"
    assert reset(Outbox(broken=broken, says="EMAIL_NOT_FOUND")).status_code == 200, "nobody learns it here either"
    box = Outbox(broken=broken)
    assert ask(box)().status_code == 503 and not box.asked, "the app asks Firebase, and no link stands in its way"
    assert [reset(x).status_code for x in (Outbox(says="QUOTA_EXCEEDED"), None)] == [503, 503], "then the app asks Firebase"


@pytest.mark.parametrize("email", ["", "bat", "a@b.mn\r\nBcc: c@d.mn", "a@b.mn\n", "a@b.mn,c@d.mn", "a <a@b.mn>", "a@" + "b" * 260])
def test_only_one_plain_address(email):
    box = Outbox()
    assert reset(box, email).status_code == 422 and not box.asked


def test_an_allowance_a_day(monkeypatch):
    few = Allowance(each=2, all_=3)
    assert [few.take(x) for x in ("a@b.mn", "A@b.mn", "a@b.mn", "c@b.mn", "d@b.mn")] == [True, True, False, True, False]
    monkeypatch.setattr(time, "time", lambda now=time.time(): now + 86400)
    assert few.take("a@b.mn")


@pytest.fixture
def chief(monkeypatch):
    auth = FirebaseAuth(PROJECT)
    monkeypatch.setattr(auth, "_jwks", type("Keys", (), {"get_signing_key_from_jwt": lambda self, token: KEY.public_key()})())

    def go(mail, **over):
        who = {"email": "chief@example.com", "email_verified": True, "admin": True} | over
        api = TestClient(create_app(Settings.from_env(BASE), auth=auth, mail=mail))
        api.headers["Authorization"] = "Bearer " + jwt.encode(claims(**who), KEY, algorithm="RS256")
        return api
    return go


NOTICE = {"subject": "Zev Voice <нээгдлээ>", "text": "Сайн уу?\nОдоо татаарай.", "language": "mn"}


def test_an_admin_sees_the_email_first(chief):
    box = Outbox()
    r = chief(box).post("/v1/waitlist", json=NOTICE | {"test": True})
    assert (r.status_code, r.json()["sent"], r.json()["left"]) == (200, 1, None) and r.json()["wait"] == 0
    [m] = box.sent
    plain, page = (m.get_body((kind,)).get_content() for kind in ("plain", "html"))
    assert m["To"] == "chief@example.com" and m["Subject"] == NOTICE["subject"] and "Сайн уу?\nОдоо татаарай." in plain
    assert "&lt;нээгдлээ&gt;" in page and "Сайн уу?<br>Одоо татаарай." in page and "%" not in page.replace("100%", "") and "нэг удаа" in page
    assert m["List-Unsubscribe"] is None and "leave" not in page
    chief(box).post("/v1/waitlist", json=NOTICE | {"test": True, "to": "testers"})
    page = box.sent[1].get_body(("html",)).get_content()
    assert box.sent[1]["List-Unsubscribe"] == f"<https://zev-voice.xyz/test?leave={'0' * 64}>" and "Тестлэгчээс гарах" in page and "нэг удаа" not in page
    for broken, status, code in ((OSError(), 503, "mail_unavailable"), (smtplib.SMTPAuthenticationError(535, b"no"), 502, "mail_sign_in")):
        r = chief(Outbox(broken=broken)).post("/v1/waitlist", json=NOTICE | {"test": True})
        assert (r.status_code, r.json()["error"]["code"]) == (status, code)
    assert chief(box).post("/v1/waitlist", json=NOTICE | {"subject": "a\r\nBcc: x@y.mn"}).status_code == 422


@pytest.mark.parametrize("over", [{"admin": False}, {"admin": "true"}, {"email_verified": False}])
def test_only_an_admin(chief, over):
    box = Outbox()
    assert [chief(box, **over).get("/v1/people").status_code, chief(box, **over).post("/v1/waitlist", json=NOTICE | {"test": True}).status_code] == [403, 403]
    assert not box.asked and not box.sent and chief(None).get("/v1/people").status_code == 503


def test_everybody_who_has_an_account(chief):
    box = Outbox()
    soon = int(time.time()) + 86_400
    box.people = [{"localId": "b", "email": "b@b.mn", "createdAt": "1798417430250", "lastLoginAt": "1798417751222", "customAttributes": json.dumps({"plan": "plus", "until": soon, "paid": [7]})},
                  {"localId": "a", "email": "a@b.mn", "emailVerified": True, "createdAt": "1798127643646"},
                  {"localId": "c", "email": "c@b.mn", "customAttributes": json.dumps({"plan": "pro", "until": 5, "paid": [1]})}, {"localId": "d", "email": "d@b.mn", "customAttributes": "{"},
                  {"localId": "x", "email": "site-counter@zev-voice.firebaseapp.com"}, {"localId": "y", "email": "w@example.invalid"}, {"localId": "z"}]
    r = chief(box).get("/v1/people").json()
    assert (r["all"], r["confirmed"]) == (4, 1)
    assert r["plans"] == [{"uid": "b", "email": "b@b.mn", "plan": "plus", "until": soon, "paid": 1}], "one who has just paid, before the first use; not one whose month is over"
    assert r["people"][:2] == [{"uid": "b", "email": "b@b.mn", "confirmed": False, "since": 1798417430, "last": 1798417751}, {"uid": "a", "email": "a@b.mn", "confirmed": True, "since": 1798127643, "last": 0}]


def test_confirmations_have_a_day_of_their_own():
    box = Outbox()
    for _ in range(5):
        box.send("a@b.mn")
    with pytest.raises(ApiError):
        box.send("A@b.mn")  # a stranger's inbox is not filled
    box.reset("a@b.mn")
    for i in range(195):
        box.send(f"p{i}@b.mn")
    with pytest.raises(ApiError):
        box.send("new@b.mn")
