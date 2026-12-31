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
| Татах товч: `/api/releases` → Firestore `app_releases/android`, `app_releases/ios` | `ZEV_FIREBASE_PROJECT_ID`, `ZEV_DOWNLOAD_HOSTS` | «Тун удахгүй», холбоосгүй |

- Windows, Linux суулгагч `public/downloads/`-д байна. Шинэчлэхдээ **Desktop** ажлын гаргасан файлыг солиод `lib/desktop.ts`, `next.config.ts`-ийн нэр, SHA-256-г өөрчилнө.
- Татах холбоос зөвхөн HTTPS бөгөөд `ZEV_DOWNLOAD_HOSTS`-д яг нэрээр нь бичсэн хост руу заавал гарна.
- Сайт микрофон ашиглахгүй, дууны API руу хандахгүй. Temuge чат бэлэн хариулттай, мессежийг хаашаа ч явуулахгүй.
