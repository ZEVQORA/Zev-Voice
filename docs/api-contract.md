# ZEV Voice Backend V1 — API гэрээ (Хүслэнд)

**Код:** локал branch `hardening/auth-tls` (push хийгээгүй). Суурь нь `release/backend-v1` @ `4087558`; үүн дээр Supabase нэвтрэлт, TLS, давтамжийн хязгаар, CORS allowlist нэмсэн.
**Анхаар:** нэвтрэлтгүй V1 гэрээ нь `release/backend-v1`-д хэвээр. Энэ branch-ийн production горимд `POST /v1/transcribe` **Bearer токен шаардана**. Route, multipart `audio`, `raw_text`/`final_text`/`warnings` өөрчлөгдөөгүй.
**Машинаар уншигдах схем:** [docs/openapi.json](openapi.json). Энэ файлыг бодит кодоос `python scripts/export_openapi.py`-аар үүсгэдэг. Код ба файл зөрвөл `tests/test_openapi.py` унана.
**Маршрут:** `/healthz`, `/readyz`, `POST /v1/transcribe`. V1-д эдгээр өөрчлөгдөхгүй.

## 0. Юу ажилладаг, юу ажилладаггүй

| Хэсэг | Төлөв |
|---|---|
| Маршрут, JSON хэлбэр, алдааны envelope, хязгаар | Код бэлэн, unit тестээр шалгагдсан |
| Танилт (BuzzASR, `mode=asr`) | Linux Xeon CPU дээр 3 бодит HTTP хүсэлт 200 буцаасан, 13.1–17.7 сек (Codex, `0ff627f`). Энэ Windows laptop-ийн CPU дээр 504 `timeout` гарсан. GPU дээр шалгаагүй. |
| Текст найруулга (`style=natural`) | **Ажиллахгүй.** `final_text=null`, warning нь `polish_unavailable` |
| Орчуулга (`output_language=en`) | **Ажиллахгүй.** `final_text=null`, warning нь `translation_unavailable` |
| Нэвтрэлт (Supabase токен), HTTPS, давтамжийн хязгаар, CORS | Код ба unit тест бэлэн (§3a). Бодит Supabase токеноор, HTTPS-ээр шалгаагүй. Deploy хийгээгүй. |

## 1. Ажиллуулах — нэг команд

PowerShell-ээр repo-ийн үндсэн хавтаст ажиллуулна. Хоёр зүйл урьдчилан бэлэн байх ёстой:
- `.venv`, `pip install -r requirements-asr.txt`-аар суулгасан;
- BuzzASR загварын локал хавтас (revision `185f1bf1f562ad4b1bdbfc71811fb165a9235416`).

```powershell
$env:ZEV_ENV='production'; $env:ZEV_ENGINE='asr'; $env:ZEV_ASR_MODEL_PATH='C:\path\to\BuzzASR__mongolian'; $env:ZEV_ASR_DEVICE='cpu'; $env:HF_HUB_OFFLINE='1'; $env:OMP_NUM_THREADS='4'; .\.venv\Scripts\python.exe -m app
```

Сервер `http://127.0.0.1:8000` дээр асна. Загвар ачаалагдтал `/readyz` 503 буцаана; энэ laptop дээр ойролцоогоор 12 сек болдог. Сервер интернэтээс загвар татахгүй.

Mock горимыг зөвхөн unit тестэд ашиглана. Энэ гэрээн дэх жишээ бүр бодит ASR-аас авсан.

## 2. Base URL

Frontend-д нэг тохиргоо оруул, жишээ нь `ZEV_API_BASE_URL`. Хаягийг кодонд бүү бич.

| Орчин | Base URL | Шалгасан эсэх |
|---|---|---|
| Нэг компьютер дээр | `http://127.0.0.1:8000` | шалгасан |
| Android emulator → host | `http://10.0.2.2:8000` | шалгаагүй |
| Бодит утас | LAN хаяг | шалгаагүй. Сүлжээ нээх тул Баярбаясгалантай тохирно. |

## 3. Endpoint-ууд

