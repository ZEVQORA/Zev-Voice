"""FastAPI application: /healthz, /readyz, /v1/config, /v1/account, /v1/warm, /v1/transcribe, /v1/text."""

from __future__ import annotations

import asyncio
import hashlib
import json
import logging
import re
import threading
import time
import uuid
from contextlib import asynccontextmanager
from functools import partial
from typing import Annotated, Literal

import httpx
from fastapi import Depends, FastAPI, Path as PathParam, Request, WebSocket, WebSocketDisconnect
from fastapi.middleware.cors import CORSMiddleware
from starlette.concurrency import run_in_threadpool
from fastapi.responses import JSONResponse, Response
from pydantic import BaseModel, ConfigDict, Field
from starlette.background import BackgroundTask

from . import __version__, devices, ears, errors, guard as guard_of, mcp, openapi_spec, plans, telemetry
from . import words as words_of
from .audio import AudioClip, Gate, decode_audio, silent, tighten
from .auth import FirebaseAuth, NoAuth, SupabaseAuth
from .codes import FirestoreCodes
from .config import Settings
from .engines import build_editor, build_engines, build_latin_stage, build_live
from .engines.base import Recognizer, TextStage
from .errors import ApiError, install_error_handlers
from .sums import answer as known
from .mail import OwnMail, trouble
from .pay import Payments
from .qpay import QPay
from .multipart_form import read_form
from .loanwords import restore
from .numbers import write_digits
from .spoken import signs
from .quota import FirestoreQuota, SupabaseQuota, _subject
from .ratelimit import RateLimiter
from .waitlist import Waitlist
from .service import MOCK_SCENARIOS, OUTPUT_LANGUAGES, STYLES, TEXT_TASKS, TranscriptionResult, TranscriptionService

log = logging.getLogger("zev.http")

_REQUEST_ID_RE = re.compile(r"^[A-Za-z0-9._-]{8,64}$")


MAX_TEXT_CHARS = 2000
MAX_GIST_CHARS = 16_000  # ten minutes of speech, the longest recording the apps take
MAX_WORDS, MAX_WORD_CHARS = 100, 60


class Manner(BaseModel):
    """How the user writes in chats, worked out on their own device: choices and single words, never a message."""
    model_config = ConfigDict(extra="forbid")
    small: bool = False
    open: bool = False
    length: int | None = Field(default=None, ge=1, le=60)
    forms: list[Annotated[str, Field(pattern=r"^[^\W\d_]{1,16}$")]] = Field(default=[], max_length=16)
    emoji: list[Annotated[str, Field(pattern=r"^[^\w\s\x00-\x7f]{1,8}$")]] = Field(default=[], max_length=4)


class Turn(BaseModel):
    model_config = ConfigDict(extra="forbid")
    asked: str = Field(min_length=1, max_length=500)
    answered: str = Field(min_length=1, max_length=1500)


class TextRequest(BaseModel):
    model_config = ConfigDict(extra="forbid", hide_input_in_errors=True)
    text: str = Field(max_length=MAX_GIST_CHARS)
    task: Literal[TEXT_TASKS]
    instruction: str | None = Field(default=None, min_length=1, max_length=500)
    manner: Manner | None = None
    #: Who the user is and how they write, in their own words or brought from another assistant. They wrote it into the app
    #: for this; it lies locked on their device and is not kept here.
    about: str | None = Field(default=None, min_length=1, max_length=1500)
    #: The app can show an answer beside the field. What was said before comes from its memory; nothing is kept here.
    talk: list[Turn] | None = Field(default=None, max_length=4)
    #: A picture the user copied or chose, often a screenshot: JPEG or PNG in base64, up to 1.5 MB. Passed on, never kept.
    image: str | None = Field(default=None, pattern=r"^(?:/9j/|iVBOR)[A-Za-z0-9+/]+={0,2}$", max_length=2_000_000)


Pair = Annotated[list[Annotated[str, Field(min_length=1, max_length=1000)]], Field(min_length=2, max_length=2)]


class CheckoutRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    plan: Literal["plus", "pro"]
    test: bool = Field(default=False, strict=True)
    code: str | None = Field(default=None, max_length=40)


class HeardRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    seconds: int = Field(ge=1, le=3600, strict=True)


class ReportRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    text: str = Field(min_length=1, max_length=4000)


class ResetRequest(BaseModel):
    model_config = ConfigDict(extra="forbid", hide_input_in_errors=True)
    email: str = Field(max_length=254, pattern=r"^[^\s,;<>@\"\\]+@[^\s,;<>@\"\\]+$")


class NoticeRequest(BaseModel):
    model_config = ConfigDict(extra="forbid", hide_input_in_errors=True)
    subject: str = Field(min_length=3, max_length=120, pattern=r"^[^\r\n]+$")
    text: str = Field(min_length=3, max_length=3000)
    language: Literal["mn", "en"]
    to: Literal["waitlist", "testers"] = "waitlist"
    #: Only to the admin who asks, to see it first.
    test: bool = False


class CodeRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    code: str = Field(min_length=1, max_length=40)


class Lists(BaseModel):
    model_config = ConfigDict(extra="forbid")
    words: list[Pair] = Field(max_length=words_of.MOST["words"])
    snippets: list[Pair] = Field(max_length=words_of.MOST["snippets"])


class SyncRequest(Lists):
    before: Lists | None = None


