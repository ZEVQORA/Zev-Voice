"""OpenAPI fragments for routes that parse their own body.

/v1/transcribe reads multipart itself (to keep audio in memory), so FastAPI
cannot infer its schema. These fragments describe exactly what the code
accepts and returns; tests/test_openapi.py keeps docs/openapi.json in sync.
"""

from __future__ import annotations

from . import errors
from .plans import LIMITS
from .service import MOCK_SCENARIOS, OUTPUT_LANGUAGES, STYLES, TEXT_TASKS

ERROR_CODES = [
    errors.INVALID_REQUEST, errors.AUDIO_MISSING, errors.AUDIO_EMPTY, errors.AUDIO_TOO_LARGE,
    errors.AUDIO_TOO_LONG, errors.UNSUPPORTED_AUDIO_FORMAT, errors.ENGINE_NOT_READY,
    errors.ENGINE_ERROR, errors.BUSY, errors.TIMEOUT, errors.NOT_FOUND,
    errors.METHOD_NOT_ALLOWED, errors.INTERNAL_ERROR,
    errors.UNAUTHORIZED, errors.FORBIDDEN, errors.RATE_LIMITED, errors.QUOTA_EXCEEDED,
    errors.PAYMENT_UNAVAILABLE,
]

WARNING_CODES = [
    "mock_output", "no_speech_recognized", "unexpected_script",
    "polish_unavailable", "polish_failed", "polish_empty",
    "translation_unavailable", "translation_failed", "translation_empty",
    "cyrillic_unavailable", "cyrillic_failed", "cyrillic_empty",
]

ERROR_ENVELOPE = {
    "type": "object",
    "required": ["request_id", "error"],
    "properties": {
        "request_id": {"type": "string"},
        "error": {
            "type": "object",
            "required": ["code", "message"],
            "properties": {
                "code": {"type": "string", "enum": ERROR_CODES},
                "message": {"type": "string", "description": "Developer-facing English text. Do not show to users; switch on code."},
            },
        },
    },
}

TRANSCRIBE_REQUEST = {
    "required": True,
    "content": {
        "multipart/form-data": {
            "schema": {
                "type": "object",
                "required": ["audio"],
                "additionalProperties": False,
                "properties": {
                    "audio": {"type": "string", "format": "binary",
                              "description": "RIFF/WAVE, 16-bit PCM, mono or stereo, 8-48 kHz; "
                                             "<= ZEV_MAX_UPLOAD_BYTES (8 MiB) and <= ZEV_MAX_AUDIO_SECONDS (30 s). "
                                             "Client MIME type is ignored; bytes are decoded."},
                    "output_language": {"type": "string", "enum": list(OUTPUT_LANGUAGES), "default": "mn"},
                    "style": {"type": "string", "enum": list(STYLES), "default": "raw"},
                    "words": {"type": "string", "description": "The user's own names and terms, one a line: at most 100 lines "
                              "of 60 characters. A hint for this request, never kept. Only when /v1/warm says words=true."},
                    "mock_scenario": {"type": "string", "enum": list(MOCK_SCENARIOS), "default": "ok",
                                      "description": "Development mock mode only; 400 in asr mode."},
                },
            }
        }
    },
}

_AMOUNT = {"type": "object", "required": ["requests", "seconds"],
           "properties": {"requests": {"type": "integer"}, "seconds": {"type": "integer"}}}
USAGE = {"type": ["object", "null"], "description": "How full the month is. Null when it cannot be read now.",
         "required": ["plan", "zev", "zev_left", "share", "left_seconds", "today_seconds", "resets"],
         "properties": {
             "plan": {"type": "string", "enum": list(LIMITS)},
             "zev": {"type": "boolean", "description": "Whether task=edit (Zev) can be used now."},
             "zev_left": {"type": ["integer", "null"], "description": "Free: how often Zev can still be called this month. Null: no such limit."},
             "share": {"type": "number", "description": "0 to 1, the part of the month that is used."},
             "left_seconds": {"type": "integer", "description": "Speech left this month."},
             "today_seconds": {"type": "integer", "description": "Speech that is still there today when the month is used up."},
             "resets": {"type": "string", "description": "The date the month starts again, YYYY-MM-DD, in Ulaanbaatar."}}}

