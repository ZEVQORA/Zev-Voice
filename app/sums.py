"""What Zev knows without asking a model: a sum, a percentage, today's date, the time, the days until a date.

Exact, at once and for nothing, where a model costs money, takes a second and is sometimes wrong. Only a question that is
nothing else is taken, word for word; anything more ("… гэж бич", "… яагаад") goes to the model as before.
"""

from __future__ import annotations

import re
from datetime import date, datetime, timedelta, timezone
from fractions import Fraction

from .numbers import _Text, group

HERE = timezone(timedelta(hours=8))  # Ulaanbaatar, no summer time
_DAYS = ("даваа", "мягмар", "лхагва", "пүрэв", "баасан", "бямба", "ням")
_NEAR = {"уржигдар": -2, "өчигдөр": -1, "өнөөдөр": 0, "маргааш": 1, "нөгөөдөр": 2}
_N = r"(\d+(?:\.\d+)?)"
_TO, _FROM, _BY, _OF = r"(?:т|д|ад|эд|од|өд)", r"(?:аас|ээс|оос|өөс)", r"(?:аар|ээр|оор|өөр)", r"(?:ийн|ын|ны|ний|н)"
_IT = r"(?:г|ыг|ийг)"
#: How such a question ends. Nothing else may stand there.
_END = re.compile(r"(?: (?:хэд(?: (?:вэ|бэ|болох вэ|болдог вэ|гарах вэ|гардаг вэ|юм бэ|болох|гарах))?|хэдтэй тэнцүү(?: вэ)?|тэнцүү хэд(?: вэ)?"
                  r"|юу вэ|тооцоод өг(?:өөч|өөрэй)?|бодоод өг(?:өөч|өөрэй)?|бодооч|бол|гэвэл|болох вэ))+$")
_SIGNS = {"нэмэх": "+", "нэм": "+", "хасах": "-", "хас": "-", "үржих": "*", "үржүүлэх": "*", "хуваах": "/", "×": "*", "x": "*", "х": "*", "÷": "/", ":": "/", "−": "-", "–": "-"}
_SHOWN = {"+": "+", "-": "−", "*": "×", "/": "÷"}
_WAYS = (  # "100-г 4-т хуваавал", "100-аас 30-г хасвал", "5 дээр 3-г нэмбэл", "12-г 5-аар үржвэл"
    (re.compile(rf"{_N} ?{_IT}? {_N} ?{_TO} хуваа(?:х|вал)?"), "/"),
    (re.compile(rf"{_N} ?{_FROM} {_N} ?{_IT}? хас(?:ах|вал)?"), "-"),
    (re.compile(rf"{_N} ?(?:{_TO}|дээр) {_N} ?{_IT}? нэм(?:эх|бэл)?"), "+"),
    (re.compile(rf"{_N} ?{_IT}? {_N} ?{_BY} үрж(?:их|вэл|үүлэх|үүлбэл)?"), "*"),
)
_PERCENT = re.compile(rf"{_N} ?{_OF} {_N} ?(?:хувь|процент|%)(?: нь)?")
_ROW = re.compile(rf"{_N}(?: ?[-+*/] ?{_N})+")


def _plain(text: str) -> str:
    """Small letters, number words as digits, no signs that only a sentence has."""
    text = re.sub(r"(?<=\d)[-–](?=[^\W\d])", " ", text.lower())  # "240-ийн"
    t, out, at, i = _Text(text), [], 0, 0
    while i < len(t.t):
        n, after = t.number(i)
        if n and not text[max(0, t.t[i].start() - 1):t.t[i].start()].isalpha():
            value = Fraction(str(n.value))
            out.append(text[at:t.t[i].start()] + (str(int(value)) if value.denominator == 1 else str(n.value)) + (" " + n.ending if n.ending else ""))
            at, i = t.t[n.end - 1].end(), n.end
        else:
            i = after if n is None else i + 1
    text = "".join(out) + text[at:]
    return re.sub(r"\s+", " ", re.sub(r"[?!,]|[.](?!\d)|^\s*зэв ээ\b", " ", text)).strip()


