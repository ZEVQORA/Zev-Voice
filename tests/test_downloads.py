"""The site must not offer a file that is missing, changed or served with the wrong name."""
import hashlib
import re
from pathlib import Path

SITE = Path(__file__).parents[1] / "site"


def test_every_download_is_there_and_unchanged():
    text = "".join((SITE / "lib" / f).read_text(encoding="utf-8") for f in ("android.ts", "desktop.ts"))
    offered = re.findall(r'url: "(/downloads/[^"]+)",\s*sha256: "([0-9a-f]{64})"', text)
    assert len(offered) == 4
    for url, digest in offered:
        assert hashlib.sha256((SITE / "public" / url[1:]).read_bytes()).hexdigest() == digest, url
    names = {url.rsplit("/", 1)[1] for url, _ in offered}
    assert names == {p.name for p in (SITE / "public" / "downloads").iterdir()}
    assert names == set(re.findall(r'file\("([^"]+)"', (SITE / "next.config.ts").read_text(encoding="utf-8")))
