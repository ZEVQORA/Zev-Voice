const { invoke } = window.__TAURI__.core, { listen } = window.__TAURI__.event;
const $ = (id) => document.getElementById(id), wave = voiceWave($("wave"), "#179bfc", 31);
for (const face of ["listen", "think", "happy"]) new Image().src = `gen/temuge_${face}.webp`;
let now, waited = false;
// A kept session shows up in a moment. Do not flash the sign-in form, and do not wait for long either.
setTimeout(() => { waited = true; draw(); }, 1200);
const note = (card, text, bad) => { const n = $(card).querySelector(".note"); if (!n) return; n.textContent = text; n.classList.toggle("bad", !!bad); };

const many = (n) => String(n).replace(/\B(?=(\d{3})+$)/g, "'");
const mac = /Mac/.test(navigator.userAgent);
document.documentElement.classList.toggle("mac", mac);
const sign = (k) => (mac && { Ctrl: "⌃", Alt: "⌥", Shift: "⇧", Super: "⌘" }[k]) || k;
const caps = (s) => s.split("+").map((k) => Object.assign(document.createElement("kbd"), { textContent: sign(k) }));

const CARDS = { speak: "speakkeys", edit: "editkeys", copied: "copykeys", letters: "letterkeys", ask: "askkeys" };

const WAYS = [["auto", "Автомат", "Хэл татвал илүү зөв танина, интернэтгүй ч ажиллана."], ["offline", "Зөвхөн офлайн", "Таны яриа төхөөрөмжөөс гарахгүй."], ["cloud", "Үүлэн үйлчилгээ", "Интернэт ашиглан яриаг танина."]];
async function draw() {
  now = await invoke("state");
  const signed = now.configured && now.ready;
  document.documentElement.dataset.theme = now.theme;
  document.documentElement.style.setProperty("--blue", now.color);
  wave.color(now.color);
  for (const b of $("colors").querySelectorAll("button")) { b.style.background = b.value; b.setAttribute("aria-pressed", b.value === now.color); }
  $("any").value = now.color;
  $("tiny").checked = now.small;
  $("homeagain").disabled = !now.moved;
  $("small").checked = now.style.small;
  $("open").checked = now.style.open;
  $("chips").replaceChildren(...now.style.words.map(([a, b], i) => Object.assign(document.createElement("button"), {
    textContent: `${a} → ${b}  ×`, title: "Арилгах", onclick: () => style({ words: now.style.words.filter((_, k) => k !== i) }) })));
  if (signed !== document.body.classList.contains("signed")) signed ? plan() : usage(null);
  document.body.classList.toggle("signed", signed);
  $("nav").hidden = !signed;
  if (!signed) go("speak");
  $("link").hidden = now.configured;
  $("sign").hidden = !now.configured || !!now.email || !(now.loaded || waited);
  $("wait").hidden = !now.configured || !now.email || now.ready;
  const may = now.agreed || now.hear === "offline"; // then nothing that is said is sent
  $("consent").hidden = !signed || may;
  $("agreed").checked = now.agreed;
  $("use").hidden = !signed || !may; $("nowhear").textContent = WAYS.find(([w]) => w === now.hear)[1];
  $("waitEmail").textContent = $("who").textContent = document.querySelector("[data-email]").textContent = now.email || "";
  $("nowcolor").style.background = now.color;
  $("proofbox").hidden = now.google; $("proof").required = !now.google;
  initial();
  $("sounds").checked = now.sounds;
  $("autostart").checked = now.autostart; $("spotrow").hidden = now.spot === null; $("spot").checked = !!now.spot;
  for (const [group, value] of [["modes", now.mode], ["themes", now.theme], ["scripts", now.script]]) for (const b of $(group).children) b.setAttribute("aria-pressed", b.value === value);
  for (const k of document.querySelectorAll("[data-keys]")) { k.hidden = !signed; k.replaceChildren(...caps(now.shortcut)); }
  document.querySelector("[data-editkeys]").replaceChildren(...caps(now.edit));
  for (const k of document.querySelectorAll("[data-letterkeys]")) k.replaceChildren(...caps(now.letters));
  for (const k of document.querySelectorAll("[data-copykeys]")) k.replaceChildren(...caps(now.copied));
  document.querySelector("[data-askkeys]").replaceChildren(...caps(now.ask));
  document.querySelector("[data-askline]").hidden = now.wayland;
  document.querySelector("[data-askshort]").textContent = now.ask.split("+").map(sign).join(mac ? "" : " + ");
  $("micname").textContent = now.mic[1] || "Автомат";
  $("howletters").hidden = $("howcopy").hidden = $("askkeys").hidden = $("editkeys").hidden = $("copykeys").hidden = $("letterkeys").hidden = now.wayland;
  document.querySelector("[value=how] em").textContent = `${document.querySelectorAll("#how li:not([hidden])").length} алхам`;
  $("scripts").lastElementChild.hidden = !now.follows;
  $("scripthint").textContent = { latin: "Маргааш уулзъя → Margaash uulzya", keyboard: "Гар чинь EN бол латинаар, МН бол кириллээр гарна" }[now.script] || "Маргааш уулзъя";
  for (const k of document.querySelectorAll("[data-short]")) k.textContent = now.shortcut.split("+").map(sign).join(mac ? "" : " + ");
  $("shorts").replaceChildren(...now.style.snippets.map(([a, b], i) => Object.assign(document.createElement("button"), {
    textContent: `${a} → ${b.length > 40 ? b.slice(0, 40) + "…" : b}  ×`, title: "Арилгах", onclick: () => style({ snippets: now.style.snippets.filter((_, k) => k !== i) }) })));
  $("fit").checked = now.style.fit;
  $("nsnips").textContent = now.style.snippets.length || "";
  $("nterms").textContent = now.style.words.length || "";
  $("isabout").textContent = now.style.about ? "✓" : ""; about();
  $("sync").checked = now.sync; $("synccard").hidden = !signed;
  for (const b of $("ages").children) b.setAttribute("aria-pressed", +b.value === now.style.age);
  $("facts").hidden = !signed || !now.words;
  $("facts").textContent = now.took ? `Сүүлд ${seconds(now.took)}-д бичлээ` : `Нийт ${many(now.words)} үг бичсэн`;
  $("words").textContent = `${many(now.words)} үг`;
  $("took").textContent = now.took ? seconds(now.took) : "–";
  $("tryout").placeholder = now.words ? "Энд дараад туршаад үзээрэй" : "Энд дар. Дараа нь товчоо дараад «Сайн уу, Тэмүгэ» гэж хэлээрэй";
  if ($("stage").dataset.phase === "idle") $("say").textContent = !signed ? "Чөлөөтэй ярь. Хялбар бич." : !may ? "Ярь. Бичвэр болно." : now.taken.includes("speak") && !now.wayland ? "Ярих товчоо солиорой" : "Хаана ч дараад ярь";
  slides();
  renew(now.update);
  // Another program was first: said where the shortcut stands, or it would only seem broken.
  if (!now.wayland) for (const what of now.taken) note(CARDS[what], say("shortcut_taken") + ". Өөрийг сонгоорой", true);
  $("lost").hidden = now.wayland || !now.taken.length;
  if (now.wayland) for (const card of ["keys", "speakkeys"]) note(card, "Wayland дээр товчоо системийн тохиргоондоо «zev-voice --toggle» командад, Зэвээс асуухыг «zev-voice --ask» командад холбоно. Бичвэр хуулагдана, Ctrl+V дарж оруулна.");
}

