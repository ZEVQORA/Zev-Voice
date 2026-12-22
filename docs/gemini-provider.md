# Gemini provider: төлөвлөгөө ба төлөв

Баримтыг 2026-12-22-нд Google-ийн албан ёсны хуудсаас шалгасан.

## Төлөв

| Зүйл | Төлөв |
|---|---|
| Backend provider (`ZEV_ENGINE=gemini`) | Код бэлэн, stub серверээр unit тест хийсэн |
| Google API-д хүрэх (HTTP, WebSocket) | Хүрсэн. Key байхгүй тул Google татгалзсан |
| Монгол CER, WER, latency | **Хэмжээгүй.** Key хэрэгтэй |
| Монгол-англи холимог яриа | **Хэмжээгүй.** Нийтийн тест дата олдоогүй, өөрсдийн клип хэрэгтэй |
| Android утсан дээр | **Шалгаагүй** |

## Загвар

| | [`gemini-transcribe-1`](https://aistudio.google.com/docs/models/gemini-transcribe-1) | [`gemini-transcribe-live-1`](https://aistudio.google.com/docs/models/gemini-transcribe-live-1) |
|---|---|---|
| Горим | Бичлэг дууссаны дараа | Ярьж байх үед, WebSocket |
| Монгол | `mn-MN` | `mn-MN` |
| Холимог яриа, тусгай үг | Дэмждэг, 1,000 үг | Дэмждэг, 1,000 үг |
| Үнэгүй түвшин | 30 RPM, 100,000 TPM, **өдөрт 300 хүсэлт** | 50,000 TPM; RPM, RPD «Not set» |
| Төлбөртэй | ~$0.0032/мин | ~$0.0064/мин |
| 1,000 × 10 сек | ~$0.53 | ~$1.07 |

- Үнэ: [Pricing](https://aistudio.google.com/docs/pricing). Хязгаар: [Rate limits](https://aistudio.google.com/docs/rate-limits). Хязгаар key тус бүрд биш, project-од үйлчилнэ, тиймээс бүх хэрэглэгч 300-г хуваана.
- Google эдгээр загварын монгол WER эсвэл latency-г тоогоор зарлаагүй.
- `gemini-4-live-translate` (жишээ notebook-ийн загвар) яриаг **өөр хэлний дуу** болгон орчуулдаг. Бидэнд тохирох нь дээрх хоёр.

## Нөхцөл

[Gemini API Terms](https://aistudio.google.com/docs/terms):

1. **Үнэгүй түвшинд хувийн мэдээлэл явуулж болохгүй.** Google агуулгыг бүтээгдэхүүнээ сайжруулахад ашиглана, хүн уншиж болно. Тиймээс $0 горим нь зөвхөн нийтийн клиптэй хөгжүүлэлт, тестэд. Backend `development`-ээс гадуур `ZEV_GEMINI_TIER=paid` шаардана.
2. **Gemini-ийн үр дүнгээр өрсөлдөх загвар сургаж болохгүй.** Gemini-ийн бичвэрийг өөрсдийн ASR-ийн сургалтын label болгохгүй. Label-ийг хүн бичнэ.
3. **18-аас доош насныханд чиглэсэн, эсвэл тэдний ашиглах магадлалтай апп дээр хориотой.** Гар аппад насны нөхцөл хэрэгтэй, хуульчаар шалгуулна.

## Архитектур

```
Одоо:   Android ──WAV──> POST /v1/transcribe ──> GeminiRecognizer ──> gemini-transcribe-1
Дараа:  Android ──Supabase token──> backend ──> түр token (1 удаа)
        Android ──PCM, WebSocket──> gemini-transcribe-live-1
```

- `/v1/transcribe`, хариуны JSON, Android клиент өөрчлөгдөөгүй. `mode` нь `asr` хэвээр. BuzzASR анхдагч хэвээр, `ZEV_ENGINE`-ээр солино.
- Live үед Google [түр token](https://aistudio.google.com/docs/live-api/ephemeral-tokens) дэмждэг. Утас Google руу шууд холбогдож, үндсэн key сервер дээр үлдэнэ.
- `SMART` горим гуйвсан үг, цэг таслалыг засдаг ч «сүүлийн өгүүлбэрийг устга» гэх мэт яриаг **тушаал гэж ойлгож гүйцэтгэнэ**, унтраах тохиргоо баримтад алга. Тиймээс backend `VERBATIM` ашиглана. `SMART`-ыг тестээр хэмжсэний дараа `style=natural`-д санал болгож болно, түүхий текстийг үргэлж хадгална.

## Алхам

1. **Key** нэмээд 12 клипээр хэмжинэ (BuzzASR-ийн ижил клип: CER 8.28%, WER 22.75%, 16.28 сек).
2. Сайн тохиргоог 100 клипээр давтана. `VERBATIM` ба `SMART`, автомат хэл ба `mn-MN`-ийг харьцуулна.
3. Live загварын эхний ба эцсийн текстийн хугацааг хэмжинэ.
4. Зөвшөөрөлтэй 60 клип (30 монгол, 30 холимог). Хувийн хоолой тул **төлбөртэй түвшинд**.
5. `hardening/auth-tls`-тэй нийлүүлнэ. Хуулбар дээр туршихад зөрсөн 5 файл бүгд «хоёуланг үлдээх» байсан.
6. Android утсан дээр шалгана. Live бол Хүслэнгийн талд WebSocket клиент нэмнэ.

**Дараагийн шатанд шилжих шалгуур:** 10 сек клипийн медиан ≤3 сек, 30 шинэ өгүүлбэрт утга өөрчилсөн алдаа ≤2.

## Ажиллуулах

```bash
pip install -r requirements-dev.txt soundfile==0.14.0 numpy==2.5.5 websockets
ZEV_ENV=development ZEV_ENGINE=gemini python -m app
python benchmark/gemini_poc.py batch <fleurs хавтас> --clips 12
python benchmark/gemini_poc.py live  <fleurs хавтас> --clips 12
```

Key-г `ZEV_GEMINI_API_KEY`-ээр өгнө. Key байхгүй эсвэл эхний хүсэлт амжилтгүй бол скрипт үр дүн бичихгүй. FLEURS нь Google-ийн нийтэлсэн уншсан яриа тул бодит яриан дээрх чанар үүнээс муу байж болно, мөн Google үүн дээр сургасан байж болно.
