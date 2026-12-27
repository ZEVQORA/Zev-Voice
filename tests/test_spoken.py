import pytest

from app.spoken import called, signs


@pytest.mark.parametrize("heard,text", [
    ("Сайн уу, шинэ мөр, маргааш уулзъя.", "Сайн уу\nМаргааш уулзъя."),
    ("Сайн байна уу. Шинэ мөр. Маргааш 10 цагт ирнэ үү.", "Сайн байна уу.\nМаргааш 10 цагт ирнэ үү."),
    ("нэгдүгээрт сүү шинэ мөр хоёрдугаарт талх", "нэгдүгээрт сүү\nХоёрдугаарт талх"),
    ("Эхний хэсэг. Шинэ догол мөр. Дараагийн хэсэг.", "Эхний хэсэг.\n\nДараагийн хэсэг."),
    ("Hello there new line see you tomorrow", "Hello there\nSee you tomorrow"),
    ("Чи ирэх үү, асуултын тэмдэг.", "Чи ирэх үү?"),
    ("чи ирэх үү асуултын тэмдэг би хүлээж байна", "чи ирэх үү? Би хүлээж байна"),
    ("Баяр хүргэе анхаарлын тэмдэг", "Баяр хүргэе!"),
    ("За тэгье, инээсэн эможи.", "За тэгье 😂"),
    ("Баярлалаа зүрхэн emoji", "Баярлалаа ❤️"),
    ("Баярлалаа. Гал эможи маргааш уулзъя", "Баярлалаа. 🔥 маргааш уулзъя"),
])
def test_signs_that_are_said(heard, text):
    assert signs(heard) == text


@pytest.mark.parametrize("heard", [
    "Энэ шинэ мөр дээр бичээрэй.", "Шинэ мөр эхлүүлээрэй.", "Анчид шинэ мөрний хойноос явлаа.", "Би нэг шинэ мөр олсон.",
    "Төгсгөлд нь асуултын тэмдэг тавь.", "Асуултын тэмдэг", "Асуултын тэмдэг гэж юу вэ?", "Тэр инээсэн эможи явуулсан.",
    "Инээсэн эможитой мессеж ирлээ.", "They launched a new line of shoes.", "Тэр инээсэн.", "Галын аюулаас сэргийлье.",
    "Зэв ээ, шинэ мөр нэмээд бич.", "Зэв ээ, баярлалаа зүрхэн эможи гэж хариул.", "Шинэ мөр",
    "Маргааш 10 цагт уулзъя.", "",
])
def test_what_is_only_talked_about_stays(heard):
    assert signs(heard) == heard


def test_every_app_gets_them_from_the_server():
    from fastapi.testclient import TestClient

    from app.config import Settings
    from app.main import create_app
    from tests.conftest import FakeRecognizer, make_wav

    class Heard(FakeRecognizer):
        def transcribe(self, clip, *words):
            return "сайн уу шинэ мөр арван мянган төгрөг зүрхэн эможи"

    c = TestClient(create_app(Settings(env="development", engine="asr"), recognizer=Heard()))
    r = c.post("/v1/transcribe", files={"audio": ("a.wav", make_wav(2.0), "audio/wav")}).json()
    assert r["final_text"] == r["raw_text"] == "сайн уу\n10'000 төгрөг ❤️"


@pytest.mark.parametrize("heard,text", [
    ("Заве, Монголын хамгийн өндөр уул юу вэ?", "Зэв ээ, Монголын хамгийн өндөр уул юу вэ?"),
    ("зэвэ үүнийг засаач", "Зэв ээ, үүнийг засаач"), ("Zevee үүнийг засаач", "Зэв ээ, үүнийг засаач"),
    ("Зев эй. Үүнийг засаач", "Зэв ээ, Үүнийг засаач"), ("Зэв ээ, үүнийг засаач", "Зэв ээ, үүнийг засаач"),
    *((same, same) for same in ("Завь дээр сууж загасчилсан", "Завтай юу?", "За, маргааш уулзъя", "Заваан байна", "Зав эхнэрт нь алга",
                                "Зэвсэг ээ", "Zev Voice дээр уулзъя", "Зэв ээ.", "Тэр Заве гэдэг хүн")),
])
def test_the_name_is_known_however_it_was_heard(heard, text):
    assert called(heard) == text
