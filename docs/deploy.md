# API байршуулах

Сайт (`zev-voice.xyz`) ба API (`api.zev-voice.xyz`) нь **тусдаа** хоёр Vercel төсөл. Сайтыг GitHub-аас байршуулахдаа Root Directory-г `site` гэж заана; `site/vercel.json` үндсэн хавтсын API тохиргоог авахаас хамгаална. Хүслэнгийн AI-д өгөх бэлэн заавар: [huslen-prompt.md](huslen-prompt.md).

## Хаягууд

Домэйн `zev-voice.xyz` Namecheap дээр (BasicDNS), 2027-12-28 хүртэл, өөрөө сунгагдана.

| Хаяг | Юу | Vercel төсөл | DNS |
|---|---|---|---|
| `zev-voice.xyz`, `www` | Үндсэн сайт | `zev-voice` | A `216.198.79.1`, CNAME |
| `api.zev-voice.xyz` | API | `zev-voice-api` | CNAME |
| `waitlist.zev-voice.xyz` | Хүлээлгийн сайт | `zev-voice-waitlist` | CNAME |

Хуучин `zev-voice.vercel.app`, `zev-voice-waitlist.vercel.app` дээр орсон хүн шинэ хаяг руу шилжинэ (`next.config`). **Дараах нь хуучин хаяг дээрээ ажилласан хэвээр үлдэх ёстой:**

- `zev-voice.vercel.app/updates/`, `/downloads/`: суусан апп шинэчлэлтээ эндээс авна.
- `zev-voice.vercel.app/auth/google`: Google зөвхөн энэ буцах хаягийг мэднэ. Хариуг шинэ хаяг руу дамжуулна.
- `zev-voice.vercel.app/pay/`: суусан апп зөвхөн энэ төлбөрийн хаягийг нээнэ. Мөн дамжуулна.
- `zev-voice-api-lovat.vercel.app`: суусан апп бүр үүгээр ярина. Шилжүүлэхгүй.

Нэвтэрсэн хүн шинэ хаяг дээр нэг удаа дахин нэвтэрнэ, учир нь cookie хаяг бүрд тусдаа.

### Хайлтад гарах

