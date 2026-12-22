"""Container healthcheck: GET /healthz on loopback over HTTP or HTTPS.

    python -m app.healthcheck

Loopback only. For TLS the certificate is not verified (its name will not be
127.0.0.1); this checks liveness, not identity.
"""

from __future__ import annotations

import os
import ssl
import sys
import urllib.request


def main() -> int:
    port = os.environ.get("ZEV_PORT", "8000")
    tls = os.environ.get("ZEV_TLS_MODE", "direct" if os.environ.get("ZEV_ENV", "production") == "production" else "off")
    scheme = "https" if tls == "direct" else "http"
    ctx = None
    if scheme == "https":
        ctx = ssl.create_default_context()
        ctx.check_hostname = False
        ctx.verify_mode = ssl.CERT_NONE
    try:
        with urllib.request.urlopen(f"{scheme}://127.0.0.1:{port}/healthz", timeout=3, context=ctx) as r:
            return 0 if r.status == 200 else 1
    except Exception:
        return 1


if __name__ == "__main__":
    sys.exit(main())
