"""The way into an account on the site: what each form says, and what the rest of the site may know."""

import json
import re
import shutil
import subprocess

import pytest

from scripts.web_key import ROOT

SITE = ROOT / "site"
ASK = """
import { readFileSync } from "node:fs";
import { check, entryHref, entryOf, isAccount, letterAfter, misspelled, place } from "./lib/entry.ts";
const ok = "a@example.com";
console.log(JSON.stringify({
  forms: ["", "?mode=signup", "?mode=forgot", "?mode=SIGNUP", "?mode=admin", "?mode=verifyEmail&oobCode=x"].map(entryOf),
  back: ["in", "up", "forgot"].map((e) => entryOf(entryHref(e).slice("/account".length))),
  account: ["/account", "/account?mode=signup", "/accounts", "/faq"].map(isAccount),
  empty: check("in", "", ""), typo: check("up", "a@b", "x"), none: check("in", ok, ""), short: check("up", ok, "1234567"),
  old: check("in", ok, "1234567"), spaces: check("up", ok, " ".repeat(8)), forgot: check("forgot", ok, ""),
  exists: place("up", "exists"), wrong: place("in", "wrong"), policy: place("up", "weak"), odd: place("in", new Error("x")),
  gmail: ["in", "up", "forgot"].map((m) => check(m, "a@gmail.co", "12345678")?.say ?? null),
  shared: readFileSync("../shared/mail.tsv", "utf8").split("\\n").filter((l) => l && l[0] !== "#").map((l) => l.split("\\t")).filter(([m, a]) => misspelled(m) !== (a === "yes")),
  letter: [letterAfter("network", true), letterAfter("network", false), letterAfter("wait", true)],
}));
"""


@pytest.mark.skipif(not shutil.which("node"), reason="needs node")
def test_the_forms_answer_beside_the_right_field():
    run = subprocess.run(["node", "--input-type=module", "-e", ASK], cwd=SITE, capture_output=True, text=True, encoding="utf-8", timeout=30)
    if "ERR_UNKNOWN_FILE_EXTENSION" in run.stderr:
        pytest.skip("this Node is too old to read TypeScript")
    assert run.returncode == 0, run.stderr
    a = json.loads(run.stdout)
    assert a["forms"] == ["in", "up", "forgot", "in", "in", "in"]  # an address it does not know is the ordinary sign-in
    assert a["back"] == ["in", "up", "forgot"]
    assert a["account"] == [True, True, False, False]
    assert (a["empty"]["say"], a["typo"]["say"], a["none"]["say"], a["short"]["say"]) == ("noEmail", "badEmail", "noPassword", "weak")
    assert a["old"] is a["spaces"] is a["forgot"] is None  # a password is never judged at sign-in, and never trimmed
    assert a["exists"] == {"at": "email", "say": "exists"} and a["policy"]["at"] == "password"
    assert a["wrong"]["at"] == "both"  # never tells which of the two was wrong
    assert a["odd"] == {"at": "form", "say": "failed"}
    assert a["gmail"] == [None, "gmail", "gmail"] and a["shared"] == []  # who already has such an account can still sign in
    assert a["letter"] == ["unknown", "failed", "failed"]  # a lost answer is neither sent nor failed


def test_every_page_stays_free_of_the_sign_in_code():
    for name in ("lib/entry.ts", "components/Nav.tsx", "components/Go.tsx", "app/layout.tsx"):
        assert not re.search(r"""from ["'](@/lib|\.|\./lib)/auth["']""", (SITE / name).read_text(encoding="utf-8")), name


def test_one_place_makes_accounts_and_one_place_sends_letters():
    text = {p.name: p.read_text(encoding="utf-8") for p in (SITE / "components").rglob("*.tsx")}
    assert [n for n, t in text.items() if '"signUp"' in t] == ["Door.tsx"]
    assert [n for n, t in text.items() if "sendLink(" in t] == ["Account.tsx"]
