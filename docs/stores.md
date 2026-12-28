# App Store, Google Play (2026-12-28)

Дэлгүүрийн хувилбарын код, зураг, тайлбар, маягтын хариулт бэлэн. **Нэг ч удаа илгээж үзээгүй**, жинхэнэ утсан дээр дэлгүүрийн хувилбарыг туршаагүй.

## Дэлгүүрийн хувилбар юугаараа өөр вэ

`Channel.java`, `Channel.swift` шийднэ. Android: `-PzevStore`, iPhone: `STORE` нөхцөл.

| | Сайтын хувилбар | Дэлгүүрийн хувилбар |
|---|---|---|
| Өөрөө шинэчлэх | Тийм | Үгүй, кодгүй, эрхгүй |
| Үнэ, «Багц», төлбөр | Тийм | Үгүй |
| Нас | 13+ | 18+ |
| Гарын загварын нэр | iPhone шиг, Samsung шиг | Сонгодог, Тоон мөртэй: өөр компанийн нэргүй |
| Нууцлал, нөхцөл | `/privacy`, `/terms` | `/legal/privacy`, `/legal/terms`: цэсгүй, үнэ рүү хүрэх замгүй |
| Гараас ярих (iPhone) | Гар дээрээ шууд. Нэвтрэх, зөвшөөрөл дутуу бол «Апп нээх» товч | Гар дээрээ шууд. Дутуу зүйлийг үгээр хэлнэ, өөр апп нээхгүй (4.4.1). Ард ажиллах горимгүй (2.5.4) |
| Хувилбарын дугаар (iPhone) | 0.25 | 1.0-оос эхэлнэ: 2.2 туршилтын хувилбар хориглодог |
| Google-ээр нэвтрэх (iPhone) | Асаавал | Үгүй: Sign in with Apple хамт байх ёстой (4.8) |

Build: Android `ZEV_KEYSTORE=… ZEV_KEYSTORE_PASSWORD_FILE=… gradle -p android :app:bundleRelease -PzevStore -PzevApiBaseUrl=…` (хоёр хувьсагчгүй бол гарын үсэггүй гарна, Play авахгүй). iPhone: [testflight.md](testflight.md).

## Шаардлага ба бид

