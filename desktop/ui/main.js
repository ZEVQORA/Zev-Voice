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
  $("use").hidden = !signed;
  $("waitEmail").textContent = $("who").textContent = now.email || "";
  $("sounds").checked = now.sounds;
  $("autostart").checked = now.autostart;
  for (const [group, value] of [["modes", now.mode], ["themes", now.theme], ["scripts", now.script]]) for (const b of $(group).children) b.setAttribute("aria-pressed", b.value === value);
  for (const k of document.querySelectorAll("[data-keys]")) { k.hidden = !signed; k.replaceChildren(...caps(now.shortcut)); }
  document.querySelector("[data-editkeys]").replaceChildren(...caps(now.edit));
  document.querySelector("[data-letterkeys]").replaceChildren(...caps(now.letters));
  $("editkeys").hidden = $("letterkeys").hidden = now.wayland;
  $("scripts").lastElementChild.hidden = !now.follows;
  $("scripthint").textContent = { latin: "Маргааш уулзъя → Margaash uulzya", keyboard: "Гар чинь EN бол латинаар, МН бол кириллээр гарна" }[now.script] || "Маргааш уулзъя";
  for (const k of document.querySelectorAll("[data-short]")) k.textContent = now.shortcut.split("+").map(sign).join(mac ? "" : " + ");
  $("shorts").replaceChildren(...now.style.snippets.map(([a, b], i) => Object.assign(document.createElement("button"), {
    textContent: `${a} → ${b.length > 40 ? b.slice(0, 40) + "…" : b}  ×`, title: "Арилгах", onclick: () => style({ snippets: now.style.snippets.filter((_, k) => k !== i) }) })));
  $("fit").checked = now.style.fit;
  $("sync").checked = now.sync; $("synccard").hidden = !signed;
  for (const b of $("ages").children) b.setAttribute("aria-pressed", +b.value === now.style.age);
  $("facts").hidden = !signed || !now.words;
  $("facts").textContent = now.took ? `Сүүлд ${seconds(now.took)}-д бичлээ` : `Нийт ${many(now.words)} үг бичсэн`;
  $("words").textContent = `${many(now.words)} үг`;
  $("took").textContent = now.took ? seconds(now.took) : "–";
  $("tryout").placeholder = now.words ? "Энд дараад туршаад үзээрэй" : "Энд дар. Дараа нь товчоо дараад «Сайн уу, Тэмүгэ» гэж хэлээрэй";
  if ($("stage").dataset.phase === "idle") $("say").textContent = signed ? "Хаана ч дараад ярь" : "Ярь. Бичвэр болно.";
  renew(now.update);
  if (now.problem) note("keys", say(now.problem) + ". Өөр товч сонгоно уу", true);
  if (now.wayland) note("keys", "Wayland дээр товчоо системийн тохиргоондоо «zev-voice --toggle» командад холбоно. Бичвэр хуулагдана, Ctrl+V дарж оруулна.");
}

/** The running version, and the newer one when there is one. */
function renew(u) {
  if (!u) return;
  const ready = u.state === "ready" || (u.state === "failed" && u.version);
  $("fresh").hidden = !ready;
  $("fresh").querySelector("small").textContent = ready ? `${u.version} · Шинэчлэх` : "";
  $("running").textContent = `Zev Voice ${now.version}`;
  $("newer").textContent = u.state === "busy" ? "Түр хүлээнэ үү…" : u.state === "failed" ? (u.version ? "Шинэчилж чадсангүй. Дахин оролдоно уу" : "Шалгаж чадсангүй. Интернэтээ шалгана уу")
    : ready ? `${u.version} бэлэн. ${mac ? "Дараа нь микрофон, Accessibility-г дахин зөвшөөрнө" : "Апп хаагдаад өөрөө нээгдэнэ"}` : u.state === "newest" ? "Хамгийн шинэ хувилбар" : "";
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

/** Opens one page of the menu. */
function go(page) {
  document.body.dataset.page = page;
  for (const b of $("nav").querySelectorAll("button[value]")) b.setAttribute("aria-current", b.value === page ? "page" : "false");
  document.querySelector("main").scrollTop = 0;
  if (page === "me" && now?.ready) plan();
}
for (const b of $("nav").querySelectorAll("button[value]")) b.onclick = () => go(b.value);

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
  const fresh = side === "create";
  $("enter").textContent = fresh ? "Үнэгүй бүртгүүлэх" : "Нэвтрэх";
  $("hint").textContent = fresh ? "Имэйлээр тань баталгаажуулах холбоос явуулна. Утсан дээрх Zev Voice-д мөн энэ бүртгэлээр орно." : "";
  $("password").autocomplete = fresh ? "new-password" : "current-password";
  $("reset").hidden = fresh;
  $("password").minLength = fresh ? 8 : 1;
  note("sign", "");
}
for (const b of $("side").children) b.onclick = () => turn(b.value);
$("sign").onsubmit = (e) => { e.preventDefault(); act("sign", async () => { try { await account(side); } catch (code) { if (code === "exists") turn("sign_in"); throw code; } finally { $("password").value = ""; } }); };

