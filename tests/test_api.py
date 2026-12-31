import asyncio
import logging
import tempfile

import httpx
import pytest
from fastapi.testclient import TestClient

from app.auth import NoAuth
from app.config import Settings
from app.engines.buzz import BuzzAsrRecognizer
from app.engines.mock import MOCK_NATURAL_TEXT_MN, MOCK_RAW_TEXT_MN, MOCK_TEXT_EN
from app.main import create_app as _create_app


def create_app(settings, **kw):
    # Contract tests run without auth; auth itself is covered in test_auth.py.
    kw.setdefault("auth", NoAuth())
    return _create_app(settings, **kw)
from tests.conftest import (FakeRecognizer, asr_settings, dev_mock_settings, make_wav,
                            post_audio, unavailable_stages)


def assert_error(resp, status, code):
    assert resp.status_code == status, resp.text
    body = resp.json()
    assert set(body) == {"request_id", "error"}
    assert body["error"]["code"] == code
    assert isinstance(body["error"]["message"], str)
    assert body["request_id"] == resp.headers["x-request-id"]


# ---------- health / readiness ----------

def test_healthz(mock_client):
    r = mock_client.get("/healthz")
    assert r.status_code == 200 and r.json()["status"] == "ok"
    assert r.headers["x-request-id"]


def test_readyz_mock_ready(mock_client):
    r = mock_client.get("/readyz")
    assert r.status_code == 200
    body = r.json()
    assert body["status"] == "ready" and body["mode"] == "mock"


def test_readyz_asr_without_model_is_503():
    app = create_app(asr_settings(asr_model_path=None))
    with TestClient(app) as c:
        r = c.get("/readyz")
        assert r.status_code == 503
        body = r.json()
        assert body["status"] == "not_ready" and body["mode"] == "asr"
        assert body["components"]["asr"]["ready"] is False


def test_readyz_asr_missing_dir_is_503(tmp_path):
    app = create_app(asr_settings(asr_model_path=str(tmp_path / "nope")))
    with TestClient(app) as c:
        assert c.get("/readyz").status_code == 503


# ---------- production never falls back to mock ----------

def test_asr_mode_without_model_refuses_transcribe(wav_bytes):
    app = create_app(asr_settings())
    with TestClient(app) as c:
        r = post_audio(c, wav_bytes)
        assert_error(r, 503, "engine_not_ready")
        assert "MOCK" not in r.text


def test_buzz_recognizer_not_ready_paths(tmp_path):
    rec = BuzzAsrRecognizer(None)
    rec.load()
    assert not rec.status().ready
    rec = BuzzAsrRecognizer(str(tmp_path))  # dir exists; transformers not installed here
    rec.load()
    assert not rec.status().ready


def test_mock_scenario_rejected_in_asr_mode(wav_bytes):
    p, t = unavailable_stages()
    app = create_app(asr_settings(), recognizer=FakeRecognizer(), polisher=p, translator=t)
    with TestClient(app) as c:
        assert_error(post_audio(c, wav_bytes, mock_scenario="ok"), 400, "invalid_request")


def test_docs_disabled_in_production():
    with TestClient(create_app(asr_settings())) as c:
        assert c.get("/docs").status_code == 404
        assert c.get("/openapi.json").status_code == 404


# ---------- mock contract ----------

def test_mock_raw_mn(mock_client, wav_bytes):
    r = post_audio(mock_client, wav_bytes)
    assert r.status_code == 200, r.text
    b = r.json()
    assert b["mode"] == "mock"
    assert b["raw_text"] == MOCK_RAW_TEXT_MN
    assert b["final_text"] == MOCK_RAW_TEXT_MN
    assert b["output_language"] == "mn" and b["style"] == "raw"
    assert any(w["code"] == "mock_output" for w in b["warnings"])
    assert b["request_id"] == r.headers["x-request-id"]
    assert b["audio"]["duration_seconds"] == pytest.approx(1.0)


def test_mock_natural_mn(mock_client, wav_bytes):
    b = post_audio(mock_client, wav_bytes, style="natural").json()
    assert b["final_text"] == MOCK_NATURAL_TEXT_MN


def test_mock_en(mock_client, wav_bytes):
    b = post_audio(mock_client, wav_bytes, output_language="en", style="natural").json()
    assert b["final_text"] == MOCK_TEXT_EN
    assert b["raw_text"] == MOCK_RAW_TEXT_MN


@pytest.mark.parametrize("scenario,status,code", [
    ("timeout", 504, "timeout"),
    ("busy", 503, "busy"),
    ("not_ready", 503, "engine_not_ready"),
])
def test_mock_error_scenarios(mock_client, wav_bytes, scenario, status, code):
    assert_error(post_audio(mock_client, wav_bytes, mock_scenario=scenario), status, code)


def test_mock_empty_result(mock_client, wav_bytes):
    b = post_audio(mock_client, wav_bytes, mock_scenario="empty_result").json()
    assert b["raw_text"] == "" and b["final_text"] is None
    assert any(w["code"] == "no_speech_recognized" for w in b["warnings"])