/** The running version, and the newer one when there is one. */
function renew(u) {
  if (!u) return;
  const ready = u.state === "ready" || (u.state === "failed" && u.version);
  $("fresh").hidden = !ready;
  $("fresh").querySelector("small").textContent = ready ? `${u.version} · Шинэчлэх` : "";
  $("running").textContent = `Zev Voice ${now.version}`;
  $("newer").textContent = u.state === "busy" ? "Түр хүлээнэ үү…" : u.state === "failed" ? (u.version ? "Шинэчилж чадсангүй. Дахин оролдоно уу" : "Шалгаж чадсангүй. Интернэтээ шалгана уу")
    : ready ? `${u.version} бэлэн. ${mac ? "Дараа нь микрофон, Accessibility-г дахин зөвшөөрнө" : "Апп хаагдаад өөрөө нээгдэнэ"}` : u.state === "newest" ? "Хамгийн шинэ хувилбар" : u.state === "store" ? "Microsoft Store шинэчилнэ" : "";
  $("look4").hidden = u.state === "store";
  $("ages").firstElementChild.hidden = u.state === "store"; // 18 and over there, like on the phones
  $("look4").textContent = ready ? "Шинэчлэх" : "Шалгах";
  $("look4").disabled = $("fresh").disabled = u.state === "busy";
  $("auto").hidden = !u.can;
  $("itself").checked = u.auto;
}
const update = (action) => invoke("update", { action }).then(draw);
$("fresh").onclick = () => update("install");
$("look4").onclick = () => update(now.update.version ? "install" : "look");
$("itself").onchange = (e) => update(e.target.checked ? "by_itself" : "by_hand");
listen("update", () => draw());

/** Puts the mark under what is chosen in a menu or a row of choices. The first time it is simply there. */
function slide(box) {
  const on = box.querySelector(":scope > [aria-current=page]:not(.month), :scope > [aria-pressed=true]");
  box.classList.add("slides");
  if (!on || !on.offsetWidth) return void (on || box.style.setProperty("--w", "0px"));
  const first = !box.style.getPropertyValue("--h");
  for (const [k, v] of [["--x", on.offsetLeft], ["--y", on.offsetTop], ["--w", on.offsetWidth], ["--h", on.offsetHeight]]) box.style.setProperty(k, `${v}px`);
  if (first) requestAnimationFrame(() => requestAnimationFrame(() => box.classList.add("moves")));
}
const slides = () => document.querySelectorAll(".modes, #nav").forEach(slide);
addEventListener("resize", slides);
document.fonts?.ready.then(slides);

const PAGES = [...document.querySelectorAll("#nav button[value]:not(.month)")].map((b) => b.value);
/** The menu a page belongs to, and how deep it lies there. */
function place(page) { let menu = page, deep = 0; for (let back; (back = $(menu).querySelector(".back")); deep++) menu = back.value; return [PAGES.indexOf(menu), deep]; }

/** Opens one page of the menu. */
function go(page) {
  if (document.body.dataset.page === "file" && page !== "file") stopFile();
  const [a, b] = [place(document.body.dataset.page), place(page)];
  if (document.body.dataset.page !== page) document.body.dataset.way = a[0] === b[0] ? Math.sign(b[1] - a[1]) : 0;
  document.body.dataset.page = page;
  for (const s of document.querySelectorAll(".page")) s.classList.toggle("now", s.id === page);
  let menu = page;
  for (let back; (back = $(menu).querySelector(".back")); ) menu = back.value; // a page behind a row belongs to that menu
  for (const b of $("nav").querySelectorAll("button[value]")) b.setAttribute("aria-current", b.value === menu ? "page" : "false");
  document.querySelector("main").scrollTop = 0;
  slides();
  if (page === "me" && now?.ready) plan();
  if (page === "about") arrived();
  if (page === "mics") microphones();
  if (page === "hear") hearing();
  if (page === "plans") { note("plans", ""); offers(); invoke("prices").catch(() => null).then((p) => { prices = p; asked = true; offers(); }); plan(); }
}
for (const b of document.querySelectorAll("#nav button[value], .open[value], .back")) b.onclick = () => go(b.value);

