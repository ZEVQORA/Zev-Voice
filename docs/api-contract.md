# ZEV Voice backend — API гэрээ v0.1

**Төлөв:** 2026-12-19, `feat/backend-foundation`. Энэ гэрээ **mock горимоор** бодит HTTP-аар шалгагдсан. Бодит ASR (BuzzASR), найруулга, орчуулга хараахан ажиллаагүй.

Бүх хариу JSON, `UTF-8`. Хариу бүр `X-Request-ID` header-тэй. Client өөрийн `X-Request-ID` (8–64 тэмдэгт, `A-Z a-z 0-9 . _ -`) явуулбал түүнийг буцаана, үгүй бол сервер шинээр үүсгэнэ.

## Endpoint-ууд

| Method | Path | Утга |
|---|---|---|
| GET | `/healthz` | Процесс амьд эсэх. Үргэлж 200. |
| GET | `/readyz` | Танилтын engine бэлэн эсэх. Бэлэн бол 200, үгүй бол 503. |
| POST | `/v1/transcribe` | Аудио → текст. `multipart/form-data`. |

### GET /healthz

```json
{"status": "ok", "version": "0.1.0"}
```

### GET /readyz

Readiness нь зөвхөн `asr`-аас хамаарна. `polish`, `translate` нь мэдээллийн зорилготой: бэлэн биш бол `/v1/transcribe` ажилласаар, `final_text=null` + warning буцаана.

```json
{
  "request_id": "641bc6fe5264415ba86152f40037ef9b",
  "status": "not_ready",
  "mode": "asr",
  "components": {
    "asr":       {"ready": false, "detail": "ZEV_ASR_MODEL_PATH is not set"},
    "polish":    {"ready": false, "detail": "natural-style polishing is not built yet"},
    "translate": {"ready": false, "detail": "mn->en translation is not built yet"}
  }
}
```

## POST /v1/transcribe

### Оролт (`multipart/form-data`)

| Талбар | Төрөл | Заавал | Утга | Анхдагч |
|---|---|---|---|---|
| `audio` | файл | тийм | WAV (RIFF/WAVE), **16-bit PCM**, mono/stereo, 8–48 kHz. 16 kHz mono санал болгоно. | — |
| `output_language` | текст | үгүй | `mn` \| `en` | `mn` |
| `style` | текст | үгүй | `raw` \| `natural` | `raw` |
| `mock_scenario` | текст | үгүй | **Зөвхөн mock горимд.** `ok` \| `empty_result` \| `stage_unavailable` \| `timeout` \| `busy` \| `not_ready`. asr горимд явуулбал 400. | `ok` |

Өөр талбар явуулбал 400 `invalid_request`. Client-ийн хэлсэн MIME (`audio/wav` г.м.)-д найдахгүй — байтыг декод хийж шалгана.

**Хязгаар:** ≤ 8 MiB (`ZEV_MAX_UPLOAD_BYTES`), ≤ 30 секунд (`ZEV_MAX_AUDIO_SECONDS`), хүсэлт бүр ≤ 20 сек (`ZEV_REQUEST_TIMEOUT_SECONDS`), зэрэг боловсруулах ≤ 2 (`ZEV_MAX_CONCURRENCY`).

**Android формат:** M4A/AAC/WebM одоогоор **дэмжихгүй** (415). Хүслэнтэй формат тохирч, бодит decode тест тэнцсэний дараа нэмнэ. Тэр болтол Android талд 16 kHz mono PCM WAV бичих эсвэл илгээхээс өмнө WAV болгох.

### Амжилттай хариу (200)

| Талбар | Утга |
|---|---|
| `request_id` | Хүсэлтийн ID (header-тэй ижил) |
| `raw_text` | Танигдсан эх текст. Юу ч танигдаагүй бол `""`. |
| `final_text` | Чатад оруулахад бэлэн текст, эсвэл **`null`** (найруулга/орчуулга боломжгүй, эсвэл текст хоосон). `null` үед UI нь `raw_text`-ийг харуулж, юу ажиллаагүйг `warnings`-аас уншина. |
| `output_language` | `mn` \| `en` (хүссэн утга) |
| `style` | `raw` \| `natural` (хүссэн утга) |
| `mode` | `mock` \| `asr`. **`mock` бол текст нь тогтмол fixture, аудиог сонсоогүй.** |
| `warnings` | `[{"code","message"}]` жагсаалт |
| `audio` | `duration_seconds`, `sample_rate`, `channels` (metadata л) |
| `processing_ms` | Сервер дээрх боловсруулалтын хугацаа |

`final_text` дүрэм:
- `style=raw`, `output_language=mn` → `final_text = raw_text`.
- `style=natural` → найруулга хэрэгтэй; боломжгүй бол `null` + `polish_unavailable`.
- `output_language=en` → mn→en орчуулга хэрэгтэй; боломжгүй бол `null` + `translation_unavailable`.

Warning code-ууд: `mock_output`, `no_speech_recognized`, `polish_unavailable`, `polish_failed`, `polish_empty`, `translation_unavailable`, `translation_failed`, `translation_empty`.

#### Жишээ — mock, `mn` + `raw` (бодит HTTP-аас авсан)

```json
{
  "request_id": "7cc3d703183040b9b994ef0771591f72",
  "raw_text": "[MOCK] сайн байна уу маргааш арван цагт уулзъя",
  "final_text": "[MOCK] сайн байна уу маргааш арван цагт уулзъя",
  "output_language": "mn",
  "style": "raw",
  "mode": "mock",
  "warnings": [
    {"code": "mock_output", "message": "Development fixture: text is fixed and was NOT recognized from the audio."}
  ],
  "audio": {"duration_seconds": 1.0, "sample_rate": 16000, "channels": 1},
  "processing_ms": 6
}
```