TRANSCRIBE_OK = {
    "type": "object",
    "required": ["request_id", "raw_text", "final_text", "output_language", "style", "mode",
                 "warnings", "audio", "processing_ms"],
    "properties": {
        "request_id": {"type": "string"},
        "raw_text": {"type": "string", "description": "Recognized text; empty string if nothing was recognized."},
        "final_text": {"type": ["string", "null"],
                       "description": "Ready-to-insert text, or null when a requested stage is unavailable "
                                      "or nothing was recognized. On null, show raw_text."},
        "output_language": {"type": "string", "enum": list(OUTPUT_LANGUAGES)},
        "style": {"type": "string", "enum": list(STYLES)},
        "mode": {"type": "string", "enum": ["mock", "asr"],
                 "description": "mock = fixed development fixture, NOT recognized from the audio."},
        "warnings": {"type": "array", "items": {
            "type": "object", "required": ["code", "message"],
            "properties": {"code": {"type": "string", "enum": WARNING_CODES}, "message": {"type": "string"}}}},
        "audio": {"type": "object", "properties": {
            "duration_seconds": {"type": "number"}, "sample_rate": {"type": "integer"},
            "channels": {"type": "integer"}}},
        "usage": USAGE,
        "processing_ms": {"type": "integer"},
    },
}


def _err(desc: str) -> dict:
    return {"description": desc, "content": {"application/json": {"schema": ERROR_ENVELOPE}}}


TRANSCRIBE_RESPONSES = {
    "200": {"description": "Transcription (check mode and warnings)",
            "content": {"application/json": {"schema": TRANSCRIBE_OK}}},
    "401": _err("unauthorized: missing, malformed, expired or wrongly signed Firebase ID token "
                "(WWW-Authenticate: Bearer). Only when auth is enabled."),
    "403": _err("forbidden: email not confirmed, or an anonymous account"),
    "429": _err("rate_limited (Retry-After seconds): per user and per client IP; quota_exceeded: the month and today's share are used up"),
    "400": _err("audio_missing / invalid_request (unknown, duplicate or malformed fields; mock_scenario outside mock)"),
    "413": _err("audio_too_large"),
    "415": _err("unsupported_audio_format, or invalid_request when Content-Type is not multipart/form-data"),
    "422": _err("audio_empty / audio_too_long / invalid_request (bad enum value)"),
    "500": _err("engine_error / internal_error"),
    "503": _err("engine_not_ready / busy (with Retry-After; also when the sign-in keys or the counter cannot be reached: it never fails open)"),
    "504": _err("timeout (ZEV_REQUEST_TIMEOUT_SECONDS, default 20 s)"),
}

TEXT_RESPONSES = {
    "200": {"description": "final_text is null when the step is unavailable or its answer changed the meaning; "
                           "keep raw_text then",
            "content": {"application/json": {"schema": {
                "type": "object", "required": ["request_id", "raw_text", "final_text", "task", "warnings", "processing_ms"],
                "properties": {k: TRANSCRIBE_OK["properties"][k]
                               for k in ("request_id", "raw_text", "final_text", "warnings", "usage", "processing_ms")}
                | {"task": {"type": "string", "enum": list(TEXT_TASKS)},
                   "new_text": {"type": "boolean", "description": "task=edit, reply: a new text, such as a reply, and not a change of the given one"},
                   "answer": {"type": "boolean", "description": "task=reply, and task=edit with talk: Zev's own answer. Show it; never put it into the field by itself"},
                   "others": {"type": "array", "items": {"type": "string"}, "maxItems": 2,
                              "description": "task=reply to a message: other replies the person can pick instead of final_text. May be empty"}}}}}},
    **{k: TRANSCRIBE_RESPONSES[k] for k in ("401", "403", "429", "503")},
    "402": _err("plan_required: this month's free uses of task=edit and task=reply are gone. Plus and Pro have no such limit"),
    "422": _err("invalid_request: blank or too long text, unknown task or field"),
}

WARM_RESPONSES = {
    "200": {"description": "Ready. stream=true: /v1/transcribe takes a chunked body whose WAV header names no length "
                           "(0xFFFFFFFF), so sound can be sent while the user speaks. words=true: it takes the field words",
            "content": {"application/json": {"schema": {
                "type": "object", "required": ["request_id", "stream"],
                "properties": {"request_id": {"type": "string"}, "stream": {"type": "boolean"}, "words": {"type": "boolean"}, "usage": USAGE}}}}},
    **{k: TRANSCRIBE_RESPONSES[k] for k in ("401", "403", "429", "503")},
}

CONFIG_RESPONSES = {
    "200": {"description": "firebase_web_key is null when this server has none",
            "content": {"application/json": {"schema": {
                "type": "object", "required": ["request_id", "firebase_web_key"],
                "properties": {"request_id": {"type": "string"}, "firebase_web_key": {"type": ["string", "null"]},
                               "google": {"type": "boolean", "description": "Sign-in with Google works"},
                               "mcp": {"type": "boolean", "description": "/v1/link works"},
                               "byl_test": {"type": "boolean", "description": "Test payments charge 100 MNT and never give a plan"},
                               "prices": {"type": ["object", "null"], "description": "Tögrög for 30 days of each plan; null while nothing is sold",
                                          "properties": {"plus": {"type": "integer"}, "pro": {"type": "integer"}}}}}}}},
    "429": TRANSCRIBE_RESPONSES["429"],
}