class RequestContextMiddleware:
    """Assigns a request id and logs one metadata-only line per request.

    Never logs bodies, query strings, audio or text.
    """

    def __init__(self, app, hsts: bool = False, guard: guard_of.Guard | None = None, zevqora: telemetry.Zevqora | None = None) -> None:
        self.app, self.guard, self.zevqora = app, guard, zevqora
        self.extra_headers = [
            (b"cache-control", b"no-store"),
            (b"x-content-type-options", b"nosniff"),
            (b"referrer-policy", b"no-referrer"),
        ]
        if hsts:
            self.extra_headers.append((b"strict-transport-security", b"max-age=31536000"))

    async def __call__(self, scope, receive, send):
        if scope["type"] != "http":
            return await self.app(scope, receive, send)

        incoming = None
        for name, value in scope.get("headers", []):
            if name == b"x-request-id":
                incoming = value.decode("latin-1")
                break
        rid = incoming if incoming and _REQUEST_ID_RE.match(incoming) else uuid.uuid4().hex
        scope.setdefault("state", {})["request_id"] = rid

        started = time.perf_counter()
        status_holder = {"status": 500}

        async def send_wrapper(message):
            if message["type"] == "http.response.start":
                status_holder["status"] = message["status"]
                drop = {b"x-request-id"} | {k for k, _ in self.extra_headers}
                headers = [(k, v) for k, v in message.get("headers", []) if k.lower() not in drop]
                headers.append((b"x-request-id", rid.encode("latin-1")))
                headers.extend(self.extra_headers)
                message["headers"] = headers
            await send(message)

        try:
            await self.app(scope, receive, send_wrapper)
        finally:
            log.info(
                "request request_id=%s method=%s path=%s status=%d duration_ms=%d",
                rid, scope.get("method"), "/mcp/..." if scope.get("path", "").startswith("/mcp/") else scope.get("path"), status_holder["status"],
                int((time.perf_counter() - started) * 1000),
            )
            if self.zevqora is not None and (calls := scope["state"].get("unanswered")):
                await run_in_threadpool(self.zevqora.send, calls, rid)
            if self.guard is not None:
                refused = scope["state"].get("refused") or ((500, "", "") if status_holder["status"] == 500 else None)
                if refused and (what := guard_of.kind(*refused, scope.get("path", ""))):
                    self.guard.note(what, country_of(scope))
                if self.guard.due():
                    await run_in_threadpool(self.guard.send)


def country_of(scope) -> str:
    """Two letters that Vercel puts there itself."""
    return next((v.decode("latin-1") for k, v in scope.get("headers", []) if k == b"x-vercel-ip-country"), "")


#: How much longer than Google the device's own model may take to send what it heard.
OWN_WAIT = 0.4


def own_follows(last: str | None) -> bool:
    """Whether the app says, with the end of the sound, that what its own model heard comes next."""
    try:
        return json.loads(last or "")["own"] is True
    except (ValueError, TypeError, KeyError):
        return False


async def own_text(ws: WebSocket) -> str:
    """What the model on the person's device heard. Nothing, when it does not come or is not a text."""
    try:
        said = (await asyncio.wait_for(ws.receive_json(), 6))["own"]
        return said.strip() if isinstance(said, str) and len(said) <= 2_000 else ""
    except Exception:  # gone, too late or not as described: Google's answer is enough
        return ""


