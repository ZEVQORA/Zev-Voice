"""Google's sign-in service, asked with our own small service account (it may change accounts and nothing else).

Our emails (app/mail.py), paid plans (app/pay.py) and the number of accounts in the dashboard need it. The key lives only in the server's settings.
"""

from __future__ import annotations

import json
import threading
import time

import httpx

from . import plans

TOKEN = "https://oauth2.googleapis.com/token"
ACCOUNTS = "https://identitytoolkit.googleapis.com/v1/projects/{}/accounts:{}"

#: Accounts of our own services: the site's counter and the waiting list.
OURS = ("@zev-voice.firebaseapp.com", ".invalid")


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

    def everybody(self) -> dict:
        """Who has an account, the newest 200 with their address, how many there are, and everybody who bought a plan. For an admin only.
        The dashboard's own list starts with the first use of the app: somebody who has just paid is not in it yet."""
        found = self._found()
        bought = [(u, plans.claims_of(u)) for u in found]
        return {"plans": [{"uid": u["localId"], "email": u["email"], "plan": plans.of(c), "until": int(c.get("until") or 0), "paid": len(c["paid"]) if isinstance(c.get("paid"), list) else 0}
                          for u, c in bought if plans.of(c) != "free"], "all": len(found), "confirmed": sum(u.get("emailVerified") is True for u in found), "people": [
            {"uid": u["localId"], "email": u["email"], "confirmed": u.get("emailVerified") is True, "since": int(u.get("createdAt") or 0) // 1000,
             "last": int(u.get("lastLoginAt") or 0) // 1000} for u in found[:200]]}

    def admins(self) -> list[str]:
        """The addresses of those who may see the dashboard: they are told when something happens."""
        return [u["email"] for u in self._found() if u.get("emailVerified") is True and plans.claims_of(u).get("admin") is True]

    def _found(self) -> list[dict]:
        """Everybody with an address, the newest first."""
        def people(start: int = 0) -> list[dict]:
            return self._google("query", {"returnUserInfo": True, "limit": "500", "offset": str(start), "sortBy": "CREATED_AT", "order": "DESC"}).get("userInfo", [])

        found, start, page = [], 0, people()
        while page and start < 20_000:
            found, start = found + [u for u in page if u.get("email") and not u["email"].endswith(OURS)], start + len(page)
            page = people(start) if len(page) == 500 else []
        return found

    def _google(self, what: str, body: dict) -> dict:
        r = self._http.post(ACCOUNTS.format(self._project, what), headers={"Authorization": "Bearer " + self._access()}, json=body)
        r.raise_for_status()
        return r.json()
