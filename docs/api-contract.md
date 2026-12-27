# ZEV Voice Backend V1 — API гэрээ (Хүслэнд)

**Одоогийн анхдагч:** Vercel дээр `ZEV_ENGINE=gemini`. Байршуулах заавар: [deploy.md](deploy.md).
**Нэвтрэлт:** `/v1/transcribe`, `/v1/text` хоёул **Bearer токен шаардана**. Зөвхөн localhost дээрх хөгжүүлэлтэд токенгүй ажиллана.
**Машинаар уншигдах схем:** [docs/openapi.json](openapi.json). Энэ файлыг бодит кодоос `python scripts/export_openapi.py`-аар үүсгэдэг. Код ба файл зөрвөл `tests/test_openapi.py` унана.
**Маршрут:** `/healthz`, `/readyz`, `POST /v1/transcribe`, `POST /v1/text`.

## 0. Юу ажилладаг, юу ажилладаггүй

| Хэсэг | Төлөв |
|---|---|
| Маршрут, JSON хэлбэр, алдааны envelope, хязгаар | Код бэлэн, unit тестээр шалгагдсан |
| Танилт (`gemini-transcribe-1`, `mode=asr`) | Бодит API-аар шалгасан. Android клиент → backend → Gemini: 3 клип 0.7–1.1 сек (АНУ-ын серверээс, 2026-12-22) |
| Текст найруулга (`style=natural`), орчуулга (`output_language=en`) | Бодит API-аар шалгасан. Тоо, үгүйсгэл, утга өөрчлөгдвөл татгалзаж `final_text=null` буцаана |
| Латин → кирилл (`/v1/text`, `task=cyrillic`) | Ажиллана. Гар өөрөө үүнийг офлайн хийдэг тул зөвхөн нөөц |
| Нэвтрэлт, өдрийн хязгаар, давтамжийн хязгаар, CORS | Код, тест бэлэн, Google-ийн Firebase emulator дээр ажилласан. Жинхэнэ төсөл дээр багийн нэг хүн нэвтэрч ярьсан (2026-12-24), өдрийн хязгаар дуусах үеийг тэнд шалгаагүй |
| BuzzASR (`ZEV_ENGINE=asr`) | Нөөц хувилбар. CPU дээр 13–18 сек |

## 1. Ажиллуулах — нэг команд

```powershell
$env:ZEV_ENV='development'; $env:ZEV_ENGINE='gemini'; $env:ZEV_GEMINI_API_KEY='…'; .\.venv\Scripts\python.exe -m app
```

Сервер `http://127.0.0.1:8000` дээр асна. Key-г зөвхөн орчны хувьсагчаар өг. BuzzASR ажиллуулах заавар README-д бий.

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
| POST | `/v1/text` | JSON хүсэлт, JSON хариу. §5a |
| GET | `/v1/warm` | Токентой. Микрофон нээгдмэгц дуудна: сервер, холболтуудыг халаана. `"stream": true` бол дууг ярьж байх зуур chunked илгээж болно, WAV-ийн уртыг `0xFFFFFFFF` гэж бичнэ |
| GET | `/v1/account` | Токентой. `plan` (free, plus, pro), төлбөртэй багц дуусах `until` (unix секунд, эсвэл `null`), сарын хязгаар `limit`, энэ сарын хэрэглээ `used`, `usage` (доор) |
| POST | `/v1/confirm-email` | Имэйлээ баталгаажуулаагүй хэрэглэгчийн токентой. Өөрийн загвартай баталгаажуулах захидлыг зөвхөн тэр хүний хаяг руу явуулна. 200-аас өөр хариу ирвэл апп Firebase-ийн энгийн захидлыг хүснэ |
| POST | `/v1/checkout` | Токентой, `{"plan":"plus"}` эсвэл `"pro"`. `id`, `url` буцаана: апп `url`-ийг хөтчөөр нээж, `id`-г хадгална |
| POST | `/v1/checkout/{id}` | Токентой. Хэрэглэгч апп руугаа буцахад асууна. `plan`: төлсөн багц, эсвэл төлөөгүй бол `null`. Төлсөн бол апп токеноо шинэчилнэ, эрх нь токен дотор ирнэ. Өөр хүний төлбөр 404 |
| POST | `/v1/byl` | Зөвхөн Byl дуудна, `Byl-Signature`-аар шалгана. Апп хэрэглэхгүй |
| GET | `/v1/config` | Нээлттэй. `firebase_web_key`: нэвтрэлтийн нийтийн түлхүүр, эсвэл `null`. `google`: `true` бол «Google-ээр нэвтрэх» товч гарна. `prices`: 30 хоногийн үнэ төгрөгөөр (`plus`, `pro`), худалдаа нээгдээгүй бол `null` |

