"""How long connections to Google's services stay open."""

import httpx

# As many stay open as may be in use, and for longer than one person speaks: /v1/warm opens them for the moment after the last
# word. httpx's own 20 and 5 seconds closed them before that, and almost every request began with a new handshake (2026-12-28).
OPEN = httpx.Limits(max_connections=100, max_keepalive_connections=100, keepalive_expiry=40)
