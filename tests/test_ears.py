"""Two hearings of one sound: what each is better at is kept. The sentences are ours, spoken by made-up voices."""

import time

import pytest

from app import ears


@pytest.mark.parametrize("own, gemini, text", [
    # English from Gemini
    ("Маргааш гурван цагт зүүн дээр метринг хий.", "Маргааш гурван цагт Zoom дээр meeting хий.", "Маргааш гурван цагт Zoom дээр meeting хий."),
    # Mongolian from ours
    ("Аккаунт маань хэзээ ирэх вэ? Тэр кинонд гол дүр тоглосон.", "Акаунт маань хэзээ ирэх вэ? Тэр кинонд гол дүрд тоглосн.", "Аккаунт маань хэзээ ирэх вэ? Тэр кинонд гол дүр тоглосон."),
    ("Чи тэр видеог үзсэн үү? Ёстой инээтэй байсан шүү.", "Читэр видеог үзсэн үү? Ёстой инээтай байсан шүү.", "Чи тэр видеог үзсэн үү? Ёстой инээтэй байсан шүү."),
    # Gemini wrote it in other letters, or something nobody said
    ("Аав ээж хоёр өнөөдөр хөдөө явсан.", "Авэчэр өнөөдөр хödöö yabsan.", "Аав ээж хоёр өнөөдөр хөдөө явсан."),
])
def test_each_does_what_it_is_better_at(own, gemini, text):
    assert ears.join(own, gemini) == text


@pytest.mark.parametrize("own, gemini", [
    ("", "Сайн уу"),
    ("Зе ведер ис найс тудей энд воорм", "The weather is nice today and warm."),
    ("Привет как дила преходи севодня", "Привет, как дела? Приходи сегодня."),
])
def test_another_language_is_left_to_gemini(own, gemini):
    assert ears.join(own, gemini) == gemini


def test_the_same_twice_is_the_same():
    for text in ("Ок, 150'000 төгрөг.", "GitHub дээр push хийчихлээ 😀", "3:20 цагт уулзъя!", "нэг\nхоёр"):
        assert ears.join(text, text).split() == text.split()


def test_a_long_one_keeps_nobody_waiting():
    ears.warm()
    own, other = "Маргааш өглөө эрт босоод гүйнэ гэж бодож байна " * 12, "Маргааш өглөө ирт босоод гүйнэ гээд бодож байлаа " * 12
    begun = time.perf_counter()
    ears.join(own, other)
    assert time.perf_counter() - begun < 0.1


def test_the_server_gets_both_lists():
    """They lie in shared/, most of which is not sent to Vercel."""
    import json
    from pathlib import Path
    left_out = json.loads((Path(__file__).parent.parent / "vercel.json").read_text())["functions"]["index.py"]["excludeFiles"]
    folders = left_out[1:left_out.index("}")].split(",")
    assert "shared" not in folders and "shared/fonts" in folders
    assert all((ears._SHARED / f).is_file() for f in ("lexicon.tsv", "sounds.tsv"))


def test_two_that_heard_different_things_are_not_mixed():
    """A bad recording: a mix of the two would be a sentence nobody said."""
    gemini = "Оройн хоолондоо халаасан цуйван иднэ."
    assert ears.join("Урьд нь хүмүүс бага цөөн байсан", gemini) == gemini