**Хэрэглээ:** `/v1/account`, `/v1/warm`, `/v1/transcribe`, `/v1/text` бүгд `usage` буцаана, эсвэл `null`. Апп үүнийг байнга харуулна:
```json
{"plan":"plus","share":0.425,"left_seconds":4140,"today_seconds":60,"resets":"2027-01-01","zev":true,"zev_left":null}
```
`share` 0–1. `left_seconds` энэ сард үлдсэн яриа. `today_seconds` нь сарынх дууссан үед өнөөдөр ярьж болох хэмжээ. `resets` дахин эхлэх өдөр, Улаанбаатарын цагаар. `zev`: «Зэв ээ» (`task=edit`, `reply`) одоо ажиллах эсэх. `zev_left`: Free-д энэ сард хэдэн удаа үлдсэн (сард 5), Plus ба Pro-д `null`.

**Хэлж бичих тэмдэг:** «шинэ мөр», «асуултын тэмдэг», «зүрх эможи» гэх мэтийг тэмдэг, эможигоор нь буцаана (`app/spoken.py`). `raw_text`, `final_text`-д `\n` байж болно. Терминалд апп нэг мөр болгоно.

**Тоо, цаг:** `raw_text`-д тоо цифрээр ирнэ: `150'000`, `18:30 цагт`. Хоёр утгатай хэллэг хэвээр үлдэнэ (`app/numbers.py`).

Хариу бүр `X-Request-ID` header-тэй ирнэ. Client өөрөө `X-Request-ID` явуулж болно: 8–64 тэмдэгт, зөвхөн `A-Z a-z 0-9 . _ -`. Тэгвэл сервер яг тэр утгыг буцаана.

`/readyz` бэлэн үеийн бодит хариу (товчилсон):
```json
{"request_id":"3820f311…","status":"ready","mode":"asr","auth":"none",
 "components":{"asr":{"ready":true,"detail":"gemini-transcribe-1 configured (remote, checked on first request)"},
               "polish":{"ready":true,"detail":"…"},"translate":{"ready":true,"detail":"…"},"cyrillic":{"ready":true,"detail":"…"}}}
```
Gemini үед `ready` нь «тохируулсан» гэсэн үг. Key хүчинтэй эсэхийг эхний хүсэлт дээр мэднэ.
Апп нээгдэхэд `/readyz`-ийг асуу. 503 ирвэл «Түр бэлэн биш» гэж харуулаад бичих товчийг идэвхгүй болго.

**Ямар төхөөрөмж вэ:** апп `X-Zev-App: android/0.22` явуулна (`android`, `iphone`, `windows`, `mac`, `linux`). Сервер зөвхөн төрөл, хувилбарыг, функц бүрийг хэдэн удаа ашигласныг тоолно (`voice_users/{uid}`, `voice_usage`), админ самбарт харагдана. Хэлсэн, бичсэнийг биш. Байхгүй бол `User-Agent`-аас төрлийг нь таана.

## 3a. Нэвтрэлт

