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
    body = RULES[RULES.index("function userLimit()"):RULES.index("function totalLimit()")]
    found = [(int(r), int(ms)) for r, ms in re.findall(r"'requests': (\d+), 'ms': (\d+)", body)]
    assert found == [(v["requests"], v["seconds"] * 1000) for v in (plans.LIMITS[p] for p in ("pro", "plus", "free"))]


def test_the_site_promises_the_same_minutes():
    site = (Path(__file__).resolve().parents[1] / "site/lib/plans.ts").read_text(encoding="utf-8")
    found = {name: int(minutes) * 60 for name, minutes in re.findall(r'id: "(\w+)", name: "\w+", minutes: (\d+)', site)}
    assert found == {name: limit["seconds"] for name, limit in plans.LIMITS.items()}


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
