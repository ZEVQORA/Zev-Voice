import type { Lang } from "./dict";

/**
 * How to use Zev Voice. One subject, one page, at most four steps, and a step is one sentence. The facts are those of
 * desktop/README.md, android/README.md and lib/guide.ts: change them together. `keys` are shown as key caps.
 */
export const TOPICS = ["start", "speak", "switch", "main", "offline", "file", "look", "size", "emoji", "sum", "slide", "saved", "zev", "select", "fix", "reply", "scam", "about", "words", "latin", "plan", "help"] as const;
export type Topic = (typeof TOPICS)[number];
export type Step = string | { text: string; keys: string[] };
export type Doc = { name: string; short: string; steps: Step[] | { phone: Step[]; computer: Step[] }; try?: [string, string]; more?: [string, string] };
type Docs = { title: string; lead: string; back: string; next: string; faq: string; on: { phone: string; computer: string }; topics: Record<Topic, Doc> };

export const DOCS: Record<Lang, Docs> = {
  mn: {
    title: "Заавар", lead: "Юу хийхээ сонгоорой.", back: "Заавар", next: "Дараагийнх", faq: "Асуулт, хариулт", on: { phone: "Утас", computer: "Компьютер" },
    topics: {
      start: { name: "Эхлэх", short: "Татаад яриад эхэлнэ", steps: {
        phone: ["Аппаа татаж суулгана.", "Бүртгүүлээд имэйлээ баталгаажуулна.", "Апп гараа асаахыг алхам алхмаар харуулна.", "Wi-Fi дээр монгол хэл өөрөө татагдана. Тэгвэл илүү зөв танина."],
        computer: ["Аппаа татаж суулгана.", "Бүртгүүлээд имэйлээ баталгаажуулна.", "«Зөвшөөрөх» дарна.", "Бичих газраа дараад ярина."] }, more: ["Татах", "/download"] },
      speak: { name: "Ярьж бичих", short: "Хэлснийг тань бичнэ", steps: {
        phone: ["Бичих газраа дарж Zev гараа нээнэ.", "Цэнхэр товчийг дараад ярина.", "Дахин дарахад бичвэр орно."],
        computer: [{ text: "Бичих газраа дараад энэ товчлолыг дарж ярина.", keys: ["Ctrl", "Alt", "Z"] }, "Дахин дарахад бичвэр орно."] },
        try: ["Маргааш гурван цагт уулзъя, асуултын тэмдэг", "Маргааш 3 цагт уулзъя?"] },
      switch: { name: "iPhone дээр гар солих", short: "Zev рүү, буцаад өөр гар руу", steps: ["Бичих талбар дээр дарж гараа гаргана.", "Гарын доод буланд байх 🌐 дээр удаан дарна.", "Жагсаалтаас «Zev Voice»-ыг сонгоно.", "Өөр гар руу буцахдаа мөн адил 🌐 дээр удаан дараад сонгоно."] },
      main: { name: "Бүх аппд Zev гаргах", short: "Үндсэн гар болгох", steps: ["Android дээр апп нээгээд «Гар сонгох» → «Zev Voice» дарна, тэгээд бүх аппд гарна.", "iPhone дээр Settings → General → Keyboard → Keyboards нээнэ.", "«Edit» дараад «Zev Voice»-ыг хамгийн дээр чирж, «Done» дарна.", "Өөр гар гарвал 🌐 эсвэл ⌨ дээр удаан дараад «Zev Voice»-ыг сонгоно."] },
      offline: { name: "Интернэтгүй ярих", short: "Хэлээ нэг удаа татна", steps: {
        phone: ["Апп дотор «Гар» → «Яриа таних горим» нээнэ.", "«Монгол»-ын хажууд «Татах» дарна, 39 MB.", "Интернэттэй үед илүү зөв бичнэ, тасрахад утас өөрөө таньж бичнэ.", "iPhone дээр интернэтгүй ярихад Zev Voice апп нээлттэй байх ёстой."],
        computer: ["Апп дотор «Гар» → «Яриа таних горим» нээнэ.", "«Монгол»-ын хажууд «Татах» дарна, 39 MB.", "Интернэттэй үед илүү зөв бичнэ, тасрахад компьютер өөрөө таньж бичнэ.", "Англи үг олон хольдог бол онлайн нь илүү зөв бичнэ."] } },
      file: { name: "Бичлэгийг бичвэр болгох", short: "Дуут мессеж, бичлэгийн файл", steps: {
        phone: ["Апп дотор «Гар» → «Бичлэгийг бичвэр болгох» нээнэ.", "Бичлэгээ сонгоно.", "Дуусахад «Хуулах» дарна.", "Урт бол «Гол санааг нь харах» дарна."],
        computer: ["Апп дотор «Гар» хэсэг нээнэ.", "Бичлэгээ чирж оруулна эсвэл сонгоно.", "Дуусахад «Хуулах» дарна.", "Урт бол «Гол санааг нь харах» дарна."] } },
      look: { name: "Гараа тохируулах", short: "Танил загвар, фонт", steps: ["Апп дотор «Гар» → «Загвар» нээнэ.", "Zev, iPhone, Samsung шиг загвараас сонгоно.", "Үсгийн фонтоо сонгоно.", "Өнгө эсвэл өөрийн зургаа ард нь тавина."] },
      size: { name: "Гарын өндөр, байрлал", short: "Гартаа таарсан хэмжээ", steps: ["Апп дотор «Гар» → «Товч ба байрлал» нээнэ.", "«Өндөр»-өөс намхан, энгийн, өндөр гурваас сонгоно.", "Android дээр «Хөвдөг гар» асаавал гараа чирж хаана ч тавина."] },
      emoji: { name: "Эможи хайх", short: "Үгээр нь, хурдан", steps: ["Гар дээрх эможи товчийг дарна.", "Дээд талын «Эможи хайх»-ыг дарна.", "Монгол, англи, латинаар үгээ бичээд эможигоо сонгоно."],
        try: ["зүрх", "❤️ 💔 💘 💝 💖"] },
      sum: { name: "Гар дээрээ бодох", short: "Утсан дээр, интернэтгүй", steps: ["Тооцоогоо бичээд төгсгөлд нь «=» тавина.", "Хариу нь товчнуудын дээр гарна.", "Дарахад «=»-ийн ард орно."], try: ["3*4500=", "13500"] },
      slide: { name: "Гулсуулж бичих", short: "Утсан дээр, хуруугаа авалгүй", steps: ["Үгийн эхний үсгийг дарна.", "Хуруугаа авалгүй дараагийн үсгүүд дээр гулсуулна.", "Авахад үг, зай хамт орно.", "Өөр үг гарвал дээрх саналаас сонгоно."] },
      saved: { name: "Нууц үг бөглөх", short: "Google-д хадгалснаа нэг товшоод", steps: ["Android 11 болон түүнээс дээш утсанд ажиллана.", "Нэвтрэх талбар дээр дарахад хадгалсан нэр, нууц үг гар дээр гарна.", "Товшиход Android өөрөө бөглөнө, Zev нууц үгийг харахгүй.", "Гарахгүй бол утасныхаа тохиргооны «Нууц үг, бүртгэл» дээр Google-г сонгоно."] },
      zev: { name: "Зэвээс асуух", short: "Бичүүлэх, асуух", steps: {
        phone: ["Ярихдаа «Зэв ээ» гэж эхэлнэ.", "Эсвэл гар дээрх Temuge-г дараад бичнэ.", "Хариу таалагдвал «Оруулах» дарна."],
        computer: ["Ярихдаа «Зэв ээ» гэж эхэлнэ.", { text: "Эсвэл бичиж асууна.", keys: ["Ctrl", "Alt", "A"] }, "Хариу таалагдвал «Оруулах» дарна."] },
        try: ["Зэв ээ, баярын мэндчилгээ бич", "Танд болон гэр бүлд тань баярын мэнд хүргэе!"] },
      select: { name: "Сонгоод тайлбарлуулах", short: "Ойлгоогүй зүйлээ шууд", steps: {
        phone: ["Android дээр аль ч апп дотор текст дээрээ удаан дарж сонгоно.", "Гарсан цэснээс «Зэвээс асуух» дарна, харагдахгүй бол «⋮» дотор бий.", "«Тайлбарлах», «Орчуулах», «Асуух»-аас сонгоно.", "iPhone дээр текстээ хуулаад «Зэв ээ, хуулсныг тайлбарла» гэж хэлнэ."],
        computer: ["Windows, Linux дээр аль ч апп дотор текстээ хулганаар сонгоно.", "Дэргэд нь гарсан Temuge дээр очно.", "«Тайлбарлах», «Орчуулах», «Асуух»-аас сонгоно."] }, try: ["Photosynthesis", "Ургамал нарны гэрлээр хоол хийдэг үйл явц."] },
      fix: { name: "Засах, орчуулах", short: "Бичсэнээ нэг товчоор", steps: {
        phone: ["Бичээд түр хүлээхэд гар дээр Temuge гарна.", "Дараад «Алдаа засах», «Эелдэг болгох», «Орчуулах»-аас сонгоно.", "Таалагдахгүй бол «Буцаах» дарна."],
        computer: [{ text: "Бичвэртэй талбар дээрээ энэ товчлолыг дарна.", keys: ["Ctrl", "Alt", "A"] }, "«Алдаа засах», «Эелдэг болгох», «Орчуулах»-аас сонгоно."] },
        try: ["маргааш ирж чадахгүй нь бна", "Маргааш ирж чадахгүй нь байна."] },
      reply: { name: "Хариу бичүүлэх", short: "Ирсэн мессежид", steps: {
        phone: ["Мессежээ хуулна.", "Гар дээр гарсан «Хариулах»-ыг дарна.", "Гурван хариунаас нэгийг сонгоно."],
        computer: [{ text: "Мессежээ хуулаад энэ товчлолыг дарна.", keys: ["Ctrl", "Alt", "V"] }, "Гурван хариунаас нэгийг сонгоно."] },
        try: ["Маргааш кино үзэх үү?", "Тэгье"] },
      scam: { name: "Залилан шалгах", short: "Сэжигтэй мессежийг шалгах", steps: {
        phone: ["Мессежээ хуулна.", "Гар дээр «Залилан шалгах» дарна, iPhone дээр «Хуулсан» дотор бий.", "Хариуг уншаад, эргэлзвэл тэр хүн рүүгээ өөрөө залгана."],
        computer: [{ text: "Мессежээ сонгоод энэ товчлолыг дарна.", keys: ["Ctrl", "Alt", "A"] }, "Мөнгө, линк, кодтой бол «Залилан шалгах» гарна, дарна.", "Эргэлзвэл тэр хүн рүүгээ өөрөө залгана."] },
        try: ["Анаа яаралтай 350000 төгрөг явуулаач, шинэ данс", "Залилан байж магадгүй. Өөрөө залгаад асуу."] },
      about: { name: "Миний тухай", short: "Zev чамайг таньж бичнэ", steps: ["Апп дотор «Хэв маяг» → «Миний тухай» нээнэ.", "ChatGPT, Gemini, Claude-аас сонгоход асуулт хуулагдана, тэнд буулгаад илгээнэ.", "Хариуг нь хуулж ирээд «Хариуг буулгах» дарна.", "Уншаад «Хадгалах» дарна."], try: ["Зэв ээ, багшдаа өнөөдөр ирж чадахгүй гэж бич", "Сайн байна уу, багш аа. Өнөөдөр хичээлдээ ирж чадахгүй нь ээ."], more: ["Claude-гаа холбох", "/account"] },
      words: { name: "Миний үгс, товч үг", short: "Нэр, хаягаа заах", steps: ["Апп дотор «Хэв маяг» нээнэ.", "«Миний үгс»-д нэр, нэр томьёогоо нэмнэ.", "«Товч үг»-д хаяг, дугаараа хадгална."], try: ["миний хаяг", "Сүхбаатар дүүрэг, 8-р хороо"] },
      latin: { name: "Латин, кирилл", short: "sain bnuu → сайн байна уу", steps: {
        phone: ["Гар дээрээ «Кирилл» горимыг сонгоно.", "Латинаар шивэхэд кирилл болно."],
        computer: ["Латинаар бичнэ.", { text: "Энэ товчлол кирилл болгоно, дахин дарахад буцаана.", keys: ["Ctrl", "Alt", "C"] }] },
        try: ["margaash uulzah uu", "маргааш уулзах уу"] },
      plan: { name: "Багц, хугацаа", short: "Хэдэн минут үлдсэн бэ", steps: ["Илүү их ярих бол «Үнэ» хуудаснаас Plus, Pro сонгож, QPay-ээр төлнө.", "Үлдсэн хугацаагаа апп эсвэл «Миний бүртгэл» дээр харна.", "Дууссан ч өдөр бүр 1 минут үнэгүй ярина.", "Гараар шивэх нь үргэлж хязгааргүй."], more: ["Үнэ харах", "/pricing"] },
      help: { name: "Ажиллахгүй бол", short: "Түгээмэл асуудал", steps: ["Бичвэр гарахгүй бол интернэтээ шалгана, эсвэл хэлээ татаж офлайн ярина.", "Дуу сонсохгүй бол микрофоны зөвшөөрлөө асаана.", "Имэйл ирээгүй бол спам хавтсаа шалгана.", "Хуучин хувилбар бол аппаа шинэчилнэ."], more: ["Бидэнд бичих", "mail"] },
    },
  },
  en: {
    title: "Guide", lead: "What would you like to do?", back: "Guide", next: "Next", faq: "Questions, answered", on: { phone: "Phone", computer: "Computer" },
    topics: {
      start: { name: "Get started", short: "Download it and speak", steps: {
        phone: ["Download and install the app.", "Sign up and confirm your email.", "The app shows you how to turn the keyboard on.", "On Wi-Fi Mongolian downloads by itself: you are understood better."],
        computer: ["Download and install the app.", "Sign up and confirm your email.", "Press “Зөвшөөрөх” to agree.", "Click where you want to write, and speak."] }, more: ["Download", "/download"] },
      speak: { name: "Speak to write", short: "It writes what you say", steps: {
        phone: ["Tap where you write and open the Zev keyboard.", "Press the blue button and speak.", "Press again and the text goes in."],
        computer: [{ text: "Click where you write, press these keys and speak.", keys: ["Ctrl", "Alt", "Z"] }, "Press again and the text goes in."] },
        try: ["Маргааш гурван цагт уулзъя, асуултын тэмдэг", "Маргааш 3 цагт уулзъя?"] },
      switch: { name: "Switch keyboards on iPhone", short: "To Zev and back again", steps: ["Tap a text field so that the keyboard comes up.", "Hold 🌐 in the bottom corner of the keyboard.", "Choose “Zev Voice” from the list.", "To go back to another keyboard, hold 🌐 again and choose it."] },
      main: { name: "Zev in every app", short: "Make it your main keyboard", steps: ["On Android open the app, tap “Гар сонгох” → “Zev Voice”, and it comes up in every app.", "On iPhone open Settings → General → Keyboard → Keyboards.", "Tap “Edit”, drag “Zev Voice” to the top and tap “Done”.", "If another keyboard comes up, hold 🌐 or ⌨ and choose “Zev Voice”."] },
      offline: { name: "Speak offline", short: "Download your language once", steps: {
        phone: ["In the app open “Гар” → “Яриа таних горим”.", "Press “Татах” next to “Монгол” to download it, 39 MB.", "Online it writes more accurately; when the internet is gone, the phone writes by itself.", "On iPhone the Zev Voice app has to stay open for that."],
        computer: ["In the app open “Гар” → “Яриа таних горим”.", "Press “Татах” next to “Монгол” to download it, 39 MB.", "Online it writes more accurately; when the internet is gone, the computer writes by itself.", "With many English words mixed in, online is more accurate."] } },
      file: { name: "Recording to text", short: "Voice messages, audio files", steps: {
        phone: ["In the app open “Гар” → “Бичлэгийг бичвэр болгох”.", "Choose your recording.", "When it is done, press “Хуулах” to copy.", "If it is long, press “Гол санааг нь харах” for the main points."],
        computer: ["Open “Гар” in the app.", "Drop your recording there, or choose it.", "When it is done, press “Хуулах” to copy.", "If it is long, press “Гол санааг нь харах” for the main points."] } },
      look: { name: "Set up your keyboard", short: "A look and font you know", steps: ["In the app open “Гар” → “Загвар”.", "Choose a keyboard like Zev, iPhone or Samsung.", "Choose the font of the letters.", "Choose a colour, or put your own picture behind the keys."] },
      size: { name: "Height and place", short: "A size that fits your hand", steps: ["In the app open “Гар” → “Товч ба байрлал”.", "Under “Өндөр” choose low, usual or tall.", "On Android turn on “Хөвдөг гар” and drag the keyboard anywhere."] },
      emoji: { name: "Find an emoji", short: "By its word, fast", steps: ["Press the emoji key.", "Press “Эможи хайх” at the top.", "Type a word in Mongolian or English and choose the emoji."],
        try: ["heart", "❤️ 😍 😻 💘 💝"] },
      sum: { name: "Sums on the keyboard", short: "On the phone, offline", steps: ["Write the sum and end it with “=”.", "The answer appears above the keys.", "Tap it and it goes in after the “=”."], try: ["3*4500=", "13500"] },
      slide: { name: "Slide to type", short: "On the phone, without lifting", steps: ["Touch the first letter of a word.", "Slide over the other letters without lifting.", "Lift, and the word goes in with a space.", "Not the word? Pick another one above the keys."] },
      saved: { name: "Saved passwords", short: "From Google, with one tap", steps: ["This works on Android 11 and later.", "Tap a sign-in field and your saved name and password appear over the keys.", "Tap one and Android fills it in; Zev never sees the password.", "Nothing there? Choose Google under passwords and accounts in the phone’s settings."] },
      zev: { name: "Ask Zev", short: "Have it write or answer", steps: {
        phone: ["Start with “Зэв ээ” when you speak.", "Or tap Temuge on the keyboard and type.", "Press “Оруулах” to put the answer in."],
        computer: ["Start with “Зэв ээ” when you speak.", { text: "Or type your question.", keys: ["Ctrl", "Alt", "A"] }, "Press “Оруулах” to put the answer in."] },
        try: ["Зэв ээ, баярын мэндчилгээ бич", "Танд болон гэр бүлд тань баярын мэнд хүргэе!"] },
      select: { name: "Select and explain", short: "Whatever you do not understand", steps: {
        phone: ["On Android press and hold the text in any app to select it.", "Press “Зэвээс асуух” in the menu; if you do not see it, look under “⋮”.", "Choose “Тайлбарлах” to explain, “Орчуулах” to translate or “Асуух” to ask.", "On iPhone copy the text and say “Зэв ээ, хуулсныг тайлбарла”."],
        computer: ["On Windows and Linux select text with the mouse in any app.", "Point at Temuge beside it.", "Choose “Тайлбарлах” to explain, “Орчуулах” to translate or “Асуух” to ask."] }, try: ["Photosynthesis", "Ургамал нарны гэрлээр хоол хийдэг үйл явц."] },
      fix: { name: "Fix and translate", short: "One button for your text", steps: {
        phone: ["Write, wait a moment, and Temuge appears.", "Tap it and choose to fix, soften or translate.", "Press “Буцаах” to take it back."],
        computer: [{ text: "Press these keys in the field with your text.", keys: ["Ctrl", "Alt", "A"] }, "Choose to fix, soften or translate."] },
        try: ["маргааш ирж чадахгүй нь бна", "Маргааш ирж чадахгүй нь байна."] },
      reply: { name: "Get a reply", short: "To a message you got", steps: {
        phone: ["Copy the message.", "Tap “Хариулах” on the keyboard.", "Pick one of three replies."],
        computer: [{ text: "Copy the message and press these keys.", keys: ["Ctrl", "Alt", "V"] }, "Pick one of three replies."] },
        try: ["Маргааш кино үзэх үү?", "Тэгье"] },
      scam: { name: "Is it a scam?", short: "Check a suspicious message", steps: {
        phone: ["Copy the message.", "Tap “Залилан шалгах” on the keyboard; on iPhone it is inside “Хуулсан”.", "Read the signs, and if in doubt call the person yourself."],
        computer: [{ text: "Select the message and press these keys.", keys: ["Ctrl", "Alt", "A"] }, "If it is about money, a link or a code, press “Залилан шалгах”.", "If in doubt, call the person yourself."] },
        try: ["Анаа яаралтай 350000 төгрөг явуулаач, шинэ данс", "Залилан байж магадгүй. Өөрөө залгаад асуу."] },
      about: { name: "About you", short: "Zev writes like you", steps: ["In the app open “Хэв маяг” → “Миний тухай”.", "Choose ChatGPT, Gemini or Claude; a question is copied, paste it there and send.", "Copy the answer, come back and press “Хариуг буулгах”.", "Read it and press “Хадгалах” to save."], try: ["Зэв ээ, багшдаа өнөөдөр ирж чадахгүй гэж бич", "Сайн байна уу, багш аа. Өнөөдөр хичээлдээ ирж чадахгүй нь ээ."], more: ["Connect Claude", "/account"] },
      words: { name: "Your words and phrases", short: "Names, addresses", steps: ["Open “Хэв маяг” in the app.", "Add names and terms to “Миний үгс”.", "Keep your address or number in “Товч үг”."], try: ["миний хаяг", "Сүхбаатар дүүрэг, 8-р хороо"] },
      latin: { name: "Latin and Cyrillic", short: "sain bnuu → сайн байна уу", steps: {
        phone: ["Choose “Кирилл” on the keyboard.", "Type in Latin letters and it turns into Cyrillic."],
        computer: ["Type in Latin letters.", { text: "These keys turn it into Cyrillic, and back.", keys: ["Ctrl", "Alt", "C"] }] },
        try: ["margaash uulzah uu", "маргааш уулзах уу"] },
      plan: { name: "Plans and time", short: "How much is left", steps: ["To speak more, choose Plus or Pro on the Pricing page and pay by QPay.", "See what is left in the app or in “My account”.", "When it runs out you still speak one minute a day, free.", "Typing by hand never has a limit."], more: ["See prices", "/pricing"] },
      help: { name: "If it does not work", short: "Common problems", steps: ["No text? Check your internet connection, or download your language and speak offline.", "It does not hear you? Allow the microphone.", "No email? Look in the spam folder.", "An old version? Update the app."], more: ["Write to us", "mail"] },
    },
  },
};
export const isTopic = (s: string): s is Topic => (TOPICS as readonly string[]).includes(s);
