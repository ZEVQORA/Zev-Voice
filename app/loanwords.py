"""English words inside Mongolian speech: the list the recognizer is told about, and their spelling.

People say "GitHub дээр push хийчих". A recognizer often writes such a word by ear ("пуш", "гитхаб").
`restore` turns the spellings listed in vocabulary.txt back into the English word and keeps the case
ending: "спринтэд" becomes "sprint-д", "пушлаарай" becomes "push-лаарай". Words that are not
listed there are looked up by their sound in english.tsv ("вулнерабилитис" is "vulnerabilities"), which holds no sound of a Mongolian word (tools/english/build.py).
Everything else stays as heard.
"""

from __future__ import annotations

import re
from pathlib import Path

LANGUAGES = ("mn-MN", "en-US")
MAX_WORDS = 1000  # Google's limit for customVocabulary


def _load() -> tuple[tuple[str, ...], dict[str, str]]:
    words, spellings = [], {}
    for line in Path(__file__).with_name("vocabulary.txt").read_text(encoding="utf-8").splitlines():
        if not line.strip() or line.startswith("#"):
            continue
        word, _, heard = line.partition("=")
        words.append(word.strip())
        for spelling in filter(None, (s.strip().lower() for s in heard.split(","))):
            spellings[spelling] = word.strip()
    return tuple(words), spellings


WORDS, SPELLINGS = _load()

# Case, possessive and plural endings, with the linking vowel or consonant that Mongolian adds before them.
_CASE = (r"(?:[гн]?(?:ийг|ыг|ийн|ын|аас|ээс|оос|өөс|аар|ээр|оор|өөр|аа|ээ|оо|өө)|г|ны|ний|н|[аэоө]?[дт]"
         r"|т[аоэ]й|руу|рүү|луу|лүү|[дт](?:аа|ээ|оо|өө))")
_ENDING = rf"(?:{_CASE}|н?(?:ууд|үүд){_CASE}?)"  # "юзерүүдийг": many, and a case
CYRILLIC = r"[а-яёөү]+"
_SAME = str.maketrans({"э": "е", "ы": "и", "й": "и", "ү": "у", "ө": "о", "ё": "о", "ю": "у", "я": "а", "ь": "", "ъ": "", "щ": "ш"})


def plain(word: str) -> str:
    """The word without the choices that a recognizer makes at random: э or е, one or two letters, й, ь."""
    word = re.sub(r"дж", "ж", re.sub(r"оу", "о", word.lower().translate(_SAME)))
    return re.sub(r"(.)\1+", r"\1", word)


def rough(word: str) -> str:
    """Only the kind of each vowel. Safe for long words alone."""
    word = re.sub(r"[аеиоу]+", lambda m: "а" if m[0][0] == "а" else "о" if m[0][0] in "оу" else "е", plain(word))
    return re.sub(r"(.)\1+", r"\1", word.replace("з", "с"))


def stems(word: str) -> list[str]:
    """The word without its case ending, in every way that is possible. The longest stem first."""
    return sorted({word[:-n] for n in range(1, min(9, len(word) - 2)) if re.fullmatch(_ENDING, word[-n:])}, key=len, reverse=True)


def _sounds() -> tuple[dict[str, str], dict[str, str]]:
    exact, wide, file = {}, {}, Path(__file__).with_name("english.tsv")
    for line in file.read_text(encoding="utf-8").splitlines() if file.exists() else ():
        sound, word = line.split("\t")
        (exact if sound[0] == "=" else wide)[sound[1:]] = word
    return exact, wide


EXACT, WIDE = _sounds()


def english(token: str) -> tuple[str, str] | None:
    """The English word that this sounds like, and its Mongolian ending."""
    low = token.lower()
    whole = [low, *stems(low)]
    if re.search("аас$|ээс$|оос$|өөс$", low):  # "девайсаас" is "from the device", not "devices"
        whole = [*whole[1:], low]
    for stem in whole:
        word = EXACT.get(plain(stem)) or WIDE.get(rough(stem))
        if word and (stem == low or len(plain(stem)) > 4):  # "short word + ending" is too often a Mongolian word
            return word, low[len(stem):]
    return None


# English words used as verbs: "пушлачихсан" is push + ла + чихсан. A bare "л" is the particle "only" and is not listed.
_TAIL = (r"(?:д|р[аэоө]й|ж|х(?:гүй)?|с[аэоө]н(?:гүй)?|чих\w*|н[аэоө]?|д[аэоө]г(?:гүй)?|в[аэоө]л|в|м[аэоө]{2}р|л[аэоө]{2}|[яеё])")
_VERB = rf"л(?:[аэоө]{{1,2}}{_TAIL}?|{_TAIL})"
_HEARD = re.compile(
    r"(?<![\w-])(" + "|".join(re.escape(s).replace(r"\ ", r"[ -]") for s in sorted(SPELLINGS, key=len, reverse=True))
    + rf")(?:-?({_ENDING}|{_VERB}))?(?![\w-])", re.I)


_LATIN = [("sh", "ш"), ("ch", "ч"), ("ts", "ц"), ("kh", "х"), ("ya", "я"), ("yo", "ё"), ("yu", "ю"),
          *zip("abvgdejziyklmnoprstufhcw", "абвгдэжзийклмнопрстуфхцв")]
_MIXED = re.compile(r"(?<![\w-])([а-яёөү]+)([a-z]+)(?:-(?=[а-яёөү]))?([а-яёөү]*)(?![a-z])", re.I)


def mend(text: str) -> str:
    """A Mongolian word that turned Latin in the middle ("асуudal", "уntраад") gets its own letters back.
    A word that starts in Latin is English with a Mongolian ending and stays."""
    def cyrillic(m: re.Match) -> str:
        middle = m[2].lower()
        for latin, letter in _LATIN:
            middle = middle.replace(latin, letter)
        return m[1] + middle + m[3]
    return _MIXED.sub(cyrillic, text)


# The recognizer now and then writes one letter of a Mongolian word in another alphabet: "Эنэ". It is always the same sound.
_ALIKE = str.maketrans({"ن": "н", "נ": "н", "ן": "н", "ر": "р", "ל": "л", "ل": "л", "م": "м", "מ": "м", "ת": "т", "ت": "т", "ס": "с", "س": "с",
                        "ד": "д", "د": "д", "ב": "б", "ب": "б", "غ": "г", "ג": "г", "ی": "и", "ي": "и", "י": "и"})
_ODD = re.compile(r"[\w]*[\u0590-\u06ff][\w]*")


def own_letters(text: str) -> str:
    """Such a letter inside a word that is Mongolian otherwise becomes ours, so the sound need not be heard again."""
    return _ODD.sub(lambda m: m[0].translate(_ALIKE) if len(re.findall("[а-яёөү]", m[0], re.I)) * 2 >= len(m[0]) else m[0], text)


def restore(text: str) -> str:
    text = mend(text)

    def put(m: re.Match, word: str, ending: str | None) -> str:
        starts = not text[:m.start()].strip() or text[:m.start()].rstrip()[-1] in ".!?"
        if starts and m[0][0].isupper():
            word = word[0].upper() + word[1:]
        if not ending:
            return word
        return f"{word}-{ending[1:] if re.fullmatch('[аэоө][дт]', ending) else ending}"

    text = _HEARD.sub(lambda m: put(m, SPELLINGS[m[1].lower().replace("-", " ")], m[2]), text)

    def by_sound(m: re.Match) -> str:
        found = english(m[0])
        return put(m, *found) if found else m[0]

    return re.sub(rf"(?<![\w-]){CYRILLIC}(?![\w-])", by_sound, text, flags=re.I)