#### Жишээ — mock, `en` + `natural`

```json
{
  "raw_text": "[MOCK] сайн байна уу маргааш арван цагт уулзъя",
  "final_text": "[MOCK] Hi. Let's meet tomorrow at 10.",
  "output_language": "en",
  "style": "natural",
  "mode": "mock",
  "warnings": [{"code": "mock_output", "message": "..."}]
}
```

#### Жишээ — юу ч танигдаагүй (`mock_scenario=empty_result`)

```json
{"raw_text": "", "final_text": null, "mode": "mock",
 "warnings": [{"code": "mock_output", "message": "..."},
              {"code": "no_speech_recognized", "message": "The recognizer returned no text."}]}
```

#### Жишээ — найруулга боломжгүй (`style=natural`, asr горим одоогийн байдал)

```json
{"raw_text": "…", "final_text": null, "mode": "asr",
 "warnings": [{"code": "polish_unavailable", "message": "Polish is not available; raw_text is kept."}]}
```

### Алдааны хариу (нэг envelope)

```json
{"request_id": "c897103913e145eebcb887cc73843b11",
 "error": {"code": "unsupported_audio_format", "message": "Only WAV (RIFF/WAVE, 16-bit PCM) is supported right now"}}
```

| HTTP | `error.code` | Хэзээ | UI-ийн санал |
|---|---|---|---|
| 400 | `audio_missing` | `audio` файл байхгүй | Дахин бичүүлэх |
| 400 | `invalid_request` | Үл мэдэх/давхар талбар, multipart эвдэрсэн, `mock_scenario` asr горимд | Client алдаа |
| 415 | `invalid_request` | Content-Type нь multipart биш | Client алдаа |
| 413 | `audio_too_large` | > 8 MiB (stream уншиж байхад тасална) | «Бичлэг хэт том» |
| 415 | `unsupported_audio_format` | WAV/16-bit PCM биш, декод болохгүй | Client формат |
| 422 | `audio_empty` | Хоосон файл, 0.1 сек-ээс богино, эсвэл бүрэн чимээгүй | «Юу ч сонсогдсонгүй» |
| 422 | `audio_too_long` | > 30 секунд | «Бичлэг хэт урт» |
| 422 | `invalid_request` | `output_language`/`style`/`mock_scenario` буруу утга | Client алдаа |
| 503 | `engine_not_ready` | Танилтын загвар бэлэн биш | «Түр ажиллахгүй байна» |
| 503 | `busy` | Зэрэг ажлын хязгаар дүүрсэн. `Retry-After: 1` header-тэй | Хэсэг хүлээгээд дахин |
| 504 | `timeout` | Боловсруулалт 20 сек-ээс давсан | «Хугацаа хэтэрлээ» |
| 500 | `engine_error` | Танилт өөрөө унасан | «Алдаа гарлаа» |
| 500 | `internal_error` | Бусад гэнэтийн алдаа | «Алдаа гарлаа» |
| 404/405 | `not_found` / `method_not_allowed` | Буруу зам/метод | — |

Алдааны `message` нь англи, хөгжүүлэгчид зориулсан. **UI текстийг `error.code`-оор сонго**, message-ийг хэрэглэгчид бүү харуул.

«Бичиж буй», «боловсруулж буй», «микрофоны зөвшөөрөлгүй» төлвүүд нь client талд; сервер тэдгээрийг буцаахгүй.

## Нууцлал

- Аудио, `raw_text`, `final_text`-ийг лог, DB, cache, диск рүү **бичихгүй**. Multipart-ийг санах ойд уншина (Starlette-ийн 1 MiB-ээс дээш temp файл руу spool хийдэг замыг ашиглаагүй) — тестээр шалгасан.
- Лог-д зөвхөн `request_id`, method, path, status, хугацаа.
- Хариу зөвхөн хүсэлт явуулсан client руу буцна. Үр дүнг аль талбарт оруулахыг утас шийднэ (идэвхтэй талбар солигдвол цуцлах — Хүслэн).

## Холболт (туршилт)

- Нэг компьютер дээр: `http://127.0.0.1:8000`.
- Android emulator-оос host руу: `http://10.0.2.2:<port>` (emulator-ийн тусгай alias) — **хараахан туршаагүй**.
- Бодит Android утаснаас: localhost нь утас өөрөө. LAN-аар холбох аргыг тусад нь тохирно; public tunnel, firewall, production endpoint-ийг дураараа өөрчлөхгүй.

## Шийдээгүй сонголтууд (Хүслэн + Баярбаясгалан)

1. Android бичлэгийн формат: WAV PCM 16 kHz mono шууд уу, эсвэл M4A/AAC → сервер декод (ffmpeg/PyAV нэмэх шаардлагатай)?
2. `style=natural`-ийн утга яг юу вэ (цэг таслал, тоо «арван» → «10», товчлол)? «my bad» → «mb» мэтийг хэрэглэгчийн тохиргоогоор хэрхэн өгөх?
3. `output_language=en` үед `final_text=null` (орчуулга байхгүй) байх хугацаанд UI юу харуулах?
4. Auth/API key — одоогоор байхгүй, зөвхөн loopback. LAN тест эхлэхээс өмнө шийдэх.
5. `warnings[].message`-ийн хэл — одоо англи, UI нь `code`-оор орчуулна гэж санал болгож байна.
