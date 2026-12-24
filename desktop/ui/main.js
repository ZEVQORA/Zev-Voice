const { invoke } = window.__TAURI__.core;
const $ = (id) => document.getElementById(id);
let now;

const note = (card, text, bad) => { const n = $(card).querySelector(".note"); n.textContent = text; n.classList.toggle("bad", !!bad); };

async function draw() {
  now = await invoke("state");
  const signed = now.configured && now.ready;
  $("key").hidden = now.configured;
  $("sign").hidden = !now.configured || !!now.email;
  $("wait").hidden = !now.configured || !now.email || now.ready;
  $("use").hidden = $("options").hidden = !signed;
  $("foot").hidden = !now.email;
  $("waitEmail").textContent = $("who").textContent = now.email || "";
  $("sounds").checked = now.sounds;
  $("autostart").checked = now.autostart;
  for (const b of $("modes").children) b.setAttribute("aria-pressed", b.value === now.mode);
  $("keys").replaceChildren(...now.shortcut.split("+").map((k) => Object.assign(document.createElement("kbd"), { textContent: k })),
    Object.assign(document.createElement("button"), { className: "plain", textContent: "Солих", onclick: choose }));
  if (now.problem) note("use", say(now.problem) + ". Өөр товч сонгоно уу", true);
  if (now.wayland) $("how").textContent = "Wayland дээр товчоо системийн тохиргоондоо «zev-voice --toggle» командад холбоно. Бичвэр хуулагдана, Ctrl+V дарж оруулна.";
}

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

$("key").onsubmit = (e) => { e.preventDefault(); act("key", () => invoke("set_key", { key: $("keyText").value })); };
$("sign").onsubmit = (e) => { e.preventDefault(); act("sign", async () => { try { await account(e.submitter?.value || "sign_in"); } finally { $("password").value = ""; } }); };
$("reset").onclick = () => $("email").reportValidity() && act("sign", () => account("reset"), "Нууц үг солих холбоосыг имэйлээр явууллаа");
$("confirm").onclick = () => act("wait", () => account("confirm"));
$("resend").onclick = () => act("wait", () => account("resend"), "Дахин явууллаа");
$("out").onclick = () => act("use", () => account("sign_out"));

async function options(change) {
  try { await invoke("set_options", { mode: now.mode, sounds: now.sounds, autostart: now.autostart, ...change }); } catch (code) { note("use", say(code), true); }
  await draw();
}
for (const b of $("modes").children) b.onclick = () => options({ mode: b.value });
$("sounds").onchange = (e) => options({ sounds: e.target.checked });
$("autostart").onchange = (e) => options({ autostart: e.target.checked });

/** The next key combination becomes the shortcut. Keys are read by position, so a Cyrillic layout does not matter. */
function choose() {
  note("use", "Шинэ товчоо дарна уу. Жишээ нь Ctrl+Alt+Z эсвэл F9");
  const stop = () => { removeEventListener("keydown", read, true); removeEventListener("blur", stop); };
  const read = (e) => {
    e.preventDefault(); e.stopPropagation();
    if (/^(Control|Alt|Shift|Meta|OS)/.test(e.code) || !e.code) return;
    stop();
    if (e.code === "Escape") return note("use", "");
    const mods = [e.ctrlKey && "Ctrl", e.altKey && "Alt", e.shiftKey && "Shift", e.metaKey && "Super"].filter(Boolean);
    const plain = /^F\d+$/.test(e.code);
    if (!plain && !mods.some((m) => m !== "Shift")) return note("use", "Ctrl, Alt эсвэл F1–F12 товч оруулна уу", true);
    const shortcut = [...mods, e.code.replace(/^(Key|Digit)/, "")].join("+");
    act("use", () => invoke("set_shortcut", { shortcut }), "Солилоо");
  };
  addEventListener("keydown", read, true);
  addEventListener("blur", stop);
}
addEventListener("focus", draw);
draw();
