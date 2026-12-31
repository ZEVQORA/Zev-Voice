import re
import time
from pathlib import Path

from app import plans

RULES = (Path(__file__).resolve().parents[1] / "firebase/firestore.rules").read_text(encoding="utf-8")


def test_a_plan_needs_an_end_date_in_the_future():
    soon = int(time.time()) + 60
    assert plans.of({"plan": "plus", "until": soon}) == "plus" and plans.of({"plan": "pro", "until": soon}) == "pro"
    for claims in ({}, {"plan": "pro"}, {"plan": "pro", "until": 5}, {"plan": "pro", "until": True}, {"plan": "gold", "until": soon},
                   {"plan": "pro", "until": str(soon)}):
        assert plans.of(claims) == "free"


def test_the_database_rules_hold_the_same_numbers():
    body = RULES[RULES.index("function limitOf(plan)"):RULES.index("function totalLimit()")]
    found = [(int(r), int(ms)) for r, ms in re.findall(r"'requests': (\d+), 'ms': (\d+)", body)]
    assert found == [(v["requests"], v["seconds"] * 1000) for v in (*(plans.LIMITS[p] for p in ("pro", "plus", "free")), plans.DAILY)]
    assert int(re.search(r"function taste\(\) { return (\d+); }", RULES)[1]) == plans.TASTE


def test_what_the_apps_draw():
    now = 1798700000.0  # 2026-12-31 in Ulaanbaatar
    none, some = {"requests": 0, "seconds": 0}, {"requests": 90, "seconds": 450}
    assert plans.usage("free", some, none, now) == {"plan": "free", "zev": True, "zev_left": plans.TASTE, "share": 0.5, "left_seconds": 450, "today_seconds": 60, "resets": "2027-01-01"}
    over = plans.usage("free", {"requests": 95, "seconds": 910}, {"requests": 3, "seconds": 45}, now - 40 * 86400)
    assert (over["share"], over["left_seconds"], over["today_seconds"], over["resets"]) == (1, 0, 15, "2026-12-01")
    texts = plans.usage("plus", {"requests": 1800, "seconds": 5}, {"requests": 20, "seconds": 0}, now)
    assert texts["zev"] and texts["zev_left"] is None and plans.usage("pro", none, none, now)["zev"]
    for used, left in ((2, plans.TASTE - 2), (plans.TASTE, 0), (99, 0)):
        out = plans.usage("free", none | {"zev": used}, none, now)
        assert (out["zev"], out["zev_left"]) == (left > 0, left)
    assert (texts["share"], texts["left_seconds"], texts["today_seconds"]) == (1, 0, 0)


def test_the_site_promises_the_same_minutes():
    site = (Path(__file__).resolve().parents[1] / "site/lib/plans.ts").read_text(encoding="utf-8")
    assert int(re.search(r"TASTE = (\d+)", site)[1]) == plans.TASTE
    found = {name: int(minutes) * 60 for name, minutes in re.findall(r'id: "(\w+)", name: "\w+", minutes: (\d+)', site)}
    assert found == {name: limit["seconds"] for name, limit in plans.LIMITS.items()}
    assert {name: int(price) for name, price in re.findall(r'id: "(plus|pro)".*?price: (\d+)', site)} == plans.PRICES


def test_nobody_costs_more_than_they_pay():
    """Every minute of the month and of its days spoken, in tögrög: $0.0064 with words shown live, $0.0040 without, 3'630₮ a
    dollar. A text is $0.0001. Live and every text at once can cost Plus a little more than its price: docs/payments.md."""
    live, minute, text, days = 0.0064 * 3630, 0.0040 * 3630, 0.0001 * 3630, 31
    site = (Path(__file__).resolve().parents[1] / "site/lib/plans.ts").read_text(encoding="utf-8")
    prices = {name: int(price) for name, price in re.findall(r'id: "(plus|pro)".*?price: (\d+)', site)}
    assert prices == {"plus": 3_900, "pro": 14_900}
    for plan, price in prices.items():
        limit = plans.LIMITS[plan]
        seconds = limit["seconds"] + 30 + days * plans.DAILY["seconds"]  # 30: the last words of the month go in whole
        texts = limit["requests"] + days * plans.DAILY["requests"] - seconds / 30  # speech needs a request per 30 seconds
        assert seconds / 60 * live <= price * 0.99, plan  # QPay keeps 1%
        assert seconds / 60 * minute + texts * text <= price * 0.99, plan
    ordered = [plans.LIMITS[p] for p in ("free", "plus", "pro")]
    assert all(a[k] < b[k] for a, b in zip(ordered, ordered[1:]) for k in a)


