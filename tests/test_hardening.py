"""Fail-closed behaviour with auth enabled, and the CORS allowlist (offline, test keys only)."""

import asyncio

import httpx
import jwt
import pytest
from fastapi.testclient import TestClient

from app.config import ConfigError, Settings
from app.main import create_app
from tests.conftest import FakeRecognizer, asr_settings, make_wav, unavailable_stages
from tests.test_auth import SECRET, URL, token


def _app(rec=None, quota=None, **kw):
    p, t = unavailable_stages()
    settings = asr_settings(auth_mode="supabase", supabase_url=URL, supabase_jwt_secret=SECRET, **kw)
    return create_app(settings, recognizer=rec or FakeRecognizer("сайн уу"), polisher=p, translator=t, quota=quota)


def _hdr(tok=None):
    return {"Authorization": "Bearer " + tok} if tok else {}


def _files(audio=None):
    return {"audio": ("a.wav", make_wav(0.5) if audio is None else audio, "audio/wav")}


def _err(r, status, code):
    assert r.status_code == status, r.text
    body = r.json()
    assert set(body) == {"request_id", "error"} and body["error"]["code"] == code
    return body


# ---------- auth happens before the body is read ----------

def test_oversized_body_without_token_is_401_not_413():
    rec = FakeRecognizer("x")
    with TestClient(_app(rec, max_upload_bytes=4096)) as c:
        r = c.post("/v1/transcribe", files=_files(b"\0" * 200_000))
        _err(r, 401, "unauthorized")
        assert r.headers["www-authenticate"].startswith("Bearer")
        # Same body with a valid token reaches the size check.
        _err(c.post("/v1/transcribe", files=_files(b"\0" * 200_000), headers=_hdr(token())), 413, "audio_too_large")
    assert rec.calls == 0


@pytest.mark.parametrize("role", [None, "anon", "service_role", "supabase_admin"])
def test_non_user_roles_are_403(role):
    rec = FakeRecognizer("x")
    with TestClient(_app(rec)) as c:
        _err(c.post("/v1/transcribe", files=_files(), headers=_hdr(token(role=role))), 403, "forbidden")
    assert rec.calls == 0


def test_tampered_and_expired_tokens_are_401():
    with TestClient(_app()) as c:
        for tok in (token() + "x", token(exp=1), token(aud="other"), token(iss="https://evil.example/auth/v1")):
            r = c.post("/v1/transcribe", files=_files(), headers=_hdr(tok))
            _err(r, 401, "unauthorized")
            assert "www-authenticate" in r.headers


def test_jwks_down_is_503_never_allowed(monkeypatch):
    from cryptography.hazmat.primitives.asymmetric import ec

    key = ec.generate_private_key(ec.SECP256R1())
    rec = FakeRecognizer("x")
    app = _app(rec)
    # Reach the SupabaseAuth instance captured by the route via its JWKS client class.
    monkeypatch.setattr(jwt.PyJWKClient, "get_signing_key_from_jwt",
                        lambda self, t: (_ for _ in ()).throw(jwt.PyJWKClientConnectionError("down")))
    with TestClient(app) as c:
        _err(c.post("/v1/transcribe", files=_files(), headers=_hdr(token(secret=key, alg="ES256"))),
             503, "auth_unavailable")
    assert rec.calls == 0


def test_unauthenticated_requests_never_take_a_slot():
    rec = FakeRecognizer("x", delay=0.4)
    app = _app(rec, max_concurrency=1)
    good = _hdr(token())

    async def run():
        transport = httpx.ASGITransport(app=app)
        async with httpx.AsyncClient(transport=transport, base_url="http://test") as client:
            first = asyncio.create_task(client.post("/v1/transcribe", files=_files(), headers=good))
            await asyncio.sleep(0.15)
            anon = await client.post("/v1/transcribe", files=_files())
            busy = await client.post("/v1/transcribe", files=_files(), headers=good)
            return await first, anon, busy

    r1, anon, busy = asyncio.run(run())
    assert r1.status_code == 200
    _err(anon, 401, "unauthorized")
    _err(busy, 503, "busy")
    assert busy.headers["retry-after"] == "1"
    assert app.state.service._in_flight == 0


def test_who_is_turned_away_has_used_nothing():
    """Counting takes a moment. A second person who comes meanwhile is told before anything is counted for them."""
    import time

    class Counter:
        spent = 0

        def consume(self, authorization, seconds, zev=None):
            self.spent += 1
            time.sleep(0.2)
    rec, counter = FakeRecognizer("x"), Counter()
    app = _app(rec, max_concurrency=1, quota=counter)

    async def run():
        async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://test") as client:
            say = lambda: client.post("/v1/transcribe", files=_files(), headers=_hdr(token()))  # noqa: E731
            return sorted([r.status_code for r in await asyncio.gather(say(), say())]), await say()
    both, later = asyncio.run(run())
    assert both == [200, 503] and later.status_code == 200 and counter.spent == rec.calls == 2
    assert app.state.service._in_flight == app.state.service._coming == 0


def test_timeout_unchanged_with_auth():
    with TestClient(_app(FakeRecognizer("x", delay=0.5), request_timeout_seconds=0.1)) as c:
        _err(c.post("/v1/transcribe", files=_files(), headers=_hdr(token())), 504, "timeout")
    assert Settings().request_timeout_seconds == 20.0


def test_ip_limit_counts_rejected_tokens():
    # Brute force with bad tokens hits the per-IP limiter (3x per-user limits).
    with TestClient(_app(rate_limit_per_minute=100, rate_limit_burst_10s=1)) as c:
        codes = [c.post("/v1/transcribe", files=_files(), headers=_hdr("bad")).status_code for _ in range(4)]
    assert codes[:3] == [401, 401, 401] and codes[3] == 429