/** Runs one action with its card's buttons off, and shows what went wrong. */
async function act(card, work, done = "") {
  const buttons = $(card).querySelectorAll("button");
  buttons.forEach((b) => (b.disabled = true));
  note(card, "");
  try { await work(); note(card, done); } catch (code) { if (code !== "unconfirmed" || card === "wait") note(card, say(code), true); }
  buttons.forEach((b) => (b.disabled = false));
  await draw();
}
const account = (action) => invoke("account", { action, email: $("email").value, password: $("password").value });

/** The app gets the project's public key from our server by itself. */
async function connect() {
  $("again").disabled = true;
  $("linkTitle").textContent = "Холбогдож байна";
  $("linkText").textContent = "Zev Voice сервертэй холбогдож байна.";
  const ok = await invoke("connect").catch(() => false);
  $("again").disabled = false;
  if (!ok) $("linkTitle").textContent = "Холбогдсонгүй";
  if (!ok) $("linkText").textContent = "Одоогоор холбогдсонгүй. Интернэтээ шалгаад дахин оролдоно уу.";
  await draw();
}
$("again").onclick = connect;
$("team").onclick = () => { $("key").hidden = !$("key").hidden; if (!$("key").hidden) $("keyText").focus(); };
$("key").onsubmit = (e) => { e.preventDefault(); act("link", () => invoke("set_key", { key: $("keyText").value })); };

let side = "create";
function turn(to) {
  side = to;
  for (const b of $("side").children) b.setAttribute("aria-pressed", b.value === side);
  slide($("side"));
  const fresh = side === "create";
  $("enter").textContent = fresh ? "Үнэгүй бүртгүүлэх" : "Нэвтрэх";
  $("hint").textContent = fresh ? "Имэйлээр тань баталгаажуулах холбоос явуулна. Утсан дээрх Zev Voice-д мөн энэ бүртгэлээр орно." : "";
  $("password").autocomplete = fresh ? "new-password" : "current-password";
  $("reset").hidden = fresh;
  $("password").minLength = fresh ? 8 : 1;
  note("sign", "");
}
for (const b of $("side").children) b.onclick = () => turn(b.value);
$("sign").onsubmit = (e) => { e.preventDefault(); act("sign", async () => { try { await account(side); } catch (code) { if (code === "exists") turn("sign_in"); if (code === "unconfirmed") sent(); throw code; } finally { $("password").value = ""; } }).then(pause); };

/** Google's page opens in the browser and comes back to the app by itself. Not when the server says that it does not work.
    A computer that has just been turned on may not be on the network yet: then it asks again. */
(async function offered() {
  const there = await invoke("has_google").catch(() => null);
  $("google").hidden = there === false;
  if (there === null) setTimeout(offered, 5000);
})();
$("google").onclick = () => { note("sign", say("google_waits")); invoke("google").then(() => note("sign", ""), (code) => code !== "stopped" && note("sign", say(code), true)).then(draw); };

/** What is left of the month, as a voice wave: the blue bars are still to be spoken (Amount.java). */
for (const w of document.querySelectorAll("[data-amounts]")) for (let i = 0; i < 34; i++) {
  const bar = document.createElement("i"), tall = 0.16 + 0.8 * Math.abs(Math.sin(i * 0.52) * Math.sin(i * 0.19 + 0.7));
  bar.style.setProperty("--h", tall); bar.style.transitionDelay = `${i * 14}ms`; w.append(bar);
}
/** Free, Plus, Pro: what each gives and costs, and the way to have it. The payment page opens in the browser. */
let held = null, prices = null, asked = false;
const waiting = () => { const [id, since] = (localStorage.getItem("paying") || "").split("|").map(Number); return id && Date.now() - since < 172_800_000 ? id : 0; };
function offers() {
  const mine = held ? PLANS.ids.indexOf(held.plan) : -1;
  $("offers").replaceChildren(...PLANS.names.map((name, i) => {
    const card = document.createElement("section"), put = (tag, text, cls = "") => card.append(Object.assign(document.createElement(tag), { textContent: text, className: cls }));
    card.className = "card"; put("h2", name); if (i === mine) put("b", "Одоогийн багц", "plan");
    const cost = i && (prices || PLANS.usual)[PLANS.ids[i]]; put("b", PLANS.money(cost), "cost"); if (cost) card.lastChild.append(Object.assign(document.createElement("small"), { textContent: " / 30 хоног" }));
    put("p", `✓  ${PLANS.time[i]}`); put("p", `✓  ${PLANS.zev[i]}`); if (i && i === mine && held.until) put("p", PLANS.until(held.until), "hint");
    const caption = prices && now.ready && PLANS.button(i, Math.max(0, mine));
    if (caption) { put("button", caption, i === Math.max(1, mine) ? "go" : "plain"); card.lastChild.onclick = () => act("plans", async () => { localStorage.setItem("paying", `${await invoke("buy", { plan: PLANS.ids[i] })}|${Date.now()}`); }).then(offers); }
    return card;
  }));
  $("checkpaid").hidden = !waiting(); $("checkpaid").textContent = PLANS.check;
  $("buying").textContent = prices ? PLANS.open : asked ? PLANS.shut : "";
}
/** Back from the browser: was it paid? Asked by itself when the window is used again. */
async function settle(tell) {
  if (!waiting() || !now?.ready) return;
  try {
    const got = await invoke("paid", { number: waiting() });
    if (got) { localStorage.removeItem("paying"); await plan(); note("plans", `${PLANS.names[PLANS.ids.indexOf(got)]} нээгдлээ. Баярлалаа!`); } else if (tell) note("plans", PLANS.unpaid);
  } catch (code) { if (tell) note("plans", say(code), true); }
}
$("checkpaid").onclick = () => settle(true);
addEventListener("focus", () => { settle(false); if (document.body.dataset.page === "about") arrived(); });
listen("page", ({ payload }) => now?.ready && go(payload));

