# ZEV Voice backend — API гэрээ v0.2 (Хүслэнд)

**Код:** `work/asr-training-smoke` (суурь `feat/zev-asr-training` @ `d641bc5`, backend нь `fix/buzzasr-http` @ `0ff627f`).
**Машинаар уншигдах схем:** [docs/openapi.json](openapi.json) — бодит кодоос export хийсэн. `tests/test_openapi.py` код ба файл зөрвөл унана.

## 0. Одоо юу ажилладаг вэ

| Хэсэг | Төлөв |
|---|---|
| `/healthz`, `/readyz`, `/v1/transcribe` маршрут, алдааны envelope, хязгаар | Ажиллана, тестлэгдсэн (unit + бодит HTTP) |
| **Танилт (BuzzASR, `mode=asr`)** | Codex: Linux Xeon CPU дээр 3 бодит HTTP хүсэлт 200, 13.1–17.7 сек. **Энэ Windows laptop CPU (i9-13900HX) дээр 7 сек клип 20 сек-д багтахгүй → 504 `timeout`.** CUDA энд хараахан суугаагүй. |
| **Найруулга** (`style=natural`) | **Ажиллахгүй.** asr горимд `final_text=null` + `polish_unavailable` |
| **Орчуулга** (`output_language=en`) | **Ажиллахгүй.** asr горимд `final_text=null` + `translation_unavailable` |
| Mock (`mode=mock`) | Зөвхөн `ZEV_ENV=development ZEV_ENGINE=mock`. Текст нь тогтмол `[MOCK] …` fixture, аудиог сонсдоггүй. |
| Auth, HTTPS | Энэ branch-д **байхгүй** (зөвхөн loopback). Тусдаа ажил. |

## 1. Base URL

Frontend-д нэг тохиргоо: `ZEV_API_BASE_URL` (нэрийг Хүслэн өөрөө сонгоно). Hardcode бүү хий.

| Орчин | Base URL | Төлөв |
|---|---|---|
| Нэг компьютер дээр (browser/desktop тест) | `http://127.0.0.1:8000` | шалгасан |
| Android emulator → host | `http://10.0.2.2:8000` | **туршаагүй** |
| Бодит Android утас | LAN хаяг — тусдаа тохирно | **туршаагүй**, public tunnel хийхгүй |

Сервер анхдагчаар зөвхөн `127.0.0.1` дээр сонсоно. Утаснаас холбохын тулд `ZEV_HOST`-ийг өөрчлөх нь сүлжээ нээх үйлдэл тул Баярбаясгалантай тохирно.

## 2. Endpoint-ууд

| Method | Path | Хариу |
|---|---|---|
| GET | `/healthz` | 200 `{"status":"ok","version":"0.1.0"}` — процесс амьд |
| GET | `/readyz` | 200 бэлэн / 503 бэлэн биш (загвар ачаалж байна эсвэл байхгүй) |
| POST | `/v1/transcribe` | multipart → JSON |

Хариу бүр `X-Request-ID` header-тэй. Client өөрийн `X-Request-ID` (8–64 тэмдэгт, `A-Z a-z 0-9 . _ -`) явуулбал буцааж өгнө. Алдаа мэдээлэхдээ энэ ID-г хэрэглэ.

`/readyz` жишээ (asr, бэлэн):
```json
{"request_id":"86d34be3…","status":"ready","mode":"asr",
 "components":{"asr":{"ready":true,"detail":"loaded from local path on cpu"},
               "polish":{"ready":false,"detail":"natural-style polishing is not built yet"},
               "translate":{"ready":false,"detail":"mn->en translation is not built yet"}}}
```
UI санал: апп нээгдэхэд `/readyz` асуу; 503 бол «Түр бэлэн биш» төлөв, бичих товчийг идэвхгүй болго.

## 3. POST /v1/transcribe — хүсэлт

`Content-Type: multipart/form-data`. Өөр талбар явуулбал 400.

