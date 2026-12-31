"""Makes shared/emojifind.tsv: the words an emoji is found by, on both phone keyboards, offline.

python tools/emoji/build.py <folder>   the folder holds the npm packages cldr-annotations-full and cldr-annotations-derived-full, unpacked
The words are the Unicode Consortium's own (CLDR, Unicode licence), Mongolian and English, and everyday.tsv, by hand.
Each line: emoji, everyday words, words of its name, other words. A word stands once."""
import json, pathlib, re, sys

root, here = pathlib.Path(__file__).resolve().parents[2], pathlib.Path(__file__).resolve().parent
SKIP = {"of", "the", "with", "and", "in", "on", "a", "an", "ба", "нь", "дээр", "хийж", "буй", "байгаа", "бүхий", "бас"}


def words(phrases):
    return [w for p in phrases for w in re.findall(r"[^\W_]+", p.lower()) if w not in SKIP]


def bare(s):
    return s.replace("\ufe0f", "")


def main(folder):
    known = {}
    for lang in ("mn", "en"):
        for f in sorted(pathlib.Path(folder).rglob(f"{lang}/annotations.json")):
            d = json.loads(f.read_text("utf-8"))
            d = (d.get("annotations") or d.get("annotationsDerived"))["annotations"]
            for s, v in d.items():
                name, rest = known.setdefault(bare(s), ([], []))
                name += words(v.get("tts", [])); rest += words(v.get("default", []))
    own = {}
    for line in (here / "everyday.tsv").read_text("utf-8").splitlines():
        if line and line[0] != "#":
            s, w = line.split("\t"); own[bare(s)] = words([w])
    out, seen, lost = [], set(), []
    for line in (root / "shared/emoji.tsv").read_text("utf-8").splitlines():
        group, _, all_ = line.split("\t") if line[:1] != "#" and line.count("\t") == 2 else ("", "", "")
        if group in ("", "start", "signs"):
            continue
        for s in all_.split(" "):
            if s in seen:
                continue
            seen.add(s); name, rest = known.get(bare(s), ([], []))
            mine = list(dict.fromkeys(own.get(bare(s), []))); name = [w for w in dict.fromkeys(name) if w not in mine]; rest = [w for w in dict.fromkeys(rest) if w not in mine + name]
            if mine + name: out.append("\t".join([s, " ".join(mine), " ".join(name), " ".join(rest)]))
            else: lost.append(s)
    note = "# The words an emoji is found by: emoji, everyday words, its name, other words. Made by tools/emoji/build.py from CLDR (Unicode licence) and everyday.tsv, not by hand.\n"
    (root / "shared/emojifind.tsv").write_text(note + "\n".join(out) + "\n", "utf-8")
    print(len(out), "emoji,", len(lost), "without a name:", " ".join(lost[:20]))
    print("everyday but not in the list:", [s for s in own if s not in {bare(x) for x in seen}])


main(sys.argv[1])
