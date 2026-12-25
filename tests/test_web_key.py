"""The gate in front of putting the Firebase Web key into the apps."""

import shutil

from scripts.web_key import PROJECT_NUMBER, ROOT, problems, write

KEY = "AIza" + "x" * 35  # not a real key
BLOCKED = (403, '{"reason": "API_KEY_SERVICE_BLOCKED"}')


def google(**answers):
    def ask(url, key, body=None):
        host = url.split("/")[2].split(".")[0]
        return answers.get(host, {"identitytoolkit": (200, PROJECT_NUMBER), "securetoken": (400, "INVALID_REFRESH_TOKEN"),
                                  "firestore": BLOCKED, "generativelanguage": BLOCKED}[host])
    return ask


def test_only_a_key_restricted_to_sign_in_passes():
    assert problems(KEY, google()) == []
    assert "Firestore" in problems(KEY, google(firestore=(404, "NOT_FOUND")))[0]
    # Refused for another reason today is not the same as restricted.
    assert "Gemini" in problems(KEY, google(generativelanguage=(403, "SERVICE_DISABLED")))[0]
    assert "zev-voice" in problems(KEY, google(identitytoolkit=(200, "another project")))[0]
    assert "Token Service" in problems(KEY, google(securetoken=BLOCKED))[0]
    assert problems("AQ.something-else", google())


def test_the_key_reaches_every_app(tmp_path):
    for d in ("firebase", "ios/Support"):
        (tmp_path / d).mkdir(parents=True)
    shutil.copy(ROOT / "ios/Support/App-Info.plist", tmp_path / "ios/Support")
    write(KEY, tmp_path)
    write(KEY, tmp_path)  # a second run changes nothing
    assert (tmp_path / "firebase/web-key.txt").read_text() == KEY + "\n"
    plist = (tmp_path / "ios/Support/App-Info.plist").read_text()
    assert plist.count(KEY) == 1 and "https://zev-voice-api-lovat.vercel.app" in plist
    for app in ("desktop/build.rs", "android/app/build.gradle", "android/scripts/build-team.sh"):
        assert "firebase/web-key.txt" in (ROOT / app).read_text(encoding="utf-8")