ACCOUNT_RESPONSES = {
    "200": {"description": "Limits are per calendar month in Ulaanbaatar. used is null when it cannot be read now",
            "content": {"application/json": {"schema": {
                "type": "object", "required": ["request_id", "plan", "limit", "used"],
                "properties": {"request_id": {"type": "string"}, "plan": {"type": "string", "enum": list(LIMITS)},
                               "until": {"type": ["integer", "null"], "description": "When a paid plan ends, unix seconds"},
                               "limit": _AMOUNT, "used": {"anyOf": [_AMOUNT, {"type": "null"}]}, "usage": USAGE}}}}},
    **{k: TRANSCRIBE_RESPONSES[k] for k in ("401", "403", "429", "503")},
}

_PAIRS = {"type": "array", "items": {"type": "array", "items": {"type": "string"}, "minItems": 2, "maxItems": 2}}
WORDS_RESPONSES = {
    "200": {"description": "The list as it is now on the account. Take it over as it is and send it as `before` next time",
            "content": {"application/json": {"schema": {
                "type": "object", "required": ["request_id", "words", "snippets"],
                "properties": {"request_id": {"type": "string"}, "words": _PAIRS, "snippets": _PAIRS}}}}},
    **{k: TRANSCRIBE_RESPONSES[k] for k in ("401", "403", "429", "503")},
}

LINK_RESPONSES = {
    "200": {"description": "The secret address, shown this once. A new one closes the old one",
            "content": {"application/json": {"schema": {
                "type": "object", "required": ["request_id", "url"], "properties": {"request_id": {"type": "string"}, "url": {"type": "string"}}}}}},
    **{k: TRANSCRIBE_RESPONSES[k] for k in ("401", "403", "429", "503")},
}
ABOUT_RESPONSES = {
    "200": {"description": "`linked`: there is a link. `text`: what came through it and was not read yet, at most seven days old, `at` in unix seconds",
            "content": {"application/json": {"schema": {
                "type": "object", "required": ["request_id", "linked", "text", "at"],
                "properties": {"request_id": {"type": "string"}, "linked": {"type": "boolean"}, "text": {"type": ["string", "null"]}, "at": {"type": ["integer", "null"]}}}}}},
    **{k: TRANSCRIBE_RESPONSES[k] for k in ("401", "403", "429", "503")},
}

CONFIRM_RESPONSES = {
    "200": {"description": "Sent to the user's own address",
            "content": {"application/json": {"schema": {
                "type": "object", "required": ["request_id", "sent"],
                "properties": {"request_id": {"type": "string"}, "sent": {"type": "boolean"}}}}}},
    **{k: TRANSCRIBE_RESPONSES[k] for k in ("401", "403", "429", "503")},
}

RESET_RESPONSES = {
    "200": {"description": "Sent if the address has an account. It is not said whether it does",
            "content": CONFIRM_RESPONSES["200"]["content"]},
    **{k: TRANSCRIBE_RESPONSES[k] for k in ("422", "429", "503") if k in TRANSCRIBE_RESPONSES},
}

PEOPLE_RESPONSES = {
    "200": {"description": "How many accounts there are, and the newest 200",
            "content": {"application/json": {"schema": {
                "type": "object", "required": ["request_id", "all", "confirmed", "people", "plans"],
                "properties": {"request_id": {"type": "string"}, "all": {"type": "integer"}, "confirmed": {"type": "integer"},
                               "plans": {"type": "array", "description": "Everybody whose bought plan is running", "items": {"type": "object", "required": ["uid", "email", "plan", "until", "paid"], "properties": {
                                   "uid": {"type": "string"}, "email": {"type": "string"}, "plan": {"type": "string", "enum": ["plus", "pro"]}, "until": {"type": "integer"}, "paid": {"type": "integer"}}}},
                               "people": {"type": "array", "items": {"type": "object", "required": ["uid", "email", "confirmed", "since", "last"], "properties": {
                                   "uid": {"type": "string"}, "email": {"type": "string"}, "confirmed": {"type": "boolean"}, "since": {"type": "integer"}, "last": {"type": "integer"}}}}}}}}},
    **{k: TRANSCRIBE_RESPONSES[k] for k in ("401", "403", "429", "503")},
}

WAITLIST_RESPONSES = {
    "200": {"description": "How many it reached now, addresses that do not exist, how many still wait (null for a test), and after how many seconds the mailbox takes more",
            "content": {"application/json": {"schema": {
                "type": "object", "required": ["request_id", "sent", "bad", "left", "wait"],
                "properties": {"request_id": {"type": "string"}, "sent": {"type": "integer"}, "bad": {"type": "integer"}, "left": {"type": ["integer", "null"]}, "wait": {"type": "integer"}}}}}},
    **{k: TRANSCRIBE_RESPONSES[k] for k in ("401", "403", "422", "429", "503") if k in TRANSCRIBE_RESPONSES},
    "502": TRANSCRIBE_RESPONSES["503"] | {"description": "The mail server does not take the server's password; only a new one helps"},
}

