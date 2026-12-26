"""Check the Firebase Web API key and, when it is restricted to sign-in, put it in every app.

    python scripts/web_key.py --check < key.txt    # only says whether the key is safe to ship
    python scripts/web_key.py < key.txt            # also writes app/web-key.txt and the iPhone settings

The key is public by design, but anyone can read it out of an app. So it must open sign-in and nothing else.
The key itself is never printed.
"""

from __future__ import annotations

import json
import re
import sys
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PROJECT = "zev-voice"
PROJECT_NUMBER = "1055404704205"
API = "https://zev-voice-api-lovat.vercel.app"
MUST_STAY_CLOSED = {
    "Firestore": f"https://firestore.googleapis.com/v1/projects/{PROJECT}/databases/(default)/documents/app_releases/android",
    "Gemini": "https://generativelanguage.googleapis.com/v1beta/models",
    "Translate": "https://translation.googleapis.com/language/translate/v2/languages",
    "Fonts": "https://www.googleapis.com/webfonts/v1/webfonts",
}


def ask(url: str, key: str | None, body: dict | None = None) -> tuple[int, str]:
    headers = {"Content-Type": "application/json"} | ({"X-Goog-Api-Key": key} if key else {})
    request = urllib.request.Request(url, data=json.dumps(body).encode() if body else None, headers=headers)
    try:
        with urllib.request.urlopen(request, timeout=20) as r:
            return r.status, r.read().decode()
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode(errors="replace")


def _reasons(text: str) -> set[str]:
    return set(re.findall(r'"reason":\s*"(\w+)"', text))


def problems(key: str, ask=ask) -> list[str]:
    """Empty when the key signs people in to the right project and opens nothing else we use."""
    if not re.fullmatch(r"AIza[\w-]{35}", key, re.ASCII):
        return ["not a Firebase Web API key: AIza and 35 more characters"]
    found = []
    status, text = ask("https://identitytoolkit.googleapis.com/v1/projects", key)
    if status != 200 or PROJECT_NUMBER not in text:
        found.append("Identity Toolkit API: must be allowed, for the zev-voice project")
    # A made-up refresh token: the right answer is that the token is bad, not that the key is.
    _, text = ask("https://securetoken.googleapis.com/v1/token", key, {"grant_type": "refresh_token", "refresh_token": "x"})
    if "INVALID_REFRESH_TOKEN" not in text:
        found.append("Token Service API: must be allowed")
    # A restricted key gets the same answer there as no key at all. Firestore looks at the signed-in user and never at
    # the key, so its own rules decide. An open key gets data, or another reason such as SERVICE_DISABLED.
    for name, url in MUST_STAY_CLOSED.items():
        (status, text), (bare_status, bare) = ask(url, key), ask(url, None)
        if "API_KEY_SERVICE_BLOCKED" not in text and (status, _reasons(text)) != (bare_status, _reasons(bare)):
            found.append(f"{name}: still open to this key, remove it from the API restrictions")
    return found


def write(key: str, root: Path = ROOT) -> None:
    (root / "app/web-key.txt").write_text(key + "\n", encoding="utf-8")
    for plist in (root / "ios/Support/App-Info.plist", root / "ios/Support/Keyboard-Info.plist"):
        text = plist.read_text(encoding="utf-8")
        for name, value in (("ZevAPIBaseURL", API), ("ZevFirebaseWebKey", key)):
            text, n = re.subn(rf"(<key>{name}</key><string>)[^<]*", rf"\g<1>{value}", text)
            if n != 1:
                raise SystemExit(f"{name} not found in {plist}")
        plist.write_text(text, encoding="utf-8")


def main() -> int:
    key = sys.stdin.read().strip()
    found = problems(key)
    for p in found:
        print("NO  ", p)
    if found:
        return 1
    print("OK   the key signs in to zev-voice and is closed for", ", ".join(MUST_STAY_CLOSED))
    if "--check" not in sys.argv:
        write(key)
        print("Written: app/web-key.txt, ios/Support/App-Info.plist. Commit both to build the apps with the key.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
