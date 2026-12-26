"""FastAPI application: /healthz, /readyz, /v1/config, /v1/account, /v1/warm, /v1/transcribe, /v1/text."""

from __future__ import annotations

import asyncio
import logging
import re
import threading
import time
import uuid
from contextlib import asynccontextmanager
from typing import Literal

from fastapi import Depends, FastAPI, Request
from fastapi.middleware.cors import CORSMiddleware
from starlette.concurrency import run_in_threadpool
from fastapi.responses import JSONResponse
from pydantic import BaseModel, ConfigDict, Field
from starlette.background import BackgroundTask

from . import __version__, errors, openapi_spec, plans, telemetry
from .audio import decode_audio, tighten
from .auth import FirebaseAuth, NoAuth, SupabaseAuth
from .config import Settings
from .engines import build_editor, build_engines, build_latin_stage
from .engines.base import Recognizer, TextStage
from .errors import ApiError, install_error_handlers
from .mail import ConfirmationMail
from .multipart_form import read_form
from .numbers import write_digits
from .quota import FirestoreQuota, SupabaseQuota
from .ratelimit import RateLimiter
from .service import MOCK_SCENARIOS, OUTPUT_LANGUAGES, STYLES, TEXT_TASKS, TranscriptionService

log = logging.getLogger("zev.http")

_REQUEST_ID_RE = re.compile(r"^[A-Za-z0-9._-]{8,64}$")


MAX_TEXT_CHARS = 2000
MAX_WORDS, MAX_WORD_CHARS = 100, 60


class TextRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    text: str = Field(max_length=MAX_TEXT_CHARS)
    task: Literal[TEXT_TASKS]
    instruction: str | None = Field(default=None, min_length=1, max_length=500)


class RequestContextMiddleware:
    """Assigns a request id and logs one metadata-only line per request.

    Never logs bodies, query strings, audio or text.
    """

    def __init__(self, app, hsts: bool = False) -> None:
        self.app = app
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
                rid, scope.get("method"), scope.get("path"), status_holder["status"],
                int((time.perf_counter() - started) * 1000),
            )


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
) -> FastAPI:
    settings = settings or Settings.from_env()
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
    if recognizer is None or polisher is None or translator is None:
        r, p, t = build_engines(settings)
        recognizer = recognizer or r
        polisher = polisher or p
        translator = translator or t

    service = TranscriptionService(settings, recognizer, polisher, translator, latin or build_latin_stage(settings),
                                   editor or build_editor(settings))
    if quota is None and settings.quota_mode == "supabase":
        quota = SupabaseQuota(settings.supabase_url, settings.supabase_publishable_key)
    if quota is None and settings.quota_mode == "firebase":
        quota = FirestoreQuota(settings.firebase_project_id)
    zevqora = telemetry.Zevqora(settings.zevqora_url, settings.zevqora_token) if settings.zevqora_token else None

    if mail is None and settings.mail_account:
        mail = ConfirmationMail(settings.firebase_project_id, settings.mail_account, settings.mail_user, settings.mail_password)
    mail_limiter = RateLimiter(2, 1)

    async def check_in(request: Request, limiter: RateLimiter) -> str | None:
        """Rate limits and sign-in. Returns the Authorization header for the quota check."""
        client_ip = request.client.host if request.client else "unknown"
        ip_limiter.check("ip:" + client_ip)
        authorization = request.headers.get("authorization")
        # JWKS refresh is blocking network I/O: keep it off the event loop.
        principal = await run_in_threadpool(auth.verify, authorization)
        limiter.check(("sub:" + principal.subject_hash) if principal else ("ip:" + client_ip))
        request.state.plan = principal.plan if principal else "free"
        return authorization

    async def admit(request: Request) -> str | None:
        return await check_in(request, user_limiter)

    async def spend(request: Request, authorization: str | None, seconds: float) -> dict | None:
        """Counted after the input is known to be valid and before the paid call. Returns what is left, for the apps."""
        counts = await run_in_threadpool(quota.consume, authorization, seconds) if quota is not None else None
        return plans.usage(request.state.plan, *counts) if counts else None

    async def left(request: Request, authorization: str | None) -> tuple[dict, dict] | None:
        if not hasattr(quota, "used"):
            return None
        try:
            return await run_in_threadpool(quota.used, authorization)
        except Exception as exc:
            log.info("usage_unreadable type=%s", type(exc).__name__)
            return None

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
    app.add_middleware(RequestContextMiddleware, hsts=settings.tls_mode != "off")
    if settings.cors_origins:
        # Outermost, so preflight and error responses carry CORS headers for allowed origins only.
        app.add_middleware(
            CORSMiddleware,
            allow_origins=list(settings.cors_origins),
            allow_methods=["GET", "POST", "OPTIONS"],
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
        ip_limiter.check("ip:" + (request.client.host if request.client else "unknown"))
        return {"request_id": errors.request_id_of(request), "firebase_web_key": settings.firebase_web_key}

    @app.get("/v1/account", summary="The user's plan and this month's use", responses=openapi_spec.ACCOUNT_RESPONSES)
    async def account(request: Request) -> dict:
        counts = await left(request, await check_in(request, warm_limiter))
        plan = request.state.plan
        return {"request_id": errors.request_id_of(request), "plan": plan, "limit": plans.LIMITS[plan],
                "used": counts[0] if counts else None, "usage": plans.usage(plan, *counts) if counts else None}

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

        ready = getattr(recognizer, "warm", None)
        counts, _ = await asyncio.gather(left(request, authorization),
                                         run_in_threadpool(quietly, ready) if ready else asyncio.sleep(0))
        return {"request_id": errors.request_id_of(request), "stream": True, "words": True,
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
        usage = await spend(request, authorization, clip.duration_seconds)
        calls = telemetry.begin()
        result = await service.transcribe(clip, output_language=output_language,
                                          style=style, scenario=scenario, words=words)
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

    @app.post("/v1/text", summary="Tidy, translate, convert or edit a text the user chose",
              responses=openapi_spec.TEXT_RESPONSES)
    async def text(request: Request, body: TextRequest, authorization: str | None = Depends(admit)) -> JSONResponse:
        # `admit` is a dependency so that sign-in and the rate limits answer before the fields are checked.
        started = time.perf_counter()
        source = body.text.strip()
        if not source and body.task != "edit":  # an edit without a text writes a new one
            raise ApiError(422, errors.INVALID_REQUEST, "text must not be blank")
        told = write_digits((body.instruction or "").strip())
        if (body.task == "edit") != bool(told):
            raise ApiError(422, errors.INVALID_REQUEST, "instruction goes with task=edit, and only with it")
        usage = await spend(request, authorization, 0)
        calls = telemetry.begin()
        result = await (service.edit(source, told) if told else service.rewrite(source, body.task))
        return reply(request, {
            "raw_text": source, "final_text": result.final_text, "task": body.task,
            "new_text": result.new_text,
            "warnings": result.warnings, "usage": usage, "processing_ms": int((time.perf_counter() - started) * 1000),
        }, calls)

    return app
