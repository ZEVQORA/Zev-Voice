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


OWN, GEMINI = "Өнөөдөр хоолон дээр халуун пирошки идэх", "Өнөөдрийн хоол дээр халуун пирожки идэх"


def test_a_model_is_asked_only_where_they_really_differ():
    assert ears.unsure(OWN, GEMINI)
    assert not ears.unsure("Сайн байна уу найз", "Сайн байна уу, найз аа?".replace(" аа", ""))
    assert not ears.unsure("Маргааш уулзах уу", "Маргааш уулзъя уу")  # one word
    assert not ears.unsure("Маргааш уулзах уу найз", "Маргааш уулзъя уу найзаа")  # two: the rule is as good
    assert not ears.unsure("Тэр надад хэлсэн", "За тэр чинь надад л ингэж хэлсэн")  # small ones that only one heard
    assert not ears.unsure("", "Сайн уу") and not ears.unsure("Сайн уу", "")
    assert not ears.unsure("Привет как дила преходи севодня", "Привет, как дела? Приходи сегодня.")
    assert not ears.unsure("өнөөдөр ажил хийнэ " * 50, "маргааш сургууль явна " * 50)


@pytest.mark.parametrize("text, own, gemini, good", [
    ("Өнөөдрийн хоолон дээр халуун пирожки идэх", OWN, GEMINI, True),
    ("Өнөөдрийн хоолон дээр халуун пирожки идэх шдээ гэж найз хэлсэн", OWN, GEMINI, False),  # more than was said
    ("Өнөөдрийн хоолон дээр халуун кофе идэх", OWN, GEMINI, False),  # a word nobody heard
    ("Халуун пирожки", OWN, GEMINI, False),  # most of it gone
    ("15 цагт уулзах уу", "15 цагт уулзахуу", "16 цагт уулзах уу", True),
    ("17 цагт уулзах уу", "15 цагт уулзахуу", "16 цагт уулзах уу", False),  # a number nobody said
    ("", OWN, GEMINI, False),
])
def test_only_what_somebody_heard_gets_through(text, own, gemini, good):
    assert ears.heard(text, own, gemini) is good


class Chooser:
    def __init__(self, answer):
        self.answer, self.asked, self.sound = answer, 0, None

    def status(self):
        from app.engines import ComponentStatus
        return ComponentStatus(True, "test")

    def choose(self, own, other, sound=None):
        self.asked, self.sound = self.asked + 1, sound
        if isinstance(self.answer, Exception):
            raise self.answer
        return self.answer


@pytest.mark.parametrize("answer, text", [
    ("Өнөөдрийн хоолон дээр халуун пирожки идэх", "Өнөөдрийн хоолон дээр халуун пирожки идэх"),
    ("Уучлаарай, би үүнийг мэдэхгүй байна.", ears.join(OWN, GEMINI)),
    (RuntimeError("down"), ears.join(OWN, GEMINI)),
])
def test_without_a_good_choice_the_two_are_joined_by_rule(answer, text):
    from app.service import TranscriptionService
    service = TranscriptionService.__new__(TranscriptionService)
    service.editor = Chooser(answer)
    assert service._both(OWN, GEMINI) == text
    assert service._both("Сайн уу", "Сайн уу") == "Сайн уу" and service.editor.asked == 1


def test_who_chooses_hears_the_sound_too_unless_it_is_long():
    import base64

    from app.audio import AudioClip
    from app.service import TranscriptionService
    service = TranscriptionService.__new__(TranscriptionService)
    service.editor = Chooser("Өнөөдрийн хоолон дээр халуун пирожки идэх")
    service._both(OWN, GEMINI, AudioClip(b"\1\0" * 16000, 16000, 1, 1.0))
    assert base64.b64decode(service.editor.sound)[:4] == b"RIFF"
    service._both(OWN, GEMINI, AudioClip(b"\1\0" * 16000 * 31, 16000, 1, 31.0))
    assert service.editor.asked == 2 and service.editor.sound is None