/** In the menu all the time, so that it never ends by surprise. */
function usage(u) {
  const m = u && month(u); held = u; $("nowplan").textContent = m ? m.name : ""; if (document.body.dataset.page === "plans") offers();
  $("month").hidden = !m;
  $("plan").textContent = m ? m.name : "";
  $("used").textContent = m ? m.amount : "–";
  $("line").textContent = m ? m.rest || m.line : "Интернэтэд холбогдоход харагдана.";
  $("taste").textContent = m ? m.taste : "";
  $("grow").hidden = !m?.next || !(m.taste || m.low);
  $("more").textContent = `${m?.next} үзэх`;
  for (const w of document.querySelectorAll("[data-amounts]")) {
    w.classList.toggle("low", !!m?.low);
    requestAnimationFrame(() => [...w.children].forEach((bar, i) => bar.classList.toggle("on", !!m && i < (34 * (100 - m.percent)) / 100)));
  }
  if (m) $("month").querySelector("[data-amount]").textContent = m.amount;
}
$("more").onclick = () => go("plans");
for (const b of document.querySelectorAll("[data-web]")) b.onclick = () => invoke("web", { page: b.dataset.web });
const plan = async () => usage(now.ready && (await invoke("plan").catch(() => null)));
$("reset").onclick = () => $("email").reportValidity() && act("sign", () => { note("sign", "Түр хүлээнэ үү…"); return account("reset"); }, "Нууц үг солих холбоосыг имэйлээр явууллаа");
$("confirm").onclick = () => act("wait", () => account("confirm"));
/** A letter has just gone: a second one makes no sense for half a minute. */
let again = 0;
const pause = () => { const left = Math.ceil((again - Date.now()) / 1000), b = $("resend"); b.disabled = left > 0; b.textContent = left > 0 ? `Дахин явуулах (${left})` : "Дахин явуулах"; if (left > 0) setTimeout(pause, 1000); };
const sent = () => { again = Date.now() + 30_000; };
$("resend").onclick = () => act("wait", async () => { await account("resend"); sent(); }, "Дахин явууллаа").then(pause);
/** Signing out. What was written down or learned stays on this computer unless the person says otherwise. */
const leave = async (card, action) => { localStorage.removeItem("paying"); await act(card, () => account(action)); asks(false); };
const asks = (on) => { $("parting").hidden = !on; $("leave").hidden = on; };
$("out").onclick = () => { const s = now.style; s.words.length || s.snippets.length || s.age || s.forms.length || s.emoji.length || s.length ? asks(true) : leave("leave", "sign_out"); };
$("outkeep").onclick = () => leave("parting", "sign_out");
$("outclean").onclick = () => leave("parting", "sign_out_clean");
$("outstay").onclick = () => asks(false);
const agree = (yes) => invoke("agree", { yes }).then(draw).then(() => hearing());
$("yes").onclick = () => agree(true);
$("agreed").onchange = (e) => agree(e.target.checked);
const parting = (on) => { $("goodbye").hidden = !on; $("leave").hidden = on; $("proof").value = ""; if (on && !now.google) $("proof").focus(); };
$("gone").onclick = () => parting(true);
$("stay").onclick = () => parting(false);
$("goodbye").onsubmit = (e) => { e.preventDefault(); act("goodbye", async () => { try { await invoke("account", { action: "delete", email: "", password: $("proof").value }); parting(false); } finally { $("proof").value = ""; } }); };
const look = async (change) => { await invoke("set_look", { theme: now.theme, color: now.color, small: now.small, home: false, ...change }); await draw(); };
for (const b of $("scripts").children) b.onclick = () => invoke("set_script", { script: b.value }).then(draw);
for (const b of $("themes").children) b.onclick = () => look({ theme: b.value });
for (const b of $("colors").querySelectorAll("button")) b.onclick = () => look({ color: b.value });
$("any").onchange = (e) => look({ color: e.target.value });
$("tiny").onchange = (e) => look({ small: e.target.checked });
$("homeagain").onclick = () => look({ home: true });