CHECKOUT_RESPONSES = {
    "200": {"description": "Open url in the browser, keep id",
            "content": {"application/json": {"schema": {
                "type": "object", "required": ["request_id", "id", "url"],
                "properties": {"request_id": {"type": "string"}, "id": {"type": "integer"}, "url": {"type": "string"}}}}}},
    **{k: TRANSCRIBE_RESPONSES[k] for k in ("401", "403", "429", "503")},
}
REPORT_RESPONSES = {"200": {"description": "Kept for an admin to read"}, **{k: TRANSCRIBE_RESPONSES[k] for k in ("401", "403", "429", "503")}}
CODE_RESPONSES = {
    "200": {"description": "What the code gives. percent 0: the plan is open until `until`; otherwise `prices` with the code",
            "content": {"application/json": {"schema": {
                "type": "object", "required": ["request_id", "code", "plan", "percent", "until", "prices"],
                "properties": {"request_id": {"type": "string"}, "code": {"type": "string"}, "plan": {"type": "string", "enum": ["plus", "pro", "any"]},
                               "percent": {"type": "integer"}, "until": {"type": ["integer", "null"]},
                               "prices": {"type": ["object", "null"], "additionalProperties": {"type": "integer"}}}}}}},
    **{k: TRANSCRIBE_RESPONSES[k] for k in ("401", "403", "429", "503")},
}
PAID_RESPONSES = {
    "200": {"description": "Only a fulfilled live order returns a plan",
            "content": {"application/json": {"schema": {
                "type": "object", "required": ["request_id", "plan", "paid", "test"],
                "properties": {"request_id": {"type": "string"}, "paid": {"type": "boolean"},
                               "test": {"type": "boolean"}, "plan": {"type": ["string", "null"]}}}}}},
    **{k: TRANSCRIBE_RESPONSES[k] for k in ("401", "403", "429", "503")},
}
PAY_RESPONSES = {
    "200": {"description": "The QR as a base64 PNG, QPay's short link and the banks' apps. `paid`: nothing more to do",
            "content": {"application/json": {"schema": {
                "type": "object", "required": ["request_id", "plan", "amount", "test", "paid", "qr", "link", "banks"],
                "properties": {"request_id": {"type": "string"}, "plan": {"type": "string", "enum": ["plus", "pro"]}, "amount": {"type": "integer"},
                               "test": {"type": "boolean"}, "paid": {"type": "boolean"}, "qr": {"type": ["string", "null"]}, "link": {"type": ["string", "null"]},
                               "banks": {"type": "array", "items": {"type": "object", "properties": {
                                   "name": {"type": "string"}, "link": {"type": "string"}, "logo": {"type": ["string", "null"]}}}}}}}}},
    "404": {"description": "No such payment, or it is older than a day"},
    **{k: TRANSCRIBE_RESPONSES[k] for k in ("429", "503")},
}
LOOK_RESPONSES = {
    "200": {"description": "Paid or not yet",
            "content": {"application/json": {"schema": {
                "type": "object", "required": ["request_id", "paid"],
                "properties": {"request_id": {"type": "string"}, "paid": {"type": "boolean"}}}}}},
    "404": PAY_RESPONSES["404"],
    **{k: TRANSCRIBE_RESPONSES[k] for k in ("429", "503")},
}

READY_RESPONSES = {
    "200": {"description": "Recognizer ready"},
    "503": {"description": "Recognizer not ready; same body shape with status=not_ready"},
}


def install_bearer_security(app) -> None:
    """Describe the sign-in bearer requirement on /v1/transcribe (health/readiness stay public)."""
    from fastapi.openapi.utils import get_openapi

    def custom():
        if app.openapi_schema:
            return app.openapi_schema
        schema = get_openapi(title=app.title, version=app.version, routes=app.routes)
        schema.setdefault("components", {})["securitySchemes"] = {
            "bearerAuth": {"type": "http", "scheme": "bearer", "bearerFormat": "JWT",
                           "description": "Firebase Authentication ID token of a user with a confirmed email."}}
        for path, method in (("/v1/account", "get"), ("/v1/warm", "get"), ("/v1/transcribe", "post"), ("/v1/text", "post"),
                             ("/v1/checkout", "post"), ("/v1/checkout/{checkout_id}", "post")):
            schema["paths"][path][method]["security"] = [{"bearerAuth": []}]
        app.openapi_schema = schema
        return schema

    app.openapi = custom
