"""Emails that an admin writes and sends from the dashboard, to two lists in Firestore.

`waitlist`, written by the page waitlist.zev-voice.xyz: people who asked for one email when Zev Voice opens, so each gets
one, ever. `voice_testers`, written by the site's /test: people who test on Android and get news of the test until they leave;
each gets the same words once. Both are read and marked with the admin's own sign-in, so firebase/firestore.rules decide who
may. Each person is marked before their email goes, and unmarked if it did not: nobody gets it twice, even when two admins
press at once. No address and no text is logged.
"""

from __future__ import annotations

import hashlib
import logging
import smtplib
from datetime import datetime, timedelta, timezone

import httpx

from . import errors
from .errors import ApiError
from .mail import OwnMail, trouble

log = logging.getLogger("zev.waitlist")

AT_ONCE = 10  # one call has to end before the server's minute is over
A_DAY = 300  # Gmail sends a few hundred a day, and confirmations and new passwords need some of them
#: A trial Private Email sends 20 an hour (a paid one 500): the other five are for those who open an account after this email.
AN_HOUR = 15
WAIT = 600  # seconds until the dashboard asks again


class Waitlist:
    def __init__(self, project_id: str, mail: OwnMail, *, base_url: str = "https://firestore.googleapis.com", transport: httpx.BaseTransport | None = None) -> None:
        self._root, self._mail = f"projects/{project_id}/databases/(default)/documents", mail
        self._http = httpx.Client(base_url=base_url, timeout=httpx.Timeout(6.0, connect=1.5), transport=transport or httpx.HTTPTransport(retries=2))

    def _ask(self, what: str, authorization: str, body: dict) -> httpx.Response:
        try:
            r = self._http.post(f"/v1/{self._root}:{what}", json=body, headers={"Authorization": authorization})
        except httpx.HTTPError as exc:
            log.warning("waitlist_unreachable type=%s", type(exc).__name__)
            raise ApiError(503, errors.BUSY, "Try again", {"Retry-After": "3"}) from None
        if r.status_code in (401, 403):
            raise ApiError(403, errors.FORBIDDEN, "Only for an admin")
        return r

    @staticmethod
    def _waiting(to: str, language: str, words: str) -> dict:
        """Who has not got it: on the waiting list anybody never written to, among testers anybody whose last email was another one."""
        if to == "testers":
            return {"from": [{"collectionId": "voice_testers"}], "where": {"fieldFilter": {"field": {"fieldPath": "mail"}, "op": "NOT_EQUAL", "value": {"stringValue": words}}}}
        return {"from": [{"collectionId": "waitlist"}], "where": {"compositeFilter": {"op": "AND", "filters": [
            {"fieldFilter": {"field": {"fieldPath": "language"}, "op": "EQUAL", "value": {"stringValue": language}}},
            {"unaryFilter": {"field": {"fieldPath": "notified_utc"}, "op": "IS_NULL"}}]}}}

    def _count(self, authorization: str, query: dict) -> int:
        r = self._ask("runAggregationQuery", authorization, {"structuredAggregationQuery": {"structuredQuery": query, "aggregations": [{"alias": "n", "count": {}}]}})
        if r.status_code != 200:
            raise ApiError(503, errors.BUSY, "Try again", {"Retry-After": "3"})
        return int(r.json()[0]["result"]["aggregateFields"]["n"]["integerValue"])

    def _gone(self, authorization: str, ago: timedelta) -> int:
        """How many of these emails went since then, to both lists."""
        since = (datetime.now(timezone.utc) - ago).strftime("%Y-%m-%dT%H:%M:%SZ")
        return sum(self._count(authorization, {"from": [{"collectionId": name}], "where": {"fieldFilter": {
            "field": {"fieldPath": at}, "op": "GREATER_THAN", "value": {"timestampValue": since}}}}) for name, at in (("waitlist", "notified_utc"), ("voice_testers", "mailed_utc")))

    def _mark(self, authorization: str, doc: dict, words: str | None, back: bool = False) -> bool:
        """It counts as sent from now on; `back`: it did not go, so they wait again. `words` is for testers only."""
        at = "notified_utc" if words is None else "mailed_utc"
        said = {} if words is None else {"mail": doc["fields"]["mail"] if back else {"stringValue": words}}
        if back:
            fields = said | {at: doc["fields"][at]}
            write = {"update": {"name": doc["name"], "fields": fields}, "updateMask": {"fieldPaths": list(fields)}, "currentDocument": {"exists": True}}
        else:
            write = {"update": {"name": doc["name"], "fields": said}, "updateMask": {"fieldPaths": list(said)}, "currentDocument": {"updateTime": doc["updateTime"]},
                     "updateTransforms": [{"fieldPath": at, "setToServerValue": "REQUEST_TIME"}]}
        return self._ask("commit", authorization, {"writes": [write]}).status_code == 200

    def send(self, authorization: str, subject: str, text: str, language: str, to: str = "waitlist") -> dict:
        """The next few people. The dashboard calls again until nobody is left."""
        words = hashlib.sha256(f"{subject}\n{text}".encode()).hexdigest()[:32] if to == "testers" else None
        waiting, today, hour = self._waiting(to, language, words or ""), self._gone(authorization, timedelta(days=1)), self._gone(authorization, timedelta(hours=1))
        few = min(AT_ONCE, A_DAY - today, AN_HOUR - hour)
        if today < A_DAY and few <= 0:
            left = self._count(authorization, waiting)
            return {"sent": 0, "bad": 0, "left": left, "wait": WAIT if left else 0}
        if few <= 0:
            raise ApiError(429, errors.QUOTA_EXCEEDED, "Enough emails for today", {"Retry-After": "3600"})
        r = self._ask("runQuery", authorization, {"structuredQuery": waiting | {"limit": few}})
        if r.status_code != 200:
            raise ApiError(503, errors.BUSY, "Try again", {"Retry-After": "3"})
        sent = bad = 0
        for d in (x["document"] for x in r.json() if "document" in x):
            if not self._mark(authorization, d, words):
                continue  # somebody else just took this one
            try:
                self._mail.notice(d["fields"]["email"]["stringValue"], subject, text, language, d["name"].rsplit("/", 1)[1] if words else None)
                sent += 1
            except Exception as exc:
                refused = isinstance(exc, smtplib.SMTPRecipientsRefused) and all(code >= 500 for code, _ in exc.recipients.values())
                if refused or isinstance(exc, ValueError):
                    bad += 1  # there is no such address: asking again would not help. "Later" (4xx: too many this hour) is not that
                    continue
                log.warning("waitlist_mail_failed type=%s sent=%d", type(exc).__name__, sent)
                if not self._mark(authorization, d, words, back=True):
                    log.error("waitlist_unmarked")
                if not sent:
                    raise trouble(exc) from None
                break
        left = self._count(authorization, waiting)
        return {"sent": sent, "bad": bad, "left": left, "wait": WAIT if left and hour + sent + bad >= AN_HOUR else 0}