def test_mock_stage_unavailable(mock_client, wav_bytes):
    b = post_audio(mock_client, wav_bytes, style="natural", mock_scenario="stage_unavailable").json()
    assert b["raw_text"] == MOCK_RAW_TEXT_MN and b["final_text"] is None
    assert any(w["code"] == "polish_unavailable" for w in b["warnings"])


# ---------- ASR mode with a fake ready recognizer ----------

def _asr_client(rec, **kw):
    p, t = unavailable_stages()
    return TestClient(create_app(asr_settings(**kw), recognizer=rec, polisher=p, translator=t))


def test_asr_raw_mn_final_equals_raw(wav_bytes):
    with _asr_client(FakeRecognizer("сайн уу")) as c:
        b = post_audio(c, wav_bytes).json()
        assert b["mode"] == "asr"
        assert b["raw_text"] == "сайн уу" and b["final_text"] == "сайн уу"
        assert b["warnings"] == []


def test_asr_natural_and_en_unavailable_keep_raw(wav_bytes):
    with _asr_client(FakeRecognizer("сайн уу")) as c:
        b = post_audio(c, wav_bytes, style="natural").json()
        assert b["raw_text"] == "сайн уу" and b["final_text"] is None
        assert [w["code"] for w in b["warnings"]] == ["polish_unavailable"]

        b = post_audio(c, wav_bytes, output_language="en").json()
        assert b["final_text"] is None
        assert [w["code"] for w in b["warnings"]] == ["translation_unavailable"]


@pytest.mark.parametrize("text", ["", "   ", "\n"])
def test_asr_empty_text_is_200_with_warning(wav_bytes, text):
    # A real recognizer can return nothing; that is not an error, and no mock text appears.
    with _asr_client(FakeRecognizer(text)) as c:
        r = post_audio(c, wav_bytes)
        assert r.status_code == 200
        b = r.json()
        assert b["mode"] == "asr" and b["raw_text"] == "" and b["final_text"] is None
        assert [w["code"] for w in b["warnings"]] == ["no_speech_recognized"]
        assert "MOCK" not in r.text


def test_asr_not_ready_recognizer_is_503(wav_bytes):
    with _asr_client(FakeRecognizer("x", ready=False)) as c:
        assert_error(post_audio(c, wav_bytes), 503, "engine_not_ready")
        assert c.get("/readyz").status_code == 503


def test_asr_invalid_wav_never_reaches_recognizer():
    rec = FakeRecognizer("should not run")
    with _asr_client(rec) as c:
        assert_error(post_audio(c, b"RIFF\x00\x00\x00\x00WAVEjunk"), 415, "unsupported_audio_format")
        assert_error(post_audio(c, make_wav(0.5, sample_width=1)), 415, "unsupported_audio_format")
    assert rec.calls == 0


def test_asr_recognizer_exception_is_engine_error(wav_bytes):
    with _asr_client(FakeRecognizer(raises=RuntimeError("secret detail"))) as c:
        r = post_audio(c, wav_bytes)
        assert_error(r, 500, "engine_error")
        assert "secret detail" not in r.text


def test_timeout(wav_bytes):
    rec = FakeRecognizer(delay=0.6)
    with _asr_client(rec, request_timeout_seconds=0.1) as c:
        assert_error(post_audio(c, wav_bytes), 504, "timeout")


def test_busy_and_slot_released_after_slow_work(wav_bytes):
    rec = FakeRecognizer(delay=0.4)
    p, t = unavailable_stages()
    app = create_app(asr_settings(max_concurrency=1), recognizer=rec, polisher=p, translator=t)

    async def run():
        transport = httpx.ASGITransport(app=app)
        async with httpx.AsyncClient(transport=transport, base_url="http://test") as client:
            files = {"audio": ("a.wav", wav_bytes, "audio/wav")}
            first = asyncio.create_task(client.post("/v1/transcribe", files=files))
            await asyncio.sleep(0.1)
            second = await client.post("/v1/transcribe", files=files)
            r1 = await first
            third = await client.post("/v1/transcribe", files=files)
            return r1, second, third

    r1, r2, r3 = asyncio.run(run())
    assert r1.status_code == 200
    assert_error(r2, 503, "busy")
    assert r2.headers["retry-after"] == "1"
    assert r3.status_code == 200
    assert app.state.service._in_flight == 0


# ---------- input validation ----------

def test_missing_audio(mock_client):
    assert_error(post_audio(mock_client, None, style="raw"), 400, "audio_missing")


def test_not_multipart(mock_client):
    r = mock_client.post("/v1/transcribe", json={"audio": "x"})
    assert_error(r, 415, "invalid_request")


def test_unknown_field(mock_client, wav_bytes):
    assert_error(post_audio(mock_client, wav_bytes, foo="bar"), 400, "invalid_request")


@pytest.mark.parametrize("field,value", [("output_language", "fr"), ("style", "fancy"),
                                         ("mock_scenario", "explode")])
def test_bad_enum(mock_client, wav_bytes, field, value):
    assert_error(post_audio(mock_client, wav_bytes, **{field: value}), 422, "invalid_request")