def create_app(
    settings: Settings | None = None,
    *,
    recognizer: Recognizer | None = None,
    polisher: TextStage | None = None,
    translator: TextStage | None = None,
    latin: TextStage | None = None,
    editor=None,
    auth=None,
    quota=None,
    mail=None,
    inbox=None,
    waiting=None,
    pay=None,
    live=None,
    lists=None,
    codes=None,
    guard=None,
) -> FastAPI:
    settings = settings or Settings.from_env()
    #: Until when somebody ("" is everybody) speaks the ordinary way, which is counted before Google hears it.
    live_off: dict[str, float] = {}
    #: Counted, but nobody at Google answered: the next ones of this person are paid with it. The database's counters only go up.
    owed: dict[str, dict] = {}
    if auth is None:
        if settings.auth_mode == "firebase":
            auth = FirebaseAuth(settings.firebase_project_id)
        elif settings.auth_mode == "supabase":
            auth = SupabaseAuth(settings.supabase_url, settings.supabase_jwt_secret,
                                settings.supabase_jwt_audience,
                                allow_anonymous=settings.allow_anonymous_users)
        elif settings.is_development:
            auth = NoAuth()
        else:
            raise RuntimeError("auth disabled outside development")
    user_limiter = RateLimiter(settings.rate_limit_per_minute, settings.rate_limit_burst_10s)
    warm_limiter = RateLimiter(settings.rate_limit_per_minute, settings.rate_limit_burst_10s)
    ip_limiter = RateLimiter(settings.rate_limit_per_minute * 3, settings.rate_limit_burst_10s * 3)
    # Asked before sign-in, and a school or a phone company is one address for very many people.
    open_limiter = RateLimiter(settings.rate_limit_per_minute * 30, settings.rate_limit_burst_10s * 30)
    if recognizer is None or polisher is None or translator is None:
        r, p, t = build_engines(settings)
        recognizer = recognizer or r
        polisher = polisher or p
        translator = translator or t

    service = TranscriptionService(settings, recognizer, polisher, translator, latin or build_latin_stage(settings),
                                   editor or build_editor(settings))
    live = live or build_live(settings)
    if quota is None and settings.quota_mode == "supabase":
        quota = SupabaseQuota(settings.supabase_url, settings.supabase_publishable_key)
    if quota is None and settings.quota_mode == "firebase":
        quota = FirestoreQuota(settings.firebase_project_id)
    if lists is None and settings.quota_mode == "firebase":
        lists = words_of.FirestoreWords(settings.firebase_project_id)
    zevqora = telemetry.Zevqora(settings.zevqora_url, settings.zevqora_token) if settings.zevqora_token else None

    if mail is None and settings.mail_user:
        mail = OwnMail(settings.firebase_project_id, settings.google_account, settings.mail_user, settings.mail_password, settings.resend_key)
    mail_limiter, reset_limiter = RateLimiter(2, 1), RateLimiter(5, 2)
    if waiting is None and mail is not None and settings.quota_mode == "firebase":
        waiting = Waitlist(settings.firebase_project_id, mail)
    admin_limiter = RateLimiter(40, 10)
    if pay is None and settings.qpay and settings.firebase_web_key:
        pay = QPay(settings.firebase_project_id, settings.google_account, *settings.qpay,
                   web_key=settings.firebase_web_key, live=settings.qpay_live)
    if pay is None and settings.byl and settings.firebase_web_key:
        pay = Payments(settings.firebase_project_id, settings.google_account, *settings.byl,
                       web_key=settings.firebase_web_key, live=settings.byl_live)
    pay_limiter, code_limiter = RateLimiter(6, 3), RateLimiter(6, 4)
    if codes is None and settings.quota_mode == "firebase":
        codes = FirestoreCodes(settings.firebase_project_id)

    if guard is None and settings.quota_mode == "firebase" and settings.google_account and settings.firebase_web_key:
        guard = guard_of.Guard(settings.firebase_project_id, json.loads(settings.google_account), settings.firebase_web_key, tell=mail.alarm if mail is not None else None)

    if inbox is None and settings.quota_mode == "firebase" and settings.google_account and settings.firebase_web_key:
        inbox = mcp.Inbox(settings.firebase_project_id, json.loads(settings.google_account), settings.firebase_web_key)
    link_limiter, tool_limiter = RateLimiter(6, 3), RateLimiter(60, 20)

    def prices(percent: int = 0) -> dict[str, int]:
        return codes.prices(percent) if codes is not None else plans.PRICES

    async def check_in(request: Request, limiter: RateLimiter) -> str | None:
        """Rate limits and sign-in. Returns the Authorization header for the quota check.

        A signed-in person is limited as that person. The address counts only failed sign-ins: behind one address there
        may be a whole school, or everybody of a phone company."""
        address = "ip:" + (request.client.host if request.client else "unknown")
        if ip_limiter.full(address):
            raise ApiError(429, errors.RATE_LIMITED, "Too many requests", {"Retry-After": "10"})
        authorization = request.headers.get("authorization")
        try:
            # JWKS refresh is blocking network I/O: keep it off the event loop.
            principal = await run_in_threadpool(auth.verify, authorization)
        except ApiError as exc:
            if exc.status_code in (401, 403):
                ip_limiter.check(address)
            raise
        limiter.check(("sub:" + principal.subject_hash) if principal else address)
        request.state.signed_in, request.state.who = principal is not None, principal.subject_hash if principal else address
        settle(request, principal.plan if principal else "free", principal.until if principal else None)
        return authorization

    def settle(request: Request, plan: str, until: int | None) -> None:
        request.state.plan, request.state.until = plan, until
        request.state.tastes = request.state.signed_in and plan not in plans.ZEV  # no sign-in: on a developer's computer

    def given(request: Request, grant: dict) -> None:
        """An admin can give a plan or stop an account in the dashboard. The database holds the same limits by itself."""
        if grant.get("blocked"):
            raise ApiError(429, errors.QUOTA_EXCEEDED, "This account was stopped")
        settle(request, *plans.better((request.state.plan, request.state.until), (grant.get("plan"), grant.get("until"))))

    async def admit(request: Request) -> str | None:
        return await check_in(request, user_limiter)

    async def spend(request: Request, authorization: str | None, seconds: float, zev: bool = False, task: str | None = None) -> dict | None:
        """Counted after the input is known to be valid and before the paid call. Returns what is left, for the apps."""
        use = {}
        if isinstance(quota, FirestoreQuota):
            given(request, await run_in_threadpool(quota.grant, authorization))
            use = {"app": devices.app_of(request.headers), "feature": devices.feature(task)}
        taste = {"zev": int(zev)} if request.state.tastes else {}
        request.state.spent, mine = (seconds, int(zev)), owed.get(request.state.who)
        if mine and mine["until"] > time.monotonic() and mine["requests"] and mine["seconds"] >= seconds and mine["zev"] >= int(zev):
            mine["requests"], mine["seconds"], mine["zev"] = mine["requests"] - 1, mine["seconds"] - seconds, mine["zev"] - int(zev)
            return mine["usage"]
        counts = await run_in_threadpool(partial(quota.consume, authorization, seconds, **taste, **use)) if quota is not None else None
        request.state.usage = plans.usage(request.state.plan, *counts) if counts else None
        return request.state.usage

    def give_back(request: Request, calls: list[dict]) -> None:
        """Nothing was answered: this request is not paid again. An answer that our own check refused was paid to Google."""
        if quota is None or any(c["status"] == "ok" for c in calls):
            return
        if len(owed) > 5_000:
            owed.clear()
        mine = owed.get(request.state.who)
        if not mine or mine["until"] < time.monotonic():
            mine = {"requests": 0, "seconds": 0.0, "zev": 0, "usage": None}
        seconds, zev = request.state.spent
        owed[request.state.who] = {"requests": mine["requests"] + 1, "seconds": mine["seconds"] + seconds, "zev": mine["zev"] + zev,
                                   "usage": getattr(request.state, "usage", None) or mine["usage"], "until": time.monotonic() + 3600}

    async def left(request: Request, authorization: str | None, just_now: bool = False) -> tuple[dict, dict] | None:
        if not hasattr(quota, "used"):
            return None
        try:
            counts = await run_in_threadpool(partial(quota.used, authorization, **({"just_now": True} if just_now and isinstance(quota, FirestoreQuota) else {})))
        except Exception as exc:
            log.info("usage_unreadable type=%s", type(exc).__name__)
            return None
        if counts and isinstance(quota, FirestoreQuota):
            given(request, await run_in_threadpool(quota.grant, authorization))  # read together with the counts
        return counts

    def reply(request: Request, body: dict, calls: list[dict]) -> JSONResponse:
        rid = errors.request_id_of(request)
        after = BackgroundTask(zevqora.send, calls, rid) if zevqora and calls else None
        return JSONResponse({"request_id": rid, **body}, background=after)

    @asynccontextmanager
    async def lifespan(_app: FastAPI):
        loader = getattr(recognizer, "load", None)
        if callable(loader):
            threading.Thread(target=loader, name="asr-loader", daemon=True).start()
        log.info("startup env=%s mode=%s host=%s port=%d", settings.env, service.mode,
                 settings.host, settings.port)
        yield

    docs = settings.is_development and settings.tls_mode == "off"  # on this computer only, never on a public address
    app = FastAPI(
        title="ZEV Voice backend",
        version=__version__,
        lifespan=lifespan,
        docs_url="/docs" if docs else None,
        redoc_url=None,
        openapi_url="/openapi.json" if docs else None,
    )
    app.state.settings = settings
    app.state.service = service
    install_error_handlers(app)
    app.add_middleware(RequestContextMiddleware, hsts=settings.tls_mode != "off", guard=guard, zevqora=zevqora)
    if settings.cors_origins:
        # Outermost, so preflight and error responses carry CORS headers for allowed origins only.
        app.add_middleware(
            CORSMiddleware,
            allow_origins=list(settings.cors_origins),
            allow_methods=["GET", "POST", "DELETE", "OPTIONS"],
            allow_headers=["Authorization", "Content-Type", "X-Request-ID"],
            expose_headers=["X-Request-ID", "Retry-After"],
            allow_credentials=False,
            max_age=600,
        )
    if getattr(auth, "enabled", False):
        openapi_spec.install_bearer_security(app)

    @app.get("/healthz")
    async def healthz() -> dict:
        return {"status": "ok", "version": __version__}

    @app.get("/readyz", responses=openapi_spec.READY_RESPONSES)
    async def readyz(request: Request) -> JSONResponse:
        ready, components = service.readiness()
        body = {
            "request_id": errors.request_id_of(request),
            "status": "ready" if ready else "not_ready",
            "mode": service.mode,
            "auth": settings.auth_mode,
            "components": components,
            "confirmation_email": "own" if mail is not None else "firebase",
        }
        return JSONResponse(body, status_code=200 if ready else 503)

    @app.get("/v1/config", summary="What an app needs before sign-in", responses=openapi_spec.CONFIG_RESPONSES)
    async def config(request: Request) -> dict:
        """The Firebase web key is public by design; it only names the project. Apps fetch it here, so nobody types it."""
        open_limiter.check("ip:" + (request.client.host if request.client else "unknown"))
        return {"request_id": errors.request_id_of(request), "firebase_web_key": settings.firebase_web_key,
                "google": settings.google_sign_in, "prices": await run_in_threadpool(prices) if pay and pay.live else None,
                "byl_test": bool(pay and not pay.live), "mcp": inbox is not None}

    @app.get("/v1/account", summary="The user's plan and this month's use", responses=openapi_spec.ACCOUNT_RESPONSES)
    async def account(request: Request) -> dict:
        return await account_of(request, await check_in(request, warm_limiter))

    async def account_of(request: Request, authorization: str | None) -> dict:
        counts = await left(request, authorization)
        plan = request.state.plan
        return {"request_id": errors.request_id_of(request), "plan": plan, "until": request.state.until, "limit": plans.LIMITS[plan],
                "used": {k: counts[0][k] for k in ("requests", "seconds")} if counts else None, "usage": plans.usage(plan, *counts) if counts else None}

    @app.post("/v1/heard", summary="How many seconds the device heard by itself, without us", responses=openapi_spec.ACCOUNT_RESPONSES)
    async def heard(request: Request, body: HeardRequest) -> dict:
        """The user's time is one, with the internet and without it. A number only: neither sound nor text comes here."""
        authorization = await check_in(request, warm_limiter)
        if isinstance(quota, FirestoreQuota) and authorization:
            await run_in_threadpool(quota.near, authorization, body.seconds)
        return await account_of(request, authorization)

    async def own(request: Request) -> str:
        authorization = await check_in(request, warm_limiter)
        if lists is None or not authorization:
            raise ApiError(503, errors.ENGINE_NOT_READY, "Lists are not kept here")
        return authorization

    @app.post("/v1/words", summary="The user's own words and short phrases, the same on all of their devices", responses=openapi_spec.WORDS_RESPONSES)
    async def words(request: Request, body: SyncRequest, authorization: str = Depends(own)) -> dict:
        """Only when the user turned it on. `before` is the last answer this device got, so that a word removed here is
        removed everywhere. Without it nothing is removed."""
        mine = body.model_dump()
        out = await run_in_threadpool(lists.sync, authorization, mine, mine.pop("before"))
        return {"request_id": errors.request_id_of(request), **out}

    @app.delete("/v1/words", summary="Delete the list from the server", responses=openapi_spec.WORDS_RESPONSES)
    async def forget_words(request: Request, authorization: str = Depends(own)) -> dict:
        """Apps also call this right before an account is deleted, so the address in the founders' list goes with it."""
        await run_in_threadpool(lists.forget, authorization)
        if isinstance(quota, FirestoreQuota):
            await run_in_threadpool(quota.forget, authorization)
        if inbox is not None:
            await kept(inbox.drop, _subject(authorization))
        return {"request_id": errors.request_id_of(request), "words": [], "snippets": []}

    async def kept(what, *args):
        """What the database keeps for the link to the user's own assistant. app/mcp.py."""
        try:
            return await run_in_threadpool(what, *args)
        except (httpx.HTTPError, KeyError) as exc:
            log.warning("about_unreachable type=%s", type(exc).__name__)
            raise ApiError(503, errors.BUSY, "Try again", {"Retry-After": "5"}) from None

    async def mine(request: Request) -> str:
        """The signed-in user, for their own link and text."""
        authorization = await check_in(request, warm_limiter)
        if inbox is None or not authorization:
            raise ApiError(503, errors.ENGINE_NOT_READY, "Not here")
        return _subject(authorization)

    @app.post("/v1/link", summary="A private link that adds Zev Voice to the user's own ChatGPT or Claude", responses=openapi_spec.LINK_RESPONSES)
    async def new_link(request: Request, uid: str = Depends(mine)) -> dict:
        """Shown once: only its hash is kept. The one before stops working."""
        link_limiter.check("sub:" + uid)
        return {"request_id": errors.request_id_of(request), "url": await kept(inbox.link, uid)}

    @app.get("/v1/about", summary="What the user's own assistant wrote about them, waiting to be read", responses=openapi_spec.ABOUT_RESPONSES)
    async def about(request: Request, uid: str = Depends(mine)) -> dict:
        return {"request_id": errors.request_id_of(request), **await kept(inbox.waiting, uid)}

    @app.delete("/v1/about", summary="It was read: delete it here", responses=openapi_spec.ABOUT_RESPONSES)
    async def about_read(request: Request, link: bool = False, uid: str = Depends(mine)) -> dict:
        """`link=true` closes the link too."""
        await kept(inbox.drop if link else inbox.clear, uid)
        return {"request_id": errors.request_id_of(request), "linked": not link, "text": None, "at": None}

    @app.post("/mcp/{token}", include_in_schema=False)
    async def mcp_server(request: Request, token: str) -> Response:
        """For ChatGPT and Claude, not for the apps. The secret address is the sign-in, and it is never logged."""
        address = "ip:" + (request.client.host if request.client else "unknown")
        if ip_limiter.full(address):
            raise ApiError(429, errors.RATE_LIMITED, "Too many requests", {"Retry-After": "10"})
        if not request.headers.get("origin", "https://").startswith("https://"):
            raise ApiError(403, errors.FORBIDDEN, "Not from there")
        uid = await kept(inbox.whose, token) if inbox is not None else None
        if uid is None:
            ip_limiter.check(address)
            raise ApiError(404, errors.INVALID_REQUEST, "Not found")
        tool_limiter.check("mcp:" + uid)
        raw = await request.body()
        try:
            message = json.loads(raw) if len(raw) <= 65_536 else None
        except ValueError:
            message = None
        status, body = await run_in_threadpool(mcp.answer, message, request.headers, partial(inbox.put, uid))
        return Response(status_code=status) if body is None else JSONResponse(body, status_code=status)

    @app.post("/v1/confirm-email", summary="Send the confirmation email in our own design", responses=openapi_spec.CONFIRM_RESPONSES)
    async def confirm_email(request: Request) -> dict:
        """Only to the address of the signed-in, not yet confirmed user. On any other answer than 200 the app asks Firebase for its plain email."""
        ip_limiter.check("ip:" + (request.client.host if request.client else "unknown"))
        if mail is None or not hasattr(auth, "unconfirmed"):
            raise ApiError(503, errors.MAIL_UNAVAILABLE, "Our own email is not set up")
        who, address = await run_in_threadpool(auth.unconfirmed, request.headers.get("authorization"))
        mail_limiter.check("sub:" + who)
        await run_in_threadpool(mail.send, address)
        return {"request_id": errors.request_id_of(request), "sent": True}

    @app.post("/v1/reset-password", summary="Send the email for a new password in our own design", responses=openapi_spec.RESET_RESPONSES)
    async def reset_password(request: Request, body: ResetRequest) -> dict:
        """Without signing in, as with Firebase's own one. The answer is the same, and takes as long, whether the address has an
        account or not. On any other answer than 200 the app asks Firebase for its email."""
        reset_limiter.check("ip:" + (request.client.host if request.client else "unknown"))
        if mail is None:
            raise ApiError(503, errors.MAIL_UNAVAILABLE, "Our own email is not set up")
        mail_limiter.check("to:" + hashlib.sha256(body.email.lower().encode()).hexdigest())
        await asyncio.gather(run_in_threadpool(mail.reset, body.email), asyncio.sleep(mail.LEAST))
        return {"request_id": errors.request_id_of(request), "sent": True}

    async def chief(request: Request) -> str:
        """The address of the admin who asks. For everybody else these routes are closed."""
        await check_in(request, admin_limiter)
        if mail is None or not hasattr(auth, "admin"):
            raise ApiError(503, errors.MAIL_UNAVAILABLE, "Our own email is not set up")
        return (await run_in_threadpool(auth.admin, request.headers.get("authorization")))[1]

    @app.get("/v1/people", summary="For the dashboard: who has an account and whether their address is confirmed", responses=openapi_spec.PEOPLE_RESPONSES)
    async def people(request: Request, email: str = Depends(chief)) -> dict:
        """Admins only. From Google's sign-in service, so it also has those who never spoke. Nothing is kept or logged."""
        try:
            return {"request_id": errors.request_id_of(request), **await run_in_threadpool(mail.everybody)}
        except (httpx.HTTPError, KeyError, ValueError) as exc:
            logging.getLogger("zev.people").warning("people_unreadable type=%s", type(exc).__name__)
            raise ApiError(503, errors.BUSY, "The accounts could not be read", {"Retry-After": "5"}) from None

    @app.post("/v1/waitlist", summary="For the dashboard: write to the waiting list or to the testers", responses=openapi_spec.WAITLIST_RESPONSES)
    async def waitlist(request: Request, body: NoticeRequest, email: str = Depends(chief)) -> dict:
        """Admins only. One call reaches the next ten people who have not got it yet; `left` says how many still wait. `wait`: the mailbox may send no more this hour, ask again after so many seconds. The waiting list gets one email ever, testers each text once."""
        words = body.subject.strip(), body.text.strip(), body.language
        if body.test:
            try:
                await run_in_threadpool(mail.notice, email, *words, "0" * 64 if body.to == "testers" else None)
            except Exception as exc:
                logging.getLogger("zev.waitlist").warning("waitlist_test_failed type=%s", type(exc).__name__)
                raise trouble(exc) from None
            return {"request_id": errors.request_id_of(request), "sent": 1, "bad": 0, "left": None, "wait": 0}
        if waiting is None:
            raise ApiError(503, errors.MAIL_UNAVAILABLE, "There is no waiting list here")
        return {"request_id": errors.request_id_of(request), **await run_in_threadpool(waiting.send, request.headers["authorization"], *words, body.to)}

    async def buyer(request: Request) -> tuple[str, str | None]:
        authorization = await check_in(request, warm_limiter)
        if pay is None or not hasattr(auth, "buyer"):
            raise ApiError(503, errors.PAYMENT_UNAVAILABLE, "Nothing is sold here yet")
        return await run_in_threadpool(auth.buyer, authorization)

    @app.post("/v1/checkout", summary="A payment page for Plus or Pro", responses=openapi_spec.CHECKOUT_RESPONSES)
    async def checkout(request: Request, body: CheckoutRequest, who: tuple = Depends(buyer)) -> dict:
        """The app opens `url` in the browser and keeps `id` to ask about when the user is back."""
        pay_limiter.check("sub:" + who[0])
        if body.test != (not pay.live) or (body.test and body.code):
            raise ApiError(409, errors.PAYMENT_UNAVAILABLE, "Refresh the checkout before paying")
        authorization, code = request.headers.get("authorization"), None
        if body.code and codes is not None:
            code = await run_in_threadpool(codes.look, authorization, body.code)
            if not code["percent"] or code["plan"] not in (body.plan, "any"):
                raise ApiError(404, errors.CODE_UNKNOWN, "This code is not for this plan")
            await run_in_threadpool(codes.reserve, authorization, code)
        amount = (await run_in_threadpool(prices, code["percent"] if code else 0))[body.plan]
        return {"request_id": errors.request_id_of(request), **await run_in_threadpool(pay.begin, *who, body.plan, amount, code and code["code"])}

    @app.post("/v1/report", summary="An answer of Zev the user found wrong or offensive", responses=openapi_spec.REPORT_RESPONSES)
    async def report(request: Request, body: ReportRequest) -> dict:
        """Only after the user said yes to sending this one answer. An admin reads it in the dashboard and deletes it. Never logged."""
        authorization = await check_in(request, warm_limiter)
        if not isinstance(quota, FirestoreQuota) or not authorization:
            raise ApiError(503, errors.ENGINE_NOT_READY, "Reports are not kept here")
        await run_in_threadpool(quota.report, authorization, body.text)
        return {"request_id": errors.request_id_of(request)}

    @app.post("/v1/code", summary="What a promo code gives; free days open at once", responses=openapi_spec.CODE_RESPONSES)
    async def promo(request: Request, body: CodeRequest) -> dict:
        """`percent` 0: the plan is open until `until`. Otherwise the code goes along with /v1/checkout; `prices` says what it then costs."""
        authorization = await check_in(request, warm_limiter)
        if codes is None or not authorization:
            raise ApiError(503, errors.ENGINE_NOT_READY, "There are no codes here")
        code_limiter.check("sub:" + request.state.who)  # few enough that nobody finds a code by trying
        code = await run_in_threadpool(codes.look, authorization, body.code)
        out = {"code": code["code"], "plan": code["plan"], "percent": code["percent"], "until": None, "prices": None}
        if code["percent"]:
            now = await run_in_threadpool(prices, code["percent"])
            out["prices"] = {p: now[p] for p in now if code["plan"] in (p, "any")}
        else:
            out["plan"], out["until"] = await run_in_threadpool(codes.gift, authorization, code)
            if isinstance(quota, FirestoreQuota):
                quota.renew(authorization)
        return {"request_id": errors.request_id_of(request), **out}

    @app.post("/v1/checkout/{checkout_id}", summary="Has it been paid?", responses=openapi_spec.PAID_RESPONSES)
    async def paid(request: Request, checkout_id: Annotated[int, PathParam(ge=1, le=10**15)], who: tuple = Depends(buyer)) -> Response:
        """A plan is returned only after a verified live payment has been applied."""
        return written({"request_id": errors.request_id_of(request), **await run_in_threadpool(pay.status, checkout_id, who[0])})

    def written(body: dict | None) -> Response:
        """The answer first, then the letter to who has just paid."""
        after = BackgroundTask(pay.tell, mail.receipt) if pay.done and hasattr(mail, "receipt") else None
        return Response(status_code=204, background=after) if body is None else JSONResponse(body, background=after)

    async def hub(request: Request, limiter: RateLimiter) -> QPay:
        limiter.check("ip:" + (request.client.host if request.client else "unknown"))
        if not isinstance(pay, QPay):
            raise ApiError(404, errors.NOT_FOUND, "No such payment")
        return pay

    @app.get("/v1/pay/{reference}", summary="What the payment page shows", responses=openapi_spec.PAY_RESPONSES)
    async def pay_page(request: Request, reference: Annotated[str, PathParam(pattern="^[a-f0-9]{32}$")]) -> Response:
        """No sign-in: the app opens the page in a browser. The address is the secret, and it says nothing about the buyer."""
        shop = await hub(request, open_limiter)
        return written({"request_id": errors.request_id_of(request), **await run_in_threadpool(shop.page, reference)})

    @app.post("/v1/pay/{reference}", summary="Has this page been paid?", responses=openapi_spec.LOOK_RESPONSES)
    async def pay_look(request: Request, reference: Annotated[str, PathParam(pattern="^[a-f0-9]{32}$")], check: bool = False) -> Response:
        """The page asks every few seconds; `check` when the buyer presses the button."""
        shop = await hub(request, open_limiter)
        if check:
            pay_limiter.check("page:" + reference)
        return written({"request_id": errors.request_id_of(request), "paid": await run_in_threadpool(shop.look, reference, check)})

    @app.post("/v1/webhooks/qpay", include_in_schema=False)
    @app.post("/api/webhooks/qpay", include_in_schema=False)
    async def qpay(request: Request) -> Response:
        body = await request.body()
        if not isinstance(pay, QPay) or len(body) > 100_000 or not pay.signed(body, request.headers.get("x-timestamp"), request.headers.get("x-signature")):
            raise ApiError(401, errors.UNAUTHORIZED, "Unknown sender")
        await told(body)
        return written(None)

    @app.post("/v1/byl", include_in_schema=False)
    async def byl(request: Request) -> Response:
        body = await request.body()
        if pay is None or isinstance(pay, QPay) or len(body) > 100_000 or not pay.signed(body, request.headers.get("byl-signature")):
            raise ApiError(401, errors.UNAUTHORIZED, "Unknown sender")
        await told(body)
        return written({"request_id": errors.request_id_of(request)})

    async def told(body: bytes) -> None:
        """A signed message of the payment service. An error makes it tell us again."""
        try:
            event = json.loads(body)
        except ValueError:
            raise ApiError(400, errors.INVALID_REQUEST, "Not an event") from None
        try:
            key = await asyncio.wait_for(run_in_threadpool(pay.receive, event), timeout=4)
        except TimeoutError:
            raise ApiError(503, errors.PAYMENT_UNAVAILABLE, "Please retry delivery") from None
        try:
            done = True if not key else await asyncio.wait_for(run_in_threadpool(pay.fulfil, key), timeout=4)
        except TimeoutError:
            done = False
        if done is False:  # it tells us again, and then it opens
            raise ApiError(503, errors.PAYMENT_UNAVAILABLE, "Please retry delivery")

    @app.get("/v1/warm", summary="Get ready while the user is still speaking", responses=openapi_spec.WARM_RESPONSES)
    async def warm(request: Request) -> dict:
        """Apps call this when the microphone opens: it wakes the server, loads the sign-in keys and opens the
        connections, so that none of it is left for after the last word. It never fails because of them."""
        authorization = await check_in(request, warm_limiter)

        def quietly(work, *args) -> None:
            try:
                work(*args)
            except Exception as exc:
                log.info("warm_failed type=%s", type(exc).__name__)

        ready = [w for w in (getattr(recognizer, "warm", None), getattr(service.editor, "warm", None), ears.warm) if w]
        counts, *_ = await asyncio.gather(left(request, authorization), *(run_in_threadpool(quietly, w) for w in ready))
        return {"request_id": errors.request_id_of(request), "stream": True, "words": True, "live": live is not None,
                "usage": plans.usage(request.state.plan, *counts) if counts else None}

    @app.post("/v1/transcribe", summary="Audio (WAV PCM16) to text",
              openapi_extra={"requestBody": openapi_spec.TRANSCRIBE_REQUEST},
              responses=openapi_spec.TRANSCRIBE_RESPONSES)
    async def transcribe(request: Request) -> JSONResponse:
        started = time.perf_counter()
        # Cheap checks before reading up to 8 MiB of body.
        authorization = await admit(request)
        form = await read_form(
            request,
            file_fields={"audio"},
            text_fields={"output_language", "style", "mock_scenario", "words"},
            max_file_bytes=settings.max_upload_bytes,
        )
        output_language = form.fields.get("output_language", "mn").strip().lower()
        style = form.fields.get("style", "raw").strip().lower()
        scenario = form.fields.get("mock_scenario", "ok").strip().lower()

        if output_language not in OUTPUT_LANGUAGES:
            raise ApiError(422, errors.INVALID_REQUEST, f"output_language must be one of {list(OUTPUT_LANGUAGES)}")
        if style not in STYLES:
            raise ApiError(422, errors.INVALID_REQUEST, f"style must be one of {list(STYLES)}")
        if "mock_scenario" in form.fields and service.mode != "mock":
            raise ApiError(400, errors.INVALID_REQUEST, "mock_scenario is only accepted in mock mode")
        if scenario not in MOCK_SCENARIOS:
            raise ApiError(422, errors.INVALID_REQUEST, f"mock_scenario must be one of {list(MOCK_SCENARIOS)}")

        # The user's own names and terms, one a line. Used for this request only, never kept or logged.
        words = tuple(dict.fromkeys(w.strip() for w in form.fields.get("words", "").splitlines() if w.strip()))
        if len(words) > MAX_WORDS or any(len(w) > MAX_WORD_CHARS for w in words):
            raise ApiError(422, errors.INVALID_REQUEST, f"words: at most {MAX_WORDS} lines of {MAX_WORD_CHARS} characters")

        audio_bytes = form.files.get("audio")
        if audio_bytes is None:
            raise ApiError(400, errors.AUDIO_MISSING, "Form field 'audio' (file) is required")

        try:
            clip = decode_audio(audio_bytes, max_bytes=settings.max_upload_bytes,
                                max_seconds=settings.max_audio_seconds)
        finally:
            del audio_bytes
            form.files.clear()

        spoken = clip.duration_seconds
        clip = tighten(clip)
        with service.place():
            usage = await spend(request, authorization, clip.duration_seconds)
        calls = telemetry.begin()
        try:
            result = await service.transcribe(clip, output_language=output_language,
                                              style=style, scenario=scenario, words=words)
        except ApiError:
            give_back(request, calls)
            request.state.unanswered = calls
            raise
        return reply(request, {
            "raw_text": result.raw_text,
            "final_text": result.final_text,
            "output_language": output_language,
            "style": style,
            "mode": service.mode,
            "warnings": result.warnings,
            "usage": usage,
            "audio": {
                "duration_seconds": spoken,
                "sample_rate": clip.sample_rate,
                "channels": clip.channels,
            },
            "processing_ms": int((time.perf_counter() - started) * 1000),
        }, calls)

    @app.websocket("/v1/live")
    async def listen(ws: WebSocket) -> None:
        """The same as /v1/transcribe, while the person is still speaking (docs/api-contract.md, 5b).

        The app says how the text should come out, sends the sound as it is recorded, and says when it is over. It gets
        the words so far, and at the end exactly what /v1/transcribe answers. Nothing is kept."""
        rid = uuid.uuid4().hex
        await ws.accept()

        async def answer(status: int, body: dict) -> None:
            try:
                await ws.send_json({"status": status, "request_id": rid, **body})
                await ws.close()
            except (WebSocketDisconnect, RuntimeError):
                pass  # nobody waits for it any more

        sound, pcm, gate = asyncio.Queue(), bytearray(), Gate()
        hearing = authorization = before = second = None
        calls: list[dict] = []
        counted = True  # nothing to count yet

        def heard_seconds(clip: AudioClip) -> float:
            """What was said, or what Google was given of it when that is more."""
            return min(max(clip.duration_seconds, gate.passed / 32_000), settings.max_audio_seconds)

        def unpaid(seconds: float) -> None:
            """Google has heard it and it could not be counted: the next ones are counted first. When this person still had
            room, it was the ceiling for everybody."""
            if len(live_off) > 5_000:
                live_off.clear()
            live_off[ws.state.who] = time.monotonic() + 600
            now = plans.usage(ws.state.plan, *before) if before else None
            if now and (now["left_seconds"] > 0 or now["today_seconds"] >= seconds):
                live_off[""] = time.monotonic() + 60
        try:
            if live is None:
                raise ApiError(503, errors.ENGINE_NOT_READY, "Live recognition is not set up")
            authorization = await check_in(ws, user_limiter)
            if max(live_off.get(ws.state.who, 0), live_off.get("", 0)) > time.monotonic():
                raise ApiError(503, errors.ENGINE_NOT_READY, guard_of.ORDINARY_WAY)
            before = await left(ws, authorization, just_now=True)  # the app has just asked /v1/warm
            if before is None and isinstance(quota, FirestoreQuota):  # the counter cannot be read: counted first, then heard
                raise ApiError(503, errors.ENGINE_NOT_READY, guard_of.ORDINARY_WAY)
            room = settings.max_audio_seconds
            if before:
                now = plans.usage(ws.state.plan, *before)
                if now["left_seconds"] <= 0:  # the last words of a month go in whole, those of a day do not
                    room = now["today_seconds"]
                if room <= 0:
                    raise ApiError(429, errors.QUOTA_EXCEEDED, "Usage limit reached")
            ask = await asyncio.wait_for(ws.receive_json(), 10)
            if not isinstance(ask, dict):
                raise ApiError(422, errors.INVALID_REQUEST, "The first message must be an object")
            style, language = ask.get("style", "raw"), ask.get("output_language", "mn")
            if style not in STYLES or language not in OUTPUT_LANGUAGES:
                raise ApiError(422, errors.INVALID_REQUEST, "Unknown style or output_language")
            words = tuple(dict.fromkeys(w.strip() for w in str(ask.get("words") or "").splitlines() if w.strip()))
            if len(words) > MAX_WORDS or any(len(w) > MAX_WORD_CHARS for w in words):
                raise ApiError(422, errors.INVALID_REQUEST, f"words: at most {MAX_WORDS} lines of {MAX_WORD_CHARS} characters")

            begun, first = time.perf_counter(), None

            async def show(text: str) -> None:
                nonlocal first
                first = first or time.perf_counter()
                await ws.send_json({"partial": signs(write_digits(restore(text)))})

            calls = telemetry.begin()
            counted = False
            hearing = asyncio.create_task(live.listen(sound, show, words))
            most = int(settings.max_audio_seconds * 32_000)
            while True:
                message = await asyncio.wait_for(ws.receive(), 15)
                if message["type"] == "websocket.disconnect":
                    raise WebSocketDisconnect()
                if (piece := message.get("bytes")) is None:
                    listening = own_follows(message.get("text"))  # any text: that was all
                    break
                pcm += piece
                if len(pcm) > most:
                    raise ApiError(413, errors.AUDIO_TOO_LONG, "Speech is too long for one piece")
                if len(pcm) <= room * 32_000:
                    if part := gate.feed(piece):
                        sound.put_nowait(part)
                elif hearing:  # more than is left: counted first, then heard the ordinary way
                    hearing.cancel()
                    hearing = None
            sound.put_nowait(None)
            ended = time.perf_counter()
            second = asyncio.create_task(own_text(ws)) if listening else None
            clip = tighten(AudioClip(bytes(pcm[:len(pcm) // 2 * 2]), 16_000, 1, len(pcm) / 32_000))
            if clip.duration_seconds < 0.1:
                raise ApiError(400, errors.AUDIO_EMPTY, "No audio")
            if hearing and gate.passed < clip.duration_seconds * 32_000 * 0.6:  # too much was held back, or nobody spoke
                hearing.cancel()
                hearing = None
            if not gate.passed and silent(clip.pcm16):
                raise ApiError(422, errors.AUDIO_EMPTY, "Audio is silent")
            counted = True
            with service.place():  # full: not counted here, the app sends the same sound again the ordinary way
                seconds = heard_seconds(clip)
                try:
                    usage = await spend(ws, authorization, seconds)
                except ApiError:
                    unpaid(seconds)
                    raise
                try:
                    heard = await asyncio.wait_for(hearing, 4) if hearing else None  # it gives up by itself sooner, unless Google was never reached
                except Exception as exc:  # whatever it was, the ordinary way still works with the same sound
                    log.warning("live_failed type=%s after_ms=%d", type(exc).__name__, int((time.perf_counter() - ended) * 1000))
                    heard = None
            own = ""
            if second:
                await asyncio.wait({second}, timeout=OWN_WAIT)
                own = second.result() if second.done() else ""
            try:
                result = await service.transcribe(clip, output_language=language, style=style, words=words, heard=heard, own=own)
            except ApiError:
                give_back(ws, calls)
                raise
            log.info("live request_id=%s spoken_ms=%d first_words_ms=%d wait_ms=%d ordinary=%s own=%s style=%s", rid, int((ended - begun) * 1000),
                     int((first - begun) * 1000) if first else -1, int((time.perf_counter() - ended) * 1000), not heard, bool(own) if second else "-", style)
            await answer(200, {"raw_text": result.raw_text, "final_text": result.final_text, "output_language": language,
                               "style": style, "mode": service.mode, "warnings": result.warnings, "usage": usage})
            if zevqora and calls:
                await run_in_threadpool(zevqora.send, calls, rid)
        except ApiError as exc:
            if guard is not None and (what := guard_of.kind(exc.status_code, exc.code, exc.message, "/v1/live")):
                guard.note(what, country_of(ws.scope))
            await answer(exc.status_code, {"error": {"code": exc.code, "message": exc.message}})
            if zevqora and calls:
                await run_in_threadpool(zevqora.send, calls, rid)
        except (WebSocketDisconnect, asyncio.TimeoutError, KeyError, ValueError):
            await answer(400, {"error": {"code": errors.INVALID_REQUEST, "message": "The connection was not used as described"}})
        except Exception as exc:
            log.error("live_error type=%s", type(exc).__name__)
            await answer(500, {"error": {"code": errors.INTERNAL_ERROR, "message": "Unexpected error"}})
        finally:
            for task in (hearing, second):
                if task:
                    task.cancel()
            if not counted and gate.passed > 32_000:  # cancelled, but Google has heard it: it counts like any other
                spoken = heard_seconds(tighten(AudioClip(bytes(pcm[:len(pcm) // 2 * 2]), 16_000, 1, len(pcm) / 32_000)))
                try:
                    if quota is not None:  # goes on in its own thread even if this connection is torn down now
                        await asyncio.get_running_loop().run_in_executor(None, partial(quota.consume, authorization, spoken,
                            **({"app": devices.app_of(ws.headers)} if isinstance(quota, FirestoreQuota) else {})))
                except Exception as exc:
                    unpaid(spoken)
                    log.info("live_uncounted type=%s", type(exc).__name__)

    @app.post("/v1/text", summary="Tidy, translate, convert or edit a text the user chose",
              responses=openapi_spec.TEXT_RESPONSES)
    async def text(request: Request, body: TextRequest, authorization: str | None = Depends(admit)) -> JSONResponse:
        # `admit` is a dependency so that sign-in and the rate limits answer before the fields are checked.
        started = time.perf_counter()
        source = body.text.strip()
        zev = body.task in ("edit", "reply")
        if len(body.text) > MAX_TEXT_CHARS and body.task not in ("gist", "explain"):
            raise ApiError(422, errors.INVALID_REQUEST, f"text is longer than {MAX_TEXT_CHARS} characters")
        if body.image and not zev and body.task != "scam":
            raise ApiError(422, errors.INVALID_REQUEST, "image goes with task=edit, reply or scam")
        if body.about and not zev:
            raise ApiError(422, errors.INVALID_REQUEST, "about goes with task=edit or reply")
        if not source and body.task != "edit" and not body.image:  # an edit without a text writes a new one
            raise ApiError(422, errors.INVALID_REQUEST, "text must not be blank")
        told = write_digits((body.instruction or "").strip())
        if (body.task == "edit") != bool(told):
            raise ApiError(422, errors.INVALID_REQUEST, "instruction goes with task=edit, and only with it")
        if zev and request.state.tastes and not hasattr(quota, "used"):  # nobody here can count how often
            raise ApiError(402, errors.PLAN_REQUIRED, "Zev is part of Plus and Pro")
        # Free has a few calls of Zev a month, then 402 and not 403: apps take that for a lost sign-in.
        with service.place():
            usage = await spend(request, authorization, 0, zev=zev, task=body.task)
        calls = telemetry.begin()
        # A sum or today's date needs no model. `talk`: the app can show an answer.
        fact = known(told) if told and body.talk is not None and not source and not body.image else None
        result = TranscriptionResult("", fact, [], True, True) if fact else await (service.edit(source, told or None, body.manner.model_dump() if body.manner else None,
                                      [t.model_dump() for t in body.talk] if body.talk is not None else None, body.image,
                                      (body.about or "").strip() or None) if zev else service.rewrite(source, body.task, body.image))
        if result.final_text is None and any(w["code"].endswith("_failed") for w in result.warnings):
            give_back(request, calls)
        return reply(request, {
            "raw_text": source, "final_text": result.final_text, "task": body.task,
            "new_text": result.new_text, "answer": result.answer, "others": result.others,
            "warnings": result.warnings, "usage": usage, "processing_ms": int((time.perf_counter() - started) * 1000),
        }, calls)

    return app
