"""Put new phone files on the site, where the installed apps find them.

    python scripts/release_phones.py <signed .apk> <.ipa>

Android puts it in itself after a tap (Updater.java); it takes only a file signed with our key. The iPhone app only says
that there is a new one: Apple lets no app outside the App Store install itself.
"""

from __future__ import annotations

import hashlib
import json
import plistlib
import re
import shutil
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SITE = ROOT / "site"


def put(file: Path, version: str, ending: str, module: str) -> dict:
    name, downloads = f"Zev-Voice-{version}-{ending}", SITE / "public/downloads"
    for old in downloads.glob(f"Zev-Voice-*-{ending}"):
        old.unlink()
    shutil.copy(file, downloads / name)
    (downloads / name).chmod(0o644)
    digest = hashlib.sha256((downloads / name).read_bytes()).hexdigest()
    for path in (SITE / "lib" / module, SITE / "next.config.ts"):
        text = re.sub(rf"Zev-Voice-[\d.]+-{re.escape(ending)}", name, path.read_text(encoding="utf-8"))
        if path.name == module:
            text = re.sub(r'version: "[\d.]+"', f'version: "{version}"', text)
            text = re.sub(r'sha256: "[0-9a-f]{64}"', f'sha256: "{digest}"', text)
        path.write_text(text, encoding="utf-8")
    return {"version": version, "url": f"/downloads/{name}", "sha256": digest}


def main(apk: Path, ipa: Path) -> None:
    gradle = (ROOT / "android/app/build.gradle").read_text(encoding="utf-8")
    code, version = int(re.search(r"versionCode (\d+)", gradle)[1]), re.search(r"versionName '([\d.]+)'", gradle)[1]
    with zipfile.ZipFile(ipa) as z:
        plist = next(n for n in z.namelist() if re.fullmatch(r"Payload/[^/]+\.app/Info\.plist", n))
        phone = plistlib.loads(z.read(plist))["CFBundleShortVersionString"]
    wanted = re.search(r'MARKETING_VERSION: "([\d.]+)"', (ROOT / "ios/project.yml").read_text(encoding="utf-8"))[1]
    if phone != wanted:
        raise SystemExit(f"The .ipa is {phone}, the project says {wanted}")
    for name, new in (("android", {"code": code} | put(apk, version, "Android.apk", "android.ts")), ("iphone", put(ipa, phone, "iPhone.ipa", "iphone.ts"))):
        (SITE / f"public/updates/{name}.json").write_text(json.dumps(new, indent=2) + "\n", encoding="utf-8")
    print(f"Android {version} ({code}) and iPhone {phone} are ready to publish with the site")


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
