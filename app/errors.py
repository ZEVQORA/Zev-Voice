"""One error envelope for every failure:

    {"request_id": "...", "error": {"code": "...", "message": "..."}}

Messages never include audio bytes or recognized text.
"""

from __future__ import annotations

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from starlette.exceptions import HTTPException as StarletteHTTPException

import logging

log = logging.getLogger("zev.errors")


class ApiError(Exception):
    def __init__(
        self,
        status_code: int,
        code: str,
        message: str,
        headers: dict[str, str] | None = None,
    ) -> None:
        super().__init__(message)
        self.status_code = status_code
        self.code = code
        self.message = message
        self.headers = headers or {}


# Codes the client can switch on. Keep in sync with docs/api-contract.md.
INVALID_REQUEST = "invalid_request"
AUDIO_MISSING = "audio_missing"
AUDIO_EMPTY = "audio_empty"
AUDIO_TOO_LARGE = "audio_too_large"
AUDIO_TOO_LONG = "audio_too_long"
UNSUPPORTED_AUDIO_FORMAT = "unsupported_audio_format"
ENGINE_NOT_READY = "engine_not_ready"
ENGINE_ERROR = "engine_error"
UNAUTHORIZED = "unauthorized"
FORBIDDEN = "forbidden"
AUTH_UNAVAILABLE = "auth_unavailable"
RATE_LIMITED = "rate_limited"
MAIL_UNAVAILABLE = "mail_unavailable"
MAIL_SIGN_IN = "mail_sign_in"
PAYMENT_UNAVAILABLE = "payment_unavailable"
CODE_UNKNOWN = "code_unknown"
CODE_USED = "code_used"
CODE_LOWER = "code_lower"
QUOTA_EXCEEDED = "quota_exceeded"
PLAN_REQUIRED = "plan_required"
BUSY = "busy"
TIMEOUT = "timeout"
NOT_FOUND = "not_found"
METHOD_NOT_ALLOWED = "method_not_allowed"
INTERNAL_ERROR = "internal_error"


def request_id_of(request: Request) -> str:
    return getattr(request.state, "request_id", "unknown")


def envelope(request_id: str, code: str, message: str) -> dict:
    return {"request_id": request_id, "error": {"code": code, "message": message}}


def error_response(request: Request, status_code: int, code: str, message: str,
                   headers: dict[str, str] | None = None) -> JSONResponse:
    rid = request_id_of(request)
    request.state.refused = (status_code, code, message)  # counted by app/guard.py
    all_headers = {"X-Request-ID": rid, **(headers or {})}
    return JSONResponse(envelope(rid, code, message), status_code=status_code, headers=all_headers)


def install_error_handlers(app: FastAPI) -> None:
    @app.exception_handler(ApiError)
    async def _api_error(request: Request, exc: ApiError) -> JSONResponse:
        return error_response(request, exc.status_code, exc.code, exc.message, exc.headers)

    @app.exception_handler(RequestValidationError)
    async def _validation(request: Request, exc: RequestValidationError) -> JSONResponse:
        # Do not echo input values back; only field locations.
        fields = sorted({".".join(str(p) for p in err.get("loc", ())) for err in exc.errors()})
        return error_response(request, 422, INVALID_REQUEST, f"Invalid fields: {', '.join(fields)}")

    @app.exception_handler(StarletteHTTPException)
    async def _http(request: Request, exc: StarletteHTTPException) -> JSONResponse:
        if exc.status_code == 404:
            return error_response(request, 404, NOT_FOUND, "Not found")
        if exc.status_code == 405:
            return error_response(request, 405, METHOD_NOT_ALLOWED, "Method not allowed")
        return error_response(request, exc.status_code, INVALID_REQUEST, "Request rejected")

    @app.exception_handler(Exception)
    async def _unhandled(request: Request, exc: Exception) -> JSONResponse:
        # Type name only: exception text could contain payload fragments.
        log.error("unhandled_error request_id=%s type=%s", request_id_of(request), type(exc).__name__)
        return error_response(request, 500, INTERNAL_ERROR, "Internal error")
