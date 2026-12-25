# API байршуулах

Сайт (`zev-voice.vercel.app`) ба API нь **тусдаа** хоёр Vercel төсөл. Сайтыг GitHub-аас байршуулахдаа Root Directory-г `site` гэж заана; `site/vercel.json` үндсэн хавтсын API тохиргоог авахаас хамгаална. Хүслэнгийн AI-д өгөх бэлэн заавар: [huslen-prompt.md](huslen-prompt.md).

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

`"status":"ready"`, `"auth":"firebase"` гарна. `/healthz`-ийн `version` нь `app/__init__.py`-тай ижил бол шинэ код гарсан гэсэн үг.

```bash
curl -i -X POST https://<api-хаяг>/v1/text -H 'content-type: application/json' -d '{"text":"сайн уу","task":"natural"}'
```

Нэвтрээгүй тул ZEV-ийн JSON-той **401** гарна. 200 гарвал шууд зогсоо. HTML хуудас гарвал Vercel Deployment Protection хааж байна.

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

Гарын үсэгтэй APK: [android/README.md](../android/README.md). Түлхүүр нь Хүслэнд байгаа.

## Сайт

Root Directory `site`. Татах товчийг нээхэд `ZEV_FIREBASE_PROJECT_ID`, `ZEV_DOWNLOAD_HOSTS` ([site/README.md](../site/README.md)). Сайт дууны API-г дууддаггүй.

## Free, Plus, Pro

| | Өдөрт | |
|---|---|---|
| Free | 30 минут, 300 хүсэлт | Бүх шинэ бүртгэл |
| Plus | 120 минут, 1000 хүсэлт | Урьдчилсан тоо |
| Pro | 300 минут, 3000 хүсэлт | Урьдчилсан тоо |

Тоонууд `app/plans.py`, `firebase/firestore.rules` хоёрт ижил байна; өөрчилсний дараа хоёуланг нь гаргана. Төлбөр авах үйлчилгээ холбоогүй. Одоогоор эзэн нь гараар өгнө, хугацаа дуусмагц өөрөө Free болно:

```bash
gcloud auth print-access-token | python scripts/set_plan.py someone@example.com plus 30
```

## Зардал

| Зүйл | Үнэ |
|---|---|
| Яриа таних | ~$0.0032/мин |
| Найруулах, орчуулах | ~$0.0001/удаа |
| Латин ↔ кирилл, шивэлт, стиль | $0, утсан дээр |

Хязгаар: хүн бүр өдөрт 300 хүсэлт, 30 минут; нийт 20,000 хүсэлт, 10 цаг. Дээд тал нь өдөрт ойролцоогоор $4. `firebase/firestore.rules`-ийн `userLimit`, `totalLimit`-ээс өөрчилнө.
Vercel-ийн үнэгүй Hobby багцыг арилжааны зорилгоор ашиглаж болох эсэхийг [нөхцлөөс](https://vercel.com/legal/terms) шалга.

## Имэйл (Firebase)

Firebase Console → **Security → Authentication → Templates**:

1. **Email address verification**: Sender name `Zev Voice`, Reply to `zevqora.ai@gmail.com`, Subject `Zev Voice: имэйлээ баталгаажуулна уу`. Их биеийг Firebase өөрчлүүлдэггүй (спамаас сэргийлдэг).
2. Мөн цонхонд **Customize action URL** → `https://zev-voice.vercel.app/auth`. Энэ нь бүх захидалд үйлчилнэ. Хуудас нь `site/app/auth`.
3. **Password reset**: ижил нэр, Subject `Zev Voice: нууц үгээ солих`, Message талбарт `firebase/emails/reset-password.html`-ийг бүтнээр нь хуулна.

Баталгаажуулах захидлыг бүтнээр нь өөрсдийн загвараар явуулах бол өөрийн домэйн, имэйл илгээх үйлчилгээ хэрэгтэй.
