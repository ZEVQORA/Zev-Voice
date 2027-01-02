"""Speech recognized while it is spoken. Google is stood in for by a small WebSocket server on this computer."""

import base64
import contextlib
import json
import math
import struct
import threading
import time

import jwt
import pytest
from fastapi.testclient import TestClient
from starlette.websockets import WebSocketDisconnect
from websockets.sync.server import serve

from app import errors, telemetry
from app.auth import FirebaseAuth
from app.config import Settings
from app.engines.base import ComponentStatus
from app.errors import ApiError
from app.engines.gemini_live import MOST_WORDS, GeminiLive
from app.main import create_app
from tests.test_firebase import BASE, KEY, PROJECT, claims


def tone(seconds: float, loud: float = 0.3) -> bytes:
    return b"".join(struct.pack("<h", int(math.sin(i * 0.17) * loud * 32767)) for i in range(int(seconds * 16_000)))


@contextlib.contextmanager
def google(finals=("гитхаб дээр ", "пуш хийлээ"), broken=False, deaf=False, stuck=False):
    seen = {"sound": 0}

    def talk(ws):
        seen["key"], seen["setup"] = ws.request.headers["x-goog-api-key"], json.loads(ws.recv())["setup"]
        if broken:
            return ws.close(1011)
        ws.send('{"setupComplete":{}}')
        for message in ws:
            m = json.loads(message)["realtimeInput"]
            if deaf:  # what Google does with one short word or with silence: it never says that it is done
                continue
            if "audio" in m:
                seen["sound"] += len(base64.b64decode(m["audio"]["data"]))
                ws.send(json.dumps({"serverContent": {"interimInputTranscription": {"text": "гитхаб"}}}))
            if "activityEnd" in m and not stuck:
                for t in finals:
                    ws.send(json.dumps({"serverContent": {"inputTranscription": {"text": t}}}))
                ws.send('{"serverContent":{"turnComplete":true},"usageMetadata":{"promptTokenCount":100,"responseTokenCount":10}}')

    with serve(talk, "127.0.0.1", 0) as s:
        threading.Thread(target=s.serve_forever, daemon=True).start()
        yield GeminiLive("key", languages=("mn-MN", "en-US"), url=f"ws://127.0.0.1:{s.socket.getsockname()[1]}"), seen
        s.shutdown()


class Ordinary:
    name, mode, takes_words = "stub", "asr", True

    def __init__(self):
        self.heard = []

    def status(self):
        return ComponentStatus(True, "stub")

    def transcribe(self, clip, words=()):
        self.heard.append((round(clip.duration_seconds, 1), words))
        return "энгийн замаар"


class Counter:
    def __init__(self, month=0, day=0):
        self.month, self.day, self.spent = month, day, []

    def used(self, authorization):
        return {"requests": 1, "seconds": self.month}, {"requests": 1, "seconds": self.day}

    def consume(self, authorization, seconds, zev=None):
        self.spent.append(round(seconds, 1))
        return self.used(authorization)


@pytest.fixture
def app(monkeypatch):
    auth = FirebaseAuth(PROJECT)
    monkeypatch.setattr(auth, "_jwks", type("Keys", (), {"get_signing_key_from_jwt": lambda self, token: KEY.public_key()})())

    def make(live, counter=None, **over):
        ordinary, counter = Ordinary(), counter or Counter()
        api = TestClient(create_app(Settings.from_env(BASE | {"ZEV_QUOTA_MODE": "off", "ZEV_GEMINI_LIVE": "false"}), recognizer=ordinary, auth=auth, quota=counter, live=live))
        head = {"Authorization": "Bearer " + jwt.encode(claims(**over), KEY, algorithm="RS256")}
        return api, head, ordinary, counter
    return make


def speak(api, head, sound, ask=None, end=True):
    shown = []
    with api.websocket_connect("/v1/live", headers=head) as ws:
        ws.send_json(ask or {})
        for i in range(0, len(sound), 3200):
            ws.send_bytes(sound[i:i + 3200])
        if not end:
            time.sleep(0.3)
            return shown, None
        ws.send_json({"end": True})
        while True:
            m = ws.receive_json()
            if "status" in m:
                return shown, m
            shown.append(m["partial"])


