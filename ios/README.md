# Zev Voice iOS

Гар болон үндсэн апп. [xtool](https://github.com/xtool-org/xtool)-оор MacBook-гүйгээр build хийнэ. iOS 17+. Үнэгүй турших хамгийн хялбар зам: [docs/iphone-free.md](../docs/iphone-free.md). TestFlight: [docs/testflight.md](../docs/testflight.md).

## iPhone дээр суулгах (Windows)

1. WSL-д Ubuntu суулга. [xtool-ийн зааврын](https://xtool.sh/documentation/xtooldocs/installation-linux) дагуу Swift 6.4, `usbmuxd`, xtool-ийг суулгаад iPhone-оо USB-ээр WSL-д холбо.
2. [Xcode 27.1-ийн .xip](https://developer.apple.com/download/all/?q=Xcode) файлыг тат. Нээх шаардлагагүй.
3. Apple ID, `.xip`-ээ зааж өг. xtool Apple-ийн хувийн API ашигладаг тул тусдаа Apple ID дээр хийвэл дээр:

```bash
xtool setup
```

4. Дуу ажиллуулах бол `scripts/web_key.py`-г ажиллуул ([deploy.md](../docs/deploy.md) §3), тэр `ios/Support/App-Info.plist`-ийг бөглөнө. Хоосон үед шивэлт бүрэн ажиллана.
5. Утсаа түгжээгүй байлгаад:

```bash
cd ios && xtool dev
```

6. iPhone: Settings → General → Keyboard → Keyboards → Add New Keyboard → Zev Voice.

Алдаа гарвал бүтэн текстийг нь хадгалж Claude-д өг. Үнэгүй Apple ID-ээр суулгасан апп 7 хоног ажиллана. App Store, TestFlight-д төлбөртэй Apple Developer Program хэрэгтэй.

## Юу шалгасан, юу шалгаагүй

| | |
|---|---|
| Шивэлт, хувиргалт, стиль, API клиент (`ZevCore`) | Linux дээр `swift test` 8/8. Android-ийн Java кодтой 247 мөр дээр яг ижил үр дүн |
| Апп, гар | Apple-ийн SDK-аар GitHub-ийн Mac дээр build хийгдсэн. Апп симулятор дээр нээгдэж, эхний дэлгэц өдөр, шөнийн горимд зөв гарсан (2026-12-22) |
| Нэвтрэлт | Google-ийн Firebase Auth emulator дээр. Жинхэнэ төсөл дээр шалгаагүй |
| **iPhone дээр: гар, микрофон, гараас ярих, TestFlight** | **Шалгаагүй** |

## Яриа хэрхэн орох

Apple гар дотор микрофон ашиглуулдаггүй ([баримт](https://developer.apple.com/documentation/uikit/configuring-open-access-for-a-custom-keyboard)). Тиймээс апп нь микрофоноо барьж, гар нь түүнийг удирдана (`ZevCore/VoiceLink.swift`):

1. Гар дээрх цэнхэр товчийг анх дарахад апп нээгдэж, шууд сонсож эхэлнэ. Дэлгэцийн доод ирмэгийг гүйлгэж чатдаа буцна.
2. Гарын дээд мөрөнд долгион гүйнэ. ✓ дарахад бичвэр курсор дээр шууд орно, «Устгах» дарахад яг тэр бичвэр буцаж арилна. ✕ дарахад болино. Илгээх товчийг өөрөө дарна.
3. Дараагийн удаа апп нээгдэхгүй, гар дээрээ л дарж ярина. 5 минут ашиглахгүй, эсвэл утас дуугарвал микрофон унтарна.

Үүнд **Allow Full Access** хэрэгтэй: үүнгүйгээр гар аппад юу ч хэлж чадахгүй, хуучин аргаар («Оруулах») ажиллана. Гар өөрөө сүлжээ ашигладаггүй. Хоёрын хооронд дуу, бичвэр файлаар дамжихгүй. Өөр апп `zevvoice://` нээсэн ч микрофон асахгүй.

App Store: гар үндсэн аппаа нээхийг [дүрэм 4.4.1](https://developer.apple.com/app-store/review/guidelines/) хязгаарладаг. Ижил төстэй апп дэлгүүрт байгаа ч Apple зөвшөөрөх эсэх нь баталгаагүй.

## Эхний build дээр шалгах

1. Гараас апп нээгдэх эсэх. Apple-ийн баримтад тодорхой бичээгүй. Нээгдэхгүй бол апп-аа гараар нээнэ, бусад урсгал хэвээр.
2. App Group: xtool нэр рүү `XTL-…` угтвар нэмдэг. `Shared.group` үүнийг тооцсон ч шалгаагүй.
3. Гарын санах ойн хэрэглээ, анх нээгдэх хугацаа.

## Тест

```bash
cd ios && swift test
```
