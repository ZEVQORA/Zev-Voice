# Хүслэнгийн AI-д өгөх prompt

Доорхыг бүтнээр нь хуулж өгнө.

---

Чи Хүслэнгийн Vercel, Firebase, GitHub-д хандах эрхтэй туслах. Zev Voice-ийн **дууны API**-г байршуулж, Firebase-ийн нэвтрэлт, хязгаарыг тохируул. Код бичих шаардлагагүй, бэлэн.

**Repo:** `ZEVQORA/Zev-Voice`, branch `main`. Эхлээд `AGENTS.md`, `docs/deploy.md`, `firebase/firestore.rules`-ийг унш.

**Хатуу дүрэм**
- Ажиллаж байгаа сайт `zev-voice.vercel.app`, түүний Vercel төсөл, домэйн, код, env-ийг бүү өөрчил. Доор тусгайлан бичсэн нь л үл хамаарна.
- Firestore-ийн одоо байгаа дүрэм, өгөгдлийг бүү устга.
- Нууц key-г чат, Git, лог, тайланд бүү бич. Service account бүү үүсгэ, хэрэггүй.
- Төлбөртэй багц, billing бүү асаа. Шаардвал зогсоод асуу.
- Нэвтрэлт, хязгаарыг унтрааж «ажиллуулж» болохгүй.

## 1. Firebase: сайтын ашиглаж байгаа төсөл дээр

1. Төслийн ID-г тэмдэглэ (нэр биш, ID).
2. Authentication → Sign-in method: Email/Password **on**, Email link (passwordless) off, Anonymous **off**. Сайт anonymous ашиглаж байвал унтраахаасаа өмнө асуу.
3. Authentication → Settings: Email enumeration protection **on**, нууц үгийн доод урт 8.
4. Authentication → Templates: баталгаажуулах болон нууц үг солих имэйлийн хэлийг монгол болго, илгээгчийн нэр `Zev Voice`.
5. Firestore байхгүй бол Native mode-оор үүсгэ (байвал тэр чигээр нь). Өгөгдлийн сангийн нэр `(default)`.

## 2. «Migration»: Firestore дүрэм

SQL migration **байхгүй**. `supabase/` хавтсыг бүү ажиллуул, ашиглагдахгүй болсон. Хийх зүйл нь зөвхөн дүрэм:

1. Одоогийн дүрмийг консолоос хуулж нөөцөл.
2. Түүн дотор `firebase/firestore.rules`-ийн `userLimit`-ээс `before`, `oneMore`, `together` хүртэлх function-ууд, `voice_usage`, `voice_totals` хоёр `match`-ийг нэм. `app_releases`-ийн дүрэм аль хэдийн байвал давхардуулахгүй.
3. `match /{document=**}` гэсэн бүхнийг нээсэн дүрэм байвал зогсоод хэл: тэр нь хязгаарыг хүчингүй болгоно.
4. Publish. Collection-ыг гараар үүсгэх шаардлагагүй.

## 3. Web API key-г хязгаарлах

Энэ key апп дотор ил байх тул заавал хийнэ. Google Cloud Console → APIs & Services → Credentials → Firebase-ийн Browser/Web key → API restrictions → **Restrict key**: `Identity Toolkit API`, `Token Service API`. Сайт энэ key-ээр өөр API (жишээ нь Firestore) дуудаж байвал түүнийг мөн үлдээ. `Generative Language API` (Gemini) жагсаалтад **байж болохгүй**. Application restrictions: None (Android, iPhone хоёулаа хэрэглэнэ).

## 4. Vercel: шинэ, тусдаа төсөл

1. New Project → `ZEVQORA/Zev-Voice` → Production branch `main`.
2. Нэр `zev-voice-api` (өөр домэйн өгвөл зүгээр, яг ямар болсныг тэмдэглэ).
3. **Root Directory хоосон.** `site` биш. Framework: FastAPI. Build, install, output тохиргоог бүү өөрчил; `vercel.json`, `index.py` бэлэн.
4. Hobby багц байгууллагын хувийн repo-г холбохгүй бол `main`-ийг clone хийгээд repo-гийн үндсээс `vercel link` (шинэ төсөл), `vercel --prod`.
5. Environment Variables, зөвхөн Production:

```
ZEV_AUTH_MODE=firebase
ZEV_QUOTA_MODE=firebase
ZEV_FIREBASE_PROJECT_ID=<төслийн ID>
ZEV_ENV=development
ZEV_GEMINI_TIER=free
```

6. `ZEV_GEMINI_API_KEY` (Sensitive)-г **чи бүү бөглө, бүү асуу**. Nero өөрөө Vercel дээр оруулна. Түүнд Settings → Environment Variables хуудасны холбоосыг өг.
7. Key орсны дараа Redeploy.
8. Deployment Protection нь production хаягийг хаахгүй байх ёстой: утас нэвтрэх хуудас нээж чадахгүй. Хамгаалалт нь API дотор байгаа.

## 5. Шалгах

```bash
curl https://<api-хаяг>/readyz
```

`"status":"ready"` ба `"auth":"firebase"`.

```bash
curl -i -X POST https://<api-хаяг>/v1/text -H 'content-type: application/json' -d '{"text":"сайн уу","task":"natural"}'
```

JSON-той **401**. 200 гарвал deployment-ийг шууд зогсоогоод хэл. 500 гарвал Vercel-ийн Runtime Logs-ийн алдааг яг хуулж өг.

## 6. Сайтын татах товч (Хүслэн зөвшөөрвөл, APK бэлэн болсны дараа)

Сайтын төсөлд `ZEV_FIREBASE_PROJECT_ID`, `ZEV_DOWNLOAD_HOSTS`. Firestore `app_releases/android` баримт: `state`, `version`, `url`, `published_at`. Дэлгэрэнгүй `site/README.md`. Файл байхгүй бол баримт бүү үүсгэ.

## 7. Nero-д буцааж өгөх

1. API-ийн production хаяг
2. Firebase төслийн ID
3. Firebase Web API key (`AIza…`, хязгаарласны дараа)
4. 5-р хэсгийн хоёр хариу
5. Хийгээгүй, алгассан, эргэлзсэн зүйлс