| Талбар | Заавал | Утга | Анхдагч |
|---|---|---|---|
| `audio` | тийм | файл (доорх формат) | — |
| `output_language` | үгүй | `mn` \| `en` | `mn` |
| `style` | үгүй | `raw` \| `natural` | `raw` |
| `mock_scenario` | үгүй | **зөвхөн mock горимд**: `ok` `empty_result` `stage_unavailable` `timeout` `busy` `not_ready` | `ok` |

**Аудио формат (одоогийн):** RIFF/WAVE **16-bit PCM**, mono эсвэл stereo, 8–48 kHz (сервер mono 16 kHz болгоно). **Санал: 16 kHz mono PCM16.** Float WAV, M4A/AAC/WebM/MP3 → 415. MIME-д найдахгүй, байтыг шалгана.
**Хязгаар:** ≤ 8 MiB, ≤ 30 секунд, ≥ 0.1 секунд, бүрэн чимээгүй биш. Сервер дээрх боловсруулалт ≤ 20 секунд. Зэрэг ≤ 2 хүсэлт.
**Client timeout:** серверийн 20 сек + сүлжээ → **≥ 30 секунд** тавь.

```bash
curl -X POST http://127.0.0.1:8000/v1/transcribe \
  -F "audio=@clip16k.wav;type=audio/wav" -F output_language=mn -F style=raw
```

Түүхий HTTP хэлбэр:
```
POST /v1/transcribe HTTP/1.1
Content-Type: multipart/form-data; boundary=zev
X-Request-ID: android-0001abcd

--zev
Content-Disposition: form-data; name="output_language"

mn
--zev
Content-Disposition: form-data; name="style"

raw
--zev
Content-Disposition: form-data; name="audio"; filename="clip.wav"
Content-Type: audio/wav

<WAV bytes>
--zev--
```

Float/өөр WAV-ийг туршилтын үед хувиргах: `python scripts/to_pcm16_wav.py in.wav out.wav` (numpy+scipy шаардана).

## 4. Амжилттай хариу (200)

```json
{
  "request_id": "a99a93ab…",
  "raw_text": "пирамидууд дээр дүрслэлийг харуулах бөгөөд …",
  "final_text": "пирамидууд дээр дүрслэлийг харуулах бөгөөд …",
  "output_language": "mn",
  "style": "raw",
  "mode": "asr",
  "warnings": [],
  "audio": {"duration_seconds": 6.84, "sample_rate": 16000, "channels": 1},
  "processing_ms": 14940
}
```
(Codex-ийн Linux HTTP хэмжилтээс; текст товчилсон.)

### raw_text fallback — UI дүрэм
1. `final_text` нь `null` биш → түүнийг оруулах санал болго.
2. `final_text == null` ба `raw_text != ""` → **`raw_text`-ийг харуул**, `warnings[].code`-оор шалтгааныг тайлбарла («Найруулга хараахан байхгүй» г.м.).
3. `raw_text == ""` (`no_speech_recognized`) → «Юу ч танигдсангүй, дахин бичнэ үү».
4. `mode == "mock"` → тест өгөгдөл гэдгийг UI-д тод тэмдэглэ (production-д гарахгүй).

| `final_text` | Нөхцөл |
|---|---|
| `= raw_text` | `style=raw` ба `output_language=mn` |
| `null` + `polish_unavailable` | `style=natural` (одоо үргэлж) |
| `null` + `translation_unavailable` | `output_language=en` (одоо үргэлж) |
| `null` + `no_speech_recognized` | танигдсан текст хоосон |

Warning code-ууд: `mock_output`, `no_speech_recognized`, `polish_unavailable`, `polish_failed`, `polish_empty`, `translation_unavailable`, `translation_failed`, `translation_empty`. `message` нь англи, хөгжүүлэгчид. **UI текстийг `code`-оор сонго.**

## 5. Алдаа (нэг envelope)

```json
{"request_id":"adba85ab…","error":{"code":"timeout","message":"Processing timed out"}}
```

