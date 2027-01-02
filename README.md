# ZEV Voice (by ZEVQORA)

Монгол хэлний гар: ярьж эсвэл бичээд, шалгаад, оруулна. Чат руу өөрөө илгээхгүй.

| Хэсэг | Хавтас | Төлөв (2026-12-28) |
|---|---|---|
| API | `app/`, `index.py` | Байршсан: api.zev-voice.xyz (хуучин zev-voice-api-lovat.vercel.app ч ажиллана), `/readyz` ready. Багийн нэг хүн нэвтэрч, Windows аппаар ярьж ашигласан (2026-12-24) |
| Сайт | [site/](site/README.md) | Ажиллаж байна: zev-voice.xyz. Android 0.38, iPhone 0.35, Windows, Mac, Linux 0.22.0 татагдана. Бүртгэл (`/account`), админ самбар (`/admin`) |
| Android гар | [android/](android/README.md) | 0.39, Zev API-тай, офлайн яриатай. Загварчилсан Android дээр шалгасан, бодит утсан дээр хараахан шалгаагүй |
| iOS гар, апп | [ios/](ios/README.md) | 0.36. Гараасаа шууд ярих нь нэг бодит iPhone дээр ажилласан (0.10). Шинэ загвар симулятор дээр шалгагдсан, сайтаас IPA татна |
| Windows, Mac, Linux апп | [desktop/](desktop/README.md) | Нэг товч дараад ярина. Linux дээр бодит Gemini-ээр шалгасан, Windows дээр багийн нэг хүн ашигласан. Түлхүүр асуухгүй |
| Нэвтрэлт, өдрийн хязгаар | [firebase/](firebase/firestore.rules) | Google-ийн emulator дээр шалгасан. Дүрэм `zev-voice` төсөлд нийтлэгдсэн (2026-12-22) |

**Эхлэх:** [AGENTS.md](AGENTS.md) (дүрэм, шалгалт) · [docs/deploy.md](docs/deploy.md) (Vercel) · [docs/api-contract.md](docs/api-contract.md) · [docs/gemini-provider.md](docs/gemini-provider.md) (хэмжилт, үнэ, нөхцөл)

## Windows дээр асаах (PowerShell)

```powershell
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements-dev.txt
```

Mock горим (зөвхөн development, текст нь тогтмол fixture):

```powershell
$env:ZEV_ENV='development'; $env:ZEV_ENGINE='mock'; .\.venv\Scripts\python.exe -m app
```

Сервер `http://127.0.0.1:8000`-д сонсоно (loopback л). Development-д `http://127.0.0.1:8000/docs` нээгдэнэ.

Өөр терминалаас бодит HTTP smoke (синтетик 1 сек tone):

```powershell
.\.venv\Scripts\python.exe scripts\smoke.py --base http://127.0.0.1:8000
```

curl-ээр:

```powershell
curl.exe -X POST http://127.0.0.1:8000/v1/transcribe -F "audio=@clip.wav;type=audio/wav" -F output_language=mn -F style=raw
```

## Тест

```powershell
.\.venv\Scripts\python.exe -m pytest -q
```

## Тохиргоо

Зөвхөн орчны хувьсагчаар (`.env.example`-ийг харна уу). Гол дүрэм:

- `ZEV_ENV` анхдагч нь `production`, `ZEV_ENGINE` анхдагч нь `asr`.
- `ZEV_ENGINE=mock` нь **зөвхөн** `ZEV_ENV=development`-тэй хамт зөвшөөрөгдөнө; бусад үед сервер асахаас татгалзана (exit 2).
- asr горимд загвар бэлэн биш бол `/readyz` 503, `/v1/transcribe` 503 `engine_not_ready`. Fixture руу чимээгүй шилжихгүй.
- Анхдагч host `127.0.0.1`. Гадагш нээхгүй.

## Gemini-ээр асаах

```powershell
$env:ZEV_ENV='development'; $env:ZEV_ENGINE='gemini'; $env:ZEV_GEMINI_API_KEY='…'; .\.venv\Scripts\python.exe -m app
```

## BuzzASR (нөөц хувилбар)

1. Загварын файлуудыг зөвшөөрсөн локал хавтаст байрлуул (сервер өөрөө татахгүй). Weights-ийг Git-д бүү оруул.
2. `pip install -r requirements-asr.txt` (pin хийгдээгүй — эхний амжилттай ажиллуулалтын дараа pin хийнэ).
3. `$env:ZEV_ENV='production'; $env:ZEV_ENGINE='asr'; $env:ZEV_ASR_MODEL_PATH='D:\models\buzzasr'; .\.venv\Scripts\python.exe -m app`
4. `/readyz` 200 болсны дараа smoke-оо бодит/нийтийн WAV-аар ажиллуул.

## Linux сервер (Docker) — build хийж шалгаагүй

```bash
docker build -t zev-voice-backend:dev .
docker run --rm -p 127.0.0.1:8000:8000 -e ZEV_ENV=development -e ZEV_ENGINE=mock zev-voice-backend:dev
```

- Контейнер `zev` (uid 10001) эрхгүй хэрэглэгчээр ажиллана. Image-д secret, `.env`, аудио, weights орохгүй (`.dockerignore`).
- Контейнер дотор `0.0.0.0` дээр сонсох ёстой; host руу зөвхөн `127.0.0.1:`-ээр publish хий.
- Healthcheck: `/healthz`.
- Default image нь ASR dependency агуулаагүй тул asr горимд `/readyz` 503 байна.

## Бүтэц

```
app/
  config.py         орчны тохиргоо, mock/production хамгаалалт
  audio.py          WAV декод + шалгалт (MIME-д найдахгүй)
  multipart_form.py санах ойд multipart уншигч, stream үеийн хэмжээний хязгаар
  service.py        recognize -> polish -> translate, timeout, зэрэг ажлын хязгаар
  auth.py, quota.py Firebase токен, өдрийн хязгаар
  telemetry.py      ZEVQORA руу зөвхөн metadata
  engines/          Gemini (яриа, текст), BuzzASR, mock
  errors.py         нэг алдааны envelope
  main.py           FastAPI app, request-id, metadata-only лог
scripts/smoke.py    бодит HTTP smoke (stdlib)
tests/              unit + API тест
```
