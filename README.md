# ZEV Voice backend (by ZEVQORA)

Яриаг текст болгох backend: FastAPI/Python. Windows дээр локал ажиллана, Linux сервер дээр контейнерээр асааж болно.

**Одоогийн төлөв (2026-12-19):**
- HTTP гэрээ, хязгаар, алдаа, нууцлал unit тестээр шалгагдсан.
- Бодит ASR (BuzzASR, `0ff627f`) Linux Xeon CPU дээр бодит HTTP-аар 200 буцаасан. Windows laptop CPU дээр 504 гарсан. GPU дээр шалгаагүй.
- Найруулга, mn→en орчуулга хараахан байхгүй.
- Docker image **build хийж шалгаагүй**.

**Frontend (Хүслэн):** [docs/api-contract.md](docs/api-contract.md) · OpenAPI: [docs/openapi.json](docs/openapi.json)
**AI benchmark:** [benchmark/README.md](benchmark/README.md)
**Сайт:** [site/README.md](site/README.md)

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

## Бодит ASR (шалгаагүй)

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
  engines/          mock fixture, BuzzASR adapter, interface
  errors.py         нэг алдааны envelope
  main.py           FastAPI app, request-id, metadata-only лог
scripts/smoke.py    бодит HTTP smoke (stdlib)
tests/              unit + API тест
```
