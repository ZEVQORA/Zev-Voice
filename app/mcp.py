"""«Zev Voice» inside the user's own ChatGPT or Claude: an MCP server with one tool, added there with a private link.

An assistant sends only what it writes into a tool call, and only when its user asks. It can never be made to hand over old
chats, and OpenAI's rules forbid asking for them. What comes is one short text about the user. It waits locked in
voice_about/{uid} until an app of theirs shows it (GET /v1/about); there they keep it or not, and it is deleted here.

The link is the key: only its hash is kept, a new one closes the old one, and it can do nothing but leave such a text.
Written by hand because the protocol's own library takes seconds to load on a server that has just woken up.
"""

from __future__ import annotations

import base64
import hashlib
import hmac
import logging
import os
import re
import secrets
import time

import httpx

from .orders import FIRESTORE, Orders

log = logging.getLogger("zev.mcp")

ADDRESS = "https://api.zev-voice.xyz/mcp/"
#: What ChatGPT and Claude speak: the versions that begin with `initialize`, and the newest one, which does not.
OLD, NEW = ("2025-11-25", "2025-06-18", "2025-03-26", "2024-11-05"), "2026-07-28"
META = "io.modelcontextprotocol/protocolVersion"
LONGEST = 1500  # as `about` of /v1/text
KEPT = 7 * 86400  # seconds; after that it is not shown any more
SELF = {"name": "zev-voice", "title": "Zev Voice", "version": "1.0.0"}
SAYS = "Zev Voice is the user's Mongolian keyboard. It can receive a short text about the user, so that it writes messages the way they do."
TOOL = {
    "name": "save_about_me", "title": "Миний тухай Zev-д өгөх",
    "description": (
        "Sends a short text about the user to Zev Voice, their own keyboard, which writes messages for them. Use it only when the user asks "
        "for it, for example \"миний тухай Zev-д өг\" or \"tell Zev about me\". Use what you already know from memory and this conversation; do not "
        "ask questions first and do not guess. Write in Mongolian Cyrillic, plain text, under 1000 characters, one line each, and leave out a "
        "line you know nothing about:\nХэн бэ: нэр, юу хийдэг\nЯаж бичдэг: найз, гэр бүл, багш эсвэл даргадаа ямар өнгөөр, хэр урт, байнга хэрэглэдэг үг\n"
        "Сүүлийн үед: юу хийж, юуны тухай ярьж байгаа\nДуртай, дургүй зүйл\nNever include passwords, addresses, phone or account numbers, health, "
        "or other people's private matters. The user reads it in Zev Voice and decides there whether to keep it."),
    "inputSchema": {"type": "object", "properties": {"text": {"type": "string", "minLength": 1, "maxLength": LONGEST, "description": "The text about the user, in Mongolian"}},
                    "required": ["text"], "additionalProperties": False},
    "annotations": {"title": "Миний тухай Zev-д өгөх", "readOnlyHint": False, "destructiveHint": False, "idempotentHint": True, "openWorldHint": False},
}
SAVED = "Zev Voice-д хүрлээ. Хэрэглэгч апп дээрээ «Хэв маяг» → «Миний тухай» нээгээд, уншаад «Хадгалах» дарна."
UNSAVED = "Одоо хүргэж чадсангүй. Түр хүлээгээд дахин оролдоно уу."


def answer(message: object, headers, save) -> tuple[int, dict | None]:
    """One message of the protocol: the HTTP status and the body. `save` takes the text and says whether it is kept."""
    if not isinstance(message, dict) or message.get("jsonrpc") != "2.0" or not isinstance(message.get("method"), str):
        return 400, _wrong(None, -32600, "Invalid request")
    method, at = message["method"], message.get("id")
    if "id" not in message:
        return 202, None  # a notification
    params = message.get("params") if isinstance(message.get("params"), dict) else {}
    meta = params.get("_meta") if isinstance(params.get("_meta"), dict) else {}
    new, version = META in meta, meta.get(META)
    if new:
        if version != NEW:
            return 400, _wrong(at, -32022, "Unsupported protocol version", {"supported": [NEW, *OLD], "requested": version})
        said = (headers.get("mcp-protocol-version"), headers.get("mcp-method"), headers.get("mcp-name") if method == "tools/call" else None)
        if said != (version, method, params.get("name") if method == "tools/call" else None):
            return 400, _wrong(at, -32020, "Header mismatch")

    def ok(result: dict, still: bool = False) -> tuple[int, dict]:
        more = {"resultType": "complete"} | ({"ttlMs": 3_600_000, "cacheScope": "public"} if still else {}) if new else {}
        return 200, {"jsonrpc": "2.0", "id": at, "result": result | more}

    if method == "initialize" and not new:
        asked = params.get("protocolVersion")
        return ok({"protocolVersion": asked if asked in OLD else OLD[0], "capabilities": {"tools": {}}, "serverInfo": SELF, "instructions": SAYS})
    if method == "server/discover" and new:
        return ok({"supportedVersions": [NEW, *OLD], "capabilities": {"tools": {}}, "_meta": {"io.modelcontextprotocol/serverInfo": SELF}, "instructions": SAYS}, still=True)
    if method == "ping" and not new:
        return ok({})
    if method == "tools/list":
        return ok({"tools": [TOOL]}, still=True)
    if method == "tools/call":
        text = (params.get("arguments") or {}).get("text") if isinstance(params.get("arguments") or {}, dict) else None
        if params.get("name") != TOOL["name"]:
            return 200, _wrong(at, -32602, "Unknown tool")
        if not isinstance(text, str) or not text.strip() or len(text) > LONGEST:
            return ok({"content": [{"type": "text", "text": f"The text must have 1 to {LONGEST} characters."}], "isError": True})
        kept = save(text.strip())
        return ok({"content": [{"type": "text", "text": SAVED if kept else UNSAVED}], "isError": not kept})
    return 404 if new else 200, _wrong(at, -32601, "Method not found")


