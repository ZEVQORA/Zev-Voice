"""Adapter behaviour against a local stub server.

The stub only checks request shape and error mapping. It says nothing about
recognition quality; real results come from benchmark/gemini_poc.py.
"""

import base64
import json
import threading
from http.server import BaseHTTPRequestHandler, HTTPServer

import httpx
import pytest
from fastapi.testclient import TestClient

from app.audio import AudioClip
from app.config import ConfigError, Settings
from app.engines.gemini import GeminiRecognizer, parse_transcript
from app.main import create_app
from tests.conftest import make_wav, unavailable_stages

KEY = "unit-test-key"
OK = {"candidates": [{"finishReason": "STOP", "content": {"parts": [
    {"audioTranscription": {"text": "stub one", "languageCode": "mn"}}, {"text": "stub two"}]}}]}


@pytest.fixture
def stub():
    class Handler(BaseHTTPRequestHandler):
        def do_POST(self):
            body = self.rfile.read(int(self.headers["Content-Length"]))
            self.server.seen.append((self.path, dict(self.headers), json.loads(body)))
            status, reply = self.server.reply
            data = json.dumps(reply).encode()
            self.send_response(status)
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def log_message(self, *a):
            pass

    server = HTTPServer(("127.0.0.1", 0), Handler)
    server.seen, server.reply = [], (200, OK)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    yield server
    server.shutdown()


def client(stub=None, **kw):
    kw.setdefault("base_url", f"http://127.0.0.1:{stub.server_port}" if stub else "http://127.0.0.1:1")
    recognizer = GeminiRecognizer(kw.pop("key", KEY), **kw)
    polish, translate = unavailable_stages()
    return TestClient(create_app(Settings(env="development", engine="gemini"), recognizer=recognizer,
                                 polisher=polish, translator=translate))


def post(c):
    return c.post("/v1/transcribe", files={"audio": ("a.wav", make_wav(0.5), "audio/wav")})


def test_request_shape_and_contract(stub):
    with client(stub, languages=("mn-MN",), vocabulary=("ZEV",)) as c:
        body = post(c).json()
    assert body["raw_text"] == body["final_text"] == "stub one stub two"
    assert body["mode"] == "asr"  # the Android client accepts only this
    path, headers, sent = stub.seen[0]
    assert path == "/v1beta/models/gemini-transcribe-1:generateContent" and KEY not in path
    assert headers["x-goog-api-key"] == KEY
    assert sent["generationConfig"]["audioTranscriptionConfig"] == {
        "mode": "VERBATIM", "languageCodes": ["mn-MN"], "customVocabulary": ["ZEV"]}
    inline = sent["contents"][0]["parts"][0]["inlineData"]
    assert inline["mimeType"] == "audio/wav" and base64.b64decode(inline["data"])[:4] == b"RIFF"


@pytest.mark.parametrize("upstream,status,code", [
    (429, 503, "busy"), (500, 503, "engine_not_ready"), (400, 500, "engine_error"), (403, 503, "engine_not_ready")])
def test_provider_errors_are_mapped_without_details(stub, caplog, upstream, status, code):
    stub.reply = (upstream, {"error": {"message": "secret provider detail"}})
    with client(stub) as c:
        r = post(c)
    assert (r.status_code, r.json()["error"]["code"]) == (status, code)
    assert "secret provider detail" not in r.text + caplog.text and KEY not in r.text + caplog.text


def test_unreachable_and_missing_key():
    with client() as c:
        assert post(c).json()["error"]["code"] == "engine_not_ready"
    with client(key=None) as c:
        assert c.get("/readyz").status_code == 503
        assert post(c).json()["error"]["code"] == "engine_not_ready"


def test_incomplete_transcripts_are_errors_and_silence_is_empty():
    for body in ({}, {"candidates": [{"finishReason": "MAX_TOKENS", "content": {"parts": [{"text": "cut"}]}}]},
                 {"candidates": [{"finishReason": "SAFETY"}]}):
        with pytest.raises(ValueError):
            parse_transcript(body)
    assert parse_transcript({"candidates": [{"finishReason": "STOP"}]}) == ""


def test_free_tier_is_refused_outside_development():
    env = {"ZEV_ENGINE": "gemini", "ZEV_GEMINI_API_KEY": KEY}
    with pytest.raises(ConfigError, match="ZEV_GEMINI_TIER"):
        Settings.from_env(env)
    # The last two are for the auth/TLS branch, where production also requires them.
    settings = Settings.from_env({**env, "ZEV_GEMINI_TIER": "paid", "ZEV_GEMINI_LANGUAGES": "mn-MN, en-US",
                                  "ZEV_SUPABASE_URL": "https://example.supabase.co", "ZEV_TLS_MODE": "proxy"})
    assert settings.gemini_languages == ("mn-MN", "en-US") and KEY not in repr(settings)
    assert Settings.from_env({**env, "ZEV_ENV": "development"}).engine == "gemini"


def test_the_users_own_words_go_along_with_one_request_only(stub):
    c = client(stub)
    send = lambda words: c.post("/v1/transcribe", files={"audio": ("a.wav", make_wav(), "audio/wav")}, data={"words": words} if words is not None else {})
    config = lambda n: stub.seen[n][2]["generationConfig"]["audioTranscriptionConfig"]
    assert send("Zevqora\n Тэнүүн \n\nZevqora").status_code == 200 and send(None).status_code == 200
    usual = config(1).get("customVocabulary", [])
    assert config(0)["customVocabulary"][:2] == ["Zevqora", "Тэнүүн"] and "Тэнүүн" not in usual
    assert config(0)["customVocabulary"][2:] == usual
    assert send("а" * 61).status_code == send("\n".join(f"w{i}" for i in range(101))).status_code == 422


@pytest.mark.parametrize("status,heard", [(429, "сайн уу"), (503, "сайн уу"), (400, None)])
def test_when_the_model_is_full_the_spare_one_hears_it(status, heard):
    from app.engines.gemini import SPARE
    asked = []

    def google(request):
        asked.append(request.url.path)
        if SPARE in request.url.path:
            return httpx.Response(200, json={"candidates": [{"content": {"parts": [{"text": "сайн уу"}]}, "finishReason": "STOP"}]})
        return httpx.Response(status, json={})

    r = GeminiRecognizer("key")
    r._http = httpx.Client(base_url="http://x", transport=httpx.MockTransport(google))
    if heard is None:
        with pytest.raises(RuntimeError):
            r.transcribe(AudioClip(b"\0" * 32000, 16000, 1, 1.0))
    else:
        assert r.transcribe(AudioClip(b"\0" * 32000, 16000, 1, 1.0)) == heard
    assert len(asked) == (1 if heard is None else 2)