let pet = null;
const face = (name) => pet || `gen/temuge_${name}.webp`;
async function friend() {
  pet = await invoke("pet", { whose: "pet" });
  $("temuge").src = $("petnow").src = face("wink");
  $("petback").hidden = !pet;
}
/** Who is signed in: their own picture, or the first letter. It stays on this computer. */
let photo = null;
const initial = () => { for (const p of document.querySelectorAll("[data-photo]")) { p.textContent = photo ? "" : (now?.email || "?")[0].toUpperCase(); p.style.backgroundImage = photo ? `url(${photo})` : ""; } };
async function portrait() {
  photo = await invoke("pet", { whose: "me" });
  $("photoback").hidden = !photo;
  initial();
}
$("petpick").onclick = () => $("petfile").click();
$("petback").onclick = () => invoke("set_pet", { whose: "pet", picture: "" }).then(friend);
$("photopick").onclick = () => $("photofile").click();
$("photoback").onclick = () => invoke("set_pet", { whose: "me", picture: "" }).then(portrait);
/** Makes a small PNG of the chosen picture. Square: for the round place of the profile picture. */
async function shrink({ target }, side, square) {
  const file = target.files[0];
  target.value = "";
  if (!file) return null;
  const address = await new Promise((done) => { const r = new FileReader(); r.onload = () => done(r.result); r.readAsDataURL(file); });
  const picture = Object.assign(new Image(), { src: address });
  try { await picture.decode(); } catch { return null; }
  const { width: w, height: h } = picture, scale = square ? side / Math.min(w, h) : Math.min(1, side / Math.max(w, h)), c = document.createElement("canvas");
  c.width = square ? side : Math.max(1, w * scale); c.height = square ? side : Math.max(1, h * scale);
  c.getContext("2d").drawImage(picture, (c.width - w * scale) / 2, (c.height - h * scale) / 2, w * scale, h * scale);
  return c.toDataURL("image/png");
}
const keepPicture = async (whose, picture, then) => { if (picture) await invoke("set_pet", { whose, picture }).catch(() => {}); then(); };
$("petfile").onchange = async (e) => keepPicture("pet", await shrink(e, 420), friend);
$("photofile").onchange = async (e) => keepPicture("me", await shrink(e, 256, true), portrait);

const style = async (change) => { await invoke("set_style", { style: { ...now.style, ...change } }); await draw(); };
$("small").onchange = (e) => style({ small: e.target.checked });
$("open").onchange = (e) => style({ open: e.target.checked });
$("pair").onsubmit = (e) => {
  e.preventDefault();
  const [a, b] = [$("heard").value.trim(), $("write").value.trim()];
  style({ words: [...now.style.words.filter(([h]) => h.toLowerCase() !== a.toLowerCase()), [a, b]] });
  e.target.reset(); $("heard").focus();
};
$("fit").onchange = (e) => style({ fit: e.target.checked });
$("short").onsubmit = (e) => {
  e.preventDefault();
  style({ snippets: [...now.style.snippets, [$("brief").value, $("full").value]] });
  e.target.reset(); $("brief").focus();
};
/** «Миний тухай»: typed here, or brought from the assistant that knows the user. It goes along only when Zev writes. */
let gone = false, shown = null, came = false;
const about = () => {
  const text = $("abouttext"), known = now.style.about || "";
  if (shown !== known) text.value = shown = known;
  const written = text.value.trim();
  $("aboutsay").textContent = came && written ? "AI-аас чинь чиний тухай шинэ бичвэр ирлээ. Уншаад зөв бол хадгал." : gone && !written ? "Асуулт хуулагдлаа. Тэнд буулгаад илгээ. Хариуг нь хуулаад энд буцаж ир." : "Zev чамайг таньдаг болбол хариуг чинь чам шиг бичнэ. Чамайг мэддэг AI-аас асуугаад авчир.";
  $("aboutwho").hidden = gone || !!written; $("aboutpaste").hidden = !gone || !!written;
  $("aboutkeep").hidden = !written || written === known; $("aboutdrop").hidden = !known || !$("aboutkeep").hidden; $("aboutnot").hidden = !came || $("aboutkeep").hidden;
};
$("abouttext").oninput = () => { note("about", ""); about(); };
for (const b of $("aboutwho").children) b.onclick = async () => { gone = await invoke("ask_about", { who: b.textContent }); note("about", gone ? "" : "Нээж чадсангүй", !gone); about(); };
$("aboutpaste").onclick = async () => {
  const text = await invoke("about_copied");
  if (!text) return note("about", "Эхлээд хариугаа хуулаарай", true);
  $("abouttext").value = text; note("about", ""); about();
};
/** Sent by their assistant through the link they added there. Kept only by a tap, and then it goes from the server. */
const arrived = async () => {
  const text = now?.ready && (await invoke("about_came").catch(() => null)), known = now.style.about || "";
  if (!text || $("abouttext").value.trim() !== known) return;
  came = true; if (text === known) return readit();
  $("abouttext").value = text; note("about", ""); about();
};
const readit = () => { if (came) { came = false; invoke("about_read"); } };
$("aboutnot").onclick = () => { readit(); shown = null; about(); };
$("aboutkeep").onclick = async () => { gone = false; readit(); await style({ about: $("abouttext").value.trim() }); note("about", "Хадгаллаа"); };
$("aboutdrop").onclick = async () => { gone = false; await style({ about: "" }); note("about", "Устгалаа"); };
/** Looks at the user's own messages here on the computer. A few counts are kept, never the messages. */
$("learn").onclick = async () => {
  if (!(await invoke("learn", { text: $("sample").value || " ", age: 0 }))) return note("own", "Дор хаяж 3 мессеж тавина уу", true);
  $("sample").value = "";
  await draw();
  const s = now.style, own = [...s.forms, ...s.emoji].join(" ");
  note("own", `Сурлаа: ${s.small ? "жижиг" : "том"} үсгээр эхэлнэ, төгсгөлд цэг ${s.open ? "тавихгүй" : "тавина"}${own ? `, ${own}` : ""}.`);
};
for (const b of $("ages").children) b.onclick = async () => { await invoke("learn", { text: "", age: +b.value === now.style.age ? 0 : +b.value }); note("own", ""); await draw(); };
$("sync").onchange = async (e) => {
  const on = e.target.checked, done = await invoke("set_sync", { on });
  note("synccard", !done ? "Одоо болсонгүй. Дараа дахин оролдоно уу" : on ? "Ижил боллоо" : "Серверээс арчлаа", !done);
  await draw();
};
listen("lists", draw);