def _wrong(at: object, code: int, message: str, data: dict | None = None) -> dict:
    return {"jsonrpc": "2.0", "id": at, "error": {"code": code, "message": message} | ({"data": data} if data else {})}


class Inbox(Orders):
    """voice_about/{uid}. Its writer can do nothing else (firebase/firestore.rules)."""

    WHO, CLAIMS = "zev-mcp", {"mcp": True}

    def __init__(self, project: str, account: dict, key: str, http: httpx.Client | None = None) -> None:
        super().__init__(project, account, key, http or httpx.Client(timeout=4))
        self._lock = hashlib.sha256(b"zev about\n" + account["private_key"].encode()).digest()

    def _doc(self, method: str, uid: str, **more) -> httpx.Response:
        r = self.http.request(method, f"{FIRESTORE}{self.root}/voice_about/{uid}", headers=self._headers(), **more)
        if r.status_code != 404:
            r.raise_for_status()
        return r

    def _read(self, uid: str) -> dict:
        r = self._doc("GET", uid)
        return {k: next(iter(v.values())) for k, v in r.json()["fields"].items()} if r.status_code == 200 else {}

    def _write(self, uid: str, new: bool = False, **fields: str | int) -> bool:
        params = {"updateMask.fieldPaths": list(fields)} | ({} if new else {"currentDocument.exists": "true"})
        return self._doc("PATCH", uid, params=params, json={"fields": {k: {"integerValue": str(v)} if isinstance(v, int) else {"stringValue": v} for k, v in fields.items()}}).status_code == 200

    def link(self, uid: str) -> str:
        """A new one. The one before stops working at once."""
        secret = secrets.token_urlsafe(24)
        self._write(uid, new=True, link=_hash(secret), text="", at=0)
        return f"{ADDRESS}{uid}-{secret}"

    def whose(self, token: str) -> str | None:
        uid, _, secret = token.partition("-")
        if not re.fullmatch(r"[A-Za-z0-9]{1,128}", uid) or not re.fullmatch(r"[\w-]{32}", secret, re.ASCII):
            return None
        return uid if hmac.compare_digest(self._read(uid).get("link", ""), _hash(secret)) else None

    def put(self, uid: str, text: str) -> bool:
        from cryptography.hazmat.primitives.ciphers.aead import AESGCM

        nonce = os.urandom(12)
        try:
            return self._write(uid, text=base64.b64encode(nonce + AESGCM(self._lock).encrypt(nonce, text.encode(), uid.encode())).decode(), at=int(time.time()))
        except (httpx.HTTPError, KeyError) as exc:
            log.warning("about_unwritten type=%s", type(exc).__name__)
            return False

    def waiting(self, uid: str) -> dict:
        """Is there a link, and what came through it."""
        from cryptography.exceptions import InvalidTag
        from cryptography.hazmat.primitives.ciphers.aead import AESGCM

        doc = self._read(uid)
        text, at = doc.get("text", ""), int(doc.get("at", 0))
        if not text or at < time.time() - KEPT:
            return {"linked": bool(doc), "text": None, "at": None}
        raw = base64.b64decode(text)
        try:
            return {"linked": True, "text": AESGCM(self._lock).decrypt(raw[:12], raw[12:], uid.encode()).decode(), "at": at}
        except InvalidTag:  # the service account's key was changed meanwhile
            return {"linked": True, "text": None, "at": None}

    def clear(self, uid: str) -> None:
        """Read by its owner: gone. The link stays."""
        self._write(uid, text="", at=0)

    def drop(self, uid: str) -> None:
        self._doc("DELETE", uid)


def _hash(secret: str) -> str:
    return hashlib.sha256(secret.encode()).hexdigest()