| HTTP | `error.code` | Хэзээ | UI төлөв | Дахин оролдох уу |
|---|---|---|---|---|
| 400 | `audio_missing` | `audio` байхгүй | Дахин бичүүл | — |
| 400 | `invalid_request` | үл мэдэх/давхар талбар, эвдэрсэн multipart, asr горимд `mock_scenario` | client bug | үгүй |
| 413 | `audio_too_large` | > 8 MiB | «Бичлэг хэт том» | үгүй |
| 415 | `unsupported_audio_format` | PCM16 WAV биш | client формат | үгүй |
| 415 | `invalid_request` | multipart биш | client bug | үгүй |
| 422 | `audio_empty` | хоосон, < 0.1 сек, чимээгүй | «Юу ч сонсогдсонгүй» | дахин бичүүл |
| 422 | `audio_too_long` | > 30 сек | «Бичлэг хэт урт» | үгүй |
| 422 | `invalid_request` | буруу enum | client bug | үгүй |
| 500 | `engine_error` | танилт унасан | «Алдаа гарлаа» | 1 удаа |
| 500 | `internal_error` | бусад | «Алдаа гарлаа» | 1 удаа |
| 503 | `engine_not_ready` | загвар бэлэн биш | «Түр бэлэн биш» | `/readyz` 200 болтол |
| 503 | `busy` | зэрэг хязгаар дүүрсэн, `Retry-After: 1` | «Хүлээж байна…» | `Retry-After`-ийн дараа |
| 504 | `timeout` | > 20 сек | «Хугацаа хэтэрлээ» | богино бичлэгээр |
| 404/405 | `not_found` / `method_not_allowed` | буруу зам/метод | client bug | үгүй |

«Бичиж буй», «боловсруулж буй», «микрофоны зөвшөөрөлгүй», «идэвхтэй талбар солигдсон → цуцлах» төлвүүд client талд. Сервер тэдгээрийг буцаахгүй.

## 6. Ажиллуулах (backend)

PowerShell, repo-ийн үндсэн хавтаст:

```powershell
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements-dev.txt
```

**Frontend хөгжүүлэлтэд (загваргүй, хурдан, mock):**
```powershell
$env:ZEV_ENV='development'; $env:ZEV_ENGINE='mock'; .\.venv\Scripts\python.exe -m app
```
→ `http://127.0.0.1:8000`, `http://127.0.0.1:8000/docs`. Төлвүүдийг `mock_scenario`-оор дууд.

**Бодит танилт (production + asr):**
```powershell
.\.venv\Scripts\python.exe -m pip install -r requirements-asr.txt
$env:ZEV_ENV='production'; $env:ZEV_ENGINE='asr'; $env:ZEV_ASR_MODEL_PATH='<BuzzASR локал хавтас>'; $env:ZEV_ASR_DEVICE='cpu'; $env:HF_HUB_OFFLINE='1'; $env:OMP_NUM_THREADS='4'; .\.venv\Scripts\python.exe -m app
```
`/readyz` 200 болтол хүлээ (энэ laptop дээр ~12 сек). Анхаар: энэ laptop CPU дээр хүсэлт 504 болж байна.

## 7. Нууцлал

Аудио, `raw_text`, `final_text` лог/DB/диск рүү бичигдэхгүй (multipart санах ойд). Лог-д зөвхөн `request_id`, method, path, status, хугацаа.

## 8. Шийдээгүй

1. Android бичлэгийн формат: PCM16 16 kHz WAV шууд уу, эсвэл AAC → серверт decoder нэмэх үү.
2. GPU/хурдан сервергүй бол хүсэлт 20 сек-ээс давна — хугацаа, дэд бүтцийн шийдвэр.
3. `style=natural`-ийн утга, товчлолын хэрэглэгчийн тохиргоо.
4. Auth (Supabase токен), HTTPS, давтамжийн хязгаар — тусдаа branch-д хийгдэж байгаа, энэ гэрээнд хараахан ороогүй.
