import pytest

from app.config import Settings
from app.engines import build_engines
from app.loanwords import LANGUAGES, MAX_WORDS, SPELLINGS, WORDS, restore


@pytest.mark.parametrize("heard,want", [
    ("Гитхаб дээр пуш хийчихээрэй.", "GitHub дээр push хийчихээрэй."),
    ("Би пул реквест нээчихсэн, чи ревью хийгээрэй", "Би pull request нээчихсэн, чи review хийгээрэй"),
    ("Энэ фийчерийг дараагийн спринтэд хийнэ.", "Энэ feature-ийг дараагийн sprint-д хийнэ."),
    ("Бэкенд бэлэн. Фронтенд үлдсэн.", "Backend бэлэн. Frontend үлдсэн."),
    ("back end бэлэн, front-end үлдсэн", "backend бэлэн, frontend үлдсэн"),
    ("Файрбэйсийн тохиргоо", "Firebase-ийн тохиргоо"),
    ("Би энэ зев войсыг ашиглаж байна", "Би энэ Zev Voice-ыг ашиглаж байна"),
])
def test_english_words_get_their_spelling_back(heard, want):
    assert restore(heard) == want


@pytest.mark.parametrize("text", [
    "Энэ багийг өнөөдөр цуглуулна",  # "team", although it also sounds like "bug"
    "Зэв идсэн төмөр", "Пушкиний ном", "Мержин гэдэг нэр", "Постоо шалгаарай", "Аав ээж хоёр 250,000 төгрөг өгөөгүй.",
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