/** How full the month is: in the menu all the time, so that it never ends by surprise. */
function usage(u) {
  const m = u && month(u);
  $("month").hidden = !m;
  $("plan").textContent = m ? m.name : "";
  $("used").textContent = m ? `${m.percent}%` : "Одоогоор харагдахгүй байна";
  $("line").textContent = m ? m.line : "";
  for (const bar of document.querySelectorAll("[data-meter]")) {
    bar.hidden = !m;
    bar.classList.toggle("low", !!m?.low);
    if (m) requestAnimationFrame(() => (bar.firstElementChild.style.transform = `scaleX(${Math.max(0.02, m.percent / 100)})`));
  }
  if (!m) return;
  $("month").querySelector("[data-share]").textContent = `${m.percent}%`;
  $("month").querySelector("[data-brief]").textContent = m.brief;
}
const plan = async () => usage(now.ready && (await invoke("plan").catch(() => null)));
$("reset").onclick = () => $("email").reportValidity() && act("sign", () => account("reset"), "Нууц үг солих холбоосыг имэйлээр явууллаа");
$("confirm").onclick = () => act("wait", () => account("confirm"));
$("resend").onclick = () => act("wait", () => account("resend"), "Дахин явууллаа");
$("out").onclick = () => act("me", () => account("sign_out"));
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
  pet = await invoke("pet");
  $("temuge").src = $("petnow").src = face("wink");
  $("petback").hidden = !pet;
}
$("petpick").onclick = () => $("petfile").click();
$("petback").onclick = () => invoke("set_pet", { picture: "" }).then(friend);
$("petfile").onchange = async ({ target }) => {
  const file = target.files[0];
  target.value = "";
  if (!file) return;
  const address = await new Promise((done) => { const r = new FileReader(); r.onload = () => done(r.result); r.readAsDataURL(file); });
  const picture = Object.assign(new Image(), { src: address });
  try { await picture.decode(); } catch { return; }
  const side = 420, scale = Math.min(1, side / Math.max(picture.width, picture.height)), c = document.createElement("canvas");
  c.width = Math.max(1, picture.width * scale); c.height = Math.max(1, picture.height * scale);
  c.getContext("2d").drawImage(picture, 0, 0, c.width, c.height);
  await invoke("set_pet", { picture: c.toDataURL("image/png") }).catch(() => {});
  friend();
};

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
  style({ snippets: [...now.style.snippets, [$("say").value, $("full").value]] });
  e.target.reset(); $("say").focus();
};
/** Looks at the user's own messages here on the computer. A few counts are kept, never the messages. */
$("learn").onclick = async () => {
  if (!(await invoke("learn", { text: $("sample").value || " ", age: 0 }))) return note("mine", "Дор хаяж 3 мессеж тавина уу", true);
  $("sample").value = "";
  await draw();
  const s = now.style, own = [...s.forms, ...s.emoji].join(" ");
  note("mine", `Сурлаа: ${s.small ? "жижиг" : "том"} үсгээр эхэлнэ, төгсгөлд цэг ${s.open ? "тавихгүй" : "тавина"}${own ? `, ${own}` : ""}.`);
};
for (const b of $("ages").children) b.onclick = async () => { await invoke("learn", { text: "", age: +b.value === now.style.age ? 0 : +b.value }); note("mine", ""); await draw(); };
$("sync").onchange = async (e) => {
  const on = e.target.checked, done = await invoke("set_sync", { on });
  note("synccard", !done ? "Одоо болсонгүй. Дараа дахин оролдоно уу" : on ? "Ижил боллоо" : "Серверээс арчлаа", !done);
  await draw();
};
listen("lists", draw);

async function options(change) {
  try { await invoke("set_options", { mode: now.mode, sounds: now.sounds, autostart: now.autostart, ...change }); } catch (code) { note("keys", say(code), true); }
  await draw();
}
for (const b of $("modes").children) b.onclick = () => options({ mode: b.value });
$("sounds").onchange = (e) => options({ sounds: e.target.checked });
$("autostart").onchange = (e) => options({ autostart: e.target.checked });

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
  changed: ["happy", "Засчихлаа", "idle"], look: ["happy", "Засчихлаа", "idle"], cut: ["wink", "Хязгаар дууслаа", "idle"],
  done: ["happy", "Орууллаа", "idle"], raw: ["happy", "Орууллаа", "idle"], copied: ["happy", "Хууллаа", "idle"],
};
listen("bubble", ({ payload: { phase, usage: now } }) => {
  if (now) usage(now);
  const [pose, title, kind] = STAGE[phase] || ["wink", null, "idle"];
  $("stage").dataset.phase = title ? phase : "idle";
  $("temuge").src = face(pose);
  wave.mode(kind);
  if (title) $("say").textContent = title;
  if (kind === "idle") draw();
});
listen("level", ({ payload }) => $("stage").dataset.phase === "listening" && wave.push(payload));
$("change").onclick = () => choose("keys", "speak");
$("changeedit").onclick = () => choose("editkeys", "edit");
$("changeletters").onclick = () => choose("letterkeys", "letters");
addEventListener("focus", draw);
turn(side);
friend();
draw().then(() => now.configured || connect());
invoke("restore").then(draw);