- `POST /v1/transcribe`, `POST /v1/text` нь `Authorization: Bearer <idToken>` шаардана. Токен нь Firebase Authentication-аар нэвтэрсэн хэрэглэгчийн ID token.
- Имэйлээ баталгаажуулаагүй болон anonymous хэрэглэгч 403 `forbidden` авна.
- Сервер токеныг Google-ийн нийтийн түлхүүрээр (RS256) шалгана: гарын үсэг, `exp`, `iss=https://securetoken.google.com/<төсөл>`, `aud=<төсөл>`, `sub`. Service account серверт хэрэггүй.
- Токен 1 цаг хүчинтэй. 401 ирвэл `securetoken.googleapis.com/v1/token`-оор шинэчлээд **нэг удаа** дахин явуул.
- `/healthz`, `/readyz` токенгүй.
- Хөгжүүлэлтэд (localhost) токенгүй ажиллуулах: `ZEV_ENV=development` (auth болон TLS унтарна, зөвхөн `127.0.0.1`).
- Production сервер HTTPS-ээр ажиллана (`ZEV_TLS_MODE=direct` cert/key, эсвэл TLS-ийг reverse proxy дээр дуусгах `proxy`). Release client зөвхөн `https://` base URL ашиглана.
- CORS: анхдагчаар унтраалттай (Android/iOS native-д хэрэггүй). Browser-оос дуудах бол `ZEV_CORS_ORIGINS`-д яг `https://` origin-уудыг жагсаана; `*` хориотой. Одоо зөвхөн `https://zev-voice.vercel.app`: сайтын «Миний бүртгэл» `/v1/account`, `/v1/config`, `/v1/checkout`, `DELETE /v1/words`-г хөтчөөс шууд дуудна.

## 4. POST /v1/transcribe — хүсэлт

`Content-Type: multipart/form-data`. Жагсаалтад байхгүй талбар явуулбал 400 буцна.

| Талбар | Заавал | Утга | Анхдагч |
|---|---|---|---|
| `audio` | тийм | WAV файл | — |
| `output_language` | үгүй | `mn` \| `en` | `mn` |
| `style` | үгүй | `raw` \| `natural` | `raw` |
| `words` | үгүй | хэрэглэгчийн нэр, нэр томьёо, мөр бүрд нэг: 100 хүртэл, 60 тэмдэгт хүртэл. Зөвхөн энэ хүсэлтэд, хадгалахгүй. `/v1/warm` `"words": true` гэвэл л явуулна | — |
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
BuzzASR жижиг үсгээр, цэг таслалгүй текст буцаадаг. Gemini том үсэг, цэг таслалтай буцаана.

### `raw_text` / `final_text` / `warnings` — UI дүрэм
1. `final_text` нь `null` биш бол түүнийг оруулахаар санал болго.
2. `final_text == null`, `raw_text != ""` бол **`raw_text`-ийг харуул**. Шалтгааныг `warnings[].code`-оор тайлбарла, жишээ нь «Найруулж чадсангүй, эх бичвэр».
3. `raw_text == ""` бол warning нь `no_speech_recognized`. «Юу ч танигдсангүй, дахин бичнэ үү» гэж харуул. Энэ нь HTTP 200 бөгөөд алдаа биш.
4. `mode` нь `"asr"` биш бол текстийг хэрэглэгчид бүү харуул. Production-д ийм хариу гарахгүй.

| `final_text` | Хэзээ |
|---|---|
| `raw_text`-тэй ижил | `style=raw` ба `output_language=mn` |
| `null` + `polish_failed` | найруулга амжилтгүй, эсвэл утга өөрчилсөн тул татгалзсан |
| `null` + `polish_unavailable` | найруулгын загвар тохируулаагүй (BuzzASR горим) |
| `null` + `translation_failed` / `translation_unavailable` | `output_language=en` үед ижил утгаар |
| `null` + `no_speech_recognized` | танигдсан текст хоосон |

Warning code-ууд: `no_speech_recognized`, `polish_unavailable`, `polish_failed`, `polish_empty`, `translation_unavailable`, `translation_failed`, `translation_empty`, `unexpected_script`, `mock_output`.

`unexpected_script`: дахин оролдсон ч текстэд өөр бичгийн үсэг үлдсэн. «Сайн шалгаарай» гэж анхааруул.

`message` талбар нь хөгжүүлэгчид зориулсан англи текст. **UI-д харуулах текстийг `code`-оор сонго.**

## 5a. POST /v1/text

Аль хэдийн байгаа бичвэрийг засна. Аудио хэрэггүй.

