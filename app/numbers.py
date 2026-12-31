"""Spoken Mongolian numbers and clock times in digits: "зуун тавин мянга" -> 150'000, "гурван цаг хорин минутад" -> 3:20 цагт.

The value never changes. A phrase that can mean something else stays as heard: "сая" is also "just now",
"гурван цаг" is also a duration, "хоёр гурван мянга" is a guess and not 2'3000.
"""

from __future__ import annotations

import re
from dataclasses import dataclass

_UNITS = {"нэг": 1, "нэгэн": 1, "хоёр": 2, "гурав": 3, "гурван": 3, "дөрөв": 4, "дөрвөн": 4, "тав": 5, "таван": 5,
          "зургаа": 6, "зургаан": 6, "долоо": 7, "долоон": 7, "найм": 8, "найман": 8, "ес": 9, "есөн": 9}
_TENS = {"арав": 10, "арван": 10, "хорь": 20, "хорин": 20, "гуч": 30, "гучин": 30, "дөч": 40, "дөчин": 40,
         "тавь": 50, "тавин": 50, "жар": 60, "жаран": 60, "дал": 70, "далан": 70, "ная": 80, "наян": 80, "ерэн": 90}
_SCALES = {"мянга": 1000, "мянган": 1000, "сая": 10**6, "тэрбум": 10**9}
# The last word may carry a case ending: "мянгаар", "саятай", "зуугаас".
_BASES = ((r"мянга?", "мянга"), (r"сая", "сая"), (r"тэрбум", "тэрбум"), (r"зуу(?:г(?=[аи]))?", "зуун"))
_END = r"(аар|аас|ыг|ийг|ын|ийн|ны|д|тай|г)"
_MONEY = r"төгрөг\w*|доллар\w*|юан\w*|евро\w*|вон\w*|рубл\w*"
_MEASURE = re.compile(rf"(?:{_MONEY}|хув[ьи]\w*|процент\w*|минут\w*|секунд\w*|цаг(?:ийн|ийг|аар|аас|т|тай)?"
                      r"|километр\w*|метр\w*|км|кг|килограмм?\w*|литр\w*|градус\w*)\Z", re.I)
_AFTER_MILLION = re.compile(rf"(?:{_MONEY}|хүн\w*|хэрэглэгч\w*|гаруй|орчим|шахам|илүү|удаа)\Z", re.I)
_YEAR = re.compile(r"он(?:ы|д|оос|ыг)?\Z", re.I)
_GUESS = {"хэдэн", "хэд", "олон", "хагас", "аравны", "зууны", "мянганы", "бүхэл"}
_PAIR = {"бид", "та", "тэд", "эд", "энэ", "тэр"}  # "бид хоёр" is "the two of us"
_DAYPART = {"өглөөний", "өдрийн", "оройн", "шөнийн", "үүрийн", "үдийн"}
_TOKEN = re.compile(r"\d+(?:[.,:'’]\d+)*|[^\W\d_]+")
_PLAIN = re.compile(r"\d{1,3}(?:[,'’]\d{3})+|\d+(?:[.,]\d{1,2})?")


@dataclass
class _Number:
    end: int  # index of the token after it
    value: float
    scaled: bool  # has мянга, сая or тэрбум
    ending: str = ""


def _digits(token: str) -> float | None:
    if not _PLAIN.fullmatch(token):
        return None
    return float(re.sub(r"[,'’](?=\d{3}(?:\D|\Z))", "", token).replace(",", "."))


def group(value: float) -> str:
    whole = f"{int(value):,}".replace(",", "'")
    return whole if value == int(value) else f"{whole}{f'{value % 1:.2f}'.rstrip('0')[1:]}"


class _Text:
    def __init__(self, text: str) -> None:
        self.text, self.t = text, list(_TOKEN.finditer(text))

    def word(self, i: int) -> str:
        return self.t[i][0].lower() if 0 <= i < len(self.t) else ""

    def joined(self, i: int) -> bool:
        """Only spaces between token i and the one before it."""
        return 0 < i < len(self.t) and self.text[self.t[i - 1].end():self.t[i].start()].isspace()

    def next(self, i: int) -> str:
        return self.word(i) if self.joined(i) else ""

    def _read(self, i: int) -> tuple[str, float, str] | None:
        """(kind, value, ending) of one number word."""
        w = self.word(i)
        if (d := _digits(w)) is not None:
            return "digits", d, ""
        for kind, table in (("unit", _UNITS), ("ten", _TENS), ("scale", _SCALES)):
            if w in table:
                return kind, table[w], ""
        if w in ("зуу", "зуун"):
            return "hundred", 100, ""
        for base, word in _BASES:
            if m := re.fullmatch(base + _END, w):
                return ("hundred", 100, m[1]) if word == "зуун" else ("scale", _SCALES[word], m[1])
        return None

    def number(self, i: int) -> tuple[_Number | None, int]:
        """The number that starts at token i, and where the run of number words ends."""
        total, part, last_scale, level, ending, scaled, ok = 0.0, None, float("inf"), 4, "", False, True
        k = i
        while k < len(self.t) and (k == i or self.joined(k)) and (r := self._read(k)):
            kind, value, end = r
            if ending:
                break  # "мянгаас арван мянга": the next number is a new one
            if kind == "scale":
                if part is None and not (value == 1000 and not total and k == i):
                    ok = False
                if value >= last_scale:
                    ok = False
                total += (1 if part is None else part) * value
                part, last_scale, level, scaled = None, value, 4, True
            elif kind == "digits":
                ok &= part is None and (not scaled or value < last_scale)
                part, level = value, 0
            elif kind == "hundred":
                ok &= level == 4 or (level == 1 and part is not None and part < 10)
                part, level = (part or 1) * 100, 3
            elif kind == "ten":
                ok &= level > 2
                part, level = (part or 0) + value, 2
            else:
                ok &= level > 1
                part, level = (part or 0) + value, 1
            ending = end
            k += 1
        value = total + (part or 0)
        return (_Number(k, value, scaled, ending) if ok and k > i else None), max(k, i + 1)


