"""The two emails of an account in our own design: confirm the address, choose a new password.

Google makes the link (`returnOobLink`), Gmail delivers it. Off until all three settings are there; the apps then use
Firebase's plain email, and they do the same whenever this one does not go out. No address is logged or kept.
"""

from __future__ import annotations

import hashlib
import html
import logging
import os
import smtplib
import ssl
import threading
import time
from collections import Counter
from email.message import EmailMessage
from pathlib import Path
from urllib.parse import parse_qs, urlencode, urlsplit

import httpx

from . import errors
from .errors import ApiError
from .google import Accounts

log = logging.getLogger("zev.mail")

PAGE = "https://zev-voice.vercel.app/auth"  # site/app/auth: waits for a tap, because mail scanners open links
# What Google calls it: (what our page calls it, subject, design, the same in plain text)
KINDS = {
    "VERIFY_EMAIL": ("verifyEmail", "Zev Voice: имэйлээ баталгаажуулна уу", "confirm-email.html", "Тавтай морил!\n\nИмэйлээ баталгаажуулаад Zev Voice-той ярьж бичиж эхлээрэй:\n{}\n\nТа бүртгүүлээгүй бол энэ захидлыг орхиход болно.\n"),
    "PASSWORD_RESET": ("resetPassword", "Zev Voice: нууц үгээ солих", "reset-email.html",
                       "Нууц үгээ солиё\n\nЭнэ холбоосоор орж шинэ нууц үгээ оруулна уу:\n{}\n\nТа хүсээгүй бол энэ захидлыг орхиход болно. Нууц үг хэвээрээ үлдэнэ.\n"),
}
#: Google's words for "there is nobody to write to". The one who asked is not told.
NOBODY = ("EMAIL_NOT_FOUND", "USER_NOT_FOUND", "USER_DISABLED", "INVALID_EMAIL")


def message(sender: str, to: str, link: str, kind: str = "VERIFY_EMAIL") -> EmailMessage:
    _, subject, design, plain = KINDS[kind]
    m = EmailMessage()
    m["Subject"], m["From"], m["To"] = subject, f"Zev Voice <{sender}>", to
    m.set_content(plain.format(link))
    body = Path(__file__).with_name(design).read_text(encoding="utf-8").replace("%LINK%", html.escape(link)).replace("%EMAIL%", html.escape(to))
    m.add_alternative(body, subtype="html")
    return m


class Allowance:
    """How many reset emails go out in a day: few to one address, and never so many that Gmail stops the confirmations too.
    Counted in this process only. Above it the apps ask Firebase, which has limits of its own."""

    def __init__(self, each: int = 5, all_: int = 150) -> None:
        self._each, self._all, self._salt, self._lock = each, all_, os.urandom(16), threading.Lock()
        self._day, self._count = 0, Counter()

    def take(self, email: str) -> bool:
        who, day = hashlib.blake2b(email.lower().encode(), key=self._salt).digest(), int(time.time() // 86400)
        with self._lock:
            if day != self._day:
                self._day, self._count = day, Counter()
            if self._count[who] >= self._each or self._count[""] >= self._all:
                return False
            self._count[who] += 1
            self._count[""] += 1
            return True


class OwnMail(Accounts):
    #: A reset is answered after this many seconds, whether somebody has the address or not.
    LEAST = 4.0

    def __init__(self, project: str, account: str, user: str, password: str, *, client: httpx.Client | None = None) -> None:
        super().__init__(project, account, client=client)
        self._user, self._password, self._allowance = user, password, Allowance()

    def link(self, email: str, kind: str = "VERIFY_EMAIL") -> str:
        r = self._google("sendOobCode", {"requestType": kind, "email": email, "returnOobLink": True})
        code = parse_qs(urlsplit(r["oobLink"]).query)["oobCode"][0]
        return PAGE + "?" + urlencode({"mode": KINDS[kind][0], "oobCode": code})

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

    def reset(self, email: str) -> None:
        """Anybody may ask for any address, so nothing here tells whether it has an account: no error, no other answer."""
        if not self._allowance.take(email):
            raise ApiError(503, errors.MAIL_UNAVAILABLE, "Enough emails for today")
        try:
            try:
                link = self.link(email, "PASSWORD_RESET")
            except httpx.HTTPStatusError as exc:
                if exc.response.status_code == 400 and exc.response.json()["error"]["message"].startswith(NOBODY):
                    return
                raise
            try:
                self._deliver(message(self._user, email, link, "PASSWORD_RESET"))
            except Exception as exc:
                log.warning("reset_mail_failed type=%s", type(exc).__name__)
                self._google("sendOobCode", {"requestType": "PASSWORD_RESET", "email": email})  # Firebase's own one goes out
        except Exception as exc:
            log.warning("reset_mail_unavailable type=%s", type(exc).__name__)
            raise ApiError(503, errors.MAIL_UNAVAILABLE, "The email could not be sent") from None
