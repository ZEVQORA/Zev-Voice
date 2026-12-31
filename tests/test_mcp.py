"""The MCP server for the user's own ChatGPT or Claude. The database is stood in for here; its rules are tested in test_firebase.py."""

import json
import logging
import time

import httpx
import jwt
import pytest
from fastapi.testclient import TestClient

from app import mcp
from app.auth import FirebaseAuth
from app.config import Settings
from app.main import create_app
from tests.test_firebase import BASE, KEY, PROJECT, claims
from tests.test_mail import ACCOUNT

TEXT = "Хэн бэ: Тэмүүлэн, 10-р ангийн сурагч"


class Database:
    """Firestore as far as this uses it."""

    def __init__(self):
        self.docs, self.down = {}, False

    def __call__(self, request: httpx.Request) -> httpx.Response:
        if "signInWithCustomToken" in str(request.url):
            said = jwt.decode(json.loads(request.content)["token"], options={"verify_signature": False})
            assert said["uid"] == "zev-mcp" and said["claims"] == {"mcp": True}
            return httpx.Response(200, json={"idToken": "writer", "expiresIn": "3600"})
        assert request.headers["authorization"] == "Bearer writer"
        if self.down:
            return httpx.Response(503)
        uid = request.url.path.rsplit("/", 1)[1]
        if request.method == "DELETE":
            self.docs.pop(uid, None)
        elif request.method == "PATCH":
            if uid not in self.docs and request.url.params.get("currentDocument.exists"):
                return httpx.Response(404)
            fields = json.loads(request.content)["fields"]
            assert request.url.params.get_list("updateMask.fieldPaths") == list(fields)
            self.docs.setdefault(uid, {}).update(fields)
        elif uid not in self.docs:
            return httpx.Response(404)
        return httpx.Response(200, json={"fields": self.docs.get(uid, {})})


@pytest.fixture
def db():
    return Database()


@pytest.fixture
def api(db, monkeypatch):
    auth = FirebaseAuth(PROJECT)
    monkeypatch.setattr(auth, "_jwks", type("Keys", (), {"get_signing_key_from_jwt": lambda self, token: KEY.public_key()})())
    inbox = mcp.Inbox(PROJECT, json.loads(ACCOUNT), "web-key", httpx.Client(transport=httpx.MockTransport(db)))
    return TestClient(create_app(Settings.from_env(BASE | {"ZEV_RATE_LIMIT_BURST_10S": "20"}), auth=auth, inbox=inbox))


def me(sub="user123"):
    return {"Authorization": "Bearer " + jwt.encode(claims(sub=sub), KEY, algorithm="RS256")}


def path(api, sub="user123"):
    url = api.post("/v1/link", headers=me(sub)).json()["url"]
    assert url.startswith("https://api.zev-voice.xyz/mcp/")
    return url.removeprefix("https://api.zev-voice.xyz")


def say(api, at, method, params=None, headers=None, **over):
    return api.post(at, json={"jsonrpc": "2.0", "id": 1, "method": method, "params": params or {}} | over, headers=headers)


CALL = {"name": "save_about_me", "arguments": {"text": TEXT}}


def test_from_the_assistant_to_the_app_and_gone(api, db, caplog):
    caplog.set_level(logging.INFO)
    at = path(api)
    assert api.get("/v1/about", headers=me()).json() | {"request_id": 0} == {"request_id": 0, "linked": True, "text": None, "at": None}
    hello = say(api, at, "initialize", {"protocolVersion": "2025-06-18", "capabilities": {}, "clientInfo": {"name": "x", "version": "1"}}).json()["result"]
    assert hello["protocolVersion"] == "2025-06-18" and hello["capabilities"] == {"tools": {}} and "resultType" not in hello
    note = api.post(at, json={"jsonrpc": "2.0", "method": "notifications/initialized"})
    assert note.status_code == 202 and note.content == b""
    [tool] = say(api, at, "tools/list").json()["result"]["tools"]
    assert tool["name"] == "save_about_me" and {type(tool["annotations"][k]) for k in ("readOnlyHint", "destructiveHint", "openWorldHint")} == {bool}
    assert say(api, at, "tools/call", CALL).json()["result"] == {"content": [{"type": "text", "text": mcp.SAVED}], "isError": False}
    got = api.get("/v1/about", headers=me()).json()
    assert got["text"] == TEXT and abs(got["at"] - time.time()) < 5
    kept = json.dumps(db.docs, ensure_ascii=False)
    assert "Тэмүүлэн" not in kept and at.split("-", 1)[1] not in kept, "neither the text nor the link can be read in the database"
    ours = "\n".join(r.getMessage() for r in caplog.records if r.name.startswith("zev"))  # not the test's own client
    assert at[5:] not in ours and "/mcp/..." in ours and "Тэмүүлэн" not in ours
    assert api.get("/v1/about", headers=me("other")).json()["text"] is None and api.get("/v1/about").status_code == 401
    assert api.delete("/v1/about", headers=me()).json()["linked"] is True
    assert api.get("/v1/about", headers=me()).json()["text"] is None
    assert say(api, at, "tools/call", CALL).status_code == 200, "the link goes on"
    assert api.delete("/v1/about?link=true", headers=me()).json()["linked"] is False and db.docs == {}
    assert say(api, at, "tools/list").status_code == 404


