"""The confirmation email in our own design. Firebase does not let the text of its own one be changed.

Google makes the link (`returnOobLink`), Gmail delivers it. Off until all three settings are there; the apps then use
Firebase's plain email, and they do the same whenever this one does not go out. No address is logged or kept.
"""

from __future__ import annotations

import html
import logging
import smtplib
import ssl
from email.message import EmailMessage
from pathlib import Path
from urllib.parse import parse_qs, urlencode, urlsplit

import httpx

from . import errors
from .errors import ApiError
from .google import Accounts

log = logging.getLogger("zev.mail")

PAGE = "https://zev-voice.vercel.app/auth"  # site/app/auth: waits for a tap, because mail scanners open links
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


class ConfirmationMail(Accounts):
    def __init__(self, project: str, account: str, user: str, password: str, *, client: httpx.Client | None = None) -> None:
        super().__init__(project, account, client=client)
        self._user, self._password = user, password

    def link(self, email: str) -> str:
        r = self._google("sendOobCode", {"requestType": "VERIFY_EMAIL", "email": email, "returnOobLink": True})
        code = parse_qs(urlsplit(r["oobLink"]).query)["oobCode"][0]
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
