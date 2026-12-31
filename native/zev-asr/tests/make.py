"""Writes what the server's rules answer (app/loanwords.py, numbers.py, spoken.py): the device must answer the same.

python native/zev-asr/tests/make.py [how many random ones, for a longer look] > native/zev-asr/tests/text.tsv
"""
import ast, csv, random, re, sys
from pathlib import Path

ROOT = Path(__file__).parents[3]
sys.path.insert(0, str(ROOT))
from app import loanwords
from app.numbers import _SCALES, _TENS, _UNITS, write_digits
from app.spoken import _EMOJI, called, signs

loanwords.mend = lambda text: text  # repairs Gemini's mixed letters; the device's recogniser writes none
R = random.Random(7)
said = []
for name in ("numbers", "spoken", "loanwords"):
    for n in ast.walk(ast.parse((ROOT / f"tests/test_{name}.py").read_text(encoding="utf-8"))):
        if isinstance(n, ast.Constant) and isinstance(n.value, str) and re.search("[а-я]", n.value) and "\t" not in n.value:
            said.append(n.value)
if len(sys.argv) > 1:
    for f in (ROOT / "benchmark/gemini-results").glob("*.csv"):
        said += [r[k] for r in csv.DictReader(f.open(encoding="utf-8")) for k in ("reference", "prediction") if r.get(k)]
sound = [x.split("\t")[0][1:] for x in (ROOT / "app/english.tsv").read_text(encoding="utf-8").splitlines()]
heard = list(loanwords.SPELLINGS)
ends = ["", "", "", "ийг", "аас", "ээс", "тай", "д", "ууд", "үүдийг", "лаарай", "лчихсан", "-ийн", "ны", "руу", "с", "р", "гаа"]
num = [*_UNITS, *_TENS, *_SCALES, "зуу", "зуун", "мянгаас", "мянгаар", "саятай", "зуугаас", "зууг", "хагас", "3", "25", "150", "1500", "150,000", "2.5", "1'000"]
unit = ["төгрөг", "төгрөгөөр", "цаг", "цагт", "цагаас", "цагийн үед", "цаг хагаст", "хагаст", "минутад", "минут", "хувь", "хүн", "онд", "ирлээ", "гаруй", "гэхэд", "километр", "", "", "удаа", "доллар"]
filler = ["Маргааш", "бид", "хоёр", "энэ", "өглөөний", "хэдэн", "гоё", "Тэр", "очно", "уу?", "байна.", "юм аа,", "нэг", "манай", "сая", "Зэв ээ,", "би", "за", "-", "100-", "шинэ мөр", "асуултын тэмдэг", "догол мөр", "анхаарлын тэмдэг", "new line", "нэм"]
for _ in range(int(sys.argv[1]) if len(sys.argv) > 1 else 900):
    out = []
    for _ in range(R.randint(1, 4)):
        k = R.random()
        if k < .4: out += R.choices(num, k=R.randint(1, 4)) + [R.choice(unit)]
        elif k < .6: out.append(R.choice(heard + sound[:: 1 + len(sound) // 4000]) + R.choice(ends))
        elif k < .68: out.append(R.choice(list(_EMOJI)) + " эможи" + R.choice(["", ".", ",", "той"]))
        else: out.append(R.choice(filler))
    t = " ".join(x for x in out if x)
    said.append(t[0].upper() + t[1:] if R.random() < .5 else t)
seen = set()
for t in said:
    t = t.strip()
    if t in seen or "\n" in t or re.search(r"[а-яёөү][a-z]|[\u0590-\u06ff]", t, re.I): continue
    seen.add(t)
    print(t, signs(write_digits(called(loanwords.restore(t)))).replace("\n", "\\n"), sep="\t")
