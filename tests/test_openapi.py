"""docs/openapi.json must match the running code."""

import importlib.util
from pathlib import Path

from app.errors import AUDIO_EMPTY
from app.openapi_spec import ERROR_CODES

ROOT = Path(__file__).resolve().parents[1]


def _export():
    spec = importlib.util.spec_from_file_location("export_openapi", ROOT / "scripts" / "export_openapi.py")
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def test_docs_openapi_is_in_sync():
    committed = (ROOT / "docs" / "openapi.json").read_text(encoding="utf-8")
    assert committed == _export().render(), "run: python scripts/export_openapi.py"


def test_routes_and_multipart_fields():
    spec = _export().build()
    assert set(spec["paths"]) == {"/healthz", "/readyz", "/v1/config", "/v1/account", "/v1/heard", "/v1/code", "/v1/link", "/v1/about", "/v1/report", "/v1/words", "/v1/confirm-email", "/v1/reset-password", "/v1/people", "/v1/waitlist", "/v1/checkout", "/v1/checkout/{checkout_id}", "/v1/pay/{reference}", "/v1/warm", "/v1/transcribe", "/v1/text"}
    body = spec["paths"]["/v1/transcribe"]["post"]["requestBody"]["content"]["multipart/form-data"]["schema"]
    assert body["required"] == ["audio"]
    assert set(body["properties"]) == {"audio", "output_language", "style", "mock_scenario", "words"}
    assert AUDIO_EMPTY in ERROR_CODES
