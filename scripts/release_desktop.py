"""Put a new desktop version on the site, where installed apps find it and update themselves.

    ZEV_UPDATE_KEY=<key file> ZEV_UPDATE_PASSWORD=<password> python scripts/release_desktop.py <folder with the built files>

The folder holds what the Desktop and Mac jobs built: one -setup.exe, one .deb, one .dmg, one .app.tar.gz.
The key is not in the repository and not on GitHub (docs/desktop-updates.md). Without it nothing changes.
"""

from __future__ import annotations

import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SITE = "https://zev-voice.vercel.app"  # built into every installed app: it must keep answering after a move to a domain
CLI = "@tauri-apps/cli@2.13.1"
FILES = {  # built file, name on the site, type, and which installed apps take it as an update
    "windows": ("*-setup.exe", "Windows-Setup.exe", "application/vnd.microsoft.portable-executable", ["windows-x86_64"]),
    "mac": ("*.dmg", "Mac.dmg", "application/x-apple-diskimage", []),
    "linux": ("*.deb", "Linux.deb", "application/vnd.debian.binary-package", ["linux-x86_64-deb"]),
    "mac_update": ("*.app.tar.gz", "Mac.app.tar.gz", "application/gzip", ["darwin-aarch64", "darwin-x86_64"]),
}


def sign(file: Path, version: str) -> str:
    env = os.environ | {"TAURI_SIGNING_PRIVATE_KEY_PATH": os.environ["ZEV_UPDATE_KEY"], "TAURI_SIGNING_PRIVATE_KEY_PASSWORD": os.environ["ZEV_UPDATE_PASSWORD"]}
    subprocess.run(["npx", "-y", CLI, "signer", "sign", "--app-version", version, str(file)], check=True, env=env, stdout=subprocess.DEVNULL)
    return Path(f"{file}.sig").read_text(encoding="utf-8").strip()


def main(folder: Path) -> None:
    version = re.search(r'^version = "(.+?)"', (ROOT / "desktop/Cargo.toml").read_text(encoding="utf-8"), re.M)[1]
    names, digests, platforms = {}, {}, {}
    with tempfile.TemporaryDirectory() as tmp:
        for kind, (pattern, ending, _, systems) in FILES.items():
            found = list(folder.rglob(pattern))
            if len(found) != 1:
                raise SystemExit(f"{pattern}: expected one file, found {len(found)}")
            if kind != "mac_update" and version not in found[0].name:
                raise SystemExit(f"{found[0].name} is not version {version}")
            names[kind] = f"Zev-Voice-{version}-{ending}"
            file = Path(shutil.copy(found[0], Path(tmp) / names[kind]))
            digests[kind] = hashlib.sha256(file.read_bytes()).hexdigest()
            if systems:
                entry = {"url": f"{SITE}/downloads/{names[kind]}", "signature": sign(file, version)}
                platforms |= {s: entry for s in systems}
        downloads = ROOT / "site/public/downloads"
        for old in downloads.glob("Zev-Voice-*"):
            if any(old.name.endswith(f"-{ending}") for _, ending, _, _ in FILES.values()):
                old.unlink()
        for name in names.values():
            shutil.copy(Path(tmp) / name, downloads / name)
    manifest = {"version": version, "pub_date": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"), "platforms": platforms}
    (ROOT / "site/public/updates").mkdir(exist_ok=True)
    (ROOT / "site/public/updates/desktop.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    rows = "".join(f'  {k}: {{\n    url: "/downloads/{names[k]}",\n    sha256: "{digests[k]}",\n  }},\n' for k in ("windows", "mac", "linux"))
    (ROOT / "site/lib/desktop.ts").write_text(
        "// Ships atomically with the site. Written by scripts/release_desktop.py.\n"
        f'export const desktopBeta = {{\n  version: "{version}",\n{rows}}};\n', encoding="utf-8")
    config = ROOT / "site/next.config.ts"
    lines = [x for x in config.read_text(encoding="utf-8").splitlines() if not re.search(r'file\("Zev-Voice-[^"]*-(Windows-Setup\.exe|Mac\.dmg|Mac\.app\.tar\.gz|Linux\.deb)"', x)]
    at = next(i for i, x in enumerate(lines) if "-Android.apk" in x) + 1
    lines[at:at] = [f'      file("{names[k]}", "{FILES[k][2]}"),' for k in FILES]
    config.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"{version} is ready to publish with the site")


if __name__ == "__main__":
    main(Path(sys.argv[1]))
