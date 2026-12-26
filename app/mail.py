"""The confirmation email in our own design. Firebase does not let the text of its own one be changed.

Google makes the link (`returnOobLink`), Gmail delivers it. Off until all three settings are there; the apps then use
Firebase's plain email, and they do the same whenever this one does not go out. No address is logged or kept.
"""

from __future__ import annotations

import html
import json
import logging
import smtplib
import ssl
import threading
import time
from email.message import EmailMessage
from pathlib import Path
from urllib.parse import parse_qs, urlencode, urlsplit

import httpx

from . import errors
from .errors import ApiError

log = logging.getLogger("zev.mail")

PAGE = "https://zev-voice.vercel.app/auth"  # site/app/auth: waits for a tap, because mail scanners open links
TOKEN = "https://oauth2.googleapis.com/token"
USERS = "https://identitytoolkit.googleapis.com/v1/projects/{}/accounts:sendOobCode"
SUBJECT = "Zev Voice: имэйлээ баталгаажуулна уу"
_BODY = Path(__file__).with_name("confirm-email.html")
_PLAIN = "Тавтай морил!\n\nИмэйлээ баталгаажуулаад Zev Voice-той ярьж бичиж эхлээрэй:\n{}\n\nТа бүртгүүлээгүй бол энэ захидлыг орхиход болно.\n"


def message(sender: str, to: str, link: str) -> EmailMessage:
    m = EmailMessage()
    m["Subject"], m["From"], m["To"] = SUBJECT, f"Zev Voice <{sender}>", to
    m.set_content(_PLAIN.format(link))
    body = _BODY.read_text(encoding="utf-8").replace("%LINK%", html.escape(link)).replace("%EMAIL%", html.escape(to))
    m.add_alternative(body, subtype="html")
    return m


class ConfirmationMail:
    def __init__(self, project: str, account: str, user: str, password: str, *, client: httpx.Client | None = None) -> None:
        self._project, self._account = project, json.loads(account)
        self._user, self._password = user, password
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

    def link(self, email: str) -> str:
        r = self._http.post(USERS.format(self._project), headers={"Authorization": "Bearer " + self._access()},
                            json={"requestType": "VERIFY_EMAIL", "email": email, "returnOobLink": True})
        r.raise_for_status()
        code = parse_qs(urlsplit(r.json()["oobLink"]).query)["oobCode"][0]
        return PAGE + "?" + urlencode({"mode": "verifyEmail", "oobCode": code})

    def _deliver(self, m: EmailMessage) -> None:
        with smtplib.SMTP_SSL("smtp.gmail.com", 465, timeout=10, context=ssl.create_default_context()) as s:
            s.login(self._user, self._password)
            s.send_message(m)

    def send(self, email: str) -> None:
        try:
            self._deliver(message(self._user, email, self.link(email)))
        except Exception as exc:  # the type only: the text of an SMTP error can hold the address
            log.warning("confirmation_mail_failed type=%s", type(exc).__name__)
            raise ApiError(503, errors.MAIL_UNAVAILABLE, "The email could not be sent") from None