def test_set_plan_changes_only_the_plan():
    import json

    import pytest

    from scripts.set_plan import set_plan
    calls = []

    def post(what, token, body):
        calls.append((what, body))
        return {"users": [{"localId": "u1", "customAttributes": '{"plan":"plus","until":5,"team":true}'}]}

    set_plan("t", "a@b.mn", "pro", 30, post)
    claims = json.loads(calls[-1][1]["customAttributes"])
    assert calls[-1][1]["localId"] == "u1" and claims["team"] is True and plans.of(claims) == "pro"
    set_plan("t", "a@b.mn", "free", 0, post)
    assert json.loads(calls[-1][1]["customAttributes"]) == {"team": True}
    with pytest.raises(SystemExit):
        set_plan("t", "a@b.mn", "gold", 30, post)


def test_set_role_keeps_the_plan():
    import json

    import pytest

    from scripts.set_role import set_role
    calls = []

    def post(what, token, body):
        calls.append(body)
        return {"users": [{"localId": "u1", "customAttributes": '{"plan":"plus","until":5,"counter":true}'}]}

    for role, claims in (("admin", {"plan": "plus", "until": 5, "admin": True}), ("none", {"plan": "plus", "until": 5})):
        set_role("t", "a@b.mn", role, post)
        assert json.loads(calls[-1]["customAttributes"]) == claims
    with pytest.raises(SystemExit):
        set_role("t", "a@b.mn", "owner", post)


def test_every_answer_says_what_is_left():
    from fastapi.testclient import TestClient

    from app.config import Settings
    from app.main import create_app
    from tests.conftest import FakeRecognizer, make_wav

    class Quota:
        def used(self, authorization):
            return {"requests": 1, "seconds": 450}, {"requests": 1, "seconds": 0}

        def consume(self, authorization, seconds):
            return {"requests": 2, "seconds": 450 + round(seconds)}, {"requests": 2, "seconds": round(seconds)}

    c = TestClient(create_app(Settings(env="development", engine="asr"), recognizer=FakeRecognizer(), quota=Quota()))
    assert c.get("/v1/warm").json()["usage"]["share"] == 0.5
    account = c.get("/v1/account").json()
    assert account["used"]["seconds"] == 450 and account["usage"]["left_seconds"] == 450
    r = c.post("/v1/transcribe", files={"audio": ("a.wav", make_wav(10.0), "audio/wav")}).json()
    assert r["usage"]["left_seconds"] == 450 - round(r["audio"]["duration_seconds"]) and r["usage"]["plan"] == "free"


def test_every_app_says_the_same_about_the_plans():
    """One list for the plans page of the phones and the computer, and the server's prices when it cannot be asked."""
    root = Path(__file__).resolve().parents[1]
    java, swift = root / "android/app/src/main/java/com/zevqora/zevvoice", root / "ios/Sources"
    apps = {"android": (java / "Plans.java", java / "SetupActivity.java"), "ios": (swift / "ZevCore/Plans.swift", swift / "ZevVoice/ZevVoiceApp.swift"), "desktop": (root / "desktop/ui/words.js", root / "desktop/ui/main.js")}
    lines = [line for line in (root / "shared/plans.tsv").read_text(encoding="utf-8").splitlines() if line and not line.startswith("#")]
    assert len(lines) == 11
    for name, files in apps.items():
        text = "".join(f.read_text(encoding="utf-8") for f in files)
        assert not [line for line in lines if line not in text], name
        assert str(plans.PRICES["plus"]) in text and str(plans.PRICES["pro"]) in text, name
    for plan, words in (("free", lines[0]), ("plus", lines[1]), ("pro", lines[2])):
        minutes = plans.LIMITS[plan]["seconds"] // 60
        assert (f"{minutes} минут" if minutes < 60 else f"{minutes // 60} цаг") in words
    assert str(plans.TASTE) in lines[3]