def test_the_words_come_while_speaking_and_the_answer_is_the_same_as_transcribe(app):
    with google() as (live, seen):
        api, head, ordinary, counter = app(live)
        shown, last = speak(api, head, tone(2), {"words": "Тэнүүн\nTenuun"})
    assert last["status"] == 200 and last["raw_text"] == last["final_text"] == "GitHub дээр push хийлээ" and last["mode"] == "asr"
    assert shown[0] == "GitHub" and shown[-1] == "GitHub дээр push хийлээ" and last["usage"]["plan"] == "free"
    assert seen["key"] == "key" and seen["sound"] == len(tone(2)) and counter.spent == [2.0] and not ordinary.heard
    said = seen["setup"]["inputAudioTranscription"]
    assert said["customVocabulary"][:2] == ["Тэнүүн", "Tenuun"] and len(said["customVocabulary"]) <= MOST_WORDS and said["languageCodes"] == ["mn-MN", "en-US"]


@pytest.mark.parametrize("how", [{"broken": True}, {"finals": ("main branch ру\u064f",)}, {"finals": ()}])
def test_whatever_goes_wrong_the_ordinary_model_hears_the_same_sound_and_it_counts_once(app, how):
    with google(**how) as (live, _):
        api, head, ordinary, counter = app(live)
        _, last = speak(api, head, tone(2), {"words": "Тэнүүн"})
    assert last["status"] == 200 and last["raw_text"] == "энгийн замаар" and ordinary.heard == [(2.0, ("Тэнүүн",))] and counter.spent == [2.0]


@pytest.mark.parametrize("how,most", [({"deaf": True}, 1.6), ({"stuck": True}, 3.4), ({"broken": True}, 0.6)])
def test_nobody_waits_for_a_line_that_will_not_answer(app, how, most):
    with google(**how) as (live, _):
        api, head, ordinary, _ = app(live)
        with api.websocket_connect("/v1/live", headers=head) as ws:
            ws.send_json({"style": "raw", "output_language": "mn"})
            ws.send_bytes(tone(1))
            time.sleep(0.3)
            ws.send_json({"end": True})
            started = time.monotonic()
            while "status" not in (m := ws.receive_json()):
                pass
    assert m["raw_text"] == "энгийн замаар" and time.monotonic() - started < most and len(ordinary.heard) == 1


def test_a_cancelled_one_counts_what_was_heard(app):
    with google() as (live, _):
        api, head, ordinary, counter = app(live)
        speak(api, head, tone(3), end=False)
        for _ in range(50):
            if counter.spent:
                break
            time.sleep(0.05)
        assert counter.spent == [3.0] and not ordinary.heard


@pytest.mark.parametrize("over,counter,code", [
    ({"email_verified": False}, None, "forbidden"), ({"exp": 1}, None, "unauthorized"), ({}, Counter(1800, 60), "quota_exceeded")])
def test_nobody_gets_in_who_could_not_before(app, over, counter, code):
    with google() as (live, seen):
        api, head, _, counter = app(live, counter, **over)
        with api.websocket_connect("/v1/live", headers=head) as ws:
            assert ws.receive_json()["error"]["code"] == code
        with api.websocket_connect("/v1/live") as ws:
            assert ws.receive_json()["status"] in (401, 429)
        assert "setup" not in seen and not counter.spent


def test_everybody_shares_one_tls_setting():
    """Made for each person anew it held up everybody else who was speaking."""
    import ssl
    live = GeminiLive("key")
    assert live._tls.verify_mode == ssl.CERT_REQUIRED and live._tls.check_hostname


def test_live_does_not_read_again_what_warm_has_just_read(monkeypatch):
    import httpx
    from app.quota import FirestoreQuota
    asked = []

    def firestore(request):
        what = request.url.path.rpartition(":")[2]
        asked.append(what)
        return httpx.Response(200, json=[] if what == "batchGet" else {})
    auth = FirebaseAuth(PROJECT)
    monkeypatch.setattr(auth, "_jwks", type("Keys", (), {"get_signing_key_from_jwt": lambda self, token: KEY.public_key()})())
    with google() as (live, _):
        api = TestClient(create_app(Settings.from_env(BASE | {"ZEV_GEMINI_LIVE": "false"}), recognizer=Ordinary(), auth=auth, live=live,
                                    quota=FirestoreQuota(PROJECT, transport=httpx.MockTransport(firestore))))
        head = {"Authorization": "Bearer " + jwt.encode(claims(), KEY, algorithm="RS256")}
        assert api.get("/v1/warm", headers=head).json()["live"] is True
        assert speak(api, head, tone(1))[1]["status"] == 200 and asked[:2] == ["batchGet", "commit"]