| Method | Path | Хариу |
|---|---|---|
| GET | `/healthz` | 200 `{"status":"ok","version":"0.1.0"}`. Процесс амьд гэсэн үг, загвар бэлэн гэсэн үг биш. |
| GET | `/readyz` | 200 бол бэлэн, 503 бол бэлэн биш |
| POST | `/v1/transcribe` | multipart хүсэлт, JSON хариу |

Хариу бүр `X-Request-ID` header-тэй ирнэ. Client өөрөө `X-Request-ID` явуулж болно: 8–64 тэмдэгт, зөвхөн `A-Z a-z 0-9 . _ -`. Тэгвэл сервер яг тэр утгыг буцаана.

`/readyz` бэлэн үеийн бодит хариу:
```json
{"request_id":"b35c4e38239640f284f3b37b2679985e","status":"ready","mode":"asr",
 "components":{"asr":{"ready":true,"detail":"loaded from local path on cpu"},
               "polish":{"ready":false,"detail":"natural-style polishing is not built yet"},
               "translate":{"ready":false,"detail":"mn->en translation is not built yet"}}}
```
Апп нээгдэхэд `/readyz`-ийг асуу. 503 ирвэл «Түр бэлэн биш» гэж харуулаад бичих товчийг идэвхгүй болго.

## 3a. Нэвтрэлт (энэ branch, production)

- `POST /v1/transcribe` нь `Authorization: Bearer <access_token>` шаардана. Токен нь Supabase Auth-оор нэвтэрсэн хэрэглэгчийн `session.access_token` (`role=authenticated`).
- **anon key, service_role key-г токен болгож бүү явуул**: 403 `forbidden`. Тэдгээрийг апп, docs, Git-д оруулахгүй.
- Хаалттай бета: Supabase **anonymous sign-in** хэрэглэгч (`is_anonymous=true`) 403 `forbidden` авна. Зөвхөн имэйл/OAuth-аар нэвтэрсэн энгийн хэрэглэгч ASR ашиглана.
- Сервер токеныг ZEV Voice төслийн (`xsarltgiczkdiwxrakyc`) нийтийн JWKS (ES256)-ээр шалгана: гарын үсэг, `exp`, `iss`, `aud=authenticated`, `sub`. Нууц түлхүүр серверт хэрэггүй.
- Токены хугацаа дуусвал 401 ирнэ: Supabase SDK-гаар refresh хийгээд **нэг удаа** дахин явуул.
- `/healthz`, `/readyz` токенгүй.
- Хөгжүүлэлтэд (localhost) токенгүй ажиллуулах: `ZEV_ENV=development` (auth болон TLS унтарна, зөвхөн `127.0.0.1`).
- Production сервер HTTPS-ээр ажиллана (`ZEV_TLS_MODE=direct` cert/key, эсвэл TLS-ийг reverse proxy дээр дуусгах `proxy`). Release client зөвхөн `https://` base URL ашиглана.
- CORS: анхдагчаар унтраалттай (Android/iOS native-д хэрэггүй). Browser-оос дуудах бол `ZEV_CORS_ORIGINS`-д яг `https://` origin-уудыг жагсаана; `*` хориотой.

## 4. POST /v1/transcribe — хүсэлт

`Content-Type: multipart/form-data`. Жагсаалтад байхгүй талбар явуулбал 400 буцна.

| Талбар | Заавал | Утга | Анхдагч |
|---|---|---|---|
| `audio` | тийм | WAV файл | — |
| `output_language` | үгүй | `mn` \| `en` | `mn` |
| `style` | үгүй | `raw` \| `natural` | `raw` |
| `mock_scenario` | үгүй | зөвхөн unit тестэд. Production-д явуулбал 400. | — |

**Аудио формат:**
- RIFF/WAVE, **16-bit PCM**.
- mono эсвэл stereo, 8–48 kHz. Сервер дотроо mono 16 kHz болгоно.
- **Санал болгох формат: 16 kHz mono PCM16.**
- Float WAV, M4A, AAC, WebM, MP3 бол 415 буцна. Сервер MIME төрөлд итгэхгүй, файлын байтыг өөрөө шалгана.