| Шаардлага | Байдал |
|---|---|
| Target API 36, AAB ([Google](https://support.google.com/googleplay/android-developer/answer/11926878)) | Бэлэн |
| Гар өөрөө апп суулгах эрхгүй ([Google](https://support.google.com/googleplay/android-developer/answer/12085295)) | Бэлэн, `check_source.py` шалгана |
| Микрофон асуухаас өмнө юунд хэрэглэхийг хэлэх ([Google](https://support.google.com/googleplay/android-developer/answer/10144311)) | Бэлэн |
| Гуравдагч хиймэл оюун руу юу явахыг нэрлэж, зөвшөөрөл авах (Apple 5.1.2) | Бэлэн: Google Gemini, Anthropic Claude. «Нууцлал»-аас буцаана |
| Буруу хариуг апп дотроос мэдэгдэх ([Google](https://support.google.com/googleplay/android-developer/answer/13985936)) | Бэлэн, өгөгдлийн сангийн дүрэм нийтлэгдсэн |
| Бүртгэлээ апп, вэбээс устгах ([Google](https://support.google.com/googleplay/android-developer/answer/13327111), Apple 5.1.1) | Бэлэн: «Бүртгэл», `/account`. Нэвтрэхгүйгээр уншигдах заавар: `/legal/delete` |
| Гар интернэт, Full Access-гүй бичих, дараагийн гар руу шилжүүлэх (Apple 4.4.1) | Бэлэн |
| Xcode 26 / iOS 26 SDK ([Apple](https://developer.apple.com/news/upcoming-requirements/)) | `ios.yml` түүгээр угсарна |
| Дэлгүүрээр зарах | **Байхгүй.** Сайтаар 2026-12-29-нөөс зарна. Apple 3.1.3(b)-ийн дагуу StoreKit, Google-д Play Billing 8+ бичнэ |

## Татгалзаж болох шалтгаанууд

1. **Гарын микрофон.** Apple гарын процесст микрофон өгдөггүй, гар доторх веб харагч (`WebMic`) өөрийн процесст бичнэ. Зөвхөн нээлттэй API. App Store-д байгаа апп ингэж байна: [Raycast](https://www.raycast.com/changelog/ios) 1.5.5 (2026-11-19), [Hex](https://apps.apple.com/us/app/hex-voice-dictation-keyboard/id6836837368) (iOS 26-аас дээш). [Wispr Flow](https://docs.wisprflow.ai/articles/6269634092-adapting-to-ios-26-4) мөн апп нээхгүй бичдэг, яаж гэдгээ хэлээгүй. Apple үүнийг зөвшөөрсөн, хориглосон албан бичвэр олоогүй, [KeyboardKit](https://keyboardkit.com/blog/2026/11/20/raycast-has-solved-keyboard-dictation-without-main-app-round-trip) хожим хаагдаж магадгүй гэж анхааруулсан. Татгалзвал: 4e8f185 дэх «Ярихыг асаах» арга бэлэн.
2. **Багц** (3.1.1, 3.1.3(b)). Дэлгүүрийн хувилбар юу ч зардаггүй, үнэ, холбоос харуулахгүй. Сайт дээр 1.0-ээс өмнө зарж эхэлсэн тул Apple эхний удаад ч StoreKit шаардаж магадгүй. Тэгвэл StoreKit нэмж дахин илгээнэ, эсвэл `QPAY_LIVE`, `SELLING`-ийг түр унтраана. Үүнийг шалгагчаас нуухгүй.
3. **Монгол хэл.** Шалгагч уншиж чадахгүй: доорх тайлбарт товч бүрийн орчуулга бий. Дэлгэцийн бичлэг хавсаргавал илүү найдвартай.
4. **Gemini-ийн үнэгүй багц.** Google үнэгүй багцад ирсэн дуу, бичвэрийг ашиглаж болно, хувийн мэдээлэл явуулахыг хориглодог ([нөхцөл](https://ai.google.dev/gemini-api/terms)). Төлбөртэй багцад шилжээгүй бол бүү илгээ. Шилжсэний дараа аппын «Google … ашиглаж болно» өгүүлбэрийг хасаж, дэлгүүрийн файлыг **дахин угсарна**. Түүнээс өмнөх `.aab` зөвхөн Internal testing-д.
5. **Нас.** [Gemini API-ийн нөхцөл](https://ai.google.dev/gemini-api/terms) 18 хүрээгүй хүмүүст зориулсан аппад хориглодог. Дансны эзэн том хүн байсан ч хамаарна.

## Хуудасны текст

**Нэр (30 хүртэл):** `Zev Voice: Mongolian Keyboard`

**Дэд гарчиг, Apple (30 хүртэл):** mn `Монголоор ярь, бичвэр болно` · en `Speak or type in Mongolian`

**Богино тайлбар, Google (80 хүртэл):** mn `Монголоор ярь, бичвэр болно. Латинаар бичсэнийг кирилл болгодог гар.` · en `Speak Mongolian and get text. Latin typing becomes Cyrillic.`

**Түлхүүр үг, Apple (100 хүртэл):** `mongolian,keyboard,voice,typing,dictation,speech to text,cyrillic,монгол,гар,дуугаар,бичих,кирилл`

**Бүтэн тайлбар, mn:**

```text
Zev Voice бол монгол хэлэнд зориулсан гар. Цэнхэр товч дараад ярихад бичвэр чинь талбарт орно.

• Ярьж бичнэ: монгол, англи хольсон ч болно
• «sainuu» гэж латинаар бичээд кириллээр нь сонгоно
• Бичсэнээ цэгцэлж, англи, монгол руу орчуулна
• Зэвээс асуугаад хариуг нь шалгаж байж оруулна
• Товчны хэлбэр, өнгө, зургаа өөрөө сонгоно

Монгол, англи шивэлт интернэтгүй ажиллана. Ярих, орчуулах, Зэвээс асуухад интернэт, бүртгэл хэрэгтэй. Ярих хугацаа сарын хязгаартай.

Zev чиний өмнөөс юу ч илгээдэггүй. Ярьсан, бичсэн зүйлийг чинь хадгалахгүй. Дуу, асуултыг Google Gemini, Anthropic Claude боловсруулна: эхлээд чамаас зөвшөөрөл асууна. Хиймэл оюуны хариу буруу байж болно, туг дээр дараад мэдэгдээрэй.

18 ба түүнээс дээш насныханд.
```

**Бүтэн тайлбар, en:**

```text
Zev Voice is a keyboard made for Mongolian. Tap the blue button, speak, and your words appear in the text field.

• Dictate in Mongolian, even mixed with English
• Type "sainuu" in Latin letters and pick the Cyrillic word
• Tidy what you wrote or translate it between Mongolian and English
• Ask Zev a question and check the answer before you insert it
• Choose the shape, colours and picture of your keys

Mongolian and English typing works offline. Dictation, translation and questions need the internet and an account. Dictation has a monthly limit.

Zev never sends a message for you, and we do not keep what you say or type. Speech and questions are processed by Google Gemini and Anthropic Claude, and the app asks for your permission first. AI answers can be wrong: tap the flag to report one.

For people aged 18 and over.
```

**Зураг, `docs/store/`:** `icon-512.png`, `feature-1024x500.png`, `phone-1…4.png` (Google), `iphone-1…5.jpg` (App Store, 6.9 инч, 1320×2868). Дахин гаргах: `node tools/store/pictures.js <хавтас>`, хавтас нь `ios.yml`-ийн `iphone` файл доторх `shots`. Google дүрсийг 32 битийн PNG (alpha-тай) гэж хүсдэг.

**Холбоос:** нууцлал `https://zev-voice.xyz/legal/privacy` · нөхцөл `/legal/terms` · бүртгэл устгах `/legal/delete` · тусламж `/`

## Маягтын хариулт

**Data safety (Google), App Privacy (Apple).** Зар, хянах зорилго: үгүй. Дамжуулалт шифрлэгдсэн: тийм. Устгуулах боломж: тийм.

| Өгөгдөл | Цуглуулах уу | Яагаад |
|---|---|---|
| Имэйл, хэрэглэгчийн ID | Тийм | Бүртгэл |
| Нэр | Тийм, Google-ээр нэвтэрсэн үед (Android) | Бүртгэл |
| Дуу | Тийм, бүртгэлтэй холбоотой, хадгалахгүй | Яриаг бичвэр болгох. Үйлчилгээ үзүүлэгч: Google |
| Бичвэр | Тийм. Хадгалах нь зөвхөн хүн өөрөө асаасан «Миний үгс», өөрөө мэдэгдсэн хариу | Орчуулах, асуултад хариулах. Google, Anthropic |
| Зураг | Тийм, бүртгэлтэй холбоотой, хадгалахгүй, зөвхөн сонгосон нь | Зургаас асуух |
| Хэрэглээний тоо, төхөөрөмжийн төрөл, аппын хувилбар | Тийм | Сарын хязгаар, алдаа олох, статистик (Analytics) |
| Байршил, контакт, төхөөрөмжийн ID | Үгүй | |

«Хадгалахгүй» гэсэн хариулт **Gemini-ийн төлбөртэй багцад шилжсэний дараа** л бүрэн үнэн: үнэгүй багцад Google өөрөө хадгалж, уншиж болно. Шилжихээс өмнө бүү илгээ.

- **Ангилал:** Tools (Google), Utilities (Apple).
- **Нас:** Target audience 18+. Apple-ийн асуулгад хиймэл оюуны чат байгаа гэж хариулаад 18+ сонгоно.
- **Микрофоны эрх:** «The user taps the voice button to dictate text. Nothing is recorded before the tap.»
- **Зар:** байхгүй. **Засгийн газар, санхүү, эрүүл мэнд:** үгүй.
- **EU trader status (Apple):** компани сайтаараа зарж байгаа тул Trader гэж хариулна, эсвэл ЕХ-ны орнуудыг жагсаалтаас хасна.

## Шалгагчид өгөх тайлбар

Өмнө нь туршилтын бүртгэл нээж, имэйлийг нь баталгаажуулаад `/admin`-аас Pro олгоно: хязгаарт тулахгүй. Дэлгүүрийн хувилбарт багцын нэр хаана ч харагдахгүй. Нэр, нууц үгийг зөвхөн дэлгүүрийн маягтад бичнэ.

```text
Zev Voice is a Mongolian keyboard with dictation.

1. Open the app and follow the steps: turn on the keyboard, allow Full Access (iPhone), choose Zev Voice.
2. Typing works without an account, without Full Access and offline. Try "sainuu" on the EN layout and pick the Cyrillic word.
3. Sign in with the demo account below (Нэвтрэх = Sign in). The app asks for your permission before anything is sent (Зөвшөөрөх = Allow).
   Then allow the microphone.
   Go to Notes, choose Zev Voice, tap the blue button, speak, tap it again. The text goes into the field. The app is not opened.
4. Tap the small face on the keyboard to ask Zev a question. The answer goes into the field only when you tap "Оруулах" (Insert). The flag reports a wrong answer.

Full Access is used only to send speech and questions to our server after the user taps a button. The app names Google Gemini and Anthropic Claude and asks for permission before anything is sent; it can be withdrawn under Settings → Privacy (Тохиргоо → Нууцлал).
Microphone: it opens only when the user taps the blue button on the keyboard and closes when they tap it again, tap ✕, hide the keyboard, or after 5 minutes. iOS shows its orange dot, the keyboard shows a wave and a clock. The app has no background mode. The keyboard uses public API only: WKWebView with getUserMedia and requestMediaCapturePermissionFor, with the microphone permission the user gave to the app.
The keyboard opens no other app (4.4.1). Without Full Access, network or an account everything about typing works.
Delete account: Тохиргоо (Settings) → your email → "Бүртгэлээ устгах" (Delete account).
The app's language is Mongolian.
The app sells nothing and shows no prices or links to buy. Paid plans (more dictation time) are sold on our website; a person who has one signs in here with the same account.
```

## Хүний хийх алхам

### «Асуу Цэг Апп ХХК»-аар данс нээх

Компанийн данс нээвэл Google-ийн «12 хүн, 14 хоног» тест [шаардахгүй](https://support.google.com/googleplay/android-developer/answer/14151465): тэр нь хувь хүний шинэ дансанд хамаарна. Дэлгүүрт худалдагчаар компанийн албан ёсны нэр харагдана.

1. **D-U-N-S дугаар** (үнэгүй). [Apple-ийн хуудсаар](https://developer.apple.com/support/D-U-N-S/) эхлээд хайна, байхгүй бол хүснэ: 5 хүртэл ажлын өдөр, Apple-д бүртгэгдэхэд дахиад 2 хүртэл. Google 30 хүртэл хоног болж магадгүй гэдэг. Нэр, хаягийг улсын бүртгэлийн гэрчилгээтэй үсэг бүрээр нь адил бичнэ. Хоёр дэлгүүрт нэг дугаар хангалттай. Хоёр долоо хоногт дугаар ирэхгүй бол [D&B-ийн Apple-ийн хэсэгт](https://support.dnb.com/?CUST=APPLEDEV) хүсэлт нээнэ. Apple компанид өөр зам өгдөггүй.
2. **Apple Developer Program**, Organization, $99/жил ([шаардлага](https://developer.apple.com/support/enrollment/)): компанийг төлөөлөх эрхтэй, насанд хүрсэн хүн; `@asuu.app` имэйлтэй Apple Account; ажилладаг, нээлттэй https://asuu.app. Apple нотариатын баримт нэмж нэхэж магадгүй. Монголоос бүртгүүлж болохыг албан хуудаснаас баталж чадаагүй.
3. **Google Play Console**, Organization, $25 нэг удаа ([юу асуух вэ](https://support.google.com/googleplay/android-developer/answer/13628312)): D-U-N-S, компанийн нэр, хаяг, утас, сайт, холбоо барих хүн. **Нийтэд харагдана:** нэр, D-U-N-S, хаяг, имэйл, утас. **D-U-N-S авч чадахгүй бол** бүртгэл нээхээсээ ӨМНӨ Google-д [энэ маягтаар](https://support.google.com/googleplay/android-developer/contact/kyd) өөрөөр баталгаажуулахыг хүснэ: D&B ажилладаггүй улсад Google үүнийг албан ёсоор зөвшөөрдөг ([эх сурвалж](https://support.google.com/googleplay/android-developer/answer/13628312)). Дутуу бөглөсөн маягтыг автоматаар буцаана.
4. Данс нээгдсэний дараа `/legal/*` дээр хэн нийтэлж байгааг («Асуу Цэг Апп ХХК», ZEVQORA-гийн бүтээгдэхүүн) нэмж бичнэ. ZEVQORA ба компани хоёрын хооронд апп хэнийх, орлого хэнийх болохыг бичгээр тохирно: хуульч үзнэ.
5. Apple-ийн түлхүүрүүдийг GitHub-ийн secret-д хийнэ: [testflight.md](testflight.md). Android-ийн гарын үсэг бэлэн.

- **App signing (Google):** одоогийн түлхүүрээ оруулна. Эс бөгөөс сайтаас татсан хүмүүсийн апп Play-ээс шинэчлэгдэхгүй.
- **Gemini-ийн төлбөртэй багц**, дараа нь аппын «Google … ашиглаж болно» өгүүлбэрийг засна.
- Жинхэнэ iPhone, Android дээр тест.
