import type { Lang } from "./dict";

/**
 * Terms and privacy. Every sentence describes what the code does today; change the text together with the code
 * (app/, firebase/firestore.rules, android/, desktop/). A lawyer has not read it yet: needed before any payment.
 */
export type LegalPage = "terms" | "privacy" | "iphone";
type Doc = { title: string; date: string; lead: string; parts: string[][]; ask: string };

export const LEGAL: Record<Lang, Record<LegalPage, Doc>> = {
  mn: {
    iphone: {
      title: "iPhone дээр суулгах",
      date: "Туршилтын хувилбар · iOS 17+",
      lead: "App Store-д хараахан байхгүй. Файлыг компьютераар суулгана: 15 минут орчим, үнэгүй. Apple-ийн дүрмээр 7 хоног тутам дахин суулгаж шинэчилнэ.",
      parts: [
        ["Бэлдэх зүйл", "Windows эсвэл Mac компьютер, iPhone, USB кабель.", "Тусдаа шинэ Apple ID. Суулгадаг програм Apple-ийнх биш, нэвтрэх эрх асуудаг тул үндсэн Apple ID-гаа бүү ашиглаарай."],
        ["1. Компьютер дээр", "Дээрх товчоор Zev Voice файлаа татна.", "https://sideloadly.io програмыг суулгана. Windows дээр iTunes, iCloud-ийг Microsoft Store биш, Apple-ийн сайтаас авна."],
        ["2. iPhone руу", "iPhone-оо USB-ээр холбоод «Trust» дарна.", "Татсан файлаа Sideloadly руу чирж оруулаад Apple ID-гаа бичиж, Start дарна. Extension устгах тохиргоог бүү сонгоорой: гар нь extension."],
        ["3. iPhone дээр зөвшөөрөх", "Settings → General → VPN & Device Management → өөрийн Apple ID → Trust.", "Апп нээгдэхгүй бол Settings → Privacy & Security → Developer Mode-ийг асаана."],
        ["4. Гараа асаах", "Zev Voice аппаа нээж бүртгүүлээд, микрофоноо зөвшөөрнө.", "Settings → General → Keyboard → Keyboards → Add New Keyboard → Zev Voice. Дараа нь Zev Voice дээр дарж Allow Full Access асаана: гарнаасаа ярихад хэрэгтэй.", "Notes нээгээд 🌐 товчоор Zev гараа сонгож, цэнхэр Zev товч дээр дараад яриарай."],
        ["7 хоногийн дараа, шинэ хувилбар гарахад", "Аппаа устгалгүйгээр 2-р алхмаа давтана. Бүртгэл, тохиргоо хэвээр үлдэнэ. Шинэ хувилбар гарсныг апп өөрөө хэлнэ."],
        ["Компьютергүйгээр сунгах", "https://sidestore.io програмыг компьютероор нэг удаа суулгавал дараа нь 7 хоногийн сунгалт, шинэ файлыг iPhone дээрээсээ хийдэг. Суулгах үедээ түүний LocalDevVPN-ийг асаалттай байлгана.", "Үүнийг бид өөрсдөө Zev Voice-той хараахан туршаагүй. Мөн үндсэн Apple ID-гаа бүү ашиглаарай."],
      ],
      ask: "Гацвал бичээрэй",
    },
    privacy: {
      title: "Нууцлалын бодлого",
      date: "Шинэчилсэн: 2026 оны 12 сарын 27",
      lead: "Товчдоо: бид таны дууг ч, бичвэрийг ч хадгалахгүй. Дууг бичвэр болгохын тулд Google рүү илгээдэг. Яг юу хаашаа явдгийг доор бичлээ.",
      parts: [
        ["Дуу ба бичвэр", "Микрофон таныг товчлуур дарахад л асна. Дуу шифрлэгдсэн холболтоор манай сервер рүү, тэндээс Google-ийн Gemini рүү очиж, бичвэр болоод танд буцаж ирнэ. Бид дуу, бичвэрийг өгөгдлийн сан, лог, файлын алинд ч хадгалахгүй. Ярьж байхад үг гарч ирдэг тул дуу секунд тутам явж байдаг, болих дартал явсан нь ч мөн адил.", "Бичвэрээ цэгцлэх, орчуулах гэж дарвал тэр бичвэр мөн адил замаар явна.", "Хуучин Android бета (0.7) утасны өөрийнх нь яриа таних үйлчилгээг ашигладаг. Тэр үйлчилгээ дууг хэрхэн боловсруулахыг утас үйлдвэрлэгч эсвэл Google-ийн нөхцөл тодорхойлно. Зэвээс засах, орчуулах, хариу бичихийг гуйвал зөвхөн таны сонгосон бичвэр, сонгоогүй бол бичиж байгаа талбарынх нь бичвэр мөн адил явна. Зэвээс юм асуувал асуулт тань, мөн сүүлийн хэдэн асуулт, хариулт нь үргэлжлүүлэн ярихын тулд хамт явна. Тэдгээр нь зөвхөн таны төхөөрөмжийн санах ойд байх ба 5 минутын дараа дахин ашиглагдахгүй. Хариултыг хиймэл оюун ухаан бичдэг тул алдаж болно. Чатыг өөрөө уншихгүй. Чатад өөр хүний мессеж байвал тэднийг бодолцоорой."],
        ["Хуулсан зүйл, зураг", "Хуулсан бичвэр, screenshot-ыг тань таныг «Хариулах», «Орчуулах» дарах, эсвэл Зэвээс гуйх үед л серверт илгээнэ. Бид хадгалахгүй. Утасны гар сүүлд хуулсныг 1 цаг санах ойдоо барьдаг, тогтоосон нь зөвхөн таны утсанд үлдэнэ. Тохиргооноос унтрааж болно. Нууц үгийн талбарт ажиллахгүй."],
        ["Туршилтын хугацаанд", "Одоогоор бид Gemini-ийн үнэгүй үйлчилгээг ашиглаж байна. Google энэ үйлчилгээгээр ирсэн дуу, бичвэрийг бүтээгдэхүүнээ сайжруулахад ашиглаж, хүн үзэж болно. Тиймээс нууц үг, эрүүл мэнд, санхүү, бусдын хувийн мэдээллийг бүү яриарай."],
        ["Бүртгэл", "Бүртгүүлэхэд имэйл, нууц үг хэрэгтэй. Үүнийг Google-ийн Firebase хариуцдаг. Нууц үгийг тань бид харахгүй. Google-ээр нэвтэрвэл Google бидэнд имэйл, нэр, профайл зургийн холбоосыг тань өгнө, өөр юу ч үзэхгүй.", "Аппад тавьсан профайл зураг, сонгосон нас зөвхөн таны утсанд үлдэнэ."],
        ["Сарын хэрэглээ", "Сар, өдөр бүр хэдэн удаа, нийт хэдэн секунд ярьсныг бүртгэлтэй тань хамт тоолно. Энэ бол зөвхөн тоо. Төлөвлөгөөний хязгаарыг мөрдөхөд хэрэгтэй.", "Мөн бүртгэлтэй тань хамт имэйл, багц, хамгийн анх ба сүүлд ашигласан өдөр, төхөөрөмжийн төрөл (Android, iPhone, Windows, Mac, Linux), аппын хувилбар, аль боломжийг хэдэн удаа хэрэглэснийг тэмдэглэнэ. Тусламж үзүүлэх, алдаа олох, төлбөрөө шалгахад хэрэгтэй. Манай стартапын админ эрхтэй хүн л харна. Утасны загвар, байршил, ярьсан, бичсэн зүйл тань тэнд байхгүй. Бүртгэлээ устгахад имэйл, төхөөрөмжийн мэдээлэл хамт арчигдана."],
        ["Техникийн бүртгэл", "Хурд, зардлыг хянахын тулд ашигласан загвар, хариу өгсөн хугацаа, зардал, амжилттай болсон эсэхийг тэмдэглэнэ. Энд дуу, бичвэр ордоггүй. Сервер байрлуулагч Vercel холболтын IP хаяг, цагийг өөрийн журмаар бүртгэж болно. Аппууд шинэ хувилбар гарсан эсэхийг энэ сайтаас үе үе асууна, хэн болохыг тань хэлэхгүй."],
        ["Төхөөрөмж дээр үлддэг зүйл", "Гараар шивсэн зүйл төхөөрөмжөөс тань гарахгүй. Хэв маяг сурах тохиргоо анхнаасаа унтраалттай. Асаавал сурсан зүйл нь зөвхөн таны төхөөрөмж дээр хадгалагдана. Нууц үгийн талбарт юу ч сурахгүй.", "Зэвээр засуулах, хариу бичүүлэх үед хэв маягийн тань хэдхэн тэмдэг хамт явна: жижиг үсгээр эхэлдэг эсэх, цэг тавьдаг эсэх, мессежийн урт, «бна» зэрэг товчлол, дуртай emoji. Мессеж тань өөрөө явахгүй. Сонгосон нас ч явахгүй. Аппдаа тохируулах сонголт зөвхөн программын нэрийг төхөөрөмж дээрээ хардаг."],
        ["Миний үгс, товч үг", "Эдгээр анхнаасаа зөвхөн таны төхөөрөмж дээр байна. «Миний үгс»-ийг ярих бүрд таних системд зөвлөмж болгож явуулдаг, «Товч үг»-ийг явуулдаггүй.", "«Бүх төхөөрөмж дээрээ» гэдгийг өөрөө асаавал энэ хоёр жагсаалтыг таны бүртгэлд, Google-ийн Firebase дээр хадгална. Өөр хэрэглэгч уншиж чадахгүй. Бид өгөгдлийн сангаа удирддаг тул техникийн хувьд хандах боломжтой ч уншихгүй. Унтраахад серверээс арчигдана. Нууц үг, картын дугаар бүү оруулаарай."],
        ["Энэ сайт", "Сайт зар сурталчилгаа, хэрэглэгч мөшгөх хэрэгсэл ашиглахгүй. Аль хуудас, татах болон багцын товч өдөрт хэдэн удаа нээгдэж дарагдсан, ямар сайтаас, утас эсвэл компьютероос орсныг зөвхөн тоогоор нэмж тоолдог. Хэн болохыг тань, IP хаягийг тань үүнд бичихгүй, cookie ашиглахгүй. Сонгосон хэл, танилцуулгыг үзсэн эсэх, өмнө нь орж байсан эсэхийг таны хөтчид л хадгална. Temuge-ээс бичиж асуусан зүйлд хиймэл оюун хариулж болно: тэгвэл асуулт тань Vercel-ээр дамжин Anthropic-ийн Claude загварт очно. Бид чатыг хадгалахгүй, хуудсыг хаахад алга болно. Хувийн мэдээллээ бүү бичээрэй."],
        ["Таны эрх", "Бүртгэл, түүнтэй холбоотой тоог харах, засуулах, устгуулах бол бидэнд бичээрэй. Бүртгэлээ апп дотроосоо өөрөө бүрмөсөн устгаж болно: «Бүртгэл» → «Бүртгэлээ устгах». Бид таны мэдээллийг зарахгүй, дуу бичвэрээр тань загвар сургахгүй."],
        ["Өөрчлөлт", "Ажиллагаа өөрчлөгдвөл энэ хуудсыг шинэчилж, огноог нь солино."],
      ],
      ask: "Асуух зүйл байвал",
    },
    terms: {
      title: "Үйлчилгээний нөхцөл",
      date: "Шинэчилсэн: 2026 оны 12 сарын 27",
      lead: "Zev Voice-ийг ZEVQORA стартап хөгжүүлдэг. Ашиглаж эхэлснээр та доорх нөхцөлийг зөвшөөрнө.",
      parts: [
        ["Үйлчилгээ", "Zev Voice яриаг бичвэр болгоно, монгол, англиар бичихэд тусална. Одоогоор туршилтын хувилбар тул алдаа гарч, түр ажиллахгүй болж, боломж нь өөрчлөгдөж болно."],
        ["Бичвэрээ шалгаарай", "Яриа таних нь алдаж болно. Нэр, тоо, огноо, хаягийг илгээхээсээ өмнө заавал уншаарай. Zev Voice таны өмнөөс юу ч илгээхгүй, илгээх шийдвэр таных."],
        ["Таны бичвэр", "Таны ярьсан, бичсэн бүхэн таных. Бид түүнд эрх шаардахгүй."],
        ["Бүртгэл", "Өөрийн имэйлээр бүртгүүлж, нууц үгээ хамгаалаарай. Нэг бүртгэлийг олон хүнд бүү дамжуулаарай."],
        ["Хориотой зүйл", "Хууль зөрчих, бусдыг зөвшөөрөлгүй бичих, хязгаарыг тойрох, системд халдах, үйлчилгээг дахин зарахад ашиглаж болохгүй. Ингэвэл бүртгэлийг хааж болно."],
        ["Төлөвлөгөө ба төлбөр", "Free үнэгүй, сарын хязгаартай. Plus, Pro-гийн төлбөр хараахан нээгдээгүй. Нээгдэхэд үнэ, хугацаа, буцаалтын нөхцөлийг төлөхөөс тань өмнө харуулна. Таны зөвшөөрөлгүйгээр төлбөр авахгүй."],
        ["Хариуцлага", "Үйлчилгээг байгаагаар нь үзүүлнэ. Тасралтгүй, алдаагүй ажиллана гэж амлахгүй. Эмнэлэг, хууль, аюулгүй байдлын зэрэг алдаа нь ноцтой үр дагавартай газар дангаар нь бүү ашиглаарай."],
        ["Зогсоох", "Та хүссэн үедээ аппаа, мөн апп дотроосоо бүртгэлээ устгаж болно. Бүртгэлээ устгавал үлдсэн хугацаа, багц сэргэхгүй."],
        ["Өөрчлөлт", "Нөхцөл өөрчлөгдвөл энэ хуудсанд шинэ огноотой нь тавина."],
      ],
      ask: "Асуух зүйл байвал",
    },
  },
  en: {
    iphone: {
      title: "Install on an iPhone",
      date: "Test version · iOS 17+",
      lead: "It is not in the App Store yet. You install the file with a computer: about 15 minutes, free. By Apple’s rules it has to be installed again every 7 days.",
      parts: [
        ["What you need", "A Windows or Mac computer, the iPhone and a USB cable.", "A new, separate Apple ID. The installing program is not made by Apple and asks for a sign-in, so do not use your main one."],
        ["1. On the computer", "Download the Zev Voice file with the button above.", "Install https://sideloadly.io. On Windows, get iTunes and iCloud from Apple’s website, not from the Microsoft Store."],
        ["2. Onto the iPhone", "Connect the iPhone by USB and tap Trust.", "Drag the file into Sideloadly, type your Apple ID and press Start. Do not choose to remove extensions: the keyboard is one."],
        ["3. Allow it on the iPhone", "Settings → General → VPN & Device Management → your Apple ID → Trust.", "If the app does not open, turn on Settings → Privacy & Security → Developer Mode."],
        ["4. Turn the keyboard on", "Open Zev Voice, sign up and allow the microphone.", "Settings → General → Keyboard → Keyboards → Add New Keyboard → Zev Voice. Then tap Zev Voice and turn on Allow Full Access: speaking in the keyboard needs it.", "Open Notes, choose the Zev keyboard with 🌐, tap the blue Zev button and speak."],
        ["After 7 days, or for a new version", "Repeat step 2 without deleting the app. Your account and settings stay. The app itself tells you when there is a new version."],
        ["Without a computer each time", "If you set up https://sidestore.io with a computer once, it renews the 7 days and installs new files on the iPhone itself. Its LocalDevVPN has to be on while it installs.", "We have not tried this with Zev Voice ourselves yet. Do not use your main Apple ID here either."],
      ],
      ask: "Stuck? Write to us",
    },
    privacy: {
      title: "Privacy policy",
      date: "Updated December 27, 2026",
      lead: "In short: we keep neither your voice nor your text. To turn speech into text, we send it to Google. Here is exactly what goes where.",
      parts: [
        ["Voice and text", "The microphone opens only when you press the button or the shortcut. The sound travels over an encrypted connection to our server, from there to Google Gemini, becomes text and comes back to you. We store neither sound nor text in a database, a log or a file. Because words appear while you speak, the sound leaves second by second, also what you said before pressing cancel.", "If you ask for a text to be tidied or translated, that text takes the same route.", "The older Android beta (0.7) uses your phone’s own speech service. How it handles sound is set by the terms of your phone’s maker or Google. When you ask Zev to change, translate or answer something, only the text you selected, or with nothing selected the text of the field you are writing in, goes the same way. When you ask Zev a question, the question goes along with your last few questions and answers, so that you can carry on talking. Those are only in your device’s memory and are not used again after five minutes. Answers are written by an AI and can be wrong. It never reads a chat by itself. If other people wrote in it, please think of them."],
        ["Copied text and pictures", "Text or a screenshot you copied is sent to our server only when you tap Reply or Translate, or ask Zev about it. We do not store it. The phone keyboard keeps recent copies in memory for an hour; the ones you pin stay on your phone only. You can turn this off in settings. It does not work in password fields."],
        ["During the test period", "For now we use the free tier of Gemini. Google may use sound and text sent through it to improve its products, and people may review it. So please do not dictate passwords, health or financial details, or other people’s private information."],
        ["Account", "Signing up needs an email and a password. Google Firebase handles them. We never see your password. If you sign in with Google, Google gives us your email, name and a link to your profile picture, and nothing else.", "The profile picture and the age you choose in the app stay on your phone."],
        ["Monthly use", "We count how many times and for how many seconds you speak each month and day, together with your account. These are numbers only. They are needed to apply the limits of your plan.", "With your account we also note your email, your plan, the first and the latest day you used the app, the kind of device (Android, iPhone, Windows, Mac, Linux), the app version and how often each function was used. We need this to help you, to find faults and to check payments. Only people of our startup with admin rights can see it. Your phone model, your location and anything you said or wrote are not in it. Your email and devices are erased when you delete your account."],
        ["Technical records", "To watch speed and cost we record the model used, the response time, the cost and whether it worked. No sound or text goes into them. Our host, Vercel, may record connection IP addresses and times under its own policy. The apps ask this site from time to time whether there is a newer version, without saying who you are."],
        ["What stays on your device", "What you type by hand never leaves your device. Learning your style is off until you turn it on, and what it learns is stored only on your device. It learns nothing from password fields.", "When you ask Zev to change or answer something, a few marks of your style go along: whether you begin with small letters or use full stops, how long your messages are, short forms such as “бна”, and favourite emoji. Your messages do not. Neither does the age you chose. Fitting the text to the app in front looks only at the program’s name, on your device."],
        ["My words and short phrases", "At first both lists are only on your device. “My words” go along as a hint each time you speak; short phrases do not.", "If you turn on “On all my devices” yourself, the two lists are kept with your account, on Google Firebase. No other user can read them. We run the database, so we could technically open it, but we do not read them. Turning it off deletes them from the server. Please do not put passwords or card numbers there."],
        ["This website", "The site uses no advertising and no trackers. We count how many times a day each page is opened and the download and plan buttons are pressed, which site visits come from, and whether from a phone or a computer. These are totals only: we do not record who you are or your IP address with them, and there are no cookies. Your language choice, whether you have seen the intro and whether you have been here before are kept only in your browser. What you type to Temuge may be answered by AI: your question then goes through Vercel to Anthropic’s Claude model. We do not store the chat, and it is gone when you close the page. Please do not type personal details."],
        ["Your rights", "Write to us to see, correct or delete your account and the numbers attached to it. You can also delete your account for good in the app yourself: Account → Delete. We do not sell your data and do not train models on your voice or text."],
        ["Changes", "When the way it works changes, we update this page and its date."],
      ],
      ask: "Questions",
    },
    terms: {
      title: "Terms of service",
      date: "Updated December 27, 2026",
      lead: "Zev Voice is made by ZEVQORA, a startup. By using it you agree to the terms below.",
      parts: [
        ["The service", "Zev Voice turns speech into text and helps you write in Mongolian and English. It is a test version: it can make mistakes, stop for a while, and change."],
        ["Check your text", "Speech recognition can be wrong. Always read names, numbers, dates and addresses before you send them. Zev Voice never sends anything for you; that decision is yours."],
        ["Your text", "Everything you say and write is yours. We claim no rights to it."],
        ["Account", "Sign up with your own email and protect your password. Do not share one account among several people."],
        ["Not allowed", "Do not use it to break the law, record others without consent, get around limits, attack the system or resell the service. We may close accounts that do."],
        ["Plans and payment", "Free costs nothing and has a monthly limit. Payment for Plus and Pro is not open yet. When it opens, you will see the price, the period and the refund terms before you pay. We never charge you without your consent."],
        ["Responsibility", "The service is provided as it is. We do not promise that it always works or never errs. Do not rely on it alone where a mistake has serious consequences, such as medicine, law or safety."],
        ["Stopping", "You can delete the app, and your account from inside the app, at any time. After that the remaining time and plan cannot be restored."],
        ["Changes", "When the terms change, we publish them here with a new date."],
      ],
      ask: "Questions",
    },
  },
};
