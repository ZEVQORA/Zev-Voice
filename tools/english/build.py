"""Writes app/english.tsv: how English words sound when a recognizer writes them in Mongolian letters.

    python tools/english/build.py cmudict.dict     # https://github.com/cmusphinx/cmudict (BSD)

Two ways to read a word are joined: by its English sounds (CMUdict) and by its letters, as people who learned the word
from a screen say it. Every result that is also a Mongolian word, or the start of one with an ending, is dropped: the
list in shared/lexicon.tsv decides, so "маркетинг" and "сервер" stay Mongolian.
"""

import itertools
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT))
from app.loanwords import CYRILLIC, SPELLINGS, WORDS, plain, rough, stems  # noqa: E402

SOUND = {
    "AA": "о а", "AE": "э а", "AH": "а э о у и", "AO": "о", "AW": "ау", "AY": "ай", "EH": "э", "ER": "эр ур ёр ар", "EY": "эй",
    "IH": "и э", "IY": "и", "OW": "оу о", "OY": "ой", "UH": "у", "UW": "у ью", "B": "б", "CH": "ч", "D": "д", "DH": "д з",
    "F": "ф", "G": "г", "HH": "х", "JH": "ж", "K": "к", "L": "л", "M": "м", "N": "н", "NG": "нг", "P": "п", "R": "р",
    "S": "с", "SH": "ш", "T": "т", "TH": "т с", "V": "в", "W": "в у", "Y": "й", "Z": "з с", "ZH": "ж"}
LETTERS = [("tion", "шн шин шэн"), ("sion", "шн жн шин"), ("ture", "чэр чур"), ("ck", "к"), ("ch", "ч к"), ("sh", "ш"), ("ph", "ф"),
           ("th", "т с"), ("qu", "кв"), ("oo", "у"), ("ee", "и"), ("ea", "и э"), ("ou", "ау у о"), ("au", "ау о"), ("ow", "ау о"), ("ai", "эй"), ("ay", "эй"),
           ("ies", "ис из"), ("ey", "и эй"), ("oard", "орд оард"), ("oa", "о оу"), ("dge", "ж"), ("sch", "ск ш"), ("ng", "нг"), ("wh", "в"), ("x", "кс"), ("a", "а э эй"), ("b", "б"), ("c", "к"), ("d", "д"), ("e", "э и"),
           ("f", "ф"), ("g", "г ж"), ("h", "х"), ("i", "и ай"), ("j", "ж"), ("k", "к"), ("l", "л"), ("m", "м"), ("n", "н"), ("o", "о оу"),
           ("p", "п"), ("r", "р"), ("s", "с"), ("t", "т"), ("u", "у ью а"), ("v", "в"), ("w", "в"), ("y", "и й"), ("z", "з")]
# Met in real Mongolian text with another meaning (names, places, words the list does not have).
NOT = {"грос", "ленокс", "мурж", "ипек", "камет", "топографи", "профессур", "ордор", "кром", "мержин", "пана", "панаа", "коллер", "адрес", "партнёр", "чемпион", "каламс"}
MOST = 3000  # ways to read one word


def by_letters(word: str) -> list[list[str]]:
    word = re.sub(r"(?<=[a-z]{2})e$", "", re.sub(r"(.)\1", r"\1", word) if not re.search(r"oo|ee", word) else word)
    out, i = [], 0
    while i < len(word):
        for letters, sounds in LETTERS:
            if word.startswith(letters, i):
                sounds = sounds.split()
                if letters == "c" and word[i + 1:i + 2] in ("e", "i", "y"):
                    sounds = ["с"]
                out.append(sounds)
                i += len(letters)
                break
        else:
            i += 1
    return out


def by_sounds(phones: list[str]) -> list[list[str]]:
    """The weak vowel before a last n, l or m is often not written: "фэйшн", "тэмплэйт", "симпл"."""
    out = [SOUND[p].split() for p in phones]
    if len(phones) > 3 and phones[-2] == "AH" and phones[-1] in ("N", "L", "M"):
        out[-2].append("")
    return out


def ways(parts: list[list[str]], form=plain) -> set[str]:
    parts = [list(dict.fromkeys(form(s) if form is rough else s for s in p)) for p in parts]
    size = 1
    for p in parts:
        size *= len(p)
    while size > MOST:  # too many: keep the first choices of the longest lists
        longest = max(parts, key=len)
        size = size // len(longest) * (len(longest) - 1)
        longest.pop()
    return {form("".join(w)) for w in itertools.product(*parts)}


def main(dictionary: str) -> None:
    sounds: dict[str, list[list[str]]] = {}
    for line in Path(dictionary).read_text(encoding="utf-8").splitlines():
        head, *phones = line.split("#")[0].split()
        sounds.setdefault(re.sub(r"\(\d\)$", "", head), []).append([re.sub(r"\d", "", p) for p in phones])
    text = (Path(__file__).with_name("words.txt")).read_text(encoding="utf-8")
    listed = [w for w in WORDS if re.fullmatch(r"[A-Za-z]{3,}", w)]
    words = list(dict.fromkeys(listed + [w for line in text.splitlines() if not line.startswith("#") for w in line.split()]))
    mongolian, loose = {plain(w) for w in NOT}, {rough(w) for w in NOT}
    for line in (ROOT / "shared/lexicon.tsv").read_text(encoding="utf-8").splitlines():
        kind, *rest = line.split("\t")
        if kind != "e":
            for w in rest[:-1]:
                for s in (w, *stems(w)):
                    mongolian.add(plain(s))
                    loose.add(rough(s))
    exact: dict[str, str] = {}
    wide: dict[str, str] = {}
    for word in words:
        low = word.lower()
        readings = [by_sounds(phones) for phones in sounds.get(low, [])] + [by_letters(low)]
        for i, reading in enumerate(readings):
            for s in sorted(ways(reading)):  # a short word only by its real sounds, not by its letters
                if len(s) >= (4 if i < len(readings) - 1 else 6) and s not in mongolian:
                    exact.setdefault(s, word)
        for key in sorted(set().union(*(ways(r, rough) for r in readings))):
            if len(key) >= 8 and key not in loose:
                wide.setdefault(key, word)
    for heard, word in SPELLINGS.items():  # "дашборд" is listed, "дашбоорд" sounds the same
        if " " not in heard and len(plain(heard)) >= 5 and plain(heard) not in mongolian:
            exact[plain(heard)] = word
    exact = {k: w for k, w in exact.items() if wide.get(rough(k)) != w}
    rows = [f"={k}\t{w}" for k, w in sorted(exact.items())] + [f"~{k}\t{w}" for k, w in sorted(wide.items())]
    (ROOT / "app/english.tsv").write_text("\n".join(rows) + "\n", encoding="utf-8")
    print(len(words), "words,", len(exact), "exact and", len(wide), "rough sounds; nothing for:",
          " ".join(w for w in words if w not in exact.values() and w not in wide.values()))
    assert all(re.fullmatch(CYRILLIC, k) for k in exact)


if __name__ == "__main__":
    main(sys.argv[1])
