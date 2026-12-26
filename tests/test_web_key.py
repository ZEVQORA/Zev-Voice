"""The gate in front of putting the Firebase Web key into the apps."""

import shutil

from scripts.web_key import PROJECT_NUMBER, ROOT, problems, write

KEY = "AIza" + "x" * 35  # not a real key
DENIED = (403, '{"reason": "ACCESS_DENIED"}')  # what a restricted key gets, and also no key at all (2026-12-25)
BLOCKED = (403, '{"reason": "API_KEY_SERVICE_BLOCKED"}')
RULES = (404, '{"status": "NOT_FOUND"}')  # Firestore answers any key like this, even a made-up one


def google(**answers):
    def ask(url, key, body=None):
        host = url.split("/")[2].split(".")[0]
        usual = {"identitytoolkit": (200, PROJECT_NUMBER), "securetoken": (400, "INVALID_REFRESH_TOKEN"), "firestore": RULES}
        return answers.get(host, usual.get(host, DENIED)) if key else usual.get(host, DENIED)
    return ask


def test_only_a_key_restricted_to_sign_in_passes():
    assert problems(KEY, google()) == []
    assert problems(KEY, google(generativelanguage=BLOCKED)) == []
    assert "Gemini" in problems(KEY, google(generativelanguage=(200, '{"models": []}')))[0]
    # Refused only because the service is off today: the key itself is still open.
    assert "Gemini" in problems(KEY, google(generativelanguage=(403, '{"reason": "SERVICE_DISABLED"}')))[0]
    assert "Firestore" in problems(KEY, google(firestore=(200, "{}")))[0]
    assert "zev-voice" in problems(KEY, google(identitytoolkit=(200, "another project")))[0]
    assert "Token Service" in problems(KEY, google(securetoken=BLOCKED))[0]
    assert problems("AQ.something-else", google())


def test_the_site_finishes_email_links_with_the_same_key():
    assert f'const KEY = "{(ROOT / "app/web-key.txt").read_text().strip()}"' in (ROOT / "site/lib/auth.ts").read_text(encoding="utf-8")
    email = (ROOT / "firebase/emails/reset-password.html").read_text(encoding="utf-8")
    assert email.count("%LINK%") == 3 and "%EMAIL%" in email


def test_the_key_reaches_every_app(tmp_path):
    for d in ("app", "ios/Support"):
        (tmp_path / d).mkdir(parents=True)
    for name in ("App-Info.plist", "Keyboard-Info.plist"):
        shutil.copy(ROOT / "ios/Support" / name, tmp_path / "ios/Support")
    write(KEY, tmp_path)
    write(KEY, tmp_path)  # a second run changes nothing
    assert (tmp_path / "app/web-key.txt").read_text() == KEY + "\n"
    real = (ROOT / "app/web-key.txt").read_text().strip()
    for name in ("App-Info.plist", "Keyboard-Info.plist"):
        plist = (tmp_path / "ios/Support" / name).read_text(encoding="utf-8")
        assert plist.count(KEY) == 1 and "https://zev-voice-api-lovat.vercel.app" in plist
        assert real in (ROOT / "ios/Support" / name).read_text(encoding="utf-8")
    for app in ("desktop/build.rs", "android/app/build.gradle", "android/scripts/build-team.sh"):
        assert "app/web-key.txt" in (ROOT / app).read_text(encoding="utf-8")
