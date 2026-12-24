"""English words inside Mongolian speech: the list the recognizer is told about, and their spelling.

People say "GitHub дээр push хийчих". A recognizer often writes such a word by ear ("пуш", "гитхаб").
`restore` turns the spellings listed in vocabulary.txt back into the English word and keeps the case
ending: "спринтэд" becomes "sprint-д". Only listed spellings change; everything else stays as heard.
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
_ENDING = (r"(?:[гн]?(?:ийг|ыг|ийн|ын|аас|ээс|оос|өөс|аар|ээр|оор|өөр|аа|ээ|оо|өө)|г|ны|ний|н|[аэоө]?[дт]"
           r"|т[аоэ]й|руу|рүү|луу|лүү|ууд|үүд|[дт](?:аа|ээ|оо|өө))")
_HEARD = re.compile(
    r"(?<![\w-])(" + "|".join(re.escape(s).replace(r"\ ", r"[ -]") for s in sorted(SPELLINGS, key=len, reverse=True))
    + rf")(?:-?({_ENDING}))?(?![\w-])", re.I)


def restore(text: str) -> str:
    def spell(m: re.Match) -> str:
        word, ending = SPELLINGS[m[1].lower().replace("-", " ")], m[2]
        starts = not text[:m.start()].strip() or text[:m.start()].rstrip()[-1] in ".!?"
        if starts and m[1][0].isupper():
            word = word[0].upper() + word[1:]
        if not ending:
            return word
        return f"{word}-{ending[1:] if re.fullmatch('[аэоө][дт]', ending) else ending}"

    return _HEARD.sub(spell, text)
