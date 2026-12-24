# API байршуулах

Сайт (`zev-voice.vercel.app`) аль хэдийн ажиллаж байгаа, түүний Vercel төсөлд хүрэхгүй. API нь **тусдаа** Vercel төсөл. Хүслэнгийн AI-д өгөх бэлэн заавар: [huslen-prompt.md](huslen-prompt.md).

## 1. Firebase (нэвтрэлт, өдрийн хязгаар)

Сайтын ашиглаж байгаа төслийг ашиглана.

1. Authentication → Sign-in method: **Email/Password on**, Email link off, **Anonymous off**.
2. Authentication → Settings → User actions: **Email enumeration protection on**. Password policy: доод тал нь 8.
3. Firestore: `firebase/firestore.rules`-ийг одоогийн дүрэмтэй **нэгтгээд** publish хийнэ. Одоо байгаа `match`-уудыг устгахгүй. Хүснэгт, migration хэрэггүй: баримтууд анхны хүсэлтээр өөрөө үүснэ.
4. Google Cloud Console → Credentials → Web API key → API restrictions: зөвхөн **Identity Toolkit API**, **Token Service API**. Сайт энэ key-ээр өөр API дуудаж байвал түүнийг мөн үлдээнэ. Gemini API-г нээж болохгүй, учир нь энэ key апп дотор ил байна.

## 2. Vercel (API)

Root Directory **хоосон** (repo-гийн үндэс), framework FastAPI, `vercel.json` Ирландыг (`dub1`) сонгоно.

| Env (Production) | Утга |
|---|---|
| `ZEV_AUTH_MODE`, `ZEV_QUOTA_MODE` | `firebase` |
| `ZEV_FIREBASE_PROJECT_ID` | Firebase төслийн ID |
| `ZEV_GEMINI_API_KEY` | Google AI Studio-гийн key, Sensitive. Nero өөрөө оруулна. Git, чатад бичихгүй |
| `ZEV_ENV`, `ZEV_GEMINI_TIER` | Багийн тест: `development`, `free`. Жинхэнэ хэрэглэгч: `production`, `paid` |
| `ZEV_ZEVQORA_TOKEN` | Заавал биш |

`free` үед Google агуулгыг уншиж болно, мөн Google өөрөө бүх хэрэглэгчид нийлээд өдөрт 300 хүсэлт л өгнө (доорх 20,000 бол `paid` үеийн зардлын таг, тусдаа хязгаар). Тиймээс зөвхөн баг, хувийн биш яриа. `paid` болгохын өмнө Google төсөлд billing асаана.
Нэвтрэлт, өдрийн хязгаар тохируулаагүй бол API асахгүй. Hobby багц байгууллагын хувийн repo-г Git-ээр холбохгүй байж магадгүй; тэгвэл `vercel --prod`.

**Шалгах:**

```bash
curl https://<api-хаяг>/readyz
```

`"status":"ready"`, `"auth":"firebase"` гарна.

```bash
curl -i -X POST https://<api-хаяг>/v1/text -H 'content-type: application/json' -d '{"text":"сайн уу","task":"natural"}'
```

Нэвтрээгүй тул ZEV-ийн JSON-той **401** гарна. 200 гарвал шууд зогсоо. HTML хуудас гарвал Vercel Deployment Protection хааж байна.

## 3. Апптай холбох

Хоёр нийтийн утга: API хаяг, Firebase Web API key.

- Android (тест APK):

```bash
cd android && gradle :app:assembleDebug -PzevApiBaseUrlDebug=https://<api-хаяг> -PzevFirebaseKey=AIza…
```

- iPhone: `ios/Support/App-Info.plist`-ийн `ZevAPIBaseURL`, `ZevFirebaseWebKey`, дараа нь [testflight.md](testflight.md).

Гарын үсэгтэй APK: [android/README.md](../android/README.md). Түлхүүр нь Хүслэнд байгаа.

## Сайт

Root Directory `site`. Татах товчийг нээхэд `ZEV_FIREBASE_PROJECT_ID`, `ZEV_DOWNLOAD_HOSTS` ([site/README.md](../site/README.md)). Сайт дууны API-г дууддаггүй.

## Зардал

| Зүйл | Үнэ |
|---|---|
| Яриа таних | ~$0.0032/мин |
| Найруулах, орчуулах | ~$0.0001/удаа |
| Латин ↔ кирилл, шивэлт, стиль | $0, утсан дээр |

Хязгаар: хүн бүр өдөрт 300 хүсэлт, 30 минут; нийт 20,000 хүсэлт, 10 цаг. Дээд тал нь өдөрт ойролцоогоор $4. `firebase/firestore.rules`-ийн `userLimit`, `totalLimit`-ээс өөрчилнө.
Vercel-ийн үнэгүй Hobby багцыг арилжааны зорилгоор ашиглаж болох эсэхийг [нөхцлөөс](https://vercel.com/legal/terms) шалга.
