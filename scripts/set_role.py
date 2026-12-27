"""Say who may see the dashboard (/admin), and which account the site counts with. Only the project's owner can.

    gcloud auth print-access-token | python scripts/set_role.py someone@example.com admin
    gcloud auth print-access-token | python scripts/set_role.py someone@example.com none

`admin` reads the amounts of every day. `counter` adds to the site's amounts and can do nothing else.
They have to sign in again to get it.
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from scripts.set_plan import post  # noqa: E402

ROLES = ("admin", "counter")


def set_role(token: str, email: str, role: str, post=post) -> None:
    if role not in (*ROLES, "none"):
        raise SystemExit("role: admin, counter or none")
    users = post("lookup", token, {"email": [email]}).get("users") or []
    if len(users) != 1:
        raise SystemExit("No such account")
    claims = json.loads(users[0].get("customAttributes") or "{}")  # their plan stays
    for name in ROLES:
        claims.pop(name, None)
    if role != "none":
        claims[role] = True
    post("update", token, {"localId": users[0]["localId"], "customAttributes": json.dumps(claims)})


if __name__ == "__main__":
    if len(sys.argv) != 3:
        raise SystemExit(__doc__)
    set_role(sys.stdin.read().strip(), sys.argv[1], sys.argv[2])
    print("Done")
