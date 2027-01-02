"""Zev's answers by Claude. The server here is a stand-in with fixed replies: it shows what is asked and what happens when
Claude cannot answer, and says nothing about quality."""

import json
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import pytest

from app import errors, telemetry
from app.config import Settings
from app.engines import ClaudeTextStage, GeminiTextStage, build_editor
from app.engines.gemini_text import NeedsText
from app.errors import ApiError

CLAUDE_KEY = "sk-ant-api03-" + "x" * 40


@pytest.fixture
def both():
    """Claude and Gemini on one address. `claude` is a list of (status, body or stop reason), the last one stays."""
    class Handler(BaseHTTPRequestHandler):
        def do_POST(self):
            body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
            if self.path.startswith("/v1beta"):
                server.gemini.append(body)
                text = json.dumps({"kind": "ANSWER", "told": False, "result": "Gemini хариуллаа."})
                status, out = 200, {"candidates": [{"finishReason": "STOP", "content": {"parts": [{"text": text}]}}]}
            else:
                server.asked.append(({k.lower(): v for k, v in self.headers.items()}, body))
                status, said = server.claude.pop(0) if len(server.claude) > 1 else server.claude[0]
                stop, text = said if isinstance(said, tuple) else ("end_turn", json.dumps(said))
                out = {"id": "msg_1", "type": "message", "role": "assistant", "model": body["model"], "stop_reason": stop, "stop_sequence": None,
                       "content": [{"type": "thinking", "thinking": "", "signature": "s"}, {"type": "text", "text": text}],
                       "usage": {"input_tokens": 100, "output_tokens": 50, "cache_creation_input_tokens": 0, "cache_read_input_tokens": 2000}}
                if status != 200:
                    out = {"type": "error", "error": {"type": "invalid_request_error", "message": server.message}}
            data = json.dumps(out).encode()
            self.send_response(status)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def log_message(self, *_):
            pass

    server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    server.message = "Your credit balance is too low"
    server.asked, server.gemini, server.claude = [], [], [(200, {"kind": "ANSWER", "told": False, "result": "Улаанбаатар."})]
    threading.Thread(target=server.serve_forever, daemon=True).start()
    yield server
    server.shutdown()


def stage(server, model="claude-opus-5-6", **kw):
    url = f"http://127.0.0.1:{server.server_port}"
    return ClaudeTextStage("edit", "g", model="gemini-3.1-flash-lite", base_url=url, claude_key=CLAUDE_KEY, claude_model=model, claude_url=url, **kw)


@pytest.mark.parametrize("text, said, fast", [
    ("", "Монголын хамгийн өндөр уул аль вэ?", False), ("", "«Бичих» гэж яаж бичих вэ?", False), ("", "affect, effect хоёрын ялгаа", False),
    ("", "Найздаа хоцорно гэж бич.", True), ("", "ээждээ мэндчилгээ бичээд өгөөч", True), ("", "bagshdaa uvchtei gej bicheed ugooch", True),
    ("Уулзъя", "Эелдэг болго", True), ("Би явлаа", "Англиар орчуул", True)])
def test_writing_goes_to_the_fast_model_and_questions_to_the_careful_one(both, text, said, fast):
    both.claude = [(200, {"kind": "ANSWER", "told": False, "result": "За."})]
    stage(both, claude_fast="claude-haiku-5-5").edit(text, said, talk=[])
    assert both.asked[0][1]["model"] == ("claude-haiku-5-5" if fast else "claude-opus-5-6")


def test_a_message_is_answered_fast_and_a_picture_carefully(both):
    both.claude = [(200, {"kind": "ANSWER", "result": "За."})]
    s = stage(both, claude_fast="claude-haiku-5-5")
    s.reply("Маргааш ирэх үү?")
    s.reply("", "iVBORw0KGgo=")
    assert [b["model"] for _, b in both.asked] == ["claude-haiku-5-5", "claude-opus-5-6"]
    assert both.asked[0][1]["output_config"]["effort"] == "low" and "fallbacks" not in both.asked[0][1] and "anthropic-beta" not in both.asked[0][0]


def test_answers_a_question(both):
    calls = telemetry.begin()
    out = stage(both).edit("", "Монголын нийслэл хаана вэ?", talk=[])
    assert out == ("Улаанбаатар.", False, True, True) and not both.gemini
    headers, body = both.asked[0]
    assert headers["authorization"] == "Bearer " + CLAUDE_KEY
    # The same words for everybody come first and are cached; the hour is in a part of its own.
    fixed, own = body["system"]
    assert fixed["cache_control"] == {"type": "ephemeral"} and "It is now" not in fixed["text"] and own["text"].startswith("It is now")
    shape = body["output_config"]["format"]["schema"]
    assert shape["additionalProperties"] is False and shape["properties"]["kind"]["enum"][-1] == "ANSWER" and shape["type"] == "object"
    assert body["fallbacks"] == "default" and "temperature" not in body and "thinking" not in body
    # 100 new, 2000 out of the cache, 50 written
    assert calls[0]["provider"] == "anthropic" and calls[0]["cost_usd"] == pytest.approx(0.0004 + 0.0004 + 0.001)


def test_the_style_is_not_in_the_shared_part(both):
    both.claude = [(200, {"kind": "WRITE", "told": True, "result": "маргааш уулзъя"})]
    assert stage(both).edit("", "Маргааш уулзъя гэж бич", {"small": True}, [])[0] == "маргааш уулзъя"
    fixed, own = both.asked[0][1]["system"]
    assert "small letter" not in fixed["text"] and "small letter" in own["text"]


