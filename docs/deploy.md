# API байршуулах

Сайт аль хэдийн байршсан, түүнд юу ч хийхгүй. Доорх гурван алхам нь зөвхөн дууны API-д зориулагдана.

## 1. Supabase (өгөгдлийн сан, нэвтрэлт)

Төсөл `ZEV_VOICE` (`tfmpmnapmazsxxuhhvnr`, Ireland) үүссэн, хүснэгт нь орсон. API-г мөн Ирландад (`dub1`) ажиллуулна.
Дашбоард дээр үлдсэн нь:

1. Authentication → Sign In / Providers: Email **on**, Anonymous **off**.
2. Authentication → Email Templates → Magic Link: `{{ .Token }}` нэм. Апп имэйлийн код асуудаг.
3. Багаас гадуур хүн нэвтрэх бол Custom SMTP. Анхны илгээгч зөвхөн багийн гишүүдэд, цагт цөөн имэйл явуулна.

## 2. Vercel (API)

New Project → `ZEVQORA/Zev-Voice` → нэр `zev-voice-api` → **Root Directory хоосон**. Framework өөрөө FastAPI болно. Env:

| Env | Утга |
|---|---|
| `ZEV_AUTH_MODE`, `ZEV_QUOTA_MODE` | `supabase` |
| `ZEV_SUPABASE_URL` | `https://tfmpmnapmazsxxuhhvnr.supabase.co` |
| `ZEV_SUPABASE_PUBLISHABLE_KEY` | Supabase → API Keys, `sb_publishable_…` |
| `ZEV_GEMINI_API_KEY` | Google AI Studio-гийн key. Зөвхөн энд, Git эсвэл чатад бичихгүй |
| `ZEV_ENV`, `ZEV_GEMINI_TIER` | Багийн тест: `development`, `free`. Жинхэнэ хэрэглэгч: `production`, `paid` |
| `ZEV_ZEVQORA_TOKEN` | Заавал биш |

`free` үед Google агуулгыг уншиж болно, өдөрт нийт 300 хүсэлт. Тиймээс зөвхөн баг, хувийн биш яриа. `paid` болгохын өмнө Google төсөлд billing асаана.
Нэвтрэлт, өдрийн хязгаар тохируулаагүй бол API асахгүй.

**Шалгах:**

```bash
curl https://<api-хаяг>/readyz
```

`"status":"ready"`, `"auth":"supabase"` гарна.

```bash
curl -X POST https://<api-хаяг>/v1/text -H 'content-type: application/json' -d '{"text":"сайн уу","task":"natural"}'
```

Нэвтрээгүй тул **401** гарна. 200 гарвал шууд зогсоо.

## 3. Апптай холбох

Гурван нийтийн утга: API хаяг, Supabase хаяг, publishable key.

- Android (тест APK):

```bash
cd android && gradle :app:assembleDebug -PzevApiBaseUrlDebug=https://<api-хаяг> -PzevSupabaseUrl=https://tfmpmnapmazsxxuhhvnr.supabase.co -PzevSupabasePublishableKey=sb_publishable_…
```

- iPhone: `ios/Support/App-Info.plist`-ийн гурван хоосон утга, дараа нь [ios/README.md](../ios/README.md).

Release APK-д гарын үсгийн түлхүүр хэрэгтэй, хараахан үүсгээгүй.

## Сайт

Root Directory `site`. Татах товчийг нээхэд `ZEV_FIREBASE_PROJECT_ID`, `ZEV_DOWNLOAD_HOSTS` ([site/README.md](../site/README.md)). Сайт дууны API-г дууддаггүй.

## Зардал

| Зүйл | Үнэ |
|---|---|
| Яриа таних | ~$0.0032/мин |
| Найруулах, орчуулах | ~$0.0001/удаа |
| Латин ↔ кирилл, шивэлт, стиль | $0, утсан дээр |

Хязгаар: хүн бүр өдөрт 300 хүсэлт, 30 минут; нийт 10 цаг. Дээд тал нь өдөрт ойролцоогоор $4. `private.voice_limits` хүснэгтээс өөрчилнө.
Vercel-ийн үнэгүй Hobby багцыг арилжааны зорилгоор ашиглаж болох эсэхийг [нөхцлөөс](https://vercel.com/legal/terms) шалга.
