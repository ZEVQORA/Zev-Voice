"""Two hearings of the same sound made into one text. `join` asks no model, it takes a tenth of a millisecond.

Our own model (native/zev-asr, on the person's device) knows Mongolian well and few English words; Gemini knows English words
and sometimes turns a Mongolian word into another. `join` goes through both word by word. Where they agree, that is it. Where
they differ, English that sounds the same is taken from Gemini, and otherwise the reading that is a word, is common and goes
with the word before it. Where they differ in more than two words, a light model that hears the sound may choose (`unsure`, then
`choose` in engines/gemini_text.py); `heard` lets through only what at least one of the two heard. Measured in docs/two-ears.md.
"""

from __future__ import annotations

import difflib
import re
from functools import lru_cache
from pathlib import Path

_SHARED = Path(__file__).resolve().parent.parent / "shared"
_CYRILLIC = re.compile("[а-яёөү]")
_SAME = dict(zip("абвгдежзийклмнопрстуфхцчшщыэюяёөү", "abvgdejziiklmnoprstufhscxxieuaoou", strict=True))
_VOWELS = set("aeiou")
_NEAR = {frozenset(p) for p in "bp dt gk sz bv fp xs cj xj cx jz gh kh mn zx vu tc ts".split()}
#: How much more (or less) ours is believed when both are words: measured, docs/two-ears.md.
PLAIN, MIXED = 25, 0
#: Below this share of words in common one of them heard noise. With a microphone far away that was ours more often.
ALIKE = 0.4
#: So many differing words are worth a question: with 2, as before, 3 in 10 more were asked and nothing was better for it.
ASK = 2.5
#: Longer than this is not asked about: the answer would take too long to wait for.
MOST = 120


@lru_cache(1)
def _english() -> dict[str, tuple[str, ...]]:
    """How each English word is said, in the letters of _SAME."""
    lines = (line.split("\t") for line in (_SHARED / "sounds.tsv").read_text(encoding="utf-8").splitlines())
    return {word.lower(): tuple(sounds.split()) for word, _, sounds in lines}


@lru_cache(1)
def _mongolian() -> tuple[dict[str, int], dict[tuple[str, str], int]]:
    """How common each Mongolian word is, and which two stand together."""
    words, pairs = {}, {}
    for line in (_SHARED / "lexicon.tsv").read_text(encoding="utf-8").splitlines():
        kind, *w, count = line.split("\t")
        if kind == "m":
            words[w[0]] = int(count)
        elif kind == "b":
            pairs[w[0], w[1]] = int(count)
    return words, pairs


def warm() -> None:
    """Reads the two lists before anybody needs them."""
    _english(), _mongolian()


def _once(s: str) -> str:
    return re.sub(r"(.)\1+", r"\1", s)


def letters(word: str) -> str:
    """How a word that is in no list is said, by its letters."""
    for a, b in (("tion", "xn"), ("ph", "f"), ("ck", "k"), ("ch", "C"), ("sh", "x"), ("ee", "i"), ("oo", "u"), ("c", "k"), ("w", "v"), ("y", "i"), ("q", "k"), ("C", "c"), ("'", "")):
        word = word.replace(a, b)
    return _once(word)


def _sound(word: str) -> tuple[str, ...]:
    w = word.lower()
    if _CYRILLIC.search(w):
        return (_once("".join(_SAME.get(c, "") for c in w)),)
    return _english().get(w) or (letters(w),)


def _gap(c: str) -> int:
    return 35 if c in _VOWELS else 50 if c in "hrn" else 80


def _apart(a: str, b: str) -> int:
    row = [0]
    for y in b:
        row.append(row[-1] + _gap(y))
    for x in a:
        new = [row[0] + _gap(x)]
        for j, y in enumerate(b):
            change = 0 if x == y else 30 if x in _VOWELS and y in _VOWELS else 45 if frozenset((x, y)) in _NEAR else 100
            new.append(min(row[j] + change, row[j + 1] + _gap(x), new[-1] + _gap(y)))
        row = new
    return row[-1] * 2 // max(1, len(a) + len(b))


def apart(a: str, b: str) -> int:
    """Two pieces of text, in whichever letters: 0 they sound the same, 100 nothing alike."""
    def said(text: str) -> list[str]:
        out = [""]
        for token in re.findall(r"[A-Za-z]+|[а-яёөүА-ЯЁӨҮ]+", text):
            out = [x + s for x in out for s in _sound(token)[:3]][:16]
        return out
    return min(_apart(x, y) for x in said(a) for y in said(b))


def _bare(w: str) -> str:
    return re.sub(r"[^\w'-]", "", w.lower()).strip("'-")


def _latin(w: str) -> bool:
    return bool(re.match("[a-z]", _bare(w)))


def _known(w: str) -> float:
    """How sure it is that this is a word at all."""
    w = _bare(w)
    if not w or w.isdigit() or _latin(w) and len(w) < 3:
        return 1
    if _latin(w):
        return 1 if re.match("[a-z']+", w)[0] in _english() else 0.4
    words = _mongolian()[0]
    return 1 if w in words else 0.9 if any(w[:i] in words for i in range(len(w) - 1, max(2, len(w) - 6), -1)) else 0.2