def test_mime_is_not_trusted(mock_client):
    r = post_audio(mock_client, b"this is plain text pretending to be wav", mime="audio/wav")
    assert_error(r, 415, "unsupported_audio_format")


def test_real_wav_with_wrong_mime_is_accepted(mock_client, wav_bytes):
    r = post_audio(mock_client, wav_bytes, filename="x.bin", mime="application/octet-stream")
    assert r.status_code == 200


def test_empty_audio(mock_client):
    assert_error(post_audio(mock_client, b""), 422, "audio_empty")


def test_silent_audio(mock_client):
    assert_error(post_audio(mock_client, make_wav(1.0, amplitude=0)), 422, "audio_empty")


def test_oversize_rejected_while_streaming():
    app = create_app(dev_mock_settings(max_upload_bytes=64 * 1024))
    with TestClient(app) as c:
        r = post_audio(c, make_wav(5.0))  # ~160 KB
        assert_error(r, 413, "audio_too_large")


def test_too_long(mock_client):
    app = create_app(dev_mock_settings(max_audio_seconds=1.0))
    with TestClient(app) as c:
        assert_error(post_audio(c, make_wav(1.5)), 422, "audio_too_long")


def test_404_and_405_use_envelope(mock_client):
    assert_error(mock_client.get("/nope"), 404, "not_found")
    assert_error(mock_client.get("/v1/transcribe"), 405, "method_not_allowed")


def test_client_request_id_echoed_if_safe(mock_client):
    r = mock_client.get("/healthz", headers={"X-Request-ID": "android-abc12345"})
    assert r.headers["x-request-id"] == "android-abc12345"
    r = mock_client.get("/healthz", headers={"X-Request-ID": "bad id with spaces <script>"})
    assert r.headers["x-request-id"] != "bad id with spaces <script>"


# ---------- privacy ----------

SECRET_TEXT = "НУУЦ_ТЕКСТ_7731"


def test_no_text_or_audio_in_logs(caplog, wav_bytes):
    caplog.set_level(logging.DEBUG)
    with _asr_client(FakeRecognizer(SECRET_TEXT)) as c:
        r = post_audio(c, wav_bytes, style="natural")
        assert r.status_code == 200 and r.json()["raw_text"] == SECRET_TEXT
        post_audio(c, b"garbage-payload-XYZ")
    logged = caplog.text
    assert SECRET_TEXT not in logged
    assert "garbage-payload-XYZ" not in logged
    assert "request request_id=" in logged  # metadata line is present


def test_no_temp_files_used(monkeypatch, wav_bytes):
    def boom(*a, **k):
        raise AssertionError("temporary file created")

    for name in ("TemporaryFile", "NamedTemporaryFile", "SpooledTemporaryFile", "mkstemp", "mkdtemp"):
        monkeypatch.setattr(tempfile, name, boom)
    # Starlette binds SpooledTemporaryFile at import time; guard that reference too.
    import starlette.formparsers as sf
    monkeypatch.setattr(sf, "SpooledTemporaryFile", boom)
    big = make_wav(29.0, rate=44_100)  # ~2.5 MB: above Starlette's 1 MiB disk-spool size
    assert 1024 * 1024 < len(big) < 8 * 1024 * 1024
    with TestClient(create_app(dev_mock_settings())) as c:
        assert post_audio(c, big).status_code == 200
        assert post_audio(c, make_wav(31.0, rate=16_000)).status_code == 422


def test_many_people_behind_one_address_do_not_stop_each_other():
    """A school or a phone company is one address. Only sign-ins that fail count for it."""
    from app.auth import Principal
    from app.errors import ApiError

    class Auth:
        enabled = True

        def verify(self, authorization):
            if authorization == "Bearer bad":
                raise ApiError(401, "unauthorized", "no")
            return Principal(authorization)

    api = TestClient(create_app(Settings(env="development"), auth=Auth()))
    get = lambda who: api.get("/v1/account", headers={"Authorization": "Bearer " + who}).status_code  # noqa: E731
    assert {get(f"u{i}") for i in range(80)} == {200}
    assert [get("one") for _ in range(6)][-1] == 429  # one person is still one person
    assert [get("bad") for _ in range(16)][-1] == 429 and get("u1") == 429


@pytest.mark.parametrize("headers,app", [
    ({"x-zev-app": "android/0.22"}, ("android", "0.22")), ({"x-zev-app": "windows/0.12.0"}, ("windows", "0.12.0")),
    ({"x-zev-app": "android/0.22; Samsung"}, ("other", "")), ({"user-agent": "Dalvik/2.1.0 (Linux; U; Android 14; SM-S918B)"}, ("android", "")),
    ({"user-agent": "ZevKeyboard/19 CFNetwork/1568 Darwin/24"}, ("iphone", "")),
    ({"user-agent": "zev-voice-desktop/0.11.0"}, ("computer", "")), ({}, ("other", ""))])
def test_only_the_kind_of_device_is_known(headers, app):
    from app.devices import app_of
    assert app_of(headers) == app
