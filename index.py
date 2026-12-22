"""Vercel entrypoint. Vercel ends TLS and runs `app`; everywhere else use `python -m app`."""

import logging
import os

os.environ.setdefault("ZEV_TLS_MODE", "proxy")
os.environ.setdefault("ZEV_ENGINE", "gemini")

from app.config import ConfigError, Settings  # noqa: E402
from app.main import create_app  # noqa: E402

settings = Settings.from_env()
if not settings.is_development and settings.quota_mode != "supabase":
    # Each serverless instance has its own memory, so in-process limits alone do not cap spending.
    raise ConfigError("On Vercel set ZEV_QUOTA_MODE=supabase")
logging.basicConfig(level=settings.log_level.upper(), format="%(levelname)s %(name)s %(message)s")
logging.getLogger("httpx").setLevel(logging.WARNING)


class ClientAddress:
    """Vercel overwrites x-vercel-forwarded-for on every request, so clients cannot forge it."""

    def __init__(self, asgi) -> None:
        self.asgi = asgi

    async def __call__(self, scope, receive, send):
        if scope["type"] == "http":
            for name, value in scope["headers"]:
                if name == b"x-vercel-forwarded-for":
                    scope = {**scope, "client": (value.decode("latin-1").split(",")[0].strip(), 0)}
                    break
        await self.asgi(scope, receive, send)


app = create_app(settings)
app.add_middleware(ClientAddress)