**Хязгаар:**
- Хэмжээ ≤ 8 MiB.
- Урт 0.1–30 сек, бүхэлдээ чимээгүй биш байна.
- Сервер нэг хүсэлтийг ≤ 20 сек боловсруулна.
- Нэг зэрэг ≤ 2 хүсэлт.

**Client timeout:** 20 сек дээр сүлжээний хугацааг нэмээд **≥ 30 сек** тавь.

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

Туршилтад өөр WAV-ийг PCM16 болгох команд: `python scripts/to_pcm16_wav.py in.wav out.wav`. numpy, scipy шаардана.

## 5. Амжилттай хариу (200) — бодит ASR

Доорх хариуг Codex Linux Xeon 8573C CPU дээр `0ff627f` кодоор, бодит HTTP-аар авсан. Клип нь нийтийн FLEURS mn_mn test `10004504842788937788` (6.84 сек, CC BY 4.0). Энэ Windows машин дээр давтаж хэмжээгүй.

```json
{
  "request_id": "a99a93abced648e0befe8b16819c610f",
  "raw_text": "пирамидууд дээр дүрслэлийг харуулах бөгөөд янз бүрийн пирамидуудыг гэрэлтүүлсэн байдаг",
  "final_text": "пирамидууд дээр дүрслэлийг харуулах бөгөөд янз бүрийн пирамидуудыг гэрэлтүүлсэн байдаг",
  "output_language": "mn",
  "style": "raw",
  "mode": "asr",
  "warnings": [],
  "audio": {"duration_seconds": 6.84, "sample_rate": 16000, "channels": 1},
  "processing_ms": 14941
}
```
BuzzASR жижиг үсгээр, цэг таслалгүй текст буцаадаг.

### `raw_text` / `final_text` / `warnings` — UI дүрэм
1. `final_text` нь `null` биш бол түүнийг оруулахаар санал болго.
2. `final_text == null`, `raw_text != ""` бол **`raw_text`-ийг харуул**. Шалтгааныг `warnings[].code`-оор тайлбарла, жишээ нь «Найруулга хараахан байхгүй».
3. `raw_text == ""` бол warning нь `no_speech_recognized`. «Юу ч танигдсангүй, дахин бичнэ үү» гэж харуул. Энэ нь HTTP 200 бөгөөд алдаа биш.
4. `mode` нь `"asr"` биш бол текстийг хэрэглэгчид бүү харуул. Production-д ийм хариу гарахгүй.

| `final_text` | Хэзээ |
|---|---|
| `raw_text`-тэй ижил | `style=raw` ба `output_language=mn` |
| `null` + `polish_unavailable` | `style=natural` (одоо үргэлж) |
| `null` + `translation_unavailable` | `output_language=en` (одоо үргэлж) |
| `null` + `no_speech_recognized` | танигдсан текст хоосон |

Warning code-ууд: `no_speech_recognized`, `polish_unavailable`, `polish_failed`, `polish_empty`, `translation_unavailable`, `translation_failed`, `translation_empty`, `mock_output`.

`message` талбар нь хөгжүүлэгчид зориулсан англи текст. **UI-д харуулах текстийг `code`-оор сонго.**

## 6. Алдаа

Бүх алдаа нэг envelope-оор ирнэ:
```json
{"request_id":"adba85ab…","error":{"code":"timeout","message":"Processing timed out"}}
```