def test_only_the_newest_link_opens(api):
    old, new = path(api), path(api)
    assert say(api, old, "tools/list").status_code == 404 and say(api, new, "tools/list").status_code == 200
    for bad in ("/mcp/user123-" + "a" * 32, "/mcp/user123", "/mcp/a..b-" + "a" * 32, "/mcp/nobody-" + "a" * 32, new + "x"):
        assert say(api, bad, "tools/list").status_code == 404
    assert api.get(new).status_code == api.delete(new).status_code == 405
    assert say(api, new, "tools/list", headers={"Origin": "http://evil.example"}).status_code == 403
    assert say(api, new, "tools/list", headers={"Origin": "https://chatgpt.com"}).status_code == 200


def test_the_newest_version_of_the_protocol(api):
    at, meta = path(api), {"_meta": {mcp.META: mcp.NEW}}
    head = lambda method, **more: {"MCP-Protocol-Version": mcp.NEW, "Mcp-Method": method} | more
    found = say(api, at, "server/discover", meta, head("server/discover")).json()["result"]
    assert found["resultType"] == "complete" and mcp.NEW in found["supportedVersions"] and found["cacheScope"] == "public"
    assert say(api, at, "tools/list", meta, head("tools/list")).json()["result"]["ttlMs"] > 0
    assert say(api, at, "tools/call", CALL | meta, head("tools/call", **{"Mcp-Name": "save_about_me"})).json()["result"]["resultType"] == "complete"
    r = say(api, at, "tools/call", CALL | meta, head("tools/call", **{"Mcp-Name": "other"}))
    assert (r.status_code, r.json()["error"]["code"]) == (400, -32020)
    r = say(api, at, "tools/list", {"_meta": {mcp.META: "1900-01-01"}})
    assert (r.status_code, r.json()["error"]["code"]) == (400, -32022) and mcp.NEW in r.json()["error"]["data"]["supported"]
    assert say(api, at, "nothing", meta, head("nothing")).status_code == 404


def test_what_is_no_message_or_no_text(api, db):
    at = path(api)
    for raw in (b"", b"[]", b"{", b'{"jsonrpc":"1.0"}', b"1"):
        assert api.post(at, content=raw).status_code == 400
    for arguments in ({}, {"text": ""}, {"text": " "}, {"text": 1}, {"text": "а" * 1501}, [], None):
        assert say(api, at, "tools/call", {"name": "save_about_me", "arguments": arguments}).json()["result"]["isError"] is True
    assert say(api, at, "tools/call", {"name": "delete_everything"}).json()["error"]["code"] == -32602
    assert say(api, at, "prompts/list").json()["error"]["code"] == -32601
    assert say(api, at, "initialize", {"protocolVersion": "2099-01-01"}).json()["result"]["protocolVersion"] == mcp.OLD[0]


def test_when_the_database_is_away_the_assistant_and_the_app_are_told(api, db, monkeypatch):
    at = path(api)
    monkeypatch.setattr(mcp.Inbox, "whose", lambda self, token: "user123")
    db.down = True
    assert say(api, at, "tools/call", CALL).json()["result"] == {"content": [{"type": "text", "text": mcp.UNSAVED}], "isError": True}
    assert api.get("/v1/about", headers=me()).status_code == api.post("/v1/link", headers=me()).status_code == 503


def test_after_a_week_it_is_not_shown(api, monkeypatch):
    say(api, path(api), "tools/call", CALL)
    monkeypatch.setattr(mcp, "KEPT", -10)
    assert api.get("/v1/about", headers=me()).json()["text"] is None
