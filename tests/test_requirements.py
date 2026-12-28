"""Vercel installs requirements.txt. A library without an exact version there could change by itself between two deployments."""

import re
from importlib.metadata import distribution
from pathlib import Path


def test_everything_is_installed_by_exact_version():
    lines = [x.split(";")[0].strip() for x in Path("requirements.txt").read_text().splitlines() if x and not x.startswith("#")]
    pins = {re.sub(r"[-_.]+", "-", x.split("==")[0]).lower() for x in lines}
    assert all(re.fullmatch(r"[\w.-]+==[\w.]+", x) for x in lines)
    for name in pins - {"colorama"}:
        for need in distribution(name).requires or []:
            what, _, only = need.partition(";")
            if not only:  # needed always, not only on some system or for some extra
                assert re.sub(r"[-_.]+", "-", re.match(r"[\w.-]+", what)[0]).lower() in pins, (name, need)
