"""Run with:  python -m app   (host/port come from ZEV_HOST / ZEV_PORT)."""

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
    # access_log off: our middleware already logs metadata-only lines.
    uvicorn.run(app, host=settings.host, port=settings.port, access_log=False,
                log_level=settings.log_level, server_header=False)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
