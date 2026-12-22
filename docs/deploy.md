# Vercel дээр байршуулах (Хүслэнд)

Нэг repo-оос **хоёр тусдаа Vercel төсөл** үүсгэнэ. Сайт API-гүйгээр бүрэн ажиллана, тиймээс эхлээд сайтаа гарга.

| | Сайт | API |
|---|---|---|
| Root Directory | `site` | repo-ийн үндэс (хоосон) |
| Framework | Next.js | Python / FastAPI (`index.py`) |
| Production branch | `main` | `main` |
| Хэн бэлдэх | Хүслэн | Хүслэн + Nero (key, өгөгдлийн сан) |

PR `main` руу ороогүй байхад Vercel preview хаяг үүсгэнэ. Branch солих газар: **Settings → Environments → Production → Branch Tracking**.

## 1. Сайт

New Project → `ZEVQORA/Zev-Voice` → Root Directory: `site` → Deploy. Env хоосон байж болно: татах товч «Тун удахгүй» гэж гарна.
Сайт аль хэдийн байршсан бол шинэ төсөл үүсгэхгүй, хэвээр үлдээнэ.

| Env | Хэзээ |
|---|---|
| `ZEV_FIREBASE_PROJECT_ID`, `ZEV_DOWNLOAD_HOSTS` | Апп татах холбоос гаргахад. Өгөгдөл Firestore-ийн `app_releases/android`, `app_releases/ios`-д |

Сайт дууны API-г ашиглахгүй. API-г зөвхөн утасны апп дуудна.

## 2. Өгөгдлийн сан (Nero, нэг удаа)

Supabase-ийн ZEV Voice төсөл (`xsarltgiczkdiwxrakyc`):

1. SQL Editor-т `supabase/migrations/20261222130000_create_voice_usage.sql`-ийг ажиллуул. **Одоогоор ажиллуулаагүй.** Үүнгүйгээр API дууны хүсэлт бүрт алдаа буцаана.
2. Authentication → Providers: Email асаалттай, Anonymous унтраалттай.
3. Email Templates → Magic Link дотор `{{ .Token }}` нэм. Апп 6 оронтой код асуудаг.
4. Гадны хэрэглэгчид имэйл явуулах бол Custom SMTP тохируул. Анхны илгээгч зөвхөн багийн гишүүдэд, цагт цөөн имэйл явуулна.

## 3. API

New Project → ижил repo → Root Directory хоосон. Env:

| Env | Утга |
|---|---|
| `ZEV_AUTH_MODE` | `supabase` |
| `ZEV_QUOTA_MODE` | `supabase` |
| `ZEV_SUPABASE_URL` | `https://xsarltgiczkdiwxrakyc.supabase.co` |
| `ZEV_SUPABASE_PUBLISHABLE_KEY` | Supabase → API Keys, `sb_publishable_…` |
| `ZEV_GEMINI_API_KEY` | Nero өөрөө Vercel-д оруулна. Чатаар, Git-ээр бүү дамжуул |
| `ZEV_ENV`, `ZEV_GEMINI_TIER` | Доорх хүснэгтээс |
| `ZEV_ZEVQORA_TOKEN` | Заавал биш. ZEVQORA-гийн ingest token |

| Шат | `ZEV_ENV` | `ZEV_GEMINI_TIER` | Хэн ашиглах |
|---|---|---|---|
| Багийн тест, одоогийн үнэгүй key | `development` | `free` | Зөвхөн баг, хувийн биш яриа. Google агуулгыг уншиж болно. Бүх хүнд нийт өдөрт 300 хүсэлт |
| Жинхэнэ хэрэглэгч | `production` | `paid` | Google төсөлд billing асаасны дараа |

Аль ч шатанд нэвтрэлт, өдрийн хязгааргүй бол `index.py` асахгүй.

**Шалгах:**

```bash
curl https://<api-хаяг>/readyz
```

`"status":"ready"`, `"auth":"supabase"` гарах ёстой.

```bash
curl -X POST https://<api-хаяг>/v1/text -H 'content-type: application/json' -d '{"text":"сайн уу","task":"natural"}'
```

Токенгүй тул **401** гарах ёстой. 200 гарвал тэр даруй зогсоо.

Vercel-ийн Deployment Protection асаалттай хаяг руу утасны апп хүрэхгүй. Аппыг production хаягтай холбоно.

## 4. Домэйн ба апп

`api.<домэйн>`-ийг API төсөлд, үндсэн домэйныг сайтын төсөлд нэм. Дараа нь:

- Android: `gradle :app:assembleRelease -PzevApiBaseUrl=https://… -PzevSupabaseUrl=https://… -PzevSupabasePublishableKey=sb_publishable_…`. Release гарын үсгийн түлхүүр хараахан байхгүй.
- iOS: `ios/Support/App-Info.plist`-ийн гурван хоосон утгыг бөглө.

## Зардал

| Зүйл | Үнэ |
|---|---|
| Яриа таних | ~$0.0032/мин |
| Найруулах, орчуулах | ~$0.0001/удаа |
| Латин ↔ кирилл, шивэлт, стиль | $0, утсан дээр |

Хязгаар: хүн бүр өдөрт 300 хүсэлт, 30 минут; нийт 10 цаг. Дээд тал нь өдөрт ойролцоогоор $4 (яриа $2, текст $2). Утгыг `private.voice_limits` хүснэгтээс өөрчилнө.
Vercel-ийн үнэгүй Hobby багцыг арилжааны зорилгоор ашиглаж болох эсэхийг [нөхцлөөс](https://vercel.com/legal/terms) шалга.