def _show(value: Fraction) -> tuple[str, str]:
    """The sign before it and the number, at most four digits after the point."""
    near = round(value, 4)
    whole, rest = divmod(abs(near), 1)
    digits = f"{float(rest):.4f}"[1:].rstrip("0").rstrip(".") if rest else ""
    return "=" if near == value else "≈", ("−" if near < 0 else "") + group(int(whole)) + digits


def _calculate(row: str) -> Fraction | None:
    parts = re.findall(r"\d+(?:\.\d+)?|[-+*/]", row)
    values, signs = [Fraction(p) for p in parts[::2]], parts[1::2]
    for ops in ("*/", "+-"):
        i = 0
        while i < len(signs):
            if signs[i] not in ops:
                i += 1
                continue
            a, b, s = values[i], values.pop(i + 1), signs.pop(i)
            if s == "/" and b == 0:
                return None
            values[i] = a * b if s == "*" else a / b if s == "/" else a + b if s == "+" else a - b
    return values[0]


def _sum(q: str) -> str | None:
    asked = _END.sub("", q)
    if m := _PERCENT.fullmatch(asked):
        sign, value = _show(Fraction(m[1]) * Fraction(m[2]) / 100)
        return f"{_show(Fraction(m[1]))[1]}-ийн {m[2]}% {sign} {value}"
    row = next((f"{m[1]} {sign} {m[2]}" for way, sign in _WAYS if (m := way.fullmatch(asked))), None)
    if row is None:
        row = re.sub(r"(?<![^\W\d])(" + "|".join(map(re.escape, sorted(_SIGNS, key=len, reverse=True))) + r")(?![^\W\d])", lambda m: _SIGNS[m[1]], asked.rstrip("= "))
        if not _ROW.fullmatch(row) or re.fullmatch(r"\d+(?:-\d+)+", asked):  # a date, a telephone number
            return None
    if len(row) > 120 or (value := _calculate(row)) is None or abs(value) >= 10**15:
        return None
    sign, shown = _show(value)
    left = " ".join(_SHOWN.get(p) or _show(Fraction(p))[1] for p in re.findall(r"\d+(?:\.\d+)?|[-+*/]", row))
    return f"{left} {sign} {shown}"


def _day(d: date) -> str:
    return f"{d.year} оны {d.month}-р сарын {d.day}, {_DAYS[d.weekday()]} гараг"


def _calendar(q: str, now: datetime) -> str | None:
    if re.fullmatch(r"(?:одоо )?(?:хэдэн цаг|цаг хэд)(?: (?:болж байна|болж байгаа|болсон|болов|юм))?(?: (?:вэ|бэ))?", q):
        return f"Улаанбаатарын цагаар {now:%H:%M}."
    near = "|".join(_NEAR)
    if m := re.fullmatch(rf"({near}) (?:хэд(?:эн|ний)?(?: (?:билээ|өдөр|дэх өдөр))?|хэд дэх өдөр|ямар (?:гараг|өдөр)|(?:он )?(?:сар )?өдөр хэд|огноо)(?: (?:болж байна|билээ|юм))?(?: (?:вэ|бэ))?", q):
        return f"{m[1].capitalize()} {_day(now.date() + timedelta(_NEAR[m[1]]))}."
    if m := re.fullmatch(r"(?:(?:(\d{4}) оны )?(\d{1,2}) ?(?:р|дугаар|дүгээр)? сарын (\d{1,2})(?: ?(?:ныг?|ний|нд|нийг|ний өдөр))?|(шинэ жил)) (?:хүртэл|болтол) (?:хэд(?:эн)?) (?:хоног|өдөр)(?: (?:үлдсэн|байна|үлдэж байна|байгаа))?(?: (?:вэ|бэ))?", q):
        try:
            day = date(int(m[1] or now.year), int(m[2] or 1), int(m[3] or 1))
            if not m[1] and day < now.date():
                day = day.replace(year=day.year + 1)
        except ValueError:
            return None
        left = (day - now.date()).days
        return f"{_day(day)} хүртэл {left} хоног үлдсэн." if left > 0 else None
    return None


def answer(question: str, now: datetime | None = None) -> str | None:
    """The answer, or None: the model is asked."""
    if len(question) > 200:
        return None
    q = _plain(question)
    return _sum(q) or _calendar(q, now or datetime.now(HERE))
