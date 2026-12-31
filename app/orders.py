"""Private Firestore documents for Byl. The API signs in as a dedicated writer, never as the buyer."""

from __future__ import annotations

import threading
import time

import httpx
import jwt

SIGN_IN = "https://identitytoolkit.googleapis.com/v1/accounts:signInWithCustomToken"
FIRESTORE = "https://firestore.googleapis.com/v1/"


class Orders:
    WHO, CLAIMS = "zev-byl-orders", {"byl_writer": True}

    def __init__(self, project: str, account: dict, key: str, http: httpx.Client):
        self.root = f"projects/{project}/databases/(default)/documents"
        self.account, self.key, self.http = account, key, http
        self.token, self.expires, self.lock = "", 0, threading.Lock()

    def _headers(self) -> dict:
        with self.lock:
            now = int(time.time())
            if now >= self.expires:
                email = self.account["client_email"]
                assertion = jwt.encode({
                    "iss": email, "sub": email, "iat": now, "exp": now + 300,
                    "aud": "https://identitytoolkit.googleapis.com/google.identity.identitytoolkit.v1.IdentityToolkit",
                    "uid": self.WHO, "claims": self.CLAIMS,
                }, self.account["private_key"], algorithm="RS256")
                result = self.http.post(SIGN_IN, params={"key": self.key}, timeout=1.5,
                                        json={"token": assertion, "returnSecureToken": True}).raise_for_status().json()
                self.token, self.expires = result["idToken"], now + int(result["expiresIn"]) - 120
            return {"Authorization": "Bearer " + self.token}

    def get(self, key: str) -> tuple[dict, str | None]:
        r = self.http.get(FIRESTORE + self.root + "/voice_byl/" + key, headers=self._headers(), timeout=1.5)
        if r.status_code == 404:
            return {}, None
        doc = r.raise_for_status().json()
        return {k: int(v["integerValue"]) if "integerValue" in v else next(iter(v.values()))
                for k, v in doc["fields"].items()}, doc["updateTime"]

    def commit(self, *changes: tuple[str, dict, str | None]) -> bool:
        """Compare-and-set all documents together. A missing version requires a new document."""
        def field(v):
            if isinstance(v, bool):
                return {"booleanValue": v}
            return {"integerValue": str(v)} if isinstance(v, int) else {"stringValue": v}

        writes = [{"update": {"name": self.root + "/voice_byl/" + key,
                              "fields": {k: field(v) for k, v in row.items()}},
                   "currentDocument": {"updateTime": version} if version else {"exists": False}}
                  for key, row, version in changes]
        r = self.http.post(FIRESTORE + self.root + ":commit", headers=self._headers(), json={"writes": writes}, timeout=1.5)
        if r.status_code in (400, 409) and r.json().get("error", {}).get("status") in ("ALREADY_EXISTS", "FAILED_PRECONDITION", "ABORTED"):
            return False
        r.raise_for_status()
        return True
