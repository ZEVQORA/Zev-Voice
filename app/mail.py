"""The two emails of an account in our own design: confirm the address, choose a new password.

Google makes the link (`returnOobLink`), Resend delivers it (ZEV_RESEND_API_KEY) or our own mailbox (`server`). Off until all three settings are there; the apps then use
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
from collections.abc import Callable
from email.message import EmailMessage
from email.utils import formatdate, make_msgid
from pathlib import Path
from urllib.parse import parse_qs, urlencode, urlsplit

import httpx

from . import errors
from .errors import ApiError
from .google import Accounts

log = logging.getLogger("zev.mail")

#: Our mailbox's own server looks at every letter for 12-14 seconds before it goes on (two letters, 2026-12-28), and lets 20 an hour out.
RESEND = "https://api.resend.com/emails"
PAGE = "https://zev-voice.xyz/auth"  # site/app/auth: waits for a tap, because mail scanners open links
# What Google calls it: (what our page calls it, subject, design, the same in plain text)
KINDS = {
    "VERIFY_EMAIL": ("verifyEmail", "Zev Voice: имэйлээ баталгаажуулна уу", "confirm-email.html", "Тавтай морил!\n\nИмэйлээ баталгаажуулаад Zev Voice-той ярьж бичиж эхлээрэй:\n{}\n\nТа бүртгүүлээгүй бол энэ захидлыг орхиход болно.\n"),
    "PASSWORD_RESET": ("resetPassword", "Zev Voice: нууц үгээ солих", "reset-email.html",
                       "Нууц үгээ солиё\n\nЭнэ холбоосоор орж шинэ нууц үгээ оруулна уу:\n{}\n\nТа хүсээгүй бол энэ захидлыг орхиход болно. Нууц үг хэвээрээ үлдэнэ.\n"),
}
#: Google's words for "there is nobody to write to". The one who asked is not told.
NOBODY = ("EMAIL_NOT_FOUND", "USER_NOT_FOUND", "USER_DISABLED", "INVALID_EMAIL", "RESET_PASSWORD_EXCEED_LIMIT")  # the last: they have just got one


def server(sender: str) -> str:
    """Where a mailbox is sent from, and the only place that its password goes: Gmail, or for info@zev-voice.xyz Namecheap Private Email."""
    return "smtp.gmail.com" if sender.lower().endswith("@gmail.com") else "mail.privateemail.com"


def letter(sender: str, to: str, subject: str) -> EmailMessage:
    """An email without a date and an id of its own domain looks like spam."""
    m = EmailMessage()
    m["Subject"], m["From"], m["To"] = subject, f"Zev Voice <{sender}>", to
    m["Date"], m["Message-ID"] = formatdate(), make_msgid(domain=sender.rpartition("@")[2])
    return m


def message(sender: str, to: str, link: str, kind: str = "VERIFY_EMAIL") -> EmailMessage:
    _, subject, design, plain = KINDS[kind]
    m = letter(sender, to, subject)
    m.set_content(plain.format(link))
    body = Path(__file__).with_name(design).read_text(encoding="utf-8").replace("%LINK%", html.escape(link)).replace("%EMAIL%", html.escape(to))
    m.add_alternative(body, subtype="html")
    return m


#: What stands around an admin's own words in the emails to the waiting list and the testers, in the two languages of its page.
AROUND = {
    "mn": {"BUTTON": "Zev Voice татах", "WHY": "Та Zev Voice нээгдэхэд мэдэгдэл авахыг хүссэн тул энэ захидлыг нэг удаа явууллаа.", "TEST": "Та Android дээр туршихаар бүртгүүлсэн тул туршилтын мэдээ авч байна.", "LEAVE": "Тестлэгчээс гарах", "MADE": "Zev Voice, ZEVQORA стартапын бүтээгдэхүүн", "PRIVACY": "Нууцлал"},
    "en": {"BUTTON": "Get Zev Voice", "WHY": "You asked to hear when Zev Voice opens. This is the only email we send for that.", "TEST": "You signed up to test Zev Voice on Android, so you get news of the test.", "LEAVE": "Stop testing", "MADE": "Zev Voice, made by the startup ZEVQORA", "PRIVACY": "Privacy"},
}

TO_ADMIN = {"BUTTON": "Самбар нээх", "WHY": "Та Zev Voice-ийн админ тул энэ мэдэгдлийг авлаа. Хэн болох нь бүртгэгддэггүй, зөвхөн тоо."}
TO_BUYER = {"BUTTON": "Миний бүртгэл", "WHY": "Та Zev Voice-ийн багц авсан тул энэ захидлыг явууллаа. Асуух зүйл байвал шууд хариу бичээрэй."}


def bill(sender: str, to: str, plan: str, amount: int, until: int, number: int) -> EmailMessage:
    """After a payment: what it was for and how long it lasts."""
    end, name = time.gmtime(until + 8 * 3600), plan.title()  # the date in Ulaanbaatar
    text = (f"Төлбөр орлоо, {name} нээгдлээ. Утас, компьютер дээр тань 2 минутын дотор харагдана.\n\nБагц: {name}\nТөлсөн дүн: {format(amount, ',')}₮\n"
            f"Дуусах өдөр: {time.strftime('%Y.%m.%d', end)}\nДугаар: {number}\n\nНэг удаагийн төлбөр. Өөрөө дахин хасагдахгүй.")
    return notice(sender, to, f"Zev Voice: {name} нээгдлээ", text, "mn", around=TO_BUYER, page="account")


def notice(sender: str, to: str, subject: str, text: str, language: str, tester: str | None = None, admin: bool = False, around: dict | None = None, page: str = "download") -> EmailMessage:
    """`tester`: their place on the list, which nobody can guess. With it they can leave. `admin`: something happened, and the button leads to the dashboard."""
    m, link, around = letter(sender, to, subject), "https://zev-voice.xyz/" + ("admin" if admin else page), dict(AROUND[language]) | (TO_ADMIN if admin else around or {})
    test, leave, stop = around.pop("TEST"), around.pop("LEAVE"), f"https://zev-voice.xyz/test?leave={tester}"
    if tester:
        around["WHY"] = test
        m["List-Unsubscribe"] = f"<{stop}>"
    m.set_content(f"{text}\n\n{around['BUTTON']}: {link}\n\n{around['WHY']}\n" + (f"{leave}: {stop}\n" if tester else ""))
    body = Path(__file__).with_name("notice-email.html").read_text(encoding="utf-8").replace("%LINK%", link)
    if admin:  # no laughing Temuge above bad news
        body = "\n".join(row for row in body.split("\n") if "welcome.jpg" not in row)
    for name, value in around.items():
        body = body.replace(f"%{name}%", html.escape(value) + (f'<br><a href="{stop}" style="color:#33507f">{html.escape(leave)}</a>' if tester and name == "WHY" else ""))
    m.add_alternative(body.replace("%TITLE%", html.escape(subject)).replace("%TEXT%", html.escape(text).replace("\n", "<br>")), subtype="html")
    return m


def trouble(exc: Exception) -> ApiError:
    """What an admin is told when an email did not go: only they can change a password that the mail server does not take."""
    if isinstance(exc, smtplib.SMTPAuthenticationError):
        return ApiError(502, errors.MAIL_SIGN_IN, "The mail server refused ZEV_MAIL_USER with ZEV_MAIL_PASSWORD")
    return ApiError(503, errors.MAIL_UNAVAILABLE, "The email could not be sent")


class Allowance:
    """How many emails that anybody can ask for go out in a day: few to one address, and never so many that the mail server stops
    the rest. Resets and confirmations each have their own, so that one cannot use up the other. Counted in this process only. Above it the apps ask Firebase, which has limits of its own."""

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

    def __init__(self, project: str, account: str, user: str, password: str, quick: str | None = None, *, client: httpx.Client | None = None) -> None:
        super().__init__(project, account, client=client)
        self._quick, self._links = quick, {}
        if quick:
            self.LEAST = 2.5
        self._user, self._password, self._allowance, self._confirming = user, password, Allowance(), Allowance(all_=200)

    def link(self, email: str, kind: str = "VERIFY_EMAIL") -> str:
        r = self._google("sendOobCode", {"requestType": kind, "email": email, "returnOobLink": True})
        code = parse_qs(urlsplit(r["oobLink"]).query)["oobCode"][0]
        return PAGE + "?" + urlencode({"mode": KINDS[kind][0], "oobCode": code})

    def _deliver(self, make: Callable[[], EmailMessage]) -> None:
        """`make` asks Google for the link, so it runs only when the mail server has let us in. Google refuses another email to the
        same address right after a link: made too early, it would keep Firebase's own email from going out instead."""
        threading.Thread(target=self._ready, daemon=True).start()  # Google's token meanwhile: both take a second
        with smtplib.SMTP_SSL(server(self._user), 465, timeout=10, context=ssl.create_default_context()) as s:
            s.login(self._user, self._password)
            s.send_message(make())

    def _ready(self) -> None:
        try:
            self._access()
        except Exception as exc:  # `link` meets the same trouble and says so
            log.info("google_not_ready type=%s", type(exc).__name__)

    def _same(self, email: str, kind: str) -> str:
        """The link, and for a minute the same one: Google refuses a second so soon (after 37 s, not after 61), and then "send again" sent nothing. In memory only."""
        now, who = time.time(), (kind, email.lower())
        self._links = {k: v for k, v in self._links.items() if v[0] > now - 75}
        if who not in self._links:
            self._links[who] = (now, self.link(email, kind))
        return self._links[who][1]

    def _write(self, email: str, kind: str) -> None:
        """One of the two letters of an account, the quick way first."""
        self._go(lambda: message(self._user, email, self._same(email, kind), kind))

    def receipt(self, email: str, *said) -> None:
        self._go(lambda: bill(self._user, email, *said))

    def _go(self, make: Callable[[], EmailMessage]) -> None:
        if self._quick:
            m = make()
            plain, page = (m.get_body((k,)).get_content() for k in ("plain", "html"))
            try:
                self._http.post(RESEND, headers={"Authorization": "Bearer " + self._quick}, json={
                    "from": m["From"], "to": [m["To"]], "subject": m["Subject"], "text": plain, "html": page}).raise_for_status()
                return
            except httpx.HTTPError as exc:  # also when the day's 100 are used up: our mailbox takes it
                log.warning("quick_mail_failed type=%s status=%s", type(exc).__name__, getattr(getattr(exc, "response", None), "status_code", 0))
        self._deliver(make)

    def send(self, email: str) -> None:
        if not self._confirming.take(email):
            raise ApiError(503, errors.MAIL_UNAVAILABLE, "Enough emails for today")
        try:
            self._write(email, "VERIFY_EMAIL")
        except Exception as exc:  # the type only: the text of an SMTP error can hold the address
            log.warning("confirmation_mail_failed type=%s", type(exc).__name__)
            raise ApiError(503, errors.MAIL_UNAVAILABLE, "The email could not be sent") from None

    def notice(self, email: str, subject: str, text: str, language: str, tester: str | None = None) -> None:
        """An admin's words to one person on the waiting list, to one tester, or to themselves to see it first. app/waitlist.py."""
        self._deliver(lambda: notice(self._user, email, subject, text, language, tester))

    def alarm(self, said: list[tuple[str, str]]) -> None:
        """Something happened that every admin should hear about now. app/alarm.py."""
        subject = "Zev Voice: " + said[0][0] + (f", бас {len(said) - 1}" if len(said) > 1 else "")
        text = "\n\n".join(words if len(said) == 1 else f"{what}. {words}" for what, words in said)
        for email in self.admins():
            self._deliver(lambda: notice(self._user, email, subject, text, "mn", admin=True))

    def reset(self, email: str) -> None:
        """Anybody may ask for any address, so nothing here tells whether it has an account: no error, no other answer."""
        if not self._allowance.take(email):
            raise ApiError(503, errors.MAIL_UNAVAILABLE, "Enough emails for today")
        try:
            try:
                try:
                    self._write(email, "PASSWORD_RESET")
                except OSError as exc:  # every SMTP error is one, Google's are not
                    log.warning("reset_mail_failed type=%s", type(exc).__name__)
                    self._google("sendOobCode", {"requestType": "PASSWORD_RESET", "email": email})  # Firebase's own one goes out
            except httpx.HTTPStatusError as exc:
                if exc.response.status_code != 400 or not exc.response.json()["error"]["message"].startswith(NOBODY):
                    raise
        except Exception as exc:
            log.warning("reset_mail_unavailable type=%s", type(exc).__name__)
            raise ApiError(503, errors.MAIL_UNAVAILABLE, "The email could not be sent") from None
