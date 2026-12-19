"""Proves the no-temp-file guard in test_api would catch Starlette's disk spooling.

If someone swaps our in-memory parser for request.form(), the guard must fail.
"""

import pytest
from fastapi import FastAPI, Request
from fastapi.testclient import TestClient

from tests.conftest import make_wav


def test_guard_catches_starlette_form_spooling(monkeypatch):
    import starlette.formparsers as sf

    def boom(*a, **k):
        raise AssertionError("temporary file created")

    monkeypatch.setattr(sf, "SpooledTemporaryFile", boom)

    app = FastAPI()

    @app.post("/form")
    async def form(request: Request):
        await request.form()
        return {}

    with TestClient(app, raise_server_exceptions=True) as c:
        with pytest.raises(AssertionError, match="temporary file created"):
            c.post("/form", files={"audio": ("a.wav", make_wav(0.2), "audio/wav")})