def _common(w: str, before: str | None) -> float:
    words, pairs = _mongolian()
    w, before = _bare(w), _bare(before or "")
    own = words.get(w, 50 if _known(w) > 0.5 else 20)
    pair = pairs.get((before, w))
    return own if pair is None else max(own, pair - words.get(before, 0) + 172)


def _worth(words: list[str], before: str | None, after: str | None) -> float:
    total = 0.0
    for w in words:
        total += _common(w, before) + 90 * _known(w)
        before = w
    if after:
        total += (_common(after, before) - _common(after, None)) / 2
    return total / len(words)


def _pick(own: list[str], other: list[str], before: str | None, after: str | None, trust: int) -> list[str]:
    if any(map(_latin, other)) and not any(map(_latin, own)) and min(map(_known, other)) > 0.8 and apart(" ".join(own), " ".join(other)) < 50:
        return other
    if all(map(_latin, [*own, *other])):
        return other
    digits = [any(c.isdigit() for w in side for c in w) for side in (own, other)]
    if digits[0] != digits[1]:
        return own if digits[0] else other
    return own if digits[0] or _worth(own, before, after) + trust >= _worth(other, before, after) else other


def _side_by_side(own: list[str], other: list[str]) -> list[tuple[list[str], list[str]]]:
    """Word by word where that is possible; otherwise what sounds the same at the end is taken apart first."""
    if len(own) == len(other):
        return [([x], [y]) for x, y in zip(own, other, strict=True)]
    if min(len(own), len(other)) > 1 and apart(own[-1], other[-1]) < 25:
        return [*_side_by_side(own[:-1], other[:-1]), ([own[-1]], [other[-1]])]
    return [(own, other)]


def _ours(own: str) -> bool:
    """Ours knows Mongolian only. Of 25 Russian clips it never wrote more than 42% Mongolian words, of 25 English ones none."""
    known = [w in _mongolian()[0] for w in map(_bare, own.split()) if _CYRILLIC.search(w)]
    return bool(known) and sum(known) * 2 >= len(known)


def _words(text: str) -> list[str]:
    return re.findall(r"[^\W_]+", text.lower())


def unsure(own: str, other: str) -> bool:
    """Do they differ in so many words that it is worth waiting for an answer? A word or two are left to `join`, which is as
    good there. A word that only one of them heard counts half: it is mostly a small one (docs/two-ears.md)."""
    a, b = _words(own), _words(other)
    if not a or not b or len(b) > MOST or not _ours(own):
        return False
    return sum(max(j - i, m - k) / (1 if op == "replace" else 2)
               for op, i, j, k, m in difflib.SequenceMatcher(None, a, b, False).get_opcodes() if op != "equal") >= ASK


def heard(text: str, own: str, other: str) -> bool:
    """Is every word of `text` one that somebody heard, or nearly? Nothing made up, nothing left out, the same numbers."""
    a, b, words = _words(own), _words(other), _words(text)
    both, run = {*a, *b}, "".join(a) + " " + "".join(b)
    if not min(len(a), len(b)) - 2 <= len(words) <= max(len(a), len(b)) + 2:
        return False
    numbers = [re.findall(r"\d+", t) for t in (text, own, other)]
    if numbers[0] not in numbers[1:]:
        return False
    return all(len(w) < 3 or w in run or any(difflib.SequenceMatcher(None, w, x, False).ratio() >= 0.6 for x in both) for w in words)


def join(own: str, other: str) -> str:
    """`own`: what our model heard, `other`: what Gemini heard. Punctuation and capitals are Gemini's."""
    a, b = own.split(), other.split()
    plain = [[_bare(w) for w in side] for side in (a, b)]
    if not b or not _ours(own):
        return other
    match = difflib.SequenceMatcher(None, *plain, False)
    # In plain Mongolian ours makes fewer mistakes than Gemini; among English words it is the other way round.
    mixed = any(map(_latin, b))
    if not mixed and match.ratio() < ALIKE:
        return other
    trust = MIXED if mixed else PLAIN
    out: list[str] = []
    for op, i, j, k, m in match.get_opcodes():
        mine, theirs = a[i:j], b[k:m]
        after = a[j] if j < len(a) else None
        if op == "equal":
            out += theirs
        elif not mine:  # only one of them heard it
            out += theirs if all(_known(w) > 0.8 for w in theirs) else []
        elif not theirs:
            more = [w for w in mine if len(_bare(w)) > 2]
            if more and out:
                *out, last = out
                out += [*_dressed([last], ""), *_dressed(more, last)]
            else:
                out += more
        else:
            for x, y in _side_by_side(mine, theirs):
                out += _dressed(_pick(x, y, out[-1] if out else None, after if x is mine else None, trust), y[-1])
    return " ".join(out)


def _dressed(words: list[str], like: str) -> list[str]:
    """The full stop or comma stays where Gemini put it."""
    stop = re.search(r"[.,!?…:;]+$", like)
    return [*words[:-1], re.sub(r"[.,!?…:;]+$", "", words[-1]) + (stop[0] if stop else "")]
