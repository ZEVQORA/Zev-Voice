import type { Lang } from "./dict";

/** The page where people sign up to test on Android. Google Play asks for at least 12 testers for 14 days before an app may open. */
export const WANTED = 15;
export const TEST: Record<Lang, Record<"title" | "text" | "email" | "emailNote" | "emailBad" | "phone" | "phoneNote" | "phoneBad" | "go" | "busy" | "note" | "done" | "next" | "get" | "leave" | "leaveText" | "leaveGo" | "left" | "leftText" | "home" | "bad" | "limited" | "ask" | "link", string>> = {
  mn: {
    title: "Android дээр хамт туршъя", text: `Google Play-д гарахын өмнө ${WANTED} хүн хэрэгтэй. Аппыг суулгаад 14 хоног хэрэглээрэй, юу болохгүй байгааг бидэнд хэлээрэй.`,
    email: "Gmail хаяг", emailNote: "Утсан дээрээ Google Play-д ашигладаг хаягаа бичнэ.", emailBad: "Имэйл хаягаа шалгаарай.",
    phone: "Утасны загвар", phoneNote: "Жишээ нь: Samsung A54", phoneBad: "Утасныхаа загварыг бичээрэй.",
    go: "Тестлэгч болох", busy: "Бүртгэж байна…", note: "Энэ хаяг руу зөвхөн туршилтын мэдээ илгээнэ. Хүссэн үедээ гарч болно.",
    done: "Та тестлэгч боллоо!", next: "Одоо аппаа суулгаарай. Туршилт хэрхэн явж байгааг имэйлээр мэдэгдэнэ.", get: "Android апп татах",
    leave: "Тестлэгчээс гарах уу?", leaveText: "Хаягийг тань жагсаалтаас устгана. Дахин имэйл очихгүй.", leaveGo: "Гарах", left: "Та гарлаа", leftText: "Хаягийг тань устгалаа. Туршсанд баярлалаа.", home: "Нүүр хуудас",
    bad: "Болсонгүй. Интернэтээ шалгаад дахин оролдоно уу.", limited: "Хэт олон хүсэлт ирлээ. Түр хүлээгээд дахин оролдоно уу.",
    ask: "Google Play-д гарахын өмнө хамт турших хүн хайж байна.", link: "Android тестлэгч болох",
  },
  en: {
    title: "Test it with us on Android", text: `We need ${WANTED} people before Google Play. Install the app, use it for 14 days and tell us what goes wrong.`,
    email: "Gmail address", emailNote: "The one you use for Google Play on your phone.", emailBad: "Check your email address.",
    phone: "Phone model", phoneNote: "For example: Samsung A54", phoneBad: "Write the model of your phone.",
    go: "Become a tester", busy: "Saving…", note: "We send only news of the test to this address. You can leave at any time.",
    done: "You’re a tester!", next: "Now install the app. We’ll email you how the test is going.", get: "Get the Android app",
    leave: "Stop testing?", leaveText: "We delete your address from the list. No more emails will come.", leaveGo: "Stop testing", left: "You’re off the list", leftText: "We deleted your address. Thank you for testing.", home: "Home page",
    bad: "That didn’t work. Check your internet and try again.", limited: "Too many requests. Wait a little and try again.",
    ask: "We’re looking for people to test with before Google Play.", link: "Test on Android",
  },
};
