"""Run with:  python -m app   (all settings come from ZEV_* environment variables)."""

from __future__ import annotations

import logging
import sys

import uvicorn

from .config import ConfigError, Settings
from .main import create_app


def main() -> int:
    try:
        settings = Settings.from_env()
    except ConfigError as exc:
        print(f"config error: {exc}", file=sys.stderr)
        return 2

    logging.basicConfig(
        level=settings.log_level.upper(),
        format="%(asctime)s %(levelname)s %(name)s %(message)s",
    )
    app = create_app(settings)
    tls = {}
    if settings.tls_mode == "direct":
        tls = {"ssl_certfile": settings.tls_cert_file, "ssl_keyfile": settings.tls_key_file}
    # Forwarded headers are trusted only in proxy mode and only from the listed IPs.
    proxy = settings.tls_mode == "proxy"
    # access_log off: our middleware already logs metadata-only lines.
    uvicorn.run(app, host=settings.host, port=settings.port, access_log=False,
                log_level=settings.log_level, server_header=False,
                proxy_headers=proxy, forwarded_allow_ips=settings.forwarded_allow_ips if proxy else None,
                timeout_keep_alive=5, **tls)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
