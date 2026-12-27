import type { DeviceId } from "./devices";
import type { Lang } from "./dict";

/**
 * How to install, one step at a time. The facts are those of lib/legal.ts (iPhone), desktop/README.md and
 * android/README.md: change them together. Names of buttons stay as the device shows them.
 */
export type View =
  | { kind: "file" }
  | { kind: "need" }
  | { kind: "ask"; title: string; text: string; link?: string; yes: string }
  | { kind: "path"; at: string[]; on?: string }
  | { kind: "drag"; from: string; to: string }
  | { kind: "keys"; keys: string[] }
  | { kind: "keyboard"; ios?: boolean };
export type Step = { title: string; text: string[]; view: View; help?: [string, string][]; get?: boolean; computer?: boolean; warn?: string };
type Guide = Record<DeviceId, Step[]>;

const mail: [string, string] = ["Баталгаажуулах имэйл ирэхгүй бол?", "Спам хавтсаа шалгаарай. Имэйл доторх холбоосоор баталгаажуулсны дараа нэвтэрнэ."];
const mailEn: [string, string] = ["No confirmation email?", "Look in your spam folder. You can sign in once you have confirmed with the link inside the email."];

export const GUIDE: Record<Lang, Guide> = {
  mn: {
    android: [
      { title: "Аппаа татах", text: ["Файл утасны тань «Downloads» хавтаст орно."], view: { kind: "file" }, get: true,
        help: [["Хөтөч анхааруулбал?", "Файл Play Store-оос биш, манай сайтаас ирж байгаа тул хөтөч асууж магадгүй. «Download anyway» гэж сонгоно."]] },
      { title: "Аппаа суулгах", text: ["Татсан файлаа нээгээд «Суулгах» дарна."], view: { kind: "ask", title: "Zev Voice", text: "Энэ аппыг суулгах уу?", yes: "Суулгах" },
        help: [["Утас суулгахыг зөвшөөрөхгүй бол?", "«Тохиргоо» гэснийг дараад хөтчийнхөө (жишээ нь Chrome) «Энэ эх сурвалжаас зөвшөөрөх» гэснийг асаана. Дараа нь буцаад дахин оролдоно."]] },
      { title: "Гараа идэвхжүүлэх", text: ["Zev Voice-ийг нээнэ. Гар асаах алхмыг апп өөрөө харуулна.", "Имэйлээр бүртгүүлээд яриарай."], view: { kind: "keyboard" },
        help: [mail, ["Шинэ хувилбар гарвал?", "Апп өөрөө хэлнэ. Нэг дарахад шинэчлэгдэнэ."]] },
    ],
    ios: [
      { title: "Бэлдэх зүйл", text: ["Windows эсвэл Mac компьютер, iPhone, USB кабель.", "Шинэ, тусдаа Apple ID."], view: { kind: "need" },
        warn: "Суулгадаг програм нь Apple-ийнх биш бөгөөд нэвтрэх эрх асуудаг. Үндсэн Apple ID-гаа бүү ашиглаарай.",
        help: [["Яагаад компьютер хэрэгтэй вэ?", "Zev Voice App Store-д хараахан байхгүй. Ингэж суулгасан аппыг Apple-ийн дүрмээр 7 хоног тутам дахин суулгаж шинэчилнэ."]] },
      { title: "Компьютер дээрээ", text: ["Zev Voice файлаа татна.", "Дараа нь https://sideloadly.io програмыг суулгана."], view: { kind: "file" }, get: true, computer: true,
        help: [["Windows ашигладаг бол?", "iTunes, iCloud-ийг Microsoft Store-оос биш, Apple-ийн сайтаас авна."]] },
      { title: "iPhone руугаа", text: ["iPhone-оо USB-ээр холбоод «Trust» дарна.", "Файлаа Sideloadly руу чирж, Apple ID-гаа бичээд Start дарна."], view: { kind: "drag", from: "Zev-Voice.ipa", to: "Sideloadly" }, computer: true,
        help: [["Extension устгах уу гэвэл?", "Бүү сонгоорой. Гар нь өөрөө extension тул устгавал ажиллахгүй."]] },
      { title: "Апп руугаа зөвшөөрөл өгөх", text: ["iPhone дээрээ дараах газар ороод «Trust» дарна."], view: { kind: "path", at: ["Settings", "General", "VPN & Device Management", "Apple ID"], on: "Trust" },
        help: [["Апп нээгдэхгүй бол?", "Settings → Privacy & Security → Developer Mode-ийг асаана."]] },
      { title: "Гараа идэвхжүүлэх", text: ["Zev Voice-ийг нээж бүртгүүлээд, микрофоноо зөвшөөрнө. Дараа нь гараа нэмнэ."], view: { kind: "path", at: ["Settings", "General", "Keyboard", "Keyboards", "Add New Keyboard", "Zev Voice"], on: "Allow Full Access" },
        help: [["Allow Full Access яагаад хэрэгтэй вэ?", "Гар дээрээсээ шууд ярихад хэрэгтэй. Гараар шивсэн зүйл төхөөрөмжөөс тань гарахгүй."], ["Гараа яаж сонгох вэ?", "Notes нээгээд 🌐 товчоор Zev гараа сонгож, цэнхэр Zev товчийг дараад ярина."]] },
    ],
    windows: [
      { title: "Аппаа татах", text: ["Суулгах файл «Downloads» хавтаст орно."], view: { kind: "file" }, get: true },
      { title: "Аппаа суулгах", text: ["Файлаа нээнэ. Windows анхааруулбал «More info», дараа нь «Run anyway» дарна."], view: { kind: "ask", title: "Windows protected your PC", text: "Zev Voice", link: "More info", yes: "Run anyway" },
        help: [["Яагаад анхааруулдаг вэ?", "Туршилтын файл гарын үсэггүй тул Windows хэн хийснийг нь танихгүй. Зөвхөн энэ сайтаас татсан файлаа л ингэж нээгээрэй."]] },
      { title: "Яриад үзэх", text: ["Имэйлээр бүртгүүлнэ. Бичих газраа дараад Ctrl+Alt+Z дарж ярина.", "Дахин дарахад бичвэр орно."], view: { kind: "keys", keys: ["Ctrl", "Alt", "Z"] },
        help: [mail, ["Шинэ хувилбар гарвал?", "Апп өөрөө шинэчлэгдэнэ. Дахин татах хэрэггүй."]] },
    ],
    mac: [
      { title: "Аппаа татах", text: ["Файл «Downloads» хавтаст орно. Intel, Apple silicon хоёуланд нь тохирно."], view: { kind: "file" }, get: true },
      { title: "Аппаа суулгах", text: ["Файлаа нээгээд Zev Voice-ийг Applications руу чирнэ.", "Эхний удаа System Settings → Privacy & Security дотор «Open Anyway» дарна."], view: { kind: "path", at: ["System Settings", "Privacy & Security", "Zev Voice"], on: "Open Anyway" },
        help: [["Яагаад ингэдэг вэ?", "Энэ бол Mac дээрх анхны туршилтын хувилбар, Apple-ийн гарын үсэггүй. Зөвхөн энэ сайтаас татсан файлаа л ингэж нээгээрэй."]] },
      { title: "Яриад үзэх", text: ["Микрофон, Accessibility-г зөвшөөрөөд имэйлээр бүртгүүлнэ.", "Бичих газраа дараад control+option+Z дарж ярина. Дахин дарахад бичвэр орно."], view: { kind: "keys", keys: ["control", "option", "Z"] },
        help: [["Accessibility яагаад хэрэгтэй вэ?", "Бичвэрийг өөр програмын талбарт оруулахад Mac энэ зөвшөөрлийг шаарддаг."], mail] },
    ],
    linux: [
      { title: "Аппаа татах", text: ["Ubuntu, Debian-д зориулсан .deb файл татагдана."], view: { kind: "file" }, get: true },
      { title: "Аппаа суулгах", text: ["Файлаа нээгээд «Install» дарна."], view: { kind: "ask", title: "Zev Voice", text: "Install this package?", yes: "Install" },
        help: [["Терминалаар суулгах бол?", "Татсан хавтас дотроо: sudo apt install ./{file}"]] },
      { title: "Яриад үзэх", text: ["Имэйлээр бүртгүүлнэ. Бичих газраа дараад Ctrl+Alt+Z дарж ярина.", "Дахин дарахад бичвэр орно."], view: { kind: "keys", keys: ["Ctrl", "Alt", "Z"] },
        help: [["Wayland дээр бичвэр орохгүй бол?", "Wayland өөр цонхонд бичихийг зөвшөөрдөггүй. Бичвэр хуулагдсан байгаа, Ctrl+V дарж тавина."], mail] },
    ],
  },
  en: {
    android: [
      { title: "Download the app", text: ["The file goes to the Downloads folder on your phone."], view: { kind: "file" }, get: true,
        help: [["The browser warns you?", "The file comes from our website, not from the Play Store, so the browser may ask. Choose “Download anyway”."]] },
      { title: "Install it", text: ["Open the file and tap Install."], view: { kind: "ask", title: "Zev Voice", text: "Do you want to install this app?", yes: "Install" },
        help: [["The phone does not allow it?", "Tap Settings and turn on “Allow from this source” for your browser, for example Chrome. Then go back and try again."]] },
      { title: "Turn the keyboard on", text: ["Open Zev Voice. The app itself shows you how to turn the keyboard on.", "Sign up with your email and speak."], view: { kind: "keyboard" },
        help: [mailEn, ["When there is a new version?", "The app tells you. One tap puts it in."]] },
    ],
    ios: [
      { title: "What you need", text: ["A Windows or Mac computer, the iPhone and a USB cable.", "A new, separate Apple ID."], view: { kind: "need" },
        warn: "The installing program is not made by Apple and asks for a sign-in. Do not use your main Apple ID.",
        help: [["Why does it take a computer?", "Zev Voice is not in the App Store yet. By Apple’s rules, an app installed this way has to be installed again every 7 days."]] },
      { title: "On your computer", text: ["Download the Zev Voice file.", "Then install https://sideloadly.io."], view: { kind: "file" }, get: true, computer: true,
        help: [["Using Windows?", "Get iTunes and iCloud from Apple’s website, not from the Microsoft Store."]] },
      { title: "Onto your iPhone", text: ["Connect the iPhone by USB and tap Trust.", "Drag the file into Sideloadly, type your Apple ID and press Start."], view: { kind: "drag", from: "Zev-Voice.ipa", to: "Sideloadly" }, computer: true,
        help: [["It offers to remove extensions?", "Do not choose that. The keyboard is an extension and would stop working."]] },
      { title: "Trust the app", text: ["On the iPhone, go here and tap Trust."], view: { kind: "path", at: ["Settings", "General", "VPN & Device Management", "Apple ID"], on: "Trust" },
        help: [["The app does not open?", "Turn on Settings → Privacy & Security → Developer Mode."]] },
      { title: "Turn the keyboard on", text: ["Open Zev Voice, sign up and allow the microphone. Then add the keyboard."], view: { kind: "path", at: ["Settings", "General", "Keyboard", "Keyboards", "Add New Keyboard", "Zev Voice"], on: "Allow Full Access" },
        help: [["Why Allow Full Access?", "Speaking right in the keyboard needs it. What you type by hand never leaves your device."], ["How do I choose the keyboard?", "Open Notes, pick the Zev keyboard with 🌐, tap the blue Zev button and speak."]] },
    ],
    windows: [
      { title: "Download the app", text: ["The installer goes to your Downloads folder."], view: { kind: "file" }, get: true },
      { title: "Install it", text: ["Open the file. If Windows warns you, choose More info, then Run anyway."], view: { kind: "ask", title: "Windows protected your PC", text: "Zev Voice", link: "More info", yes: "Run anyway" },
        help: [["Why the warning?", "The test version is not signed, so Windows does not know who made it. Only do this with a file you downloaded from this website."]] },
      { title: "Try speaking", text: ["Sign up with your email. Click where you want to write, press Ctrl+Alt+Z and speak.", "Press it again and the text goes in."], view: { kind: "keys", keys: ["Ctrl", "Alt", "Z"] },
        help: [mailEn, ["When there is a new version?", "The app updates itself. There is nothing to download again."]] },
    ],
    mac: [
      { title: "Download the app", text: ["The file goes to your Downloads folder. It fits both Intel and Apple silicon."], view: { kind: "file" }, get: true },
      { title: "Install it", text: ["Open the file and drag Zev Voice to Applications.", "The first time, press Open Anyway in System Settings → Privacy & Security."], view: { kind: "path", at: ["System Settings", "Privacy & Security", "Zev Voice"], on: "Open Anyway" },
        help: [["Why is that?", "This is the first test version for the Mac and it is not signed by Apple. Only do this with a file you downloaded from this website."]] },
      { title: "Try speaking", text: ["Allow the microphone and Accessibility, then sign up with your email.", "Click where you want to write, press control+option+Z and speak. Press it again and the text goes in."], view: { kind: "keys", keys: ["control", "option", "Z"] },
        help: [["Why Accessibility?", "A Mac asks for it before one program may put text into another."], mailEn] },
    ],
    linux: [
      { title: "Download the app", text: ["A .deb file for Ubuntu and Debian."], view: { kind: "file" }, get: true },
      { title: "Install it", text: ["Open the file and press Install."], view: { kind: "ask", title: "Zev Voice", text: "Install this package?", yes: "Install" },
        help: [["In a terminal?", "In the folder with the file: sudo apt install ./{file}"]] },
      { title: "Try speaking", text: ["Sign up with your email. Click where you want to write, press Ctrl+Alt+Z and speak.", "Press it again and the text goes in."], view: { kind: "keys", keys: ["Ctrl", "Alt", "Z"] },
        help: [["The text does not go in on Wayland?", "Wayland does not let one program write into another. The text has been copied: press Ctrl+V."], mailEn] },
    ],
  },
};

/** Shown once everything is installed. */
export const KEYS: Record<Lang, [string, string][]> = {
  mn: [["Z", "Ярих, дуусгах"], ["X", "Сонгосон бичвэрээ дуугаар засуулах, орчуулах"], ["C", "Латиныг кирилл болгох"]],
  en: [["Z", "Speak, and stop"], ["X", "Say how to change or translate the selected text"], ["C", "Turn Latin letters into Cyrillic"]],
};
