"""Builds shared/fonts from the site's Onest (SIL OFL 1.1): one small static file per weight.

    npm --prefix site ci && pip install fonttools brotli && python tools/make_fonts.py
"""
import tempfile
from pathlib import Path

from fontTools.merge import Merger
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "site/node_modules/@fontsource-variable/onest/files"
WEIGHTS = {"Regular": 460, "Medium": 600, "Bold": 720}
NEED = "АБВГДЕЁЖЗИЙКЛМНОӨПРСТУҮФХЦЧШЩЪЫЬЭЮЯабвгдеёжзийклмноөпрстуүфхцчшщъыьэюяAZaz0123456789₮«»…·✕"

for name, weight in WEIGHTS.items():
    with tempfile.TemporaryDirectory() as tmp:
        parts = []
        for part in ("latin", "cyrillic", "cyrillic-ext"):
            font = TTFont(SRC / f"onest-{part}-wght-normal.woff2")
            font.flavor = None
            instancer.instantiateVariableFont(font, {"wght": weight}, inplace=True)
            for tag in ("GSUB", "GPOS", "GDEF", "STAT"):
                if tag in font and tag != "GPOS":
                    del font[tag]
            parts.append(f"{tmp}/{part}.ttf")
            font.save(parts[-1])
        font = Merger().merge(parts)
        for r in font["name"].names:
            text = {1: "Onest", 2: name, 4: f"Onest {name}", 6: f"Onest-{name}", 16: "Onest", 17: name}.get(r.nameID)
            if text:
                r.string = text
        out = ROOT / f"shared/fonts/Onest-{name}.ttf"
        font.save(out)
        cmap = TTFont(out).getBestCmap()
        print(out.name, out.stat().st_size, "missing:", "".join(c for c in NEED if ord(c) not in cmap) or "none")