- Гарчиг, тайлбар: `site/lib/dict.ts` → `meta`. Хүн хайдаг үг («монголоор ярьж бичих», «voice typing») тэнд байна.
- Google: [Search Console](https://search.google.com/search-console) → Domain → `zev-voice.xyz`. Өгсөн TXT бичлэгийг Namecheap-д нэмээд Verify, дараа нь Sitemaps → `https://zev-voice.xyz/sitemap.xml`.
- Bing ба бусад: IndexNow, түлхүүр нь `site/public/872696b1c564dbb41772305431daab19.txt` (нууц биш).

## 1. Firebase (нэвтрэлт, өдрийн хязгаар)

Сайтын ашиглаж байгаа төслийг ашиглана.

1. Authentication → Sign-in method: **Email/Password on**, Email link off, **Anonymous off**.
2. Authentication → Settings → User actions: **Email enumeration protection on**. Password policy: доод тал нь 8.
3. Firestore: `firebase/firestore.rules`-ийг одоогийн дүрэмтэй **нэгтгээд** publish хийнэ. Одоо байгаа `match`-уудыг устгахгүй. Хүснэгт, migration хэрэггүй: баримтууд анхны хүсэлтээр өөрөө үүснэ.
4. Google Cloud Console → Credentials → Web API key → API restrictions: зөвхөн **Identity Toolkit API**, **Token Service API**. Сайт энэ key-ээр өөр API дуудаж байвал түүнийг мөн үлдээнэ. Gemini API-г нээж болохгүй, учир нь энэ key апп дотор ил байна.

## 2. Vercel (API)

Root Directory **хоосон** (repo-гийн үндэс), framework FastAPI, `vercel.json` Токиог (`hnd1`) сонгоно: Firestore тэнд (`asia-northeast1`) байгаа тул өдрийн хязгаарын шалгалт далай дамжихгүй, Монголоос ч ойр.

| Env (Production) | Утга |
|---|---|
| `ZEV_AUTH_MODE`, `ZEV_QUOTA_MODE` | `firebase` |
| `ZEV_FIREBASE_PROJECT_ID` | Firebase төслийн ID |
| `ZEV_GEMINI_API_KEY` | Google AI Studio-гийн key, Sensitive. Nero өөрөө оруулна. Git, чатад бичихгүй |
| `ZEV_ENV`, `ZEV_GEMINI_TIER` | Багийн тест: `development`, `free`. Жинхэнэ хэрэглэгч: `production`, `paid` |
| `ZEV_ZEVQORA_TOKEN` | Заавал биш |
| `ZEV_GEMINI_LIVE` | `false` бол ярьж байхад үг гарахгүй, минут нь хоёр дахин хямд. Өгөөгүй бол `true` |
| `ZEV_CLAUDE_API_KEY`, `ZEV_CLAUDE_MODEL`, `ZEV_CLAUDE_FAST_MODEL` | Заавал биш. «Зэв ээ»-д Claude хариулна: [claude.md](claude.md). Түлхүүр нь Sensitive |
| `ZEV_GOOGLE_SIGN_IN` | Заавал биш. `true` бол апп «Google-ээр нэвтрэх» товч гаргана. «Google нэвтрэлт» хэсгийг дуусгасны дараа л |
| `ZEV_MAIL_USER`, `ZEV_MAIL_PASSWORD`, `ZEV_MAIL_GOOGLE_ACCOUNT` | Заавал биш, гурвуулаа хамт. «Имэйл» хэсгийг үз. Sensitive |
| `ZEV_RESEND_API_KEY` | Заавал биш. Бүртгэлийн хоёр захидал, төлбөрийн баримтыг [Resend](https://resend.com)-ээр хурдан явуулна. Байхгүй эсвэл болохгүй бол дээрх шуудангаар явна. «Имэйл» хэсгийг үз. Sensitive |
| `ZEV_BYL_PROJECT`, `ZEV_BYL_TOKEN`, `ZEV_BYL_SECRET` | Заавал биш. `ZEV_MAIL_GOOGLE_ACCOUNT`-тай хамт байвал апп дотор Plus, Pro авна: [payments.md](payments.md). Sensitive |

`free` үед Google агуулгыг уншиж болно, мөн Google өөрөө бүх хэрэглэгчид нийлээд өдөрт 300 хүсэлт л өгнө (доорх 20,000 бол `paid` үеийн зардлын таг, тусдаа хязгаар). Тиймээс зөвхөн баг, хувийн биш яриа. `paid` болгохын өмнө Google төсөлд billing асаана.
Нэвтрэлт, өдрийн хязгаар тохируулаагүй бол API асахгүй. Hobby багц байгууллагын хувийн repo-г Git-ээр холбохгүй байж магадгүй; тэгвэл `vercel --prod`.

**Шалгах:**

```bash
curl https://<api-хаяг>/readyz
```

`"status":"ready"`, `"auth":"firebase"` гарна. `/healthz`-ийн `version` нь `app/__init__.py`-тай ижил бол шинэ код гарсан гэсэн үг.

```bash
curl -i -X POST https://<api-хаяг>/v1/text -H 'content-type: application/json' -d '{"text":"сайн уу","task":"natural"}'
```

Нэвтрээгүй тул ZEV-ийн JSON-той **401** гарна. 200 гарвал шууд зогсоо. HTML хуудас гарвал Vercel Deployment Protection хааж байна.

### Google нэвтрэлт

Аппад SDK, нууц түлхүүр ордоггүй. Апп Google-ийн хуудсыг хөтчөөр нээнэ. Утас сайтын `/auth/google` хуудсаар, компьютер өөрийн `localhost` хаягаар буцаж ирнэ. Нэг удаа тохируулна:

1. [Firebase → Authentication → Sign-in method](https://console.firebase.google.com/project/zev-voice/authentication/providers) → **Google** → Enable → Support email сонгоод Save.
2. [Google Cloud → Credentials](https://console.cloud.google.com/apis/credentials?project=zev-voice) → «Web client (auto created by Google Service)» → **Authorized redirect URIs** дээр `https://zev-voice.vercel.app/auth/google` (утас), `http://localhost:47811/google` (компьютер) хоёрыг нэмээд Save. Firebase → Authentication → Settings → **Authorized domains** дээр `zev-voice.vercel.app`, `localhost` байгаа эсэхийг шалга.
3. [OAuth consent screen](https://console.cloud.google.com/auth/branding?project=zev-voice): нэр Zev Voice, нууцлалын бодлого `https://zev-voice.vercel.app/privacy`, дараа нь Publish.
4. Vercel → `zev-voice-api` → `ZEV_GOOGLE_SIGN_IN` = `true` (Production), дахин deploy хийнэ. Унтраах бол `false`.

2026-12-28: 1, 2, 4 хийгдсэн. Хоёр буцах хаягийг Google хүлээж авч байгааг шалгасан, зөвшөөрөөгүй хаягийг татгалзсан. 3-р алхмын Publish-ийг гаднаас харах боломжгүй: «Testing» хэвээр бол зөвхөн жагсаалтад нэмсэн хүн нэвтэрнэ. Сайтын `/account` ч мөн `zev-voice.vercel.app/auth/google`-ээр буцаж, тэндээс `zev-voice.xyz` руу дамжина.

## 3. Апптай холбох

Хоёр нийтийн утга: API хаяг, Firebase Web API key. Түлхүүрийг нэг команд шалгаад дөрвөн апп бүгдэд нь тавина:

```bash
python scripts/web_key.py < key.txt
```

Түлхүүр Firestore эсвэл Gemini-д нээлттэй хэвээр бол татгалзаж, §1-ийн 4-р алхамыг хийхийг сануулна. Амжилттай бол `app/web-key.txt`, `ios/Support/App-Info.plist`-ийг commit хийнэ: GitHub дээр Windows, Linux, iPhone файл өөрөө угсрагдана. `key.txt`-ийг commit хийхгүй.

- Android (тест APK):

```bash
cd android && gradle :app:assembleDebug -PzevApiBaseUrlDebug=https://<api-хаяг>
```

- iPhone: [iphone-free.md](iphone-free.md) эсвэл [testflight.md](testflight.md).

Гарын үсэгтэй APK: [android/README.md](../android/README.md). `.beta`, `.team` хувилбарын түлхүүр Хүслэнд байгаа.

Сайтын Android файл нь `com.zevqora.zevvoice` нэртэй, өөр түлхүүртэй (Nero-д байгаа, SHA-256 `1d1ab997…c92fd`). Түлхүүрээ алдвал суулгасан хүмүүс шинэчилж чадахгүй, дахин суулгана. Repo-д хэзээ ч бүү оруул:

```bash
cd android && gradle :app:assembleRelease -PzevApiBaseUrl=https://zev-voice-api-lovat.vercel.app
zipalign -p -f 4 app/build/outputs/apk/release/app-release-unsigned.apk aligned.apk
apksigner sign --ks zev-voice-android.keystore --out Zev-Voice.apk aligned.apk
```

## Сайт

Root Directory **үргэлж `site`**: `main` руу нэгтгэх бүрд Vercel сайтыг өөрөө гаргадаг. Хоосон бол сайтын оронд API угсарч, бүх хуудас 500 болно (2026-12-27-нд 26 минут унасан). Нэгтгэсний дараа сайт 200 өгч байгааг заавал шалга. Татах товчийг нээхэд `ZEV_FIREBASE_PROJECT_ID`, `ZEV_DOWNLOAD_HOSTS` ([site/README.md](../site/README.md)). Сайт дууны API-г дууддаггүй.

### Аюулгүй байдал (`/admin` → «Аюулгүй байдал»)

Сервер хаасан хүсэлтээ төрөл, цаг, улсаар нь **зөвхөн тоогоор** `voice_guard/{өдөр}`-т 10 минут тутам нэмнэ (`app/guard.py`). Хаяг, бүртгэл, бичвэр ордоггүй. Дүрэм нийтлэгдээгүй үед тоо хоосон, сервер хэвийн ажиллана. Хуудас нээх бүрд дөрвөн хаалгыг нэвтрээгүй хүн шиг тогшиж үзнэ.

- Үнэгүй хэрэглэгчид өдрийн хязгаарын 70%-ийг л эзэлж чадна (`myTotal()`), үлдсэн нь Plus, Pro-д.
- Халдлагын үед: «Систем» → яриаг түр зогсооно; Vercel → `zev-voice` → Firewall → Attack Mode. `zev-voice-api` дээр бүү асаа: аппууд хариу авахгүй.
- Firestore-ийн үнэгүй өдрийн хязгаарыг гаднаас дуусгаж болно, дүрмээр хаах боломжгүй. Олон хүнд нээхээс өмнө Blaze багц, төсвийн анхааруулгатай болгоно.
- Нэвтрэх, төлөх, админ хуудас дээр зөвхөн манай script ажиллана (`site/proxy.ts`, nonce CSP) бөгөөд хаана ч хадгалагдахгүй (`no-store`).

**Шууд мэдэгдэл.** Админ эрхтэй, имэйл нь баталгаажсан бүртгэл бүрт `info@zev-voice.xyz`-оос захидал очно (`app/alarm.py`): серверийн алдаа (өдрийн эхнийх), яриа хариу өгөөгүй (5), хуурамч нэвтрэлт (20), админ руу орох оролдлого (5), хуурамч төлбөрийн мэдэгдэл (10), промо код таах (30), нэг цагт 1'000 хаасан хүсэлт. Дараагийнх нь арав дахин ихсэхэд л очно. Шинэ тохиргоо, дүрэм хэрэггүй. Сервер бүхэлдээ унавал үүнийг явуулж чадахгүй: тэр үед «Унасан үед»-ийн GitHub мэдэгдэл очно.

### Унасан үед

`.github/workflows/watch.yml` хагас цаг тутам сайт, «Миний бүртгэл», апп шинэчлэлт, сервер, нэвтрэлтийн тохиргоог асууна. Гурван удаа дараалан хариу өгөхгүй бол GitHub дээр асуудал (issue) нээж `TELL` хүнд оноодог: түүнд болон репог Watch хийсэн хүнд GitHub имэйл явуулна. Сэргэмэгц өөрөө хаана. Яриа танилтыг өөрийг нь шалгадаггүй, учир нь шалгалт бүр Gemini-ийн үнэгүй хэмжээнээс иднэ.

1. [Vercel](https://www.vercel-status.com), [Firebase](https://status.firebase.google.com) өөрсдөө унасан эсэхийг хар. Тийм бол хүлээнэ: бичих, латин ↔ кирилл утсан дээр ажилласаар байна.
2. Сүүлийн deploy-ийн дараа эхэлсэн бол Vercel → төсөл → Deployments → өмнөх нь → **Instant Rollback**. Хэдэн секундэд хуучин хувилбар руу буцна.
3. Vercel → төсөл → Logs-оос шалтгааныг хар. Hobby дээр лог 1 цаг л үлдэнэ.
4. Зардал, халдлага бол `/admin` → «Систем»-ээс зогсооно.

### Хүлээлгийн жагсаалт, Android тестлэгч (`/admin` → «Хүлээлт, тест»)

Шинэ тохиргоо хэрэггүй: захидал `ZEV_MAIL_*`-аар, тестлэгчийн бүртгэл (`/test`) сайтын `ZEV_COUNTER_*` бүртгэлээр ажиллана. `ZEV_COUNTER_PASSWORD` солибол өмнө явсан захидлын «Тестлэгчээс гарах» холбоос хэвээр ажиллах боловч нэг хүн хоёр удаа бүртгэгдэж болно. Дараалал: эхлээд `firestore.rules`, дараа нь API, сайт.

Илгээж байхад хуудсыг нээлттэй байлгана: цагийн хэмжээ дүүрвэл 10 минут тутам өөрөө үргэлжилнэ, 100 хүнд 7 цаг орчим. Хаавал зогсоно, дахин нэвтэрч дарахад үлдсэн хүнээс үргэлжилнэ.

### Хандалт, даралтын самбар (`/admin`)

Сайт хуудас бүрийн үзэлт, товчны даралтыг **зөвхөн тоогоор** Firestore-ийн `site_stats/{өдөр}`-т нэмнэ: хэн гэдэг, IP, cookie хадгалахгүй. Админ сайтын `/admin` дээр Zev бүртгэлээрээ нэвтэрч харна.

1. Шинэ дүрмээ эхлээд нийтэлнэ (`firebase/firestore.rules`), дараа нь API, сайтаа.
2. Тоолуурын бүртгэл: Firebase Auth-д тусдаа хэрэглэгч үүсгэж `python scripts/set_role.py <имэйл> counter`. Энэ эрхээр зөвхөн тоо нэмнэ, өөр юу ч уншихгүй.
3. Vercel → сайтын төсөл: `ZEV_COUNTER_EMAIL`, `ZEV_COUNTER_PASSWORD` (Sensitive). Байхгүй бол юу ч тоолохгүй, сайт хэвийн ажиллана.
4. Админ: `python scripts/set_role.py <имэйл> admin`. Гараад дахин нэвтэрнэ.

| Хэсэг | Юу харах, юу хийх |
|---|---|
| Тойм | Сайтын зочлолт, татах даралт, аппын хүн, хүсэлт, минут |
| Хэрэглэгчид | Имэйл, багц, төхөөрөмж, хувилбар, энэ сард юу хийсэн. Plus, Pro-г 7–365 хоног өгөх, буцаах, бүртгэл зогсоох, нээх |
| Багц | Худалдаж авсан, админ өгсөн, зогссон хүмүүс |
| Төхөөрөмж | Юунаас юу хийсэн, 30 хоногоор |
| Систем | Сервер, худалдаа нээлттэй эсэх, өнөөдрийн хэрэглээ, өдрийн дээд хэмжээ, бүгдийг түр зогсоох |

Сайт өөрөө ямар ч тусгай эрхгүй: админы өөрийн токеноор Firestore-оос асууж, хэн юу хийж болохыг дүрэм шийднэ. Өгсөн багц `voice_grants/{uid}`, дээд хэмжээ `voice_settings/limits`-д, хэн хэзээ өөрчилснөөрөө үлдэнэ. **Худалдаж авсан** багцыг самбараас хасаж болохгүй: `scripts/set_plan.py <имэйл> free`. Хэлсэн, бичсэн зүйл самбарт хэзээ ч гарахгүй, учир нь хадгалдаггүй.

### Миний бүртгэл (`/account`)

API-ийн төсөлд `ZEV_CORS_ORIGINS=https://zev-voice.xyz,https://zev-voice.vercel.app` хэрэгтэй. Домэйн солибол энд нэмнэ.

Temuge-ийн чат `claude-haiku-5.5` загварыг Vercel AI Gateway-ээр ашиглана (`site/app/api/temuge`). Түлхүүр хэрэггүй: Vercel → AI Gateway дээр карт бүртгүүлэхэд сарын $5 үнэгүй кредит нээгдэнэ. Энэ загвар үнэгүй кредитэд багтах эсэхийг карт нэмсний дараа шалгана; багтахгүй бол `route.ts`-ийн `MODEL`-ийг [үнэгүй жагсаалтаас](https://vercel.com/ai-gateway/models?freeTier=true) солино. Нэг хариулт ~$0.0003. Кредит дуусвал эсвэл карт байхгүй бол Temuge `TemugeChat.tsx` доторх бэлэн хариултаа өгнө. Кредит **худалдаж аваагүй** цагт нэмэлт төлбөр гарахгүй.

## Free, Plus, Pro

| | Сард | |
|---|---|---|
| Free | 15 минут, 900 хүсэлт | Бүх шинэ бүртгэл |
| Plus | 2 цаг, 1800 хүсэлт | 3'900₮/сар |
| Pro | 9 цаг, 4500 хүсэлт | 14'900₮/сар |

«Зэв ээ» Plus, Pro-д хүссэнээрээ, Free-д сард 5 удаа (`plans.TASTE`, дүрмийн `taste()`). Сарынх дууссан ч өдөр бүр 1 минут, 20 хүсэлт үлдэнэ. Тоолуур: `voice_usage/{uid}/months/{yyyymm}`, `…/days/{өдөр}`, `voice_totals/{өдөр}`.

**Дараалал:** эхлээд `firebase/firestore.rules`-ийг, дараа нь шууд API-г гарга. Шинэ API хуучин дүрэмтэй ажиллахгүй (бүх яриа «хязгаар дууссан» болно).

Тоонууд `app/plans.py`, `firebase/firestore.rules` хоёрт ижил байна; өөрчилсний дараа хоёуланг нь гаргана. Төлбөр авах үйлчилгээ холбоогүй: [payments.md](payments.md). Одоогоор админ самбараас, эсвэл эзэн нь тушаалаар өгнө. Хугацаа дуусмагц өөрөө Free болно:

```bash
gcloud auth print-access-token | python scripts/set_plan.py someone@example.com plus 30
```

## Зардал

| Зүйл | Үнэ |
|---|---|
| Яриа таних | ~$0.0040/мин (монгол, хэмжсэн) |
| Найруулах, орчуулах | ~$0.0001/удаа |
| Латин ↔ кирилл, шивэлт, стиль | $0, утсан дээр |

Хязгаар: хүн бүрийнх төлөвлөгөөгөөрөө (дээр); нийт өдөрт 20,000 хүсэлт, 10 цаг. Дээд тал нь өдөрт ойролцоогоор $5. Нийт хэмжээг админ самбарын «Систем»-ээс өөрчилнө (6'000 минут, 200'000 хүсэлт хүртэл), хүн бүрийнхийг `userLimit`-ээс.

**Олон хүн зэрэг орох үед эхэлж дүүрэх зүйлс** (2026-12-28):

| Хязгаар | Хэзээ | Яах |
|---|---|---|
| Gemini-ийн үнэгүй багц | Хамгийн түрүүнд. Дүүрвэл нөөц загвар руу шилжинэ, тэр ч дүүрвэл «Сервер завгүй» | Google AI Studio → Billing, дараа нь `ZEV_GEMINI_TIER=paid` |
| Firebase-ийн үнэгүй 20'000 бичилт, 50'000 уншилт өдөрт | Хүсэлт бүр 3 бичилт: өдөрт ойролцоогоор 4'000–6'600 хүсэлт | Firebase → Blaze |
| Өдрийн 10 цаг, 20'000 хүсэлт | Өөрсдийн тавьсан | Админ самбар → Систем |
| Vercel Hobby | Арилжаанд зориулаагүй | Pro, $20/сар |
Vercel-ийн үнэгүй Hobby багц зөвхөн хувийн, арилжааны бус хэрэглээнд ([нөхцөл](https://vercel.com/legal/terms), 2026-12-28-нд уншсан). Багц зарж эхлэхээс өмнө Pro болно.

**Нээхээс өмнө шийдэх: нас.** Gemini API-ийн [нөхцөл](https://aistudio.google.com/docs/terms) (2026-03-23-наас) хоёр зүйл шаарддаг: түүнийг ашиглагч нь 18 хүрсэн байх, мөн 18 хүрээгүй хүмүүст зориулсан эсвэл тэд хэрэглэх магадлалтай аппад ашиглахгүй байх. Google Cloud-ийн [генератив үйлчилгээний нөхцөл](https://cloud.google.com/terms/service-terms) мөн ижил. Яриа таних нь Gemini дээр байгаа тул төлбөртэй болгоход энэ өөрөө арилахгүй. Google-ээс бичгээр асуух, 18+ болгох, эсвэл өөр таних загвар сонгох гурвын нэгийг том хүн, хуульчтай шийднэ.

## Имэйл (Firebase)

Firebase Console → **Security → Authentication → Templates**:

1. **Email address verification**: Sender name `Zev Voice`, From `noreply@zev-voice.xyz` (домэйн холбогдсон), Reply to `info@zev-voice.xyz`. SMTP settings унтраалттай: нөөц зам нь манай шуудангаас хамаарахгүй, Subject `Zev Voice: имэйлээ баталгаажуулна уу`. Их биеийг Firebase өөрчлүүлдэггүй (спамаас сэргийлдэг).
2. Мөн цонхонд **Customize action URL** → `https://zev-voice.xyz/auth`. Энэ нь бүх захидалд үйлчилнэ. Хуудас нь `site/app/auth`.
3. **Password reset**: ижил нэр, Subject `Zev Voice: нууц үгээ солих`, Message талбарт `firebase/emails/reset-password.html`-ийг бүтнээр нь хуулна. Одоо энэ нь нөөц: доорх өөрийн захидал явж чадаагүй үед л хэрэглэгдэнэ.

### Хоёр захидал өөрийн загвараар

Баталгаажуулах: `POST /v1/confirm-email`, загвар `app/confirm-email.html`. Нууц үг солих: `POST /v1/reset-password`, загвар `app/reset-email.html`. Хоёулаа `app/mail.py`. Google холбоосыг үүсгэж, манай шуудан хүргэнэ. Тохируулаагүй, эсвэл илгээж чадаагүй үед апп Firebase-ийн энгийн захидлыг өөрөө хүснэ. 2026-12-28-нд `info@zev-voice.xyz`-оос админы мэдэгдэл, нууц үг сэргээх захидал хоёр Gmail-ийн Inbox-д ирсэн; мэдэгдэл дээр DKIM, SPF, DMARC гурвуулаа pass. Бусад шуудан (Outlook, Yahoo) дээр шалгаагүй. Шалгах: `/admin` → «Хүлээлт, тест» → «Эхлээд өөртөө илгээж харах». Шуудангийн сервер нууц үгийг зөвшөөрөөгүй бол тэнд шууд хэлнэ (502 `mail_sign_in`).

**Өөрийн домэйнээс (`info@zev-voice.xyz`, Namecheap Private Email).** [privateemail.com](https://privateemail.com) → Settings → Launch Security Center → App passwords → Create new password. Vercel-ийн API төсөлд `ZEV_MAIL_USER` = `info@zev-voice.xyz`, `ZEV_MAIL_PASSWORD` = тэр нууц үг: хоёуланг нь зэрэг сольж, дахин deploy. Серверийг хаягаар нь `app/mail.py` → `server` өөрөө сонгоно. DNS дээр SPF, DMARC, DKIM (`privateemail._domainkey`) гурвуулаа байх ёстой. Туршилтын 30 хоногт цагт 20 захидал, төлбөртэйд [500](https://www.namecheap.com/support/knowledgebase/article.aspx/10719/2179/email-sending-and-usage-limits-for-private-email/). Тиймээс жагсаалтын захидал цагт 15-аас хэтрэхгүй (`AN_HOUR`: `app/waitlist.py`, `Lists.tsx`): 5 нь шинэ бүртгэлд үлдэнэ. Төлбөртэй болмогц хоёуланг нь өсгөнө. Хэтэрвэл Firebase-ийн захидал явна. Доорх 1-р алхам Gmail-ээс явуулах үед л хэрэгтэй.

**Хурд (2026-12-28, хоёр захидлын толгойгоор хэмжсэн).** Манай сервер 2–3 секунд, Namecheap-ийн гарах шүүлтүүр дахиад 12–14 секунд авдаг. Сүүлийнхийг манай код богиносгож чадахгүй. Resend-ийн үнэгүй багц [өдөрт 100, сард 3'000](https://resend.com/pricing) захидал: домэйн `zev-voice.xyz`, бүс `ap-northeast-1`, өгсөн DNS бичлэгүүдийг (`send`, `resend._domainkey`) Namecheap-д нэмээд Verify дарна. Үндсэн MX, SPF хэвээр. Дараа нь зөвхөн «Sending access» эрхтэй түлхүүрийг `ZEV_RESEND_API_KEY`-д тавьж, дахин deploy. 2026-12-30-аас ажиллаж байна: нэг захидлаар хэмжихэд хүсэлт серверт ирснээс Gmail хүлээж авах хүртэл 2.4 секунд. Жагсаалтын захидал хуучнаараа шуудангаар явна.

1. `zev.voice@gmail.com` дээр 2-Step Verification асаагаад [App Password](https://myaccount.google.com/apppasswords) үүсгэ. `ZEV_MAIL_USER` = хаяг, `ZEV_MAIL_PASSWORD` = 16 тэмдэгт.
2. Google Cloud Console → IAM → Service Accounts: шинэ account, зөвхөн **Firebase Authentication Admin** эрхтэй. Keys → Add key → JSON. Файлын бүх агуулга = `ZEV_MAIL_GOOGLE_ACCOUNT`. Энэ түлхүүр хэрэглэгчдийн бүртгэлийг өөрчилж чадна: чат, Git, утсанд бүү тавь.
3. Vercel-ийн API төсөлд гурвууланг нь Sensitive болгож нэмээд дахин deploy. `/readyz` дээр `"confirmation_email": "own"` гарвал бэлэн. Дутуу, буруу бол API унахгүй, Firebase-ийн захидал явна.

Нууц үг солих захидал нэг сервер дээр өдөрт 150-аас хэтрэхгүй (`Allowance`), ингэснээр баталгаажуулах захидалд зай үлдэнэ. Үнэгүй Gmail өдөрт цөөн зуун захидал явуулдаг, хаяг нь `@gmail.com`. Олон хэрэглэгчтэй болоход өөрийн домэйн, имэйл илгээх үйлчилгээ рүү шилжинэ: `_deliver`-ийг солино.
