"""Writes shared/sounds.tsv: how English words sound, one letter a sound, so that "вэйт лист" is known to be "waitlist".

    python tools/english/sounds.py cmudict.dict     # https://github.com/cmusphinx/cmudict (BSD)

Each line: the word as it is written, how common it is (0 to 140, as in shared/lexicon.tsv), its sounds. The words are those of
shared/lexicon.tsv, words.txt and modern.txt. What is heard is compared with them by sound alone: app/ears.py, `Sounds` in
Java, Swift and Rust.
"""

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT))
from app.ears import letters  # noqa: E402
from app.loanwords import WORDS  # noqa: E402

LETTER = {"AA": "a", "AE": "e", "AH": "a", "AO": "o", "AW": "au", "AY": "ai", "EH": "e", "ER": "er", "EY": "ei", "IH": "i", "IY": "i",
          "OW": "ou", "OY": "oi", "UH": "u", "UW": "u", "B": "b", "CH": "c", "D": "d", "DH": "d", "F": "f", "G": "g", "HH": "h", "JH": "j",
          "K": "k", "L": "l", "M": "m", "N": "n", "NG": "ng", "P": "p", "R": "r", "S": "s", "SH": "x", "T": "t", "TH": "s", "V": "v",
          "W": "v", "Y": "i", "Z": "z", "ZH": "j"}
KNOWN = 105  # a word that was listed by hand is as common as this

if __name__ == "__main__":
    say: dict[str, list[str]] = {}
    for line in Path(sys.argv[1]).read_text(encoding="utf-8").splitlines():
        word, *phones = line.split("#")[0].split()
        sound = "".join(LETTER[re.sub(r"\d", "", p)] for p in phones)
        own = say.setdefault(re.sub(r"\(\d\)$", "", word), [])
        if sound not in own:
            own.append(sound)
    common: dict[str, int] = {}
    spelled: dict[str, str] = {}
    for line in (ROOT / "shared/lexicon.tsv").read_text(encoding="utf-8").splitlines():
        kind, word, *count = line.split("\t")
        if kind == "e" and re.fullmatch("[a-z]{3,}", word):
            common[word] = int(count[0])
    here = Path(__file__).parent
    listed = [w for line in (here / "words.txt").read_text(encoding="utf-8").splitlines() if not line.startswith("#") for w in line.split()]
    listed += [line.split("\t")[0] for line in (ROOT / "shared/english.tsv").read_text(encoding="utf-8").splitlines() if line[:1] != "#"]
    modern = {w.removesuffix(".x").replace(".", ""): w.removesuffix(".x").split(".") for line in (here / "modern.txt").read_text(encoding="utf-8").splitlines()
              if not line.startswith("#") for w in line.split()}
    for word in [*(w for w in WORDS if " " not in w), *listed, *modern]:
        low = word.lower()
        if re.fullmatch("[a-z]{3,}", low):
            common[low] = max(common.get(low, 0), KNOWN)
            spelled.setdefault(low, word)
    rows = []
    for word, count in sorted(common.items(), key=lambda w: (-w[1], w[0])):
        parts = modern.get(word, [word])
        sounds = list(say.get(word, []))
        if len(parts) > 1 or not sounds:
            joined = "".join((say.get(p) or [letters(p)])[0] for p in parts)
            sounds += [joined] if joined not in sounds else []
        clean = list(dict.fromkeys(re.sub(r"(.)\1+", r"\1", s) for s in sounds))
        rows.append(f"{spelled.get(word, word)}\t{count}\t{' '.join(clean)}")
    (ROOT / "shared/sounds.tsv").write_text("\n".join(rows) + "\n", encoding="utf-8")
    print(len(rows), "words")
