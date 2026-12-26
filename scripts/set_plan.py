"""Give an account a plan for some days. Only the project's owner can: it needs their Google sign-in.

    gcloud auth print-access-token | python scripts/set_plan.py someone@example.com plus 30
    gcloud auth print-access-token | python scripts/set_plan.py someone@example.com free

The app sees the change within an hour, when it renews its sign-in token, or at once after signing in again.
A payment service must call the same step from a server after it has confirmed the payment, never from an app.
"""

from __future__ import annotations

import json
import sys
import time
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from app.plans import LIMITS  # noqa: E402

PROJECT = "zev-voice"
ROOT = f"https://identitytoolkit.googleapis.com/v1/projects/{PROJECT}/accounts"


def post(what: str, token: str, body: dict) -> dict:
    request = urllib.request.Request(f"{ROOT}:{what}", data=json.dumps(body).encode(), headers={
        "Authorization": f"Bearer {token}", "Content-Type": "application/json", "X-Goog-User-Project": PROJECT})
    with urllib.request.urlopen(request, timeout=20) as r:
        return json.load(r)


def set_plan(token: str, email: str, plan: str, days: int, post=post) -> None:
    if plan not in LIMITS or (plan != "free" and not 0 < days <= 400):
        raise SystemExit("plan: free, plus or pro; days: 1-400")
    users = post("lookup", token, {"email": [email]}).get("users") or []
    if len(users) != 1:
        raise SystemExit("No such account")
    claims = json.loads(users[0].get("customAttributes") or "{}")  # keep what others have set
    for name in ("plan", "until"):
        claims.pop(name, None)
    if plan != "free":
        claims |= {"plan": plan, "until": int(time.time()) + days * 86400}
    post("update", token, {"localId": users[0]["localId"], "customAttributes": json.dumps(claims)})


if __name__ == "__main__":
    if len(sys.argv) not in (3, 4):
        raise SystemExit(__doc__)
    set_plan(sys.stdin.read().strip(), sys.argv[1], sys.argv[2], int(sys.argv[3]) if len(sys.argv) == 4 else 0)
    print("Done")
