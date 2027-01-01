// Error codes from the app and the server, in plain words.
const WORDS = {
  not_configured: "Сервертэй холбогдоогүй байна",
  unauthorized: "Эхлээд нэвтэрнэ үү",
  not_agreed: "Эхлээд дуу, бичвэрээ илгээхийг зөвшөөрнө үү",
  unconfirmed: "Имэйлээ баталгаажуулна уу",
  wrong_password: "Имэйл эсвэл нууц үг буруу байна",
  exists: "Энэ имэйл бүртгэлтэй байна. Нэвтэрнэ үү",
  weak_password: "Нууц үг хэт богино байна",
  bad_email: "Имэйл хаягаа шалгана уу",
  gmail: "Имэйлийн төгсгөлийг @gmail.com гэж бичээрэй",
  bad_key: "Түлхүүр буруу байна. AIza гэж эхэлсэн 39 тэмдэгтийг бүтнээр нь хуулна уу",
  no_network: "Сүлжээний холболт алга",
  timeout: "Хариу удлаа. Дахин оролдоно уу",
  busy: "Сервер завгүй. Түр хүлээнэ үү",
  not_ready: "Таних систем бэлэн биш",
  engine_not_ready: "Таних систем бэлэн биш",
  rate_limited: "Хэт олон хүсэлт. Түр хүлээнэ үү",
  plan_required: "Энэ сарын үнэгүй «Зэв ээ» дууслаа",
  google: "Google-ээр нэвтэрч чадсангүй. Имэйлээр оролдоорой",
  google_waits: "Хөтөч дээрээ Google бүртгэлээ сонгоно уу",
  sign_in_again: "Аюулгүй байдлын үүднээс гараад, дахин нэвтэрч байж устгана уу",
  not_deleted: "Устгаж чадсангүй. Дахин оролдоно уу",
  quota_exceeded: "Өнөөдрийнх дууслаа. Маргааш 1 минут нэмэгдэнэ",
  no_speech_recognized: "Яриа танигдсангүй",
  audio_empty: "Яриа танигдсангүй",
  no_selection: "Засах бичвэр олдсонгүй",
  same_letters: "Солих үг олдсонгүй",
  nothing_copied: "Хуулсан зүйл алга. Асуулт, screenshot хуулаад дахин дар",
  copied_long: "Хуулсан бичвэр хэт урт. 2000 тэмдэгт хүртэл",
  reply_failed: "Хариулж чадсангүй. Дахин оролдоно уу",
  selection_long: "Хэт урт байна. 2000 тэмдэгт хүртэл сонгоорой",
  nothing_read: "Сонгосон текст олдсонгүй. Дахин сонгоорой",
  text_long: "Хэт урт байна. Багасгаж сонгоорой",
  read_failed: "Болсонгүй. Дахин оролдоорой",
  nothing_to_mend: "Засах бичвэр алга. Эхлээд бичээрэй",
  no_mistakes: "Алдаа алга",
  nothing_changed: "Өөрчлөх зүйл алга",
  edit_failed: "Болсонгүй. Бичвэр хэвээрээ. Өөрөөр хэлээд үзээрэй",
  nothing_kept: "Дахин бичих яриа алга",
  silent: "Микрофон чимээгүй байна",
  microphone_unavailable: "Микрофон нээгдсэнгүй",
  microphone_denied: "Settings → Privacy → Microphone дотор Zev Voice-ыг асаа",
  clipboard: "Бичвэрийг оруулж чадсангүй",
  undo: "Цонх солигдсон тул устгаж чадсангүй",
  shortcut_taken: "Энэ товчийг өөр апп ашиглаж байна",
  not_opened: "Төлбөрийн хуудас нээгдсэнгүй. Дахин оролдоорой",
  voice_none: "Офлайн ярихын тулд эхлээд хэлээ татна уу",
  voice_file: "Хэлний файл уншигдсангүй. Апп дотор дахин татна уу",
  voice_only: "Офлайн горимд «Зэв ээ» ажиллахгүй. Дуу чинь компьютероос гараагүй",
  voice_space: "Дискний зай хүрэлцэхгүй байна",
  voice_wrong: "Файл бүтэн ирсэнгүй. Дахин оролдоно уу",
  voice_net: "Интернэт тасарлаа. Үлдсэнээс нь үргэлжлүүлнэ",
  file_unread: "Энэ файлыг уншиж чадсангүй. Өөр файл сонгоно уу.",
  file_long: "Бичлэг 10 минутаас урт байна. Богино хэсгийг нь сонгоно уу.",
  gist_failed: "Товчилж чадсангүй. Дахин оролдоорой",
  file_silent: "Яриа олдсонгүй.",
  autostart: "Автомат асаалтыг өөрчилж чадсангүй",
  autostart_windows: "Windows-ийн Settings → Apps → Startup дотор асаана уу",
};
const say = (code) => WORDS[code] || "Болсонгүй. Дахин оролдоно уу";

