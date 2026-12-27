"""Google's sign-in service, asked with our own small service account (it may change accounts and nothing else).

The confirmation email (app/mail.py) and paid plans (app/pay.py) need it. The key lives only in the server's settings.
"""

from __future__ import annotations

import json
import threading
import time

import httpx

TOKEN = "https://oauth2.googleapis.com/token"
ACCOUNTS = "https://identitytoolkit.googleapis.com/v1/projects/{}/accounts:{}"


class Accounts:
    def __init__(self, project: str, account: str, *, client: httpx.Client | None = None) -> None:
        self._project, self._account = project, json.loads(account)
        self._http = client or httpx.Client(timeout=8)
        self._token, self._until, self._lock = "", 0.0, threading.Lock()

    def _access(self) -> str:
        import jwt

        with self._lock:
            now = time.time()
            if now > self._until - 60:
                claims = {"iss": self._account["client_email"], "aud": TOKEN, "iat": int(now), "exp": int(now) + 3600,
                          "scope": "https://www.googleapis.com/auth/identitytoolkit"}
                r = self._http.post(TOKEN, data={"grant_type": "urn:ietf:params:oauth:grant-type:jwt-bearer",
                                                 "assertion": jwt.encode(claims, self._account["private_key"], algorithm="RS256")})
                r.raise_for_status()
                self._token, self._until = r.json()["access_token"], now + int(r.json()["expires_in"])
            return self._token

    def _google(self, what: str, body: dict) -> dict:
        r = self._http.post(ACCOUNTS.format(self._project, what), headers={"Authorization": "Bearer " + self._access()}, json=body)
        r.raise_for_status()
        return r.json()
