"""Scores what native/zev-asr's bench wrote, by the same rules as the Gemini and BuzzASR runs (benchmark.py).

python benchmark/offline.py <out.jsonl> [<rows.csv with id,reference,prediction>]
"""
import csv, json, statistics as st, sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from benchmark import distance, normalize

GEMINI = Path(__file__).parent / "gemini-results/batch-verbatim-auto-100.csv"


def score(pairs):
    ce = c = we = w = 0
    for want, got in pairs:
        a, b = normalize(want), normalize(got)
        ce += distance(a.replace(" ", ""), b.replace(" ", "")); c += len(a.replace(" ", ""))
        we += distance(a.split(), b.split()); w += len(a.split())
    return {"clips": len(pairs), "wer": round(100 * we / w, 2), "cer": round(100 * ce / c, 2)}


def main():
    rows = list(csv.DictReader(open(sys.argv[2] if len(sys.argv) > 2 else GEMINI)))
    want = {r["id"]: r for r in rows}
    got = [json.loads(x) for x in open(sys.argv[1]) if x.startswith("{")]
    got = [g for g in got if g["id"] in want]
    q = lambda v, p: round(sorted(v)[min(len(v) - 1, int(len(v) * p))], 3)
    out = score([(want[g["id"]]["reference"], g["text"]) for g in got])
    out |= {"empty": sum(not normalize(g["text"]) for g in got), "seconds": round(sum(g["sec"] for g in got)),
            "work_p50": q([g["work"] for g in got], .5), "work_p95": q([g["work"] for g in got], .95),
            "end_p50": q([g["end"] for g in got], .5), "end_p95": q([g["end"] for g in got], .95),
            "first_p50": st.median(g["first"] for g in got), "rtf": round(sum(g["work"] for g in got) / sum(g["sec"] for g in got), 4)}
    print(json.dumps({"offline": out, "other": score([(want[g["id"]]["reference"], want[g["id"]]["prediction"]) for g in got])}, ensure_ascii=False))


if __name__ == "__main__":
    main()