async function options(change) {
  try { await invoke("set_options", { mode: now.mode, sounds: now.sounds, spot: now.spot !== false, autostart: now.autostart, ...change }); } catch (code) { note("feel", say(code), true); }
  await draw();
}
for (const b of $("modes").children) b.onclick = () => options({ mode: b.value });
$("sounds").onchange = (e) => options({ sounds: e.target.checked });
$("spot").onchange = (e) => options({ spot: e.target.checked });
$("autostart").onchange = (e) => options({ autostart: e.target.checked });

/** What is plugged in now. One that was chosen and is not there keeps its place in the list. */
async function microphones() {
  const all = await invoke("mics").catch(() => []), [id, name] = now.mic, gone = id && !all.some(([i]) => i === id);
  $("miclist").replaceChildren(...[["", "Автомат", "Компьютерын сонгосон микрофон"], ...all, ...(gone ? [[id, name, "Одоо холбогдоогүй. Автоматаар солигдоно"]] : [])].map(([i, n, about]) => {
    const b = Object.assign(document.createElement("button"), { className: "line pick", onclick: () => invoke("set_mic", { id: i, name: i && n }).then(draw).then(microphones) });
    const text = Object.assign(document.createElement("span"), { textContent: n });
    if (about) text.append(Object.assign(document.createElement("small"), { textContent: about }));
    b.append(text); b.setAttribute("role", "radio"); b.setAttribute("aria-checked", i === id);
    return b;
  }));
  $("michint").textContent = all.length ? "" : "Микрофон олдсонгүй. Залгаад энэ хуудсыг дахин нээнэ үү.";
}

/** «Бичлэгийг бичвэр болгох»: the WebView reads the file and brings its sound down to what speech needs, file.rs cuts and
    sends it. Nothing is kept: leaving the page, «Болих» and another file free the sound and the text. */
const RATE = 16000, LONGEST = 601, HEAVY = 200 << 20, PART = 20 * RATE;
const clock = (s) => `${Math.floor(s / 60)}:${String(Math.floor(s % 60)).padStart(2, "0")}`;
let whole = "", gist = ""; // the text, and the same in a few lines once asked for
let run = Date.now(), record = null; // the number of the file on the page, also in file.rs, and how much of it is done

/** What the page shows. `step`: pick, work or done. `again`: the missing part can be asked for once more. */
function paper(step, { text = "", note: code = "", again = false } = {}) {
  const work = step === "work";
  $("filepick").hidden = step !== "pick"; $("filestop").hidden = !work; $("fileother").hidden = step !== "done";
  $("fileagain").hidden = !again; $("filecopy").hidden = step !== "done" || !text;
  whole = text; gist = ""; $("fileless").hidden = step !== "done" || again || text.length < 400 || text.length > 16000; $("fileless").disabled = false; $("fileless").textContent = "Гол санааг нь харах";
  $("filecopy").className = again ? "plain" : "go"; $("filecopy").textContent = "Хуулах";
  $("filesay").hidden = step === "done"; $("filefar").hidden = !work;
  if (step === "pick") $("filesay").textContent = "Дуут мессеж эсвэл бичлэгээ сонгоно уу. 10 минут хүртэл.";
  words(text); note("filecard", code && say(code), true);
}
function words(text) {
  const t = $("filetext"), low = t.scrollHeight - t.scrollTop - t.clientHeight < 30;
  t.textContent = text; t.hidden = !text;
  if (low && !$("filefar").hidden) t.scrollTop = t.scrollHeight; // the newest words, unless the person reads further up
}
function far(done, all) {
  $("filesay").textContent = all ? `Сонсож байна… ${clock(Math.min(done, all))} / ${clock(all)}` : "Сонсож байна…";
  $("filefar").style.setProperty("--far", all ? Math.min(1, done / all) : 0);
  $("filefar").setAttribute("aria-valuenow", all ? Math.round((100 * done) / all) : 0);
}
function stopFile() { record = null; paper("pick"); invoke("file_close", { turn: ++run }); }

/** How long it lasts, without reading it all. NaN: this cannot be known. */
const lasts = (file) => new Promise((done) => {
  const a = new Audio(), url = URL.createObjectURL(file), late = setTimeout(() => end(NaN), 8000);
  const end = (s) => { clearTimeout(late); a.onloadedmetadata = a.ondurationchange = a.onerror = null; a.removeAttribute("src"); a.load(); URL.revokeObjectURL(url); done(s); };
  a.preload = "metadata"; a.onerror = () => end(NaN);
  a.ondurationchange = () => Number.isFinite(a.duration) && end(a.duration);
  a.onloadedmetadata = () => { a.ondurationchange(); if (a.duration === Infinity) a.currentTime = 1e7; }; // made by a browser: the length is known only at its end
  a.src = url;
});
/** Its sound at 16 kHz: a context of that rate converts while it decodes, the original never stays in memory. */
const sounds = async (file) => new OfflineAudioContext(1, 1, RATE).decodeAudioData(await file.arrayBuffer()).catch(() => { throw "file_unread"; });