```json
{"text":"за тэгээд маргааш 3 цагт уулзах уу","task":"natural"}
```

| `task` | Юу хийдэг |
|---|---|
| `natural` | Гуйвсан үг, давхардал, цэг таслал. Утга, өнгө аяс хэвээр |
| `translate` | Монгол → англи |
| `cyrillic` | Латинаар бичсэн монгол → кирилл |
| `mongolian` | Аль ч хэлнээс → монгол, унших зорилгоор |
| `reply` | Хуулсан асуулт, дасгал, мессежид хариулна. `instruction`-гүй. Асуулт бол `answer=true`, мессеж бол хэрэглэгчийн нэрээр хариу (`new_text=true`) |
| `edit` | `instruction` (1–500 тэмдэгт, хэрэглэгчийн хэлсэн үг) дагуу `text`-ийг засна, орчуулна, эсвэл түүнд хариу бичнэ. `text` хоосон бол шинээр бичнэ |

`edit`: `new_text=true` бол эх бичвэрийг солихгүй, шинэ бичвэр (чатын хариу г.м.). Хэлээгүй тоо гарвал татгалзаж `final_text=null`. Анхааруулга: `check_meaning` тоо, үгүйсгэл өөрчлөгдсөн, хэрэглэгчид хэл; `no_selection` засах бичвэр өгөөгүй.

`edit`-д заавал биш `manner`: хэрэглэгч чатад хэрхэн бичдэг. Төхөөрөмж өөрөө тоолж гаргана, мессеж явуулахгүй. Зөвхөн шинэ бичвэрт нөлөөлнө: `{"small":true,"open":true,"length":6,"forms":["бна"],"emoji":["😂"]}`.

`edit`-д заавал биш `talk`: Зэвтэй ярилцах. `[]` эсвэл сүүлийн 4 хүртэл асуулт, хариулт: `[{"asked":"…","answered":"…"}]`. Үүнийг явуулсан үед л хэрэглэгчийн асуултад Зэв өөрөө хариулж, `answer=true` ирнэ. **`answer=true` бол бичвэрийг тусад нь харуул, хэрэглэгч «Оруулах» дартал талбарт бүү оруул.** Сервер яриаг хадгалахгүй, апп өөрөө 5 минут санах ойдоо барина.

`edit`, `reply`-д заавал биш `image`: хэрэглэгчийн өөрөө сонгосон зураг, ихэвчлэн screenshot. JPEG эсвэл PNG, base64, 2'000'000 тэмдэгт хүртэл (апп 1600 px болгож багасгана). Зурагтай бол `text` хоосон байж болно. Сервер хадгалахгүй, логлохгүй. Зураг дээрх тоог тулгаж шалгах боломжгүй тул `edit`-ийн хариунд тоо байвал `check_meaning` ирнэ.

`text` 1–2000 тэмдэгт. Хариу:

```json
{"request_id":"…","raw_text":"<ирсэн текст>","final_text":"За тэгээд маргааш 3 цагт уулзах уу?","task":"natural","warnings":[],"processing_ms":801}
```

`final_text=null` бол эх бичвэрийг хэвээр үлдээ. Хэрэглэгч үр дүнг харж, өөрөө зөвшөөрнө.

## 5b. WSS /v1/live

Ярьж байх зуур. `GET /v1/warm` → `live=true` үед л ашиглана. `Authorization` header ижил.

1. Апп → `{"style":"raw","output_language":"mn","words":"Нэг\nмөрөнд нэг"}`
2. Апп → 16 kHz, mono, PCM16 дуу, binary мессежээр, ~100 мс тутам. Нэг холболтод 30 сек хүртэл.
3. Сервер → `{"partial":"одоог хүртэлх бүх үг"}`. Түр үг: гар дээр, эсвэл талбарт түр бичвэрээр (`setComposingText`, `setMarkedText`) харуулна. Эцсийн хариу яг оронд нь орно, цуцалбал талбар хэвээрээ үлдэнэ.
4. Апп → `{"end":true}`. Сервер → `{"status":200, …}`, бусад нь `/v1/transcribe`-ийн хариутай ижил, дараа нь хаана. Алдаа: `{"status":429,"error":{"code":"quota_exceeded",…}}`.