def test_every_app_asks_the_same_about_the_user():
    """«Миний тухай»: one page and one question on the phones and the computer."""
    root = Path(__file__).resolve().parents[1]
    java, swift, desktop = root / "android/app/src/main/java/com/zevqora/zevvoice", root / "ios/Sources", root / "desktop"
    apps = {"android": (java / "About.java", java / "SetupActivity.java"), "ios": (swift / "ZevCore/About.swift", swift / "ZevVoice/Home.swift"), "desktop": (desktop / "src/about.rs", desktop / "ui/index.html", desktop / "ui/main.js")}
    lines = [line for line in (root / "shared/about.tsv").read_text(encoding="utf-8").splitlines() if line and not line.startswith("#")]
    assert len(lines) == 9
    for name, files in apps.items():
        text = "".join(f.read_text(encoding="utf-8") for f in files)
        assert not [line for line in lines if line not in text], name


def test_what_an_admin_gives_counts_when_it_is_more():
    soon, later = 4e9, 5e9
    assert plans.better(("free", None), (None, None)) == ("free", None) == plans.better(("plus", 5), ("pro", 5))
    assert plans.better(("free", None), ("plus", soon)) == ("plus", soon) == plans.better(("plus", soon), ("pro", 5))
    assert plans.better(("plus", later), ("pro", soon)) == ("pro", soon) and plans.better(("plus", soon), ("plus", later)) == ("plus", later)


def test_what_the_device_heard_by_itself_is_told_as_a_number(monkeypatch):
    import base64
    import json

    import httpx
    from fastapi.testclient import TestClient

    from app.auth import Principal
    from app.config import Settings
    from app.main import create_app
    from app.quota import FirestoreQuota
    sent, status = [], [200]

    def firestore(request):
        if request.url.path.endswith(":commit"):
            sent.append(json.loads(request.content)["writes"])
            return httpx.Response(status[0], json={})
        return httpx.Response(200, json=[])

    class Verify:
        def verify(self, header):
            return Principal("u", "free", None)
    c = TestClient(create_app(Settings.from_env({"ZEV_ENV": "development", "ZEV_RATE_LIMIT_BURST_10S": "50"}), quota=FirestoreQuota("zev", transport=httpx.MockTransport(firestore)), auth=Verify()))
    head = {"Authorization": "Bearer " + ".".join(base64.urlsafe_b64encode(json.dumps(p).encode()).decode().rstrip("=") for p in ({}, {"sub": "u1"})) + ".x"}
    answer = c.post("/v1/heard", json={"seconds": 90}, headers=head)
    assert answer.status_code == 200 and answer.json()["usage"]["plan"] == "free"
    [writes] = sent
    assert len(writes) == 2 and not any("voice_totals" in w["update"]["name"] for w in writes), "everybody's day is about what we pay"
    ups = {t["fieldPath"]: t["increment"]["integerValue"] for t in writes[0]["updateTransforms"]}
    assert ups == {"requests": "1", "ms": "90000", "near": "90000"}
    status[0] = 403  # no room: it was said already, and the app need not tell it again
    assert c.post("/v1/heard", json={"seconds": 5}, headers=head).status_code == 200
    status[0] = 500
    assert c.post("/v1/heard", json={"seconds": 5}, headers=head).status_code == 503, "the app keeps it and tells it later"
    for bad in ({"seconds": 0}, {"seconds": 3601}, {"seconds": "5"}, {"seconds": 5, "text": "үг"}, {}):
        assert c.post("/v1/heard", json=bad, headers=head).status_code in (400, 422)


def test_every_app_counts_with_the_same_numbers():
    root = Path(__file__).resolve().parents[1]
    want = [plans.LIMITS[p]["seconds"] for p in ("pro", "plus", "free")] + [plans.DAILY["seconds"]]
    for path in ("android/app/src/main/java/com/zevqora/zevvoice/Minutes.java", "ios/Sources/ZevCore/Minutes.swift", "desktop/src/minutes.rs"):
        text = (root / path).read_text(encoding="utf-8").replace("_", "")
        assert all(str(n) in text for n in want), path
