import pytest

from app.config import Settings
from app.engines import build_engines
from app.loanwords import EXACT, LANGUAGES, MAX_WORDS, SPELLINGS, WIDE, WORDS, mend, own_letters, restore


@pytest.mark.parametrize("heard,want", [
    ("Гитхаб дээр пуш хийчихээрэй.", "GitHub дээр push хийчихээрэй."),
    ("Би пул реквест нээчихсэн, чи ревью хийгээрэй", "Би pull request нээчихсэн, чи review хийгээрэй"),
    ("Энэ фийчерийг дараагийн спринтэд хийнэ.", "Энэ feature-ийг дараагийн sprint-д хийнэ."),
    ("Бэкенд бэлэн. Фронтенд үлдсэн.", "Backend бэлэн. Frontend үлдсэн."),
    ("back end бэлэн, front-end үлдсэн", "backend бэлэн, frontend үлдсэн"),
    ("Файрбэйсийн тохиргоо", "Firebase-ийн тохиргоо"),
    ("Би энэ зев войсыг ашиглаж байна", "Би энэ Zev Voice-ыг ашиглаж байна"),
    ("Пушлачихсан уу", "Push-лачихсан уу"),
    ("Коммитлоод пушлаарай", "Commit-лоод push-лаарай"),
    ("Маргааш мержлэхгүй, деплойлсон", "Маргааш merge-лэхгүй, deploy-лсон"),
    ("чи ревьюлвэл би апдейтлэе", "чи review-лвэл би update-лэе"),
    ("гитхаб луу пуш л хий", "GitHub луу push л хий"),
])
def test_english_words_get_their_spelling_back(heard, want):
    assert restore(heard) == want


@pytest.mark.parametrize("text", [
    "Энэ багийг өнөөдөр цуглуулна",  # "team", although it also sounds like "bug"
    "Зэв идсэн төмөр", "Пушкиний ном", "Мержин гэдэг нэр", "Пушлин гэдэг нэр", "багла, баглаад авчир", "Постоо шалгаарай", "Аав ээж хоёр 250,000 төгрөг өгөөгүй.",
    "GitHub дээр push хийв", ""])
def test_everything_else_stays(text):
    assert restore(text) == text


def test_the_list_goes_to_gemini():
    settings = Settings.from_env({"ZEV_ENV": "development", "ZEV_ENGINE": "gemini", "ZEV_GEMINI_API_KEY": "k",
                                  "ZEV_GEMINI_VOCABULARY": "Zaisan, GitHub"})
    config = build_engines(settings)[0]._config
    assert config["languageCodes"] == list(LANGUAGES)
    words = config["customVocabulary"]
    assert words[:2] == ["Zaisan", "GitHub"] and "pull request" in words and len(words) == len(set(words))
    assert len(WORDS) < MAX_WORDS and not any("=" in w or "," in w for w in WORDS)
    assert all(s == s.lower() for s in SPELLINGS)


@pytest.mark.parametrize("heard,want", [
    # As it came out for a real user on 2026-12-26.
    ("бүх мейн энэ тэр бүх юмаа шалгаад одоо нэмэх фьючер байна уу?", "бүх main энэ тэр бүх юмаа шалгаад одоо нэмэх feature байна уу?"),
    ("Тэгээд кибер секюрити, вулнерабилитис энэ тэр гэдгийг нь судлаарай.", "Тэгээд cyber security, vulnerabilities энэ тэр гэдгийг нь судлаарай."),
    ("Аутентикэйшн дээр алдаа гарсан", "Authentication дээр алдаа гарсан"),
    ("девелоперүүд энкрипшн хийсэн", "developer-үүд encryption хийсэн"),
    ("перформансыг нь оптимайз хий", "performance-ыг нь optimize хий"),
    ("нотификэйшнийг унтраагаад рисёрч хий", "notification-ийг унтраагаад research хий"),
])
def test_unlisted_english_words_are_known_by_their_sound(heard, want):
    assert restore(heard) == want


@pytest.mark.parametrize("text", [
    "Маркетингийн менежер серверийн дизайныг харлаа", "Манай стартапын апп", "Ордоор орж хонхроор гарлаа", "Мэн, мин, мөн, маань, майна",
    "Кибер аюулгүй байдал", "Өөрсдийн моделио хөгжүүлэх хэрэгтэй", "Профессурын багш"])
def test_mongolian_words_are_never_taken_for_english(text):
    assert restore(text) == text


def test_no_common_mongolian_word_changes():
    """The 50,000 most common words of Mongolian web pages, each on its own."""
    from pathlib import Path
    lines = (Path(__file__).parents[1] / "shared/lexicon.tsv").read_text(encoding="utf-8").splitlines()
    words = [line.split("\t")[1] for line in lines if line.startswith("m\t")]
    listed = tuple(s for s in SPELLINGS if " " not in s)  # on purpose, with any ending: "аппликейшнийг"
    changed = [w for w in words if not w.startswith(listed) and restore(w) != w]
    assert len(words) == 50_000 and len(EXACT) > 5_000 and len(WIDE) > 5_000
    assert len(changed) <= 15, changed


@pytest.mark.parametrize("heard,want", [
    ("Эн асуudal complex гэхдээ бий", "Эн асуудал complex гэхдээ бий"), ("Notification-ийн уntraад дахин", "Notification-ийн унтраад дахин"),
    ("уntra-гаад", "унтрагаад"), ("GitHub-ийг push хийв, iPhone-оос", "GitHub-ийг push хийв, iPhone-оос"), ("А4 цаас, B2B", "А4 цаас, B2B")])
def test_latin_letters_inside_a_mongolian_word(heard, want):
    assert mend(heard) == want


@pytest.mark.parametrize("heard,written", [
    ("Манай кейборд дээр бичнэ", "Манай keyboard дээр бичнэ"),
    ("дашбоордоо шалгаарай", "dashboard-оо шалгаарай"),
    ("Энэ баттон дээр дар", "Энэ button дээр дар"),
    ("бүх юман дээр аксэстэй", "бүх юман дээр access-тэй"),
    ("Ямар девайсаас орсон бэ", "Ямар device-аас орсон бэ"),  # "from", not "devices"
    ("юзерсийг харах", "users-ийг харах"),
    ("фийчрүүдээ нэм", "feature-үүдээ нэм"),
    ("аппликейшн нээгдэхгүй", "application нээгдэхгүй"),
    ("дизайн, сервер, маркетинг, контент", "дизайн, сервер, маркетинг, контент"),  # these are Mongolian by now
    ("Утасны фон, финний аялгуу, динар", "Утасны фон, финний аялгуу, динар"),
])
def test_everyday_english_is_spelled_in_english(heard, written):
    assert restore(heard) == written


def test_a_letter_of_another_alphabet_in_a_mongolian_word_becomes_ours():
    assert own_letters("Эنэ дэيرэмчид ирнэ") == "Энэ дэирэмчид ирнэ"
    assert own_letters("שלום гэж хэлсэн") == "שלום гэж хэлсэн"