def test_contract_unchanged_with_auth():
    with TestClient(_app()) as c:
        b = c.post("/v1/transcribe", files=_files(), headers=_hdr(token())).json()
    assert set(b) == {"request_id", "raw_text", "final_text", "output_language", "style", "mode",
                      "warnings", "audio", "usage", "processing_ms"}
    assert b["raw_text"] == "сайн уу" and b["final_text"] == "сайн уу" and b["warnings"] == []


# ---------- CORS ----------

ORIGIN = "https://zevvoice.example"


def test_no_cors_headers_by_default():
    with TestClient(_app()) as c:
        r = c.post("/v1/transcribe", files=_files(), headers={**_hdr(token()), "Origin": ORIGIN})
        assert r.status_code == 200 and "access-control-allow-origin" not in r.headers
        pre = c.options("/v1/transcribe", headers={"Origin": ORIGIN, "Access-Control-Request-Method": "POST"})
        assert "access-control-allow-origin" not in pre.headers


def test_cors_only_for_allowlisted_origin():
    with TestClient(_app(cors_origins=(ORIGIN,))) as c:
        pre = c.options("/v1/transcribe", headers={
            "Origin": ORIGIN, "Access-Control-Request-Method": "POST",
            "Access-Control-Request-Headers": "authorization,content-type"})
        assert pre.status_code == 200
        assert pre.headers["access-control-allow-origin"] == ORIGIN
        assert "access-control-allow-credentials" not in pre.headers
        # Error responses carry CORS too, so the browser can read the error code.
        r = c.post("/v1/transcribe", files=_files(), headers={"Origin": ORIGIN})
        _err(r, 401, "unauthorized")
        assert r.headers["access-control-allow-origin"] == ORIGIN
        assert "x-request-id" in r.headers["access-control-expose-headers"].lower()
        other = c.post("/v1/transcribe", files=_files(), headers={**_hdr(token()), "Origin": "https://evil.example"})
        assert "access-control-allow-origin" not in other.headers
        bad_pre = c.options("/v1/transcribe", headers={"Origin": "https://evil.example",
                                                       "Access-Control-Request-Method": "POST"})
        assert bad_pre.status_code == 400


@pytest.mark.parametrize("raw", ["*", "http://zevvoice.example", "https://zevvoice.example/path",
                                 "https://*.example.com", "null"])
def test_cors_config_rejects_wildcards_and_plain_http(raw):
    env = {"ZEV_ENV": "development", "ZEV_ENGINE": "mock", "ZEV_CORS_ORIGINS": raw}
    with pytest.raises(ConfigError):
        Settings.from_env(env)


def test_cors_config_parses_list_and_dev_localhost():
    env = {"ZEV_ENV": "development", "ZEV_ENGINE": "mock",
           "ZEV_CORS_ORIGINS": " https://A.example , http://localhost:5173,https://a.example/ "}
    assert Settings.from_env(env).cors_origins == ("https://a.example", "http://localhost:5173")
    assert Settings.from_env({"ZEV_ENV": "development", "ZEV_ENGINE": "mock"}).cors_origins == ()


# ---------- OpenAPI describes the bearer requirement ----------

def test_openapi_marks_transcribe_as_bearer_only():
    spec = _app().openapi()
    assert spec["components"]["securitySchemes"]["bearerAuth"]["scheme"] == "bearer"
    assert spec["paths"]["/v1/transcribe"]["post"]["security"] == [{"bearerAuth": []}]
    assert "security" not in spec["paths"]["/healthz"]["get"]
    assert {"401", "403", "429"} <= set(spec["paths"]["/v1/transcribe"]["post"]["responses"])


# ---------- closed beta: anonymous sign-in users ----------

def test_regular_signed_in_user_is_accepted():
    rec = FakeRecognizer("сайн уу")
    with TestClient(_app(rec)) as c:
        for tok in (token(is_anonymous=False), token()):  # explicit false, and claim absent
            r = c.post("/v1/transcribe", files=_files(), headers=_hdr(tok))
            assert r.status_code == 200 and r.json()["mode"] == "asr"
    assert rec.calls == 2


@pytest.mark.parametrize("value", [True, "true", 1, "yes"])
def test_anonymous_user_refused_by_default(value):
    rec = FakeRecognizer("x")
    with TestClient(_app(rec)) as c:
        body = _err(c.post("/v1/transcribe", files=_files(), headers=_hdr(token(is_anonymous=value))),
                    403, "forbidden")
    assert "anonymous" in body["error"]["message"].lower()
    assert rec.calls == 0


def test_anonymous_allowed_only_when_explicitly_enabled():
    with TestClient(_app(allow_anonymous_users=True)) as c:
        assert c.post("/v1/transcribe", files=_files(), headers=_hdr(token(is_anonymous=True))).status_code == 200
        # A malformed claim is still refused even when anonymous users are allowed.
        _err(c.post("/v1/transcribe", files=_files(), headers=_hdr(token(is_anonymous="true"))), 403, "forbidden")


def test_allow_anonymous_config():
    base = {"ZEV_ENV": "development", "ZEV_ENGINE": "mock"}
    assert Settings.from_env(base).allow_anonymous_users is False
    assert Settings.from_env({**base, "ZEV_ALLOW_ANONYMOUS_USERS": "true"}).allow_anonymous_users is True
    with pytest.raises(ConfigError):
        Settings.from_env({**base, "ZEV_ALLOW_ANONYMOUS_USERS": "maybe"})
