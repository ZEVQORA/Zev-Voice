# ZEV Voice сайт

Next.js дээр хийсэн хоёр хэлтэй (MN/EN) танилцуулга сайт. Backend байхгүй үед ч бүрэн ажиллана.

```powershell
npm --prefix site ci
npm --prefix site run dev
```

http://localhost:4173 дээр нээгдэнэ. Production: `npm --prefix site run build`, дараа нь `npm --prefix site run start`.
Байршуулахдаа root хавтсыг `site` гэж заана. `/api` route-той тул Node ажиллуулдаг hosting хэрэгтэй.

## Backend холболт

`site/.env.example`-ийг `site/.env.local` болгож хуулаад бөглөнө. Бүх утга зөвхөн сайтын сервер дээр уншигдана.

| Хэсэг | Тохиргоо | Хоосон эсвэл алдаатай үед |
|---|---|---|
| Татах товч: `/api/releases` → `public.app_releases` | `ZEV_SUPABASE_URL`, `ZEV_SUPABASE_PUBLISHABLE_KEY`, `ZEV_DOWNLOAD_HOSTS` | «Тун удахгүй», холбоосгүй |
| Дууны демо: `/api/voice` → `/readyz`, `/v1/transcribe` | `ZEV_API_BASE_URL` | Үзүүлэн демо, микрофон асахгүй |

- Татах холбоос зөвхөн HTTPS бөгөөд `ZEV_DOWNLOAD_HOSTS`-д яг нэрээр нь бичсэн хост руу заавал гарна.
- Дууны демо зөвхөн `/readyz` 200 ба `mode=asr` үед бодит болно. Mock горимын текстийг харуулахгүй.
- Хөтөч 16 kHz mono PCM16 WAV үүсгэж явуулна, дээд тал нь 28 сек. Сайт аудио, текстийг хадгалахгүй, логлохгүй.
- **Дууны демог нийтэд бүү нээ.** `/api/voice` өөрөө нэвтрэлт, давтамжийн хязгааргүй. Байршуулсан backend хэрэглэгчийн токен шаарддаг тул эхлээд сайтад нэвтрэлт нэмнэ. Заавар: `docs/deploy.md`.