/** Gives the sound to file.rs, one channel, a part at a time. */
async function hand(file, turn, mine) {
  const seconds = await lasts(file);
  if (!mine()) return;
  if (seconds > LONGEST) throw "file_long";
  // A file that does not say how long it is could fill the memory: then only what is about as large as a voice message.
  if (file.size > (seconds >= 0 ? HEAVY : 5 << 20)) throw "file_unread";
  far(0, seconds);
  const [sound] = await Promise.all([sounds(file), invoke("file_open", { turn })]);
  if (!mine()) return;
  if (sound.duration > LONGEST) throw "file_long";
  for (let at = 0, n = sound.numberOfChannels; at < sound.length; at += PART) {
    const mono = new Float32Array(Math.min(PART, sound.length - at));
    for (let c = 0; c < n; c++) { const one = sound.getChannelData(c); for (let i = 0; i < mono.length; i++) mono[i] += one[at + i] / n; }
    await invoke("file_sound", mono.buffer, { headers: { turn: String(turn) } });
    if (!mine()) return;
  }
  record = { done: 0, all: sound.duration };
}
async function begin(file) {
  if (now?.hear !== "offline" && (!now?.ready || !now.agreed)) return go("speak"); // where the sign-in and the question about sending are
  const id = ++run, mine = () => id === run;
  record = null; paper("work"); far(0, 0);
  try { await hand(file, id, mine); } catch (code) {
    if (!mine()) return;
    stopFile();
    if (["not_configured", "unauthorized", "unconfirmed", "not_agreed"].includes(code)) return go("speak");
    return paper("pick", { note: typeof code === "string" && WORDS[code] ? code : "file_unread" });
  }
  if (mine()) hear();
}
/** Sends what has no text yet. Called again by «Дахин оролдох». */
async function hear() {
  const id = run, r = await invoke("file_read", { turn: id }).catch(() => ({ text: $("filetext").textContent, failed: "engine_error" }));
  if (id !== run || !r) return;
  if (r.usage) usage(r.usage);
  const code = r.failed, nobody = ["no_speech_recognized", "silent"].includes(code), empty = code === "quota_exceeded" && !r.text;
  if (nobody || empty) { stopFile(); return paper("pick", { note: nobody ? "file_silent" : code }); }
  paper("done", { text: r.text, note: code || "", again: !!code && code !== "quota_exceeded" });
}
listen("file", ({ payload: { turn, done, text } }) => { if (record && turn === run && !$("filefar").hidden) { far(record.done = done, record.all); words(text); } });
listen("closed", () => document.body.dataset.page === "file" && go("keys"));
$("filepick").onclick = $("fileother").onclick = () => (now.agreed || now.hear === "offline" ? $("filefile").click() : go("speak"));
$("filefile").onchange = ({ target }) => { const [file] = target.files; if (file) begin(file); target.value = ""; };
$("filestop").onclick = stopFile;
$("fileagain").onclick = () => { const text = $("filetext").textContent; paper("work", { text }); far(record.done, record.all); hear(); };
$("filecopy").onclick = async () => {
  const b = $("filecopy"), ok = await invoke("file_copy", { text: $("filetext").textContent }).catch(() => false);
  if (!ok) return note("filecard", say(""), true);
  b.textContent = "Хуулсан"; clearTimeout(b.late); b.late = setTimeout(() => (b.textContent = "Хуулах"), 2000);
};
$("fileless").onclick = async () => {
  const b = $("fileless"), id = run, long = whole, full = b.textContent === "Бүтнээр нь харах";
  note("filecard", "", true);
  if (!full && !gist) {
    b.disabled = true; b.textContent = "Товчилж байна…";
    const [made, wrong] = await invoke("file_gist", { text: long }).then((t) => [t, null], (code) => ["", code]);
    if (id !== run || long !== whole) return;
    b.disabled = false; b.textContent = "Гол санааг нь харах";
    if (wrong) return note("filecard", say(wrong), true);
    gist = made;
  }
  words(full ? whole : gist); b.textContent = full ? "Гол санааг нь харах" : "Бүтнээр нь харах";
};
/** «Яриа таних горим»: the same page and words as in the phones. */
const LANGS = { mn: "Монгол", en: "English", ru: "Русский" };
let voices;
const pick = (group, text, about, on, click) => { const b = document.createElement("button"), s = document.createElement("span"); b.className = "line pick"; b.setAttribute("role", "radio"); b.setAttribute("aria-checked", on); s.textContent = text; if (about) s.append(Object.assign(document.createElement("small"), { textContent: about })); b.append(s); b.onclick = click; group.append(b); };
/** Mongolian is there from the start: it comes by itself once the person said yes, and is left alone when they stopped it or took it off. */
let began = false, here = false;
const left = (pack) => pack === "mn" && localStorage.setItem("better", "1");
function better(mn) {
  const coming = !!mn && mn.coming !== null, wanted = !!mn && now.agreed && now.hear !== "cloud" && !mn.ready && !localStorage.getItem("better");
  here = mn?.ready ? here : coming;
  $("better").hidden = !coming && !(wanted && mn.failed) && !(here && mn?.ready); $("betterrow").hidden = !mn?.failed || coming;
  $("betterhow").textContent = coming ? `Татаж байна… ${mn.coming}%` : mn?.failed ? say(mn.failed) : "Монгол хэл бэлэн боллоо.";
  $("betteryes").onclick = () => invoke("voice_file", { action: "get", pack: "mn" }); $("betterno").onclick = () => { left("mn"); hearing(); };
  if (wanted && !coming && !began) { began = true; invoke("voice_file", { action: "get", pack: "mn" }); }
}
async function hearing(all) {
  voices = all || await invoke("voice_list");
  document.querySelector('.open[value="hear"]').hidden = !voices;
  if (!voices) return;
  better(voices.find((v) => v.pack === "mn"));
  const ways = $("hearways"), which = $("voicepick"), files = $("voicefiles"), here = voices.filter((v) => v.ready).flatMap((v) => v.langs), set = async (hear, voice) => { await invoke("set_hear", { hear, voice }); await draw(); hearing(); };
  ways.replaceChildren(); which.replaceChildren(); files.replaceChildren();
  for (const [way, name, about] of WAYS) pick(ways, name, about, way === now.hear, () => set(way, now.voice));
  $("voicehead").hidden = which.hidden = here.length < 2;
  for (const l of ["", ...here]) pick(which, LANGS[l] || "Автоматаар таних", "", l === (here.includes(now.voice) ? now.voice : ""), () => set(now.hear, l));
  for (const v of voices) {
    const line = document.createElement("div"), s = document.createElement("span"), b = document.createElement("button"), coming = v.coming !== null;
    line.className = "line"; s.textContent = v.langs.map((l) => LANGS[l] || l).join(", "); b.className = "plain";
    s.append(Object.assign(document.createElement("small"), { textContent: coming ? `Татаж байна… ${v.coming}%` : v.ready ? "Бэлэн" : v.failed ? say(v.failed) : `${Math.max(1, Math.round(v.bytes / 1e6))} MB` }));
    b.textContent = coming ? "Болих" : v.ready ? "Устгах" : v.failed ? "Дахин" : "Татах";
    b.onclick = async () => {
      if (v.ready && !b.sure) { b.sure = true; b.textContent = "Устгах уу?"; return setTimeout(() => { b.sure = false; if (b.isConnected) b.textContent = "Устгах"; }, 4000); }
      if (coming || v.ready) left(v.pack);
      await invoke("voice_file", { action: coming ? "stop" : v.ready ? "remove" : "get", pack: v.pack }); if (coming || v.ready) hearing();
    };
    line.append(s, b); files.append(line);
  }
  $("hearhint").textContent = now.hear === "offline" && !here.length ? "Офлайн ярихын тулд дээрээс хэлээ татна уу." : "Офлайн яриа ч ярих хугацаанаас хасагдана. Монгол яриан дунд англи үг олон бол онлайн нь илүү зөв бичнэ.";
}
listen("voices", ({ payload }) => hearing(payload));
/** A file dropped anywhere else would open in place of the app. */
for (const what of ["dragover", "dragleave", "drop"]) addEventListener(what, (e) => {
  if (!e.dataTransfer?.types.includes("Files")) return;
  e.preventDefault();
  const here = document.body.dataset.page === "file" && $("filefar").hidden;
  e.dataTransfer.dropEffect = here ? "copy" : "none";
  $("filecard").classList.toggle("over", here && what === "dragover");
  if (here && what === "drop" && e.dataTransfer.files[0]) begin(e.dataTransfer.files[0]);
});
paper("pick");