/** What each plan gives, in the same words on every device (shared/plans.tsv). The server says what it costs now. */
const PLANS = {
  ids: ["free", "plus", "pro"], names: ["Free", "Plus", "Pro"], usual: { plus: 3900, pro: 14900 },
  time: ["Сард 15 минут ярина", "Сард 2 цаг ярина", "Сард 9 цаг ярина"],
  zev: ["«Зэв ээ» сард 5 удаа", "«Зэв ээ» хүссэнээрээ", "«Зэв ээ» хүссэнээрээ"],
  open: "Төлбөрийн хуудас хөтчид нээгдэнэ. Төлөөд апп руугаа буцаж ирээрэй. Дараа сард өөрөө мөнгө татахгүй.",
  shut: "Төлбөр хараахан нээгдээгүй. Нээгдмэгц эндээс авна.",
  check: "Төлбөрөө шалгах", unpaid: "Төлбөр хараахан ороогүй байна",
  button: (plan, mine) => (plan === 0 || plan < mine ? null : plan === mine ? "30 хоног сунгах" : `${PLANS.names[plan]} авах`),
  money: (n) => (n ? `${String(n).replace(/\B(?=(\d{3})+$)/g, ",")}₮` : "Үнэгүй"),
  until: (seconds) => { const d = new Date((seconds + 8 * 3600) * 1000); return `${d.getUTCMonth() + 1} сарын ${d.getUTCDate()} хүртэл`; },
};

/** How full the month is, in words. The same words as Usage.java and Usage.swift. */
const month = (u) => {
  const left = Math.max(0, u.left_seconds), spare = Math.max(0, u.today_seconds), m = (s) => Math.floor(s / 60);
  const time = (s) => (s < 60 ? `${s} секунд` : m(s) < 60 ? `${m(s)} минут` : `${Math.floor(m(s) / 60)} цаг${m(s) % 60 ? ` ${m(s) % 60} минут` : ""}`);
  const short = (s) => (s < 60 ? `${s} сек` : m(s) < 60 ? `${m(s)} мин` : `${Math.floor(m(s) / 60)} цаг${m(s) % 60 ? ` ${m(s) % 60} мин` : ""}`), day = Number(u.resets.slice(5, 7));
  const percent = left ? Math.min(99, Math.floor(u.share * 100)) : 100;
  return {
    percent, low: percent >= 80, name: { plus: "Plus", pro: "Pro" }[u.plan] || "Free",
    // The big number, what stands below it, what is left of Free's taste of Zev, and the plan that gives more.
    amount: short(left || spare), rest: left ? `ярих хугацаа үлдсэн. ${day} сарын 1-нд дүүрнэ.` : null, next: { plus: "Pro", pro: null }[u.plan] === undefined ? "Plus" : { plus: "Pro", pro: null }[u.plan],
    taste: typeof u.zev_left !== "number" ? "" : u.zev_left > 0 ? `«Зэв ээ» үнэгүй ${u.zev_left} удаа үлдсэн.` : "Үнэгүй «Зэв ээ» дууссан. Plus-д хүссэнээрээ дуудна.",
    brief: left ? `${time(left)} үлдсэн` : spare ? `Өнөөдөр ${time(spare)}` : "Маргааш 1 минут",
    line: left ? `${time(left)} үлдсэн. ${day} сарын 1-нд шинэчлэгдэнэ.`
      : spare ? `Сарынх дууссан ч өнөөдөр ${time(spare)} ярьж болно.` : "Өнөөдрийнх дууссан. Маргааш 1 минут нэмэгдэнэ.",
  };
};
