"""Supabase token verification and rate limiting (offline: no network, test keys only)."""

import time

import jwt
import pytest
from cryptography.hazmat.primitives.asymmetric import ec
from fastapi.testclient import TestClient

from app.auth import SupabaseAuth
from app.errors import ApiError
from app.main import create_app
from app.ratelimit import RateLimiter
from tests.conftest import FakeRecognizer, asr_settings, make_wav, unavailable_stages

URL = "https://example-project.supabase.co"
ISS = URL + "/auth/v1"
SECRET = "test-only-hs256-secret-" + "x" * 20


def token(secret=SECRET, alg="HS256", **over):
    now = int(time.time())
    claims = {"sub": "user-123", "aud": "authenticated", "iss": ISS, "role": "authenticated",
              "iat": now, "exp": now + 600}
    claims.update(over)
    claims = {k: v for k, v in claims.items() if v is not None}
    return jwt.encode(claims, secret, algorithm=alg)


def auth():
    return SupabaseAuth(URL, SECRET, "authenticated")


def code(fn):
    with pytest.raises(ApiError) as e:
        fn()
    return e.value.status_code, e.value.code


def test_valid_hs256():
    p = auth().verify("Bearer " + token())
    assert len(p.subject_hash) == 16 and "user-123" not in p.subject_hash


@pytest.mark.parametrize("header", [None, "", "Basic abc", "Bearer ", "Bearer not.a.jwt"])
def test_missing_or_malformed(header):
    assert code(lambda: auth().verify(header)) == (401, "unauthorized")


@pytest.mark.parametrize("over", [
    {"exp": int(time.time()) - 3600},
    {"aud": "anon"},
    {"iss": "https://evil.supabase.co/auth/v1"},
    {"sub": None},
    {"exp": None},
])
def test_bad_claims(over):
    assert code(lambda: auth().verify("Bearer " + token(**over))) == (401, "unauthorized")


def test_wrong_secret():
    assert code(lambda: auth().verify("Bearer " + token(secret="y" * 40))) == (401, "unauthorized")


def test_service_role_forbidden():
    assert code(lambda: auth().verify("Bearer " + token(role="service_role"))) == (403, "forbidden")


def test_alg_none_rejected():
    t = jwt.encode({"sub": "x", "aud": "authenticated", "iss": ISS, "exp": int(time.time()) + 60},
                   None, algorithm="none")
    assert code(lambda: auth().verify("Bearer " + t)) == (401, "unauthorized")


def test_hs256_rejected_when_only_jwks_configured():
    a = SupabaseAuth(URL, None, "authenticated")
    assert code(lambda: a.verify("Bearer " + token())) == (401, "unauthorized")


def test_es256_via_jwks(monkeypatch):
    key = ec.generate_private_key(ec.SECP256R1())
    a = SupabaseAuth(URL, None, "authenticated")

    class FakeJwks:
        def get_signing_key_from_jwt(self, t):
            return key.public_key()

    monkeypatch.setattr(a, "_jwks", FakeJwks())
    assert a.verify("Bearer " + token(secret=key, alg="ES256")).subject_hash


def test_jwks_unreachable_is_503(monkeypatch):
    key = ec.generate_private_key(ec.SECP256R1())
    a = SupabaseAuth(URL, None, "authenticated")

    class DownJwks:
        def get_signing_key_from_jwt(self, t):
            raise jwt.PyJWKClientConnectionError("down")

    monkeypatch.setattr(a, "_jwks", DownJwks())
    assert code(lambda: a.verify("Bearer " + token(secret=key, alg="ES256"))) == (503, "auth_unavailable")


# ---------- HTTP integration ----------

def _client(**kw):
    p, t = unavailable_stages()
    settings = asr_settings(auth_mode="supabase", supabase_url=URL, supabase_jwt_secret=SECRET, **kw)
    return TestClient(create_app(settings, recognizer=FakeRecognizer("сайн уу"), polisher=p, translator=t))


def post(c, tok=None):
    h = {"Authorization": "Bearer " + tok} if tok else {}
    return c.post("/v1/transcribe", files={"audio": ("a.wav", make_wav(0.5), "audio/wav")}, headers=h)


def test_http_requires_token_and_keeps_contract():
    with _client() as c:
        r = post(c)
        assert r.status_code == 401
        assert r.json()["error"]["code"] == "unauthorized"
        assert r.headers["www-authenticate"].startswith("Bearer")
        r = post(c, token())
        assert r.status_code == 200
        b = r.json()
        assert b["raw_text"] == "сайн уу" and b["mode"] == "asr"
        assert r.headers["cache-control"] == "no-store"
        assert c.get("/healthz").status_code == 200  # health stays public
        assert c.get("/readyz").json()["auth"] == "supabase"


def test_http_rate_limited_per_user():
    with _client(rate_limit_per_minute=3, rate_limit_burst_10s=10) as c:
        t = token()
        assert [post(c, t).status_code for _ in range(3)] == [200, 200, 200]
        r = post(c, t)
        assert r.status_code == 429 and r.json()["error"]["code"] == "rate_limited"
        assert int(r.headers["retry-after"]) >= 1
        assert post(c, token(sub="other-user")).status_code == 200  # separate bucket


def test_token_not_logged(caplog):
    caplog.set_level("DEBUG")
    with _client() as c:
        t = token()
        post(c, t)
        post(c, t + "tampered")
    assert t not in caplog.text and "user-123" not in caplog.text


def test_create_app_refuses_production_without_auth():
    with pytest.raises(RuntimeError):
        create_app(asr_settings())


# ---------- limiter unit ----------

def test_rate_limiter_windows():
    rl = RateLimiter(per_minute=4, burst_per_10s=2)
    rl.check("k", now=0.0)
    rl.check("k", now=1.0)
    with pytest.raises(ApiError):
        rl.check("k", now=2.0)  # burst
    rl.check("k", now=11.0)
    rl.check("k", now=12.0)
    with pytest.raises(ApiError):
        rl.check("k", now=30.0)  # 4 per minute
    rl.check("k", now=61.5)  # window slid