/** The next key combination becomes the shortcut. Keys are read by position, so a Cyrillic layout does not matter. */
function choose(card, what) {
  note(card, "Шинэ товчоо дарна уу. Жишээ нь " + (mac ? "⌃⌥Z" : "Ctrl+Alt+Z") + " эсвэл F9");
  const stop = () => { removeEventListener("keydown", read, true); removeEventListener("blur", stop); };
  const read = (e) => {
    e.preventDefault(); e.stopPropagation();
    if (/^(Control|Alt|Shift|Meta|OS)/.test(e.code) || !e.code) return;
    stop();
    if (e.code === "Escape") return note(card, "");
    const mods = [e.ctrlKey && "Ctrl", e.altKey && "Alt", e.shiftKey && "Shift", e.metaKey && "Super"].filter(Boolean);
    const plain = /^F\d+$/.test(e.code);
    if (!plain && !mods.some((m) => m !== "Shift")) return note(card, (mac ? "⌃, ⌥, ⌘" : "Ctrl, Alt") + " эсвэл F1–F12 товч оруулна уу", true);
    const shortcut = [...mods, e.code.replace(/^(Key|Digit)/, "")].join("+");
    act(card, () => invoke("set_shortcut", { shortcut, what }), "Солилоо");
  };
  addEventListener("keydown", read, true);
  addEventListener("blur", stop);
}
/** The window follows what the shortcut does, wherever it was pressed. */
const STAGE = {
  listening: ["listen", "Сонсож байна", "live"], writing: ["think", "Бичиж байна", "think"],
  cyrillic: ["happy", "Кирилл боллоо", "idle"], latin: ["happy", "Латин боллоо", "idle"],
  changed: ["happy", "Засчихлаа", "idle"], look: ["happy", "Засчихлаа", "idle"], check: ["happy", "Орууллаа", "idle"], cut: ["wink", "Хязгаар дууслаа", "idle"],
  done: ["happy", "Орууллаа", "idle"], raw: ["happy", "Орууллаа", "idle"], copied: ["happy", "Хууллаа", "idle"],
};
listen("bubble", ({ payload: { phase, usage: now } }) => {
  if (now) usage(now);
  const [pose, title, kind] = STAGE[phase] || ["wink", null, "idle"];
  $("stage").dataset.phase = title ? phase : "idle";
  $("temuge").src = face(pose);
  wave.mode(kind);
  if (title && title !== $("say").textContent) { $("say").textContent = title; $("say").classList.remove("new"); void $("say").offsetWidth; $("say").classList.add("new"); }
  if (kind === "idle") draw();
});
listen("level", ({ payload }) => $("stage").dataset.phase === "listening" && wave.push(payload));
$("change").onclick = () => choose("speakkeys", "speak");
$("changeedit").onclick = () => choose("editkeys", "edit");
$("changecopy").onclick = () => choose("copykeys", "copied");
$("changeask").onclick = () => choose("askkeys", "ask");
$("changeletters").onclick = () => choose("letterkeys", "letters");
addEventListener("focus", () => { draw(); if (document.body.dataset.page === "mics") microphones(); });
// The Mac puts a screenshot on the clipboard only with Control, Windows with Win+Shift+S.
$("shothint").textContent = mac ? "screenshot (⌃⇧⌘4)" : /Windows/.test(navigator.userAgent) ? "screenshot (Win+Shift+S)" : "screenshot";
turn(side);
friend();
portrait();
draw().then(() => { now.configured || connect(); hearing(); });
invoke("restore").then(draw);
