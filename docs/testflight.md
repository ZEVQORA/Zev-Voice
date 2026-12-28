# TestFlight

MacBook хэрэггүй: GitHub-ийн Mac дээр build, гарын үсэг, илгээлт хийгдэнэ (`.github/workflows/ios.yml`). **Компаниар данс нээх алхам: [stores.md](stores.md).** **Төлбөртэй [Apple Developer Program](https://developer.apple.com/programs/) ($99/жил) заавал хэрэгтэй.** Энэ илгээлтийг бодитоор туршаагүй.

## Нэг удаа хийх

1. [developer.apple.com/account](https://developer.apple.com/account) → Identifiers:
   - App Group `group.com.zevqora.zevvoice`
   - App ID `com.zevqora.zevvoice` ба `com.zevqora.zevvoice.ZevKeyboard`, хоёуланд нь App Groups-ийг асаагаад дээрх бүлгийг сонгоно.
2. [App Store Connect](https://appstoreconnect.apple.com) → Apps → **+** → New App: iOS, нэр `Zev Voice`, bundle ID `com.zevqora.zevvoice`.
3. App Store Connect → Users and Access → Integrations → App Store Connect API → Team key, эрх **Admin**. `.p8` файлыг нэг л удаа татна.
4. GitHub → repo → Settings → Secrets and variables → Actions. Утгыг чат, Git-д бичихгүй:

| Secret | Утга |
|---|---|
| `APPLE_TEAM_ID` | Membership дээрх 10 тэмдэгт |
| `ASC_KEY_ID`, `ASC_ISSUER_ID` | API key-ийн хуудсанд байна |
| `ASC_KEY_P8` | `.p8` файлын бүх текст |

## Илгээх бүрд

1. `ios/Support/App-Info.plist`-д API хаяг, Firebase Web API key бөглөгдсөн байх. Хоосон бол шивэлт ажиллаж, дуу ажиллахгүй.
2. GitHub → Actions → **iOS** → Run workflow → `main`, «Send to TestFlight»-ийг сонгоод хувилбарын дугаараа бичнэ (анх 1.0, дараа нь өмнөхөөсөө их).
3. Apple боловсруулсны дараа App Store Connect → TestFlight → Internal Testing-д багийн хүмүүсээ нэмнэ. Дотоод тестэд Apple-ийн хяналт хэрэггүй, гадны тестэд хэрэгтэй.

GitHub-ийн үнэгүй багцад Mac-ийн 1 минут 10 минутаар тоологдоно. Тиймээс build зөвхөн iPhone-ий код өөрчлөгдөхөд ажиллана.
