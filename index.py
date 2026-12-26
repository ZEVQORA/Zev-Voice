"""Vercel entrypoint. Vercel ends TLS and runs `app`; everywhere else use `python -m app`."""

import logging
import os

os.environ.setdefault("ZEV_TLS_MODE", "proxy")
os.environ.setdefault("ZEV_ENGINE", "gemini")

from app.config import ConfigError, Settings  # noqa: E402
from app.main import create_app  # noqa: E402

settings = Settings.from_env()
if settings.auth_mode == "none" or settings.quota_mode == "off":
    # This address is public even with ZEV_ENV=development, and each serverless instance has its own
    # memory: without sign-in and the shared daily limit anyone could spend the Gemini budget.
    raise ConfigError("On Vercel set ZEV_AUTH_MODE=firebase and ZEV_QUOTA_MODE=firebase")
logging.basicConfig(level=settings.log_level.upper(), format="%(levelname)s %(name)s %(message)s")
logging.getLogger("httpx").setLevel(logging.WARNING)


class ClientAddress:
    """Vercel overwrites x-vercel-forwarded-for on every request, so clients cannot forge it."""

    def __init__(self, asgi) -> None:
        self.asgi = asgi

    async def __call__(self, scope, receive, send):
        if scope["type"] in ("http", "websocket"):
            for name, value in scope["headers"]:
                if name == b"x-vercel-forwarded-for":
                    scope = {**scope, "client": (value.decode("latin-1").split(",")[0].strip(), 0)}
                    break
        await self.asgi(scope, receive, send)


app = create_app(settings)
app.add_middleware(ClientAddress)
