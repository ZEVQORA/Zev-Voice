"""Builds shared/lexicon.tsv: word frequencies for the offline keyboard. Text itself is never kept.

    pip install pyarrow fsspec aiohttp requests
    python tools/lexicon/build.py shared/lexicon.tsv

Source: HuggingFaceFW/fineweb-2 (khk_Cyrl) and HuggingFaceFW/fineweb (English), ODC-BY 1.0.
Lines: "m<TAB>word<TAB>score", "b<TAB>previous<TAB>next<TAB>score", "e<TAB>word<TAB>score";
score = round(10 * ln(count per 100 million)), so a higher number is more common.
"""

from __future__ import annotations

import collections
import math
import re
import sys
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

HF = "https://huggingface.co/datasets/HuggingFaceFW/"
MN = HF + "fineweb-2/resolve/af9c13333eb981300149d5ca60a8e9d659b276b9/data/khk_Cyrl/train/000_00000.parquet"
EN = HF + "fineweb/resolve/main/sample/10BT/000_00000.parquet"
WORD = {"mn": re.compile(r"[а-яёөү]+"), "en": re.compile(r"[a-z]+(?:'[a-z]+)?")}
# Machine-translated advertising that dominates parts of the crawl.
SPAM = re.compile("бутлуур|бутлагч|тээрэм|бетон зуурмаг|казино|покер|слот|бооцоо|крипто|порно|виагра|биткойн", re.I)
MN_WORDS, MN_PAIRS, EN_WORDS = 50_000, 40_000, 12_000


EVERYDAY = Path(__file__).with_name("everyday.tsv")


def everyday(mn: dict[str, int]) -> dict[str, int]:
    """Spoken words by hand. The rarest words make room, so that the phones' list does not grow."""
    own = dict(line.split("\t") for line in EVERYDAY.read_text(encoding="utf-8").splitlines() if line and line[0] != "#")
    out = dict(mn)
    for word, score in own.items():
        out[word] = max(out.get(word, 0), int(score))
    rare = sorted((w for w in mn if w not in own), key=lambda w: out[w])
    for word in rare[:max(0, len(out) - len(mn))]:
        del out[word]
    return dict(sorted(out.items(), key=lambda x: -x[1]))


def groups(url: str) -> int:
    import fsspec
    import pyarrow.parquet as pq
    return pq.ParquetFile(fsspec.open(url, block_size=4 << 20).open()).metadata.num_row_groups


def count(job):
    import fsspec
    import pyarrow.parquet as pq
    lang, url, index = job
    table = pq.ParquetFile(fsspec.open(url, block_size=4 << 20).open()).read_row_group(index, columns=["text"])
    words, docs, pairs = collections.Counter(), collections.Counter(), collections.Counter()
    for text in table.column(0).to_pylist():
        if lang == "mn" and SPAM.search(text):
            continue
        seen, here = set(), collections.Counter()
        for sentence in re.split(r"[.!?\n,;:()\"«»]+", text.lower().replace("’", "'")):
            tokens = WORD[lang].findall(sentence)
            here.update(tokens)
            seen.update(tokens)
            if lang == "mn":
                pairs.update(zip(tokens, tokens[1:]))
        docs.update(seen)
        words.update({w: min(n, 5) for w, n in here.items()})  # one long page must not decide
    return lang, words, docs, collections.Counter({k: v for k, v in pairs.items() if v > 1})


def main(out: str) -> None:
    jobs = []
    for lang, url, wanted in (("mn", MN, 160), ("en", EN, 8)):
        n = groups(url)
        jobs += [(lang, url, n * k // wanted) for k in range(wanted)]
    total = {lang: [collections.Counter() for _ in range(3)] for lang in ("mn", "en")}
    with ProcessPoolExecutor(6) as pool:
        for lang, *parts in pool.map(count, jobs):
            for have, new in zip(total[lang], parts):
                have.update(new)

    def scored(counter, size, keep, limit):
        for key, n in [kv for kv in counter.most_common() if keep(*kv)][:limit]:
            yield key, round(10 * math.log(n * 1e8 / size))

    words, docs, pairs = total["mn"]
    size = sum(words.values())
    vowel = re.compile("[аэиоуөүяёюеы]")
    mn = dict(scored(words, size, lambda w, n: docs[w] >= 6 and len(w) <= 24 and (vowel.search(w) or w in ("л", "ч", "д", "г", "ш", "нь")), MN_WORDS))
    mn = everyday(mn)
    en_words, en_docs, _ = total["en"]
    with open(out, "w", encoding="utf-8", newline="\n") as f:
        f.writelines(f"m\t{w}\t{s}\n" for w, s in mn.items())
        f.writelines(f"b\t{a}\t{b}\t{s}\n" for (a, b), s in
                     scored(pairs, size, lambda p, n: n >= 5 and p[0] in mn and p[1] in mn, MN_PAIRS))
        f.writelines(f"e\t{w}\t{s}\n" for w, s in
                     scored(en_words, sum(en_words.values()), lambda w, n: en_docs[w] >= 5 and (len(w) > 1 or w in "ai"), EN_WORDS))
    print("mn tokens", size, "words", len(mn), "en tokens", sum(en_words.values()))


if __name__ == "__main__":
    main(sys.argv[1])
