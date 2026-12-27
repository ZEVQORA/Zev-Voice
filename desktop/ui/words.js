// Error codes from the app and the server, in plain words.
const WORDS = {
  not_configured: "Сервертэй холбогдоогүй байна",
  unauthorized: "Эхлээд нэвтэрнэ үү",
  unconfirmed: "Имэйлээ баталгаажуулна уу",
  wrong_password: "Имэйл эсвэл нууц үг буруу байна",
  exists: "Энэ имэйл бүртгэлтэй байна. Нэвтэрнэ үү",
  weak_password: "Нууц үг хэт богино байна",
  bad_email: "Имэйл хаягаа шалгана уу",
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
  edit_failed: "Болсонгүй. Бичвэр хэвээрээ. Өөрөөр хэлээд үзээрэй",
  nothing_kept: "Дахин бичих яриа алга",
  silent: "Микрофон чимээгүй байна",
  microphone_unavailable: "Микрофон нээгдсэнгүй",
  clipboard: "Бичвэрийг оруулж чадсангүй",
  undo: "Цонх солигдсон тул устгаж чадсангүй",
  shortcut_taken: "Энэ товчийг өөр апп ашиглаж байна",
  autostart: "Автомат асаалтыг өөрчилж чадсангүй",
};
const say = (code) => WORDS[code] || "Болсонгүй. Дахин оролдоно уу";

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