def test_bad_use(app):
    with google() as (live, _):
        api, head, *_ = app(live)
        for ask, sound, code in [({"style": "x"}, b"", "invalid_request"), ({}, b"", "audio_empty"), ({}, tone(31), "audio_too_long")]:
            with api.websocket_connect("/v1/live", headers=head) as ws:
                ws.send_json(ask)
                try:
                    for i in range(0, len(sound), 64_000):
                        ws.send_bytes(sound[i:i + 64_000])
                    ws.send_json({"end": True})
                except (WebSocketDisconnect, RuntimeError):
                    pass
                while "error" not in (m := ws.receive_json()):
                    pass
                assert m["error"]["code"] == code
    api, head, *_ = app(None)
    assert api.get("/v1/warm", headers=head).json()["live"] is False
    with api.websocket_connect("/v1/live", headers=head) as ws:
        assert ws.receive_json()["error"]["code"] == "engine_not_ready"


class Refusing(Counter):
    """Counts nothing: the rules said no."""

    def consume(self, authorization, seconds, zev=None):
        raise ApiError(429, errors.QUOTA_EXCEEDED, "Usage limit reached")


def test_the_last_second_of_a_day_does_not_open_half_a_minute(app):
    with google() as (live, seen):
        api, head, ordinary, counter = app(live, Counter(month=900, day=58))
        shown, last = speak(api, head, tone(12))
    assert seen["sound"] <= 2 * 32_000 and counter.spent == [12.0]  # counted whole, and only then heard the ordinary way
    assert last["final_text"] == "энгийн замаар" and ordinary.heard[0][0] == 12.0


@pytest.mark.parametrize("day, everybody", [(0, True), (58, False)])
def test_what_could_not_be_counted_is_not_heard_again_for_free(app, day, everybody):
    with google() as (live, seen):
        api, head, *_ = app(live, Refusing(month=900 if day else 0, day=day))
        assert speak(api, head, tone(4))[1]["error"]["code"] == "quota_exceeded"
        once = -1
        while once != seen["sound"]:  # the last of the first speech may still be on its way to the stand-in
            once = seen["sound"]
            time.sleep(0.2)
        with api.websocket_connect("/v1/live", headers=head) as ws:
            assert ws.receive_json()["error"]["code"] == "engine_not_ready"  # the app sends the same sound the ordinary way
        other = {"Authorization": "Bearer " + jwt.encode(claims(sub="other"), KEY, algorithm="RS256")}
        with api.websocket_connect("/v1/live", headers=other) as ws:
            if everybody:  # the ceiling of the day: nobody
                assert ws.receive_json()["status"] == 503
            else:
                ws.send_json({"end": True}), ws.send_json({"end": True})
                assert ws.receive_json()["error"]["code"] == "audio_empty"
    assert seen["sound"] == once


def test_the_counter_cannot_be_read_so_google_hears_nothing_yet(app, monkeypatch):
    from app.quota import FirestoreQuota
    counter = FirestoreQuota(PROJECT)
    monkeypatch.setattr(counter, "used", lambda *a, **k: None)
    with google() as (live, seen):
        api, head, *_ = app(live, counter)
        with api.websocket_connect("/v1/live", headers=head) as ws:
            assert ws.receive_json()["error"]["code"] == "engine_not_ready"
    assert seen["sound"] == 0


def test_the_ceiling_of_the_day_sends_everybody_the_ordinary_way(app):
    class Full(Counter):
        def consume(self, authorization, seconds, zev=None):
            raise ApiError(503, errors.BUSY, "Everybody together has used today's amount")
    with google() as (live, seen):
        api, head, *_ = app(live, Full())
        assert speak(api, head, tone(2))[1]["error"]["code"] == "busy"
        with api.websocket_connect("/v1/live", headers=head) as ws:
            assert ws.receive_json()["error"]["code"] == "engine_not_ready"