Дундаас нь хаавал текст буцахгүй, танигдсан хугацаа нь тоологдоно. 200-аас өөр бүхэнд апп дуугаа `/v1/transcribe` рүү бүтнээр нь дахин явуулна. Live загвар алдвал, эсвэл өөр цагаан толгойн үсэг гарвал сервер ижил дууг `gemini-transcribe-1`-ээр таниулна, нэг л удаа тоологдоно.

## 5c. POST, DELETE /v1/words

Миний үгс, товч үг бүх төхөөрөмж дээр. Хэрэглэгч өөрөө асаасан үед л.

```json
{"words":[["клауд","Claude"]],"snippets":[["миний хаяг","…"]],"before":{"words":[],"snippets":[]}}
```

`before` нь энэ төхөөрөмжийн авсан сүүлийн хариу: үүгээр нэг газар арилгасан үг бусад дээр ч арилна. Анх удаа бол явуулахгүй, тэгвэл юу ч арилахгүй. Хариу `{"words":[…],"snippets":[…]}`-г хэвээр нь ав. `DELETE` серверээс арчина. Firestore `voice_words/{uid}`, зөвхөн эзэн нь уншина.

## 6. Алдаа

Бүх алдаа нэг envelope-оор ирнэ:
```json
{"request_id":"adba85ab…","error":{"code":"timeout","message":"Processing timed out"}}
```

| HTTP | `error.code` | Хэзээ | UI | Дахин оролдох |
|---|---|---|---|---|
| 401 | `unauthorized` | токен байхгүй, эвдэрсэн, хугацаа дууссан, буруу төслийнх. `WWW-Authenticate: Bearer` | нэвтрэх / refresh | refresh-ийн дараа 1 удаа |
| 402 | `plan_required` | `/v1/text`-ийн `task=edit`, `reply`, Free-ийн сарын 5 удаа дууссан. Хэрэглээнд тоологдохгүй | Энэ сарын үнэгүй «Зэв ээ» дууслаа, «Plus үзэх» товч | үгүй |
| 403 | `forbidden` | имэйлээ баталгаажуулаагүй эсвэл anonymous хэрэглэгч | «Бүртгэлээр нэвтэрнэ үү» | нэвтэрсний дараа |
| 429 | `rate_limited` | минутад 20 / 10 сек-д 5 (хэрэглэгч тус бүр); IP тус бүр 3 дахин. `Retry-After` header | «Түр хүлээнэ үү» | `Retry-After`-ийн дараа |
| 429 | `quota_exceeded` | сарын хэмжээ, өнөөдрийн 1 минут хоёулаа дууссан (Free 15 минут, Plus 2 цаг, Pro 9 цаг) | «Өнөөдрийнх дууслаа. Маргааш 1 минут нэмэгдэнэ» | маргааш |
| 503 | `mail_unavailable` | зөвхөн `/v1/confirm-email`: тохируулаагүй, эсвэл илгээж чадсангүй | юу ч харуулахгүй | Firebase-ийн захидлыг хүснэ |
| 503 | `payment_unavailable` | `/v1/checkout`: төлбөр нээгдээгүй, эсвэл Byl хариу өгсөнгүй | «Төлбөрийн хуудас нээгдсэнгүй. Дахин оролдоорой» | хэрэглэгч дахин дарвал |
| 503 | `auth_unavailable` | сервер Google-ийн түлхүүрт хүрч чадсангүй (хэзээ ч токенгүй нэвтрүүлэхгүй) | «Түр бэлэн биш» | хэдэн секундийн дараа |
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

1. Жинхэнэ төлбөр, сарын хязгаар дуусах үеийг жинхэнэ төсөл дээр туршаагүй.
2. Монголоос утсаар хэмжсэн хугацаа, холимог яриа, шуугиантай орчныг хэмжээгүй.
3. Секунд, минутын давтамжийн хязгаар процесс бүрийн санах ойд тусдаа. Vercel дээр зардлыг хамгаалдаг нь Firestore дахь өдрийн нийт хязгаар.
