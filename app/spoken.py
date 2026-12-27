"""Signs a person says instead of types: "шинэ мөр", "асуултын тэмдэг", "инээсэн эможи".

Only a phrase that stands by itself counts. "Энэ шинэ мөр дээр бич" and "асуултын тэмдэг тавь" are about the sign, so they
stay as heard. Here and not in the apps, so that every app has it at once.
"""

from __future__ import annotations

import re

_EMOJI = {
    "инээсэн": "😂", "инээж байгаа": "😂", "инээдтэй": "😂", "инээмсэглэсэн": "😊", "инээмсэглэж байгаа": "😊", "баяртай": "😊",
    "зүрх": "❤️", "зүрхэн": "❤️", "зүрхний": "❤️", "дурласан": "😍", "зүрхэн нүдтэй": "😍", "уйлсан": "😭", "уйлж байгаа": "😭",
    "гунигтай": "😢", "уурласан": "😡", "уурлаж байгаа": "😡", "гайхсан": "😮", "бодсон": "🤔", "бодож байгаа": "🤔",
    "нүд ирмэсэн": "😉", "нүдээ ирмэсэн": "😉", "унтсан": "😴", "унтаж байгаа": "😴", "гал": "🔥", "галын": "🔥", "галтай": "🔥",
    "баярын": "🎉", "алга ташсан": "👏", "алга ташиж байгаа": "👏", "залбирсан": "🙏", "залбирч байгаа": "🙏", "эрхий хуруу": "👍",
    "лайк": "👍", "like": "👍", "булчин": "💪", "булчингийн": "💪", "хүчтэй": "💪", "зуун": "💯", "100": "💯",
}
_NAMES = "|".join(sorted(map(re.escape, _EMOJI), key=len, reverse=True))
# Words after the phrase that make it something people talk about.
_ABOUT = (r"(?!\s*(?:тавь|тави|нэм|явуул|илгээ|хий|бич|ав|уст|арилга|эхл|гар|оруул|ашигла|гэ[жсдвх]|гэдэг|гэх|нь|бол|биш|байна|байг|байх|дээр|доор|руу|рүү|"
          r"хаана|хэдэн|юу|шиг|хэрэг|ба|болон|эсвэл|of|for|in|is|was)\w*)")
_NOT_AFTER = "".join(rf"(?<!\b{w} )" for w in ("энэ", "тэр", "нэг", "ямар", "хэдэн", "олон", "бас", "бүр", "a", "the", "this", "that", "one", "each", "every", "your", "my"))
_END = r"(?![^\W_])"  # "мөрний", "эможитой" are other words


def _phrase(words: str) -> str:
    return rf"(?P<gap>\A|[\s,.!?…]+){_NOT_AFTER}\b(?:{words}){_END}{_ABOUT}"


_MARK = re.compile(_phrase(r"(?P<ask>асуултын тэмдэг|question mark)|(?:анхаарлын|анхааруулах|анхааруулгын|дуудлагын) тэмдэг|exclamation mark") + r"[ ,.!?]*", re.I)
_LINE = re.compile(_phrase(r"(?P<far>(?:шинэ )?догол мөр|new paragraph)|шинэ мөр|new line") + r"[ ,.!?]*", re.I)
_FACE = re.compile(_phrase(rf"(?P<face>{_NAMES}) (?:эможи|эможи|иможи|имоожи|emoji)") + r"(?P<stop>[.,]?)", re.I)
_CALLED = re.compile(r"\s*(?:зэв|зев|zev)\W*(?:э+|ee)?(?![^\W_])", re.I)


# What "Зэв ээ" was heard as. None of these is a word that a sentence begins with; "завь" (a boat) is, so it is not here.
_NAME = re.compile(r"^\W*(?:(?:зэв|зев|зав|zev)[ -](?:э{1,3}|ээй|эй|е|ee|хөө)|(?:зэв|зев|зав|zev)(?:э|е|ээ|еэ|эй|ей|ээй|ee|e))(?!\w)\W*(?=\w)", re.I)


def called(text: str) -> str:
    """The name the way the apps know it, when somebody calls Zev at the beginning."""
    return _NAME.sub("Зэв ээ, ", text, count=1)


def signs(text: str) -> str:
    if _CALLED.match(text):  # what Zev is asked to do stays in words
        return text
    out = _MARK.sub(lambda m: m[0] if not text[:m.start()].strip() else ("?" if m["ask"] else "!") + " ", text)
    out = _LINE.sub(lambda m: _before(m) + ("\n\n" if m["far"] else "\n"), out)
    out = _FACE.sub(lambda m: (m["gap"].rstrip(" ,") + " " if m["gap"] else "") + _EMOJI[m["face"].lower()], out)
    out = re.sub(r"(\n|[?!] )(\w)", lambda m: m[1] + m[2].upper(), out) if out != text else out
    return out.strip() or text  # nothing but "шинэ мөр": the words are better than nothing


def _before(m: re.Match) -> str:
    """The sentence before a new line keeps its full stop, a comma goes."""
    return m["gap"].strip().rstrip(",")
