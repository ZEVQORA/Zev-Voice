"""What the admins get an email about at once: attacks, our own mistakes, and speech that does not answer.

app/guard.py counts what was refused and adds it to one document a day. The database tells the new amounts, and it adds one
writer after another: so exactly one server sees an amount pass a level, and one email goes, without anything to remember.
"""

from __future__ import annotations

#: what: (the levels of a day, subject, what it means and what to do)
OF_A_DAY = {
    "crash": ((1, 20, 200), "Серверт алдаа гарлаа", "Өнөөдөр {} удаа. Тэр хүн хариу авалгүй үлдсэн. Vercel → zev-voice-api → Logs-оос шалтгааныг хараарай: лог 1 цагийн дараа устна."),
    "down": ((5, 50, 500), "Яриа, Зэв зарим хүнд хариу өгсөнгүй", "Өнөөдөр {} удаа. Gemini-ийн хязгаар, эсвэл бидний өдрийн дээд хэмжээ дүүрсэн байж магадгүй. Самбарын «Систем»-ээс өнөөдрийн хэрэглээг хараарай."),
    "token": ((20, 200), "Хуурамч нэвтрэлт олширлоо", "Өнөөдөр {} удаа, бүгд хаагдсан. Ихсээд байвал самбарын «Аюулгүй байдал» → «Халдлагын үед» алхмыг дагаарай."),
    "role": ((5, 50), "Админы хэсэг рүү орох гэж оролдлоо", "Өнөөдөр {} удаа, бүгд хаагдсан. Админ бүртгэлийнхээ нууц үгийг шинэчилж, Google дээр хоёр шатлалт нэвтрэлт асаасан эсэхээ шалгаарай."),
    "pay": ((10, 100), "Хуурамч төлбөрийн мэдэгдэл ирлээ", "Өнөөдөр {} удаа. Эдгээрээр багц нээгдээгүй. Төлсөн хүн багц нь нээгдээгүй гэвэл QPay-ийн түлхүүр солигдсон эсэхийг шалгаарай."),
    "code": ((30, 300), "Промо код таах гэж оролдлоо", "Өнөөдөр {} удаа байхгүй код оруулсан. Нэг хүн минутад 6-аас олон оролдож чадахгүй."),
}
#: Everything refused in one hour. Robots alone make a few hundred on an ordinary day (346 in one hour on 2026-12-29).
OF_AN_HOUR = (1_000, 10_000, 100_000)
HOUR = "Халдлага байж магадгүй", "Энэ цагт {} хүсэлт хаалаа. Самбарын «Аюулгүй байдал» → «Халдлагын үед» алхмыг дагаарай."


def passed(added: dict[str, int], now: dict[str, int]) -> list[tuple[str, str]]:
    """`added`: what this server has just added, `now`: what stands there after it. Returns (subject, words) of each level passed."""
    said = []
    for what, n in added.items():
        levels, subject, words = OF_A_DAY.get(what) or ((OF_AN_HOUR, *HOUR) if what[0] == "h" and what[1:].isdigit() else ((), "", ""))
        after = now.get(what, 0)
        if any(after - n < level <= after for level in levels):
            said.append((subject, words.format(f"{after:,}".replace(",", "'"))))
    return said