def _clock(t: _Text, i: int, n: _Number) -> tuple[int, str] | None:
    """A time of day that starts with the hour `n`: (token after it, text)."""
    hour = n.value
    if n.ending or n.scaled or hour != int(hour) or not 0 <= hour <= 24:
        return None
    h, k = int(hour), n.end
    if m := re.fullmatch(r"хагас(т|аас)", t.next(k)):  # "гурав хагаст"
        return (k + 1, f"{h}:30-{'д' if m[1] == 'т' else m[1]}") if 1 <= h else None
    m = re.fullmatch(r"цаг(т|аас|ийн)?", t.next(k))
    if not m:
        return None
    k += 1
    if not m[1]:
        half = re.fullmatch(r"хагас(т|аас)?", t.next(k))
        minute, _ = t.number(k) if t.joined(k) else (None, k)
        if half:
            shown, end, after = f"{h}:30", half[1], k + 1
        elif minute and not minute.scaled and minute.value == int(minute.value) and 0 < minute.value < 60:
            u = re.fullmatch(r"минут(ад|анд|т|аас)?", t.next(minute.end))
            if not u:
                return None
            shown, end, after = f"{h}:{int(minute.value):02d}", u[1], minute.end + 1
        elif t.next(k) == "гэхэд":
            return k, f"{h}:00 цаг"
        else:
            return None
        if end:
            return after, f"{shown} цаг{'аас' if end == 'аас' else 'т'}"
        # Without an ending it is a duration, unless the words around it say otherwise.
        if t.next(after) in ("гэхэд", "болж") or (i and t.joined(i) and t.word(i - 1) in _DAYPART):
            return after, f"{shown} цаг"
        return None
    follow = t.next(k)
    if m[1] == "ийн":
        return (k, f"{h}:00 цагийн") if follow == "үед" else None
    if m[1] == "аас" and follow in ("илүү", "их", "бага", "дээш", "доош", "урт", "богино", "цөөн"):
        return None
    if m[1] == "т" and t.joined(k):
        late, _ = t.number(k)  # "гурван цагт арван минут дутуу", "гурван цагт нэг удаа"
        if late and re.match(r"минут|удаа", t.next(late.end)):
            return None
    return k, f"{h}:00 цаг{m[1]}"


def _plain(t: _Text, i: int, n: _Number) -> str | None:
    value, follow = n.value, t.next(n.end)
    if follow == "хагас" and n.scaled:
        return None
    source = t.text[t.t[i].start():t.t[n.end - 1].end()]
    single = n.end == i + 1
    if n.scaled:
        if single:
            return None  # "мянган нуур", "сая ирсэн"
        if t.word(n.end - 1) == "сая" and t.word(i) in ("нэг", "хоёр") and n.end == i + 2:
            if follow and not _AFTER_MILLION.match(follow):
                return None  # "бид хоёр сая ирлээ"
        if value == int(value) and _YEAR.match(follow) and value < 2100:
            return str(int(value))
        return group(value) + (f"-{n.ending}" if n.ending else "")
    if single and source[0].isdigit():
        if re.fullmatch(r"\d{1,3}(?:,\d{3})+", source) or (source.isdigit() and value >= 1000 and re.match(_MONEY, follow)):
            return group(value)
        return None
    if n.ending or value == 1 or not _MEASURE.match(follow) or source[0].isdigit():
        return None
    return group(value)


def write_digits(text: str) -> str:
    t, out, done, i = _Text(text), [], 0, 0
    while i < len(t.t):
        n, after = t.number(i) if t._read(i) else (None, i + 1)
        if n:
            start = t.t[i].start()
            before = t.word(i - 1) if t.joined(i) else ""
            left = text[:start].rstrip()
            # "100-200 мянга", "арав, хорин мянга", "таваас арван мянга": the scale belongs to both numbers.
            shared = (start and text[start - 1] in "-–.,:'’$€") or (
                i and n.scaled and (re.search(r"[-–,]\Z", left) and t._read(i - 1)
                                    or re.fullmatch(r"(?:нэг|хоёр|гурв|дөрв|тав|зургаа|долоо|найм|ес|арв|хорь?и?|зуу)г?(?:аас|ээс|оос|өөс)", before)))
            if not shared and before not in _GUESS and not (before in _PAIR and t.word(i) == "хоёр"):
                new = _clock(t, i, n) or ((n.end, p) if (p := _plain(t, i, n)) else None)
                if new:
                    out += [text[done:start], new[1]]
                    after, done = new[0], t.t[new[0] - 1].end()
        i = after
    return "".join(out) + text[done:]