def test_the_same_checks(both):
    both.claude = [(200, {"kind": "EDIT", "told": True, "result": "Маргааш 11 цагт уулзъя."})]
    with pytest.raises(ValueError, match="changed_edit"):  # a number nobody said
        stage(both).edit("Маргааш 10 цагт уулзъя", "Эелдэг болго")
    both.claude = [(200, {"kind": "NEEDS_TEXT", "told": False, "result": ""})]
    with pytest.raises(NeedsText):
        stage(both).edit("", "Илүү зөөлөн болго")


def test_a_picture_and_a_question_without_an_instruction(both):
    both.claude = [(200, {"kind": "ANSWER", "result": "B. Хөвсгөл"})]
    assert stage(both, "claude-haiku-5-5").reply("", "iVBORw0KGgo=")[3]
    body = both.asked[0][1]
    assert body["messages"][0]["content"][0]["source"]["media_type"] == "image/png"
    assert body["output_config"]["effort"] == "medium" and "fallbacks" not in body  # Haiku has none


@pytest.mark.parametrize("status", [400, 401, 429, 529])
def test_without_credit_gemini_answers_and_claude_is_left_alone(both, status):
    both.claude = [(status, {})]
    s = stage(both)
    assert s.status().detail.startswith("claude-opus-5-6 first, then gemini-3.1-flash-lite")
    for _ in range(3):
        assert s.edit("", "Сайн уу?", talk=[])[0] == "Gemini хариуллаа."
    assert len(both.asked) == 1 and len(both.gemini) == 3 and "resting" in s.status().detail
    s._rest_until = time.monotonic()  # the pause is over
    both.claude = [(200, {"kind": "ANSWER", "told": False, "result": "Сайн."})]
    assert s.edit("", "Сайн уу?", talk=[])[0] == "Сайн."


def test_one_bad_picture_does_not_switch_claude_off(both):
    both.claude, both.message = [(400, {}), (200, {"kind": "ANSWER", "result": "Тийм."})], "Could not process image"
    s = stage(both)
    assert s.reply("", "/9j/broken")[0] == "Gemini хариуллаа."
    assert s.reply("Ирэх үү?", None)[0] == "Тийм."


def test_cut_short_is_not_shown(both):
    both.claude = [(200, ("max_tokens", '{"kind": "ANSWER", "res'))]
    assert stage(both).edit("", "Сайн уу?", talk=[])[0] == "Gemini хариуллаа."


def test_a_refusal_is_not_taken_elsewhere(both):
    both.claude = [(200, ("refusal", ""))]
    with pytest.raises(ValueError, match="refused"):
        stage(both).edit("", "…", talk=[])
    assert not both.gemini


def test_translating_what_was_copied_stays_with_gemini(both):
    with pytest.raises(ValueError):
        stage(both).mongolian("Hello")  # the stand-in's reply is no translation; who was asked is what counts
    assert both.gemini and not both.asked


def test_settings(caplog):
    def editor(**env):
        s = Settings.from_env({"ZEV_ENV": "development", "ZEV_ENGINE": "gemini", "ZEV_GEMINI_API_KEY": "g", **env})
        assert CLAUDE_KEY not in repr(s)
        return build_editor(s)

    assert type(editor()) is GeminiTextStage
    assert type(editor(ZEV_CLAUDE_API_KEY="sk-ant-" + "x" * 99)) is ClaudeTextStage  # not every key says "api"
    for kind in ("oat01", "admin01"):
        assert type(editor(ZEV_CLAUDE_API_KEY=f"sk-ant-{kind}-" + "x" * 40)) is GeminiTextStage
    assert type(editor(ZEV_CLAUDE_API_KEY="AIzaWrong")) is GeminiTextStage and "claude_key_unusable" in caplog.text and "AIzaWrong" not in caplog.text
    claude = editor(ZEV_CLAUDE_API_KEY=CLAUDE_KEY, ZEV_CLAUDE_MODEL="claude-haiku-5-5")
    assert type(claude) is ClaudeTextStage and claude._claude_model == claude._claude_fast == "claude-haiku-5-5"


def test_google_chooses_between_two_hearings_and_claude_only_when_google_is_full(both, monkeypatch):
    s = stage(both, "claude-sonnet-5-6", claude_fast="claude-haiku-5-5")
    monkeypatch.setattr(GeminiTextStage, "_ask", lambda *_, **__: "Маргааш  уулзъя.\n")
    assert s.choose("Маргаш уулзъя", "Маргааш уулзая") == "Маргааш уулзъя." and not both.asked

    def no(code):
        def ask(*_, **__):
            raise ApiError(503 if code == errors.BUSY else 504, code, "no")
        return ask
    monkeypatch.setattr(GeminiTextStage, "_ask", no(errors.TIMEOUT))
    with pytest.raises(ApiError):  # enough time has gone by
        s.choose("Маргаш уулзъя", "Маргааш уулзая")
    assert not both.asked
    monkeypatch.setattr(GeminiTextStage, "_ask", no(errors.BUSY))
    both.claude = [(200, ("end_turn", "Маргааш уулзъя."))]
    assert s.choose("Маргаш уулзъя", "Маргааш уулзая") == "Маргааш уулзъя."
    body = both.asked[0][1]
    assert body["model"] == "claude-sonnet-5-6" and "format" not in body["output_config"]
    assert body["messages"][0]["content"][0]["text"] == "1: Маргааш уулзая\n2: Маргаш уулзъя"
    many, both.asked[:] = s._chosen, []
    s._chosen = [time.monotonic()] * 40
    with pytest.raises(ApiError):  # the rest of the credit is for Zev's answers
        s.choose("Маргаш уулзъя", "Маргааш уулзая")
    assert not both.asked
    s._chosen = many
    both.claude = [(400, "")]  # no credit: the rule of ears.py joins them
    with pytest.raises(ApiError):
        s.choose("Маргаш уулзъя", "Маргааш уулзая")