| HTTP | `error.code` | Хэзээ | UI | Дахин оролдох |
|---|---|---|---|---|
| 401 | `unauthorized` | токен байхгүй, эвдэрсэн, хугацаа дууссан, буруу төслийнх. `WWW-Authenticate: Bearer` | нэвтрэх / refresh | refresh-ийн дараа 1 удаа |
| 403 | `forbidden` | токен хэрэглэгчийнх биш (`anon`, `service_role`) эсвэл anonymous sign-in хэрэглэгч | «Бүртгэлээр нэвтэрнэ үү» | нэвтэрсний дараа |
| 429 | `rate_limited` | минутад 20 / 10 сек-д 5 (хэрэглэгч тус бүр); IP тус бүр 3 дахин. `Retry-After` header | «Түр хүлээнэ үү» | `Retry-After`-ийн дараа |
| 503 | `auth_unavailable` | сервер Supabase JWKS-д хүрч чадсангүй (хэзээ ч токенгүй нэвтрүүлэхгүй) | «Түр бэлэн биш» | хэдэн секундийн дараа |
| 400 | `audio_missing` | `audio` талбар байхгүй | «Дахин бичнэ үү» | — |
| 400 | `invalid_request` | үл мэдэх эсвэл давхар талбар, эвдэрсэн multipart, production-д `mock_scenario` | client bug | үгүй |
| 413 | `audio_too_large` | 8 MiB-ээс том | «Бичлэг хэт том» | үгүй |
| 415 | `unsupported_audio_format` | PCM16 WAV биш | client формат | үгүй |
| 415 | `invalid_request` | хүсэлт multipart биш | client bug | үгүй |
| 422 | `audio_empty` | хоосон, 0.1 сек-ээс богино, эсвэл бүхэлдээ чимээгүй | «Юу ч сонсогдсонгүй» | дахин бичүүл |
| 422 | `audio_too_long` | 30 сек-ээс урт | «Бичлэг хэт урт» | үгүй |
| 422 | `invalid_request` | буруу enum утга | client bug | үгүй |
| 500 | `engine_error` / `internal_error` | танилт эсвэл сервер унасан | «Алдаа гарлаа» | 1 удаа |
| 503 | `engine_not_ready` | загвар бэлэн биш | «Түр бэлэн биш» | `/readyz` 200 болсны дараа |
| 503 | `busy` | 2 зэрэг хүсэлт дүүрсэн. `Retry-After: 1` header ирнэ. | «Хүлээж байна…» | `Retry-After`-ийн дараа |
| 504 | `timeout` | 20 сек-д багтаагүй | «Хугацаа хэтэрлээ» | богино бичлэгээр |
| 404 / 405 | `not_found` / `method_not_allowed` | буруу зам эсвэл метод | client bug | үгүй |

«Бичиж байна», «микрофоны зөвшөөрөлгүй», «цуцлах» зэрэг төлвийг client өөрөө удирдана. Сервер эдгээрийг буцаахгүй.

## 7. Нууцлал

Аудио, `raw_text`, `final_text`-ийг лог, DB, диск рүү бичихгүй; multipart зөвхөн санах ойд байна. Лог-д зөвхөн `request_id`, method, path, status, хугацаа бичигдэнэ.

`ZEV_ENGINE=gemini` үед аудио танигдахын тулд Google-ийн API руу явна. Хэрэглэгчээс үүнийг урьдчилан зөвшөөрүүлэх ёстой. Дэлгэрэнгүй: [gemini-provider.md](gemini-provider.md).

## 8. Шийдээгүй асуудал

1. Android ямар форматаар бичих вэ: PCM16 16 kHz WAV шууд уу, эсвэл AAC бичээд серверт decoder нэмэх үү.
2. Хурд: энэ laptop CPU дээр 20 сек-д багтахгүй байна. GPU дээр хэмжээгүй (CUDA PyTorch суулгаж чадаагүй).
3. Нэвтрэлт: энэ branch-д код бэлэн, бодит Supabase хэрэглэгчийн токеноор туршаагүй. Anonymous sign-in хэрэглэгч анхдагчаар хаалттай (`ZEV_ALLOW_ANONYMOUS_USERS=false`).
4. Давтамжийн хязгаар нэг процессын санах ойд байгаа тул **зөвхөн нэг uvicorn worker-т зөв**. Олон worker/replica дээр worker бүр тусдаа тоолох тул хязгаар үржигдэнэ — хангалтгүй. Олон worker болохоос өмнө proxy-гийн эсвэл хуваалцсан store-ын хязгаар хэрэгтэй.
