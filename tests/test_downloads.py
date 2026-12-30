"""The site must not offer a file that is missing, changed or served with the wrong name."""
import base64
import hashlib
import json
import re
import sys
from pathlib import Path

import pytest
from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PublicKey

ROOT = Path(__file__).parents[1]
SITE = ROOT / "site"
UPDATES = SITE / "public/updates/desktop.json"


def updates() -> dict:
    return json.loads(UPDATES.read_text(encoding="utf-8")) if UPDATES.exists() else {"platforms": {}}


def test_every_download_is_there_and_unchanged():
    text = "".join((SITE / "lib" / f).read_text(encoding="utf-8") for f in ("android.ts", "desktop.ts", "iphone.ts"))
    offered = re.findall(r'url: "(/downloads/[^"]+)",\s*sha256: "([0-9a-f]{64})"', text)
    assert len(offered) == 5
    for url, digest in offered:
        assert hashlib.sha256((SITE / "public" / url[1:]).read_bytes()).hexdigest() == digest, url
    names = {url.rsplit("/", 1)[1] for url, _ in offered} | {p["url"].rsplit("/", 1)[1] for p in updates()["platforms"].values()}
    assert names == {p.name for p in (SITE / "public" / "downloads").iterdir()}
    assert names == set(re.findall(r'file\("([^"]+)"', (SITE / "next.config.ts").read_text(encoding="utf-8")))


def test_installed_phones_are_told_about_the_same_files():
    """What Updater.java and the iPhone app read. A wrong fingerprint here would stop every update."""
    for name, module in (("android", "android.ts"), ("iphone", "iphone.ts")):
        new = json.loads((SITE / f"public/updates/{name}.json").read_text(encoding="utf-8"))
        text = (SITE / "lib" / module).read_text(encoding="utf-8")
        assert all(f'{k}: "{new[k]}"' in text for k in ("version", "url", "sha256")), name
        assert hashlib.sha256((SITE / "public" / new["url"][1:]).read_bytes()).hexdigest() == new["sha256"]
        assert re.fullmatch(r"/downloads/Zev-Voice-[0-9.]+-(Android\.apk|iPhone\.ipa)", new["url"])
    code = json.loads((SITE / "public/updates/android.json").read_text(encoding="utf-8"))["code"]
    assert isinstance(code, int) and code >= 15


def test_the_android_app_on_the_site_knows_our_server():
    """0.30, 0.31 and 0.32 went out without its address: typing worked, speaking said "Серверийн хаяг тохируулаагүй"."""
    sys.path.insert(0, str(ROOT / "scripts"))
    from release_phones import has_server
    assert has_server(SITE / "public" / json.loads((SITE / "public/updates/android.json").read_text(encoding="utf-8"))["url"][1:])


def check(file: bytes, signature: str, version: str) -> None:
    """What the installed app does before it lets a file in (minisign, as in tauri-plugin-updater)."""
    pubkey = json.loads((ROOT / "desktop/tauri.conf.json").read_text(encoding="utf-8"))["plugins"]["updater"]["pubkey"]
    key = base64.b64decode(base64.b64decode(pubkey).decode().splitlines()[1])
    _, sig, comment, whole = base64.b64decode(signature).decode().splitlines()[:4]
    sig, comment = base64.b64decode(sig), comment.removeprefix("trusted comment: ")
    assert sig[:2] == b"ED" and sig[2:10] == key[2:10], "signed with another key"
    public = Ed25519PublicKey.from_public_bytes(key[10:])
    public.verify(sig[10:], hashlib.blake2b(file).digest())
    public.verify(base64.b64decode(whole), sig[10:] + comment.encode())
    assert f"version:{version}" in comment.split("\t")


@pytest.mark.skipif(not UPDATES.exists(), reason="no version that updates itself is out yet")
def test_installed_apps_accept_the_update():
    new = updates()
    assert f'version: "{new["version"]}"' in (SITE / "lib/desktop.ts").read_text(encoding="utf-8")
    assert set(new["platforms"]) == {"windows-x86_64", "darwin-aarch64", "darwin-x86_64", "linux-x86_64-deb"}
    for entry in new["platforms"].values():
        path = entry["url"].removeprefix("https://zev-voice.vercel.app/")
        file = (SITE / "public" / path).read_bytes()
        check(file, entry["signature"], new["version"])
        with pytest.raises(InvalidSignature):
            check(file + b"x", entry["signature"], new["version"])
