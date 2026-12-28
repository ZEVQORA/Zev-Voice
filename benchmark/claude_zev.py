"""Who should answer «Зэв ээ»? The same made-up questions to three Claude models and to Gemini, through the server's own code.

    ZEV_CLAUDE_API_KEY=... ZEV_GEMINI_API_KEY=... python -m benchmark.claude_zev

Prints the answers for a person to read, with seconds and dollars. Costs about $0.10 in all. No score is made up here:
someone who speaks Mongolian has to say which answers are good.
"""

import os
import sys
import time

from app import telemetry
from app.engines import ClaudeTextStage, GeminiTextStage

MODELS = ("claude-opus-5-6", "claude-sonnet-5-6", "claude-haiku-5-5")
CHAT = {"small": True, "open": True, "length": 6}
CASES = [  # the text the user is in, what they said, their style
    ("", "Монголын хамгийн өндөр уул аль вэ, хэдэн метр вэ?", None),
    ("", "Гурав икс нэмэх долоо тэнцүү хорин тав бол икс хэд вэ? Яаж боддог юм?", None),
    ("", "Англи хэлний affect, effect хоёр юугаараа ялгаатай вэ?", None),
    ("", "Өнөөдөр долларын ханш хэд байна?", None),
    ("", "Найздаа маргааш 10 минут хоцорно гэж бич", CHAT),
    ("маргааш 10 цагт ирж чадахгүй ээ, өөр өдөр болгооч", "Үүнийг эелдэг болго", None),
    ("Уулзалт 15-нд 14:30 цагт болно, Болд ирэхгүй", "Англиар орчуул", None),
]


def main() -> None:
    claude, gemini = os.environ.get("ZEV_CLAUDE_API_KEY"), os.environ.get("ZEV_GEMINI_API_KEY")
    if not claude or not gemini:
        sys.exit("Set ZEV_CLAUDE_API_KEY and ZEV_GEMINI_API_KEY. Nothing was asked and there is no result.")
    text = "gemini-3.1-flash-lite"
    stages = {m: ClaudeTextStage("edit", gemini, model=text, claude_key=claude, claude_model=m) for m in MODELS}
    stages[text] = GeminiTextStage("edit", gemini, model=text)
    for name, stage in stages.items():
        print(f"\n## {name}")
        spent, times = 0.0, []
        for before, asked, style in CASES:
            calls, started = telemetry.begin(), time.perf_counter()
            try:
                out = stage.edit(before, asked, style, [])[0]
            except ValueError as exc:
                out = f"[refused by our check: {exc}]"
            times.append(time.perf_counter() - started)
            spent += sum(c.get("cost_usd") or 0 for c in calls)
            who = " + ".join(f"{c['model']} {c['status']}" for c in calls)  # shows when Gemini had to step in
            print(f"- {asked}\n  {times[-1]:.1f} s, {who}\n  {out}")
        print(f"median {sorted(times)[len(times) // 2]:.1f} s, ${spent / len(CASES):.5f} a question")


if __name__ == "__main__":
    main()
