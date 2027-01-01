"""Fetches the files of speech without the internet for the tests and measurements: python scripts/voices.py <folder>

From the same address and with the same checks as the apps (shared/voices.tsv). Nothing of it goes into Git.
"""
import gzip, hashlib, sys, urllib.request
from pathlib import Path

LIST = (Path(__file__).parents[1] / "shared/voices.tsv").read_text(encoding="utf-8").splitlines()


def main(folder: str) -> None:
    to = Path(folder)
    to.mkdir(parents=True, exist_ok=True)
    base = next(x[2:] for x in LIST if x.startswith("# https://"))
    for _, _, name, size, sha, _, whole in sorted({tuple(x.split("\t")) for x in LIST if not x.startswith("#")}, key=lambda x: x[2]):
        zipped = to / f"{name}.gz"
        if not zipped.exists() or zipped.stat().st_size != int(size):
            urllib.request.urlretrieve(f"{base}{name}.gz", zipped)
        data = zipped.read_bytes()
        if hashlib.sha256(data).hexdigest() != sha or hashlib.sha256(raw := gzip.decompress(data)).hexdigest() != whole:
            sys.exit(f"{name}: not the file we measured")
        (to / name).write_bytes(raw)
        print(name, len(raw))


if __name__ == "__main__":
    main(sys.argv[1])
