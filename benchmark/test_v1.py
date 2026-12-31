"""Benchmark V1: scoring rules and the committed baseline are self-consistent.

    python -m unittest -v test_v1      (run inside benchmark/; stdlib only)
"""
import csv
import json
import statistics
import unittest
from pathlib import Path

from benchmark import distance, evaluate, normalize

HERE = Path(__file__).resolve().parent
BASE = HERE / "results" / "v1-linux-xeon-cpu"
TRAINING = HERE.parent / "training" / "benchmark.py"


class Scoring(unittest.TestCase):
    def test_normalize(self):
        self.assertEqual(normalize("ӨГЛӨӨ,  УБ_2!"), "өглөө уб 2")
        self.assertEqual(normalize("Й"), "й")
        self.assertEqual(distance("abc", "ac"), 1)

    def test_corpus(self):
        rows = [dict(engine="x", reference=a, prediction=b, attempted="1") for a, b in [("аа б", "ааб"), ("в", "...")]]
        s = evaluate(rows)["x"]
        self.assertEqual((s["cer"], s["wer"], s["no_output"]), (0.25, 1, 1))

    def test_training_uses_same_scorer(self):
        if TRAINING.exists():
            self.assertEqual(TRAINING.read_bytes().replace(b"\r\n", b"\n"),
                             (HERE / "benchmark.py").read_bytes().replace(b"\r\n", b"\n"))


class Baseline(unittest.TestCase):
    def test_clip_list(self):
        manifest = json.loads((HERE / "manifest.json").read_text())
        pilot = json.loads((HERE / "fleurs-pilot.json").read_text())["samples"]
        self.assertEqual(len(manifest), 12)
        self.assertEqual([m["id"] for m in manifest], [p["id"] for p in pilot])

    def test_results_match_per_clip_counts(self):
        ids = [m["id"] for m in json.loads((HERE / "manifest.json").read_text())]
        for engine in ("buzz", "base"):
            s = json.loads((BASE / f"{engine}.json").read_text())
            with (BASE / f"{engine}_metrics.csv").open(encoding="utf-8") as f:
                rows = list(csv.DictReader(f))
            self.assertEqual([r["id"] for r in rows], ids)
            m = s["metrics"]
            for k in ("char_errors", "chars", "word_errors", "words", "no_output"):
                self.assertEqual(m[k], sum(int(r[k]) for r in rows), (engine, k))
            self.assertAlmostEqual(m["cer"], m["char_errors"] / m["chars"])
            self.assertAlmostEqual(m["wer"], m["word_errors"] / m["words"])
            self.assertEqual(s["median_s"], statistics.median(float(r["e2e_s"]) for r in rows))
            self.assertEqual(s["failures"], sum(bool(r["error"]) for r in rows))

    def test_headline_numbers(self):
        m = json.loads((BASE / "buzz.json").read_text())
        self.assertEqual(round(m["metrics"]["cer"] * 100, 2), 8.28)
        self.assertEqual(round(m["metrics"]["wer"] * 100, 2), 22.75)
        self.assertEqual(round(m["median_s"], 2), 16.28)


if __name__ == "__main__":
    unittest.main()