def test_when_nobody_answers_the_second_try_is_not_paid_again(app):
    """The counters in the database only go up, so what was paid for nothing is kept for the next request."""
    def down(clip, words=()):
        telemetry.record("m", "error", 1)
        raise ApiError(503, errors.BUSY, "Speech provider limit reached")
    with google(broken=True) as (live, seen):
        api, head, ordinary, counter = app(live)
        works, ordinary.transcribe = ordinary.transcribe, down
        assert speak(api, head, tone(5))[1]["status"] == 503 and counter.spent == [5.0]
        send = lambda s: api.post("/v1/transcribe", files={"audio": ("a.wav", wav(tone(s)))}, headers=head)  # noqa: E731
        assert send(5).status_code == 503 and counter.spent == [5.0]
        assert send(7).status_code == 503 and counter.spent == [5.0, 7.0]  # more than was left over: counted
        ordinary.transcribe = works
        one = send(7)
        assert one.status_code == 200 and one.json()["usage"]["plan"] == "free" and counter.spent == [5.0, 7.0]
        assert send(6).status_code == 200 and counter.spent == [5.0, 7.0, 6.0]  # only five were left over


def wav(pcm):
    import io
    import wave
    out = io.BytesIO()
    with wave.open(out, "wb") as w:
        w.setnchannels(1), w.setsampwidth(2), w.setframerate(16_000), w.writeframes(pcm)
    return out.getvalue()


def test_noise_that_looks_like_silence_is_not_free(app):
    click, hum = tone(0.3, 0.9), tone(28, 0.1)
    with google() as (live, seen):
        api, head, _, counter = app(live)
        speak(api, head, click + hum)
    assert counter.spent == [round(seen["sound"] / 32_000, 1)] == [0.6]  # Google was not given the rest, so nobody pays for it


def test_silence_is_not_given_to_the_model_that_is_paid_by_the_minute(app):
    with google() as (live, seen):
        api, head, ordinary, counter = app(live)
        _, last = speak(api, head, tone(2, 0) + tone(1) + tone(4, 0.0001) + tone(1) + tone(3, 0))
        assert last["status"] == 200 and counter.spent == [3.2] and not ordinary.heard  # 300 ms stay on each side of what was said
        assert seen["sound"] == 32_000 * 3.2
        _, last = speak(api, head, tone(3, 0))
        assert last["error"]["code"] == "audio_empty" and counter.spent == [3.2] and not ordinary.heard


def joined(api, head, last, *then):
    with api.websocket_connect("/v1/live", headers=head) as ws:
        ws.send_json({})
        ws.send_bytes(tone(1))
        ws.send_json(last)
        for t in then:
            ws.send_text(t)
        while "status" not in (m := ws.receive_json()):
            pass
        return m


def test_what_the_device_heard_is_joined_with_what_google_heard(app):
    own = '{"own":"Чи тэр видеог үзсэн үү? Ёстой инээтэй байсан шүү."}'
    with google(("Читэр видеог үзсэн үү? ", "Ёстой инээтай байсан шүү.")) as (live, _):
        api, head, ordinary, counter = app(live)
        assert joined(api, head, {"end": True, "own": True}, own)["raw_text"] == "Чи тэр видеог үзсэн үү? Ёстой инээтэй байсан шүү."
        assert joined(api, head, {"end": True})["raw_text"] == "Читэр видеог үзсэн үү? Ёстой инээтай байсан шүү."
        assert ordinary.heard == [] and len(counter.spent) == 2


@pytest.mark.parametrize("bad", ["", "[]", '{"own":7}', '{"own":"' + "а" * 2_001 + '"}'])
def test_a_wrong_or_missing_second_hearing_changes_nothing(app, bad):
    with google(("Сайн байна уу",)) as (live, _):
        api, head, *_ = app(live)
        begun = time.perf_counter()
        assert joined(api, head, {"end": True, "own": True}, *([bad] if bad else []))["raw_text"] == "Сайн байна уу"
        assert time.perf_counter() - begun < 3
