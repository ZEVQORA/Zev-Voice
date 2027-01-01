const { invoke } = window.__TAURI__.core, { listen } = window.__TAURI__.event;
const $ = (id) => document.getElementById(id), wave = voiceWave($("wave"), "#179bfc", 23);
const sound = Object.fromEntries(["start", "stop", "ready"].map((n) => [n, new Audio(`gen/voice_${n}.wav`)]));
for (const face of ["listen", "think", "happy", "wink"]) new Image().src = `gen/temuge_${face}.webp`;
let clock, forget, back, open = false, pet = null;

async function look() {
  const now = await invoke("state");
  pet = await invoke("pet", { whose: "pet" });
  document.body.classList.toggle("small", now.small);
  document.documentElement.style.setProperty("--blue", now.color);
  wave.color(now.color);
}
listen("look", look);
document.documentElement.classList.toggle("mac", /Mac/.test(navigator.userAgent));
look();
// Anywhere but the buttons: take the bubble and put it where you like.
$("pill").onmousedown = (e) => { if (e.button === 0 && !e.target.closest("button, textarea, .answer p")) invoke("bubble_drag"); };

const LOOK = {
  listening: ["listen", "Сонсож байна", "start"],
  writing: ["think", "Бичиж байна", "stop"],
  done: ["happy", "Орууллаа", "ready"],
  raw: ["happy", "Яг хэлснээр орууллаа", "ready"],
  cut: ["wink", "Хязгаар дууслаа. Энд хүртэл бичлээ", "ready"],
  changed: ["happy", "Засчихлаа", "ready"],
  cyrillic: ["happy", "Кирилл боллоо", null],
  latin: ["happy", "Латин боллоо", null],
  speak_latin: ["wink", "Одоо ярихад латинаар гарна", null],
  speak_cyrillic: ["wink", "Одоо ярихад кириллээр гарна", null],
  look: ["happy", "Засчихлаа. Тоо, утгаа шалгаарай", "ready"],
  check: ["happy", "Орууллаа. Тоог нь шалгаарай", "ready"],
  undone: ["happy", "Буцаалаа", null],
  erased: ["happy", "Устгалаа", null],
  kept: ["happy", "Саналаа", "ready"],
  answer: ["happy", "Зэв", "ready"],
  copied: ["wink", `Хууллаа. ${/Mac/.test(navigator.userAgent) ? "⌘V" : "Ctrl+V"} дарж оруулна уу`, "ready"],
  error: ["wink", "", null],
  ask: ["wink", "", null],
};

/* ---------- «Зэвээс асуух»: the same bubble with a line to type in ---------- */
const line = $("line"), typing = () => $("pill").dataset.phase === "ask";
/** The line shows three rows at most, and the window is as high as the bubble. */
function fit() {
  $("pill").classList.toggle("blank", !line.value.trim());
  line.style.height = "auto"; line.style.height = `${Math.min(line.scrollHeight, 66)}px`;
  invoke("ask_room", { height: $("pill").offsetHeight + 24 });
}
line.value = "";
line.oninput = fit;
line.onkeydown = (e) => {
  if (e.key !== "Enter" || e.shiftKey || e.isComposing) return;
  e.preventDefault();
  if (line.value.trim()) invoke("ask_send", { text: line.value.trim() });
};
addEventListener("keydown", (e) => {
  if (!open || e.isComposing) return;
  if (e.key === "Escape") invoke("ask_close");
  else if ($("pill").dataset.phase === "error" && e.key.length === 1 && e.target.tagName !== "BUTTON") show({ phase: "ask", panel: true }); // the user types on
});
addEventListener("focus", () => typing() && line.focus());

let reading = false; // the answer is about a text that was selected: it is read, and the text stays as it is
let warned = false; // the answer is about a message that may be a fraud
const PUT = ["done", "raw", "copied", "cut", "changed", "look", "check", "cyrillic", "latin"];
function show({ phase, text, others = [], sounds, took, usage, again, near, panel }) {
  clearInterval(clock); clearTimeout(forget); clearTimeout(back);
  answered = phase === "answer" ? { phase, text, others, panel } : null;
  open = !!panel;
  if (phase !== "answer") reading = phase === "writing" && text === "selected";
  if (phase === "ask" || phase === "listening") warned = false;
  // Done or answered: the line is free again. Closed by the user: what they typed waits five minutes, in memory only.
  if (!["ask", "gone", "error", "listening", "writing"].includes(phase)) line.value = "";
  else if (!open && line.value) forget = setTimeout(() => (line.value = ""), 300_000);
  if (phase === "gone") { wave.stop(); return $("pill").classList.remove("on"); }
  const [face, title, note] = LOOK[phase];
  $("pill").dataset.phase = phase;
  $("face").src = pet || `gen/temuge_${face}.webp`;
  // Getting low: say so together with the good news, before it is a surprise.
  const left = PUT.includes(phase) && usage && month(usage).low ? ` · ${month(usage).brief}` : "";
  $("title").textContent = phase === "error" ? say(text) : phase === "listening" && text === "edit" ? "Юу хийх вэ? Хэл" : phase === "listening" && text === "here" ? `Офлайн · ${title}` : text === "copied" && phase === "writing" ? "Хуулсныг уншиж байна" : reading ? "Сонгосныг уншиж байна" : open && phase === "writing" ? "Бодож байна…" : title + left;
  $("pill").classList.toggle("ask", phase === "listening" && text === "edit" && !open);
  $("pill").classList.toggle("said", phase === "writing" && $("pill").classList.contains("said"));
  $("answer").hidden = phase !== "answer"; flagging = false; $("putin").textContent = reading ? "Хуулах" : "Оруулах"; $("close").textContent = "Хаах"; $("flag").hidden = false;
  if (phase === "answer") {
    // About a fraud: what was found stands first and bold, it must be understood at a glance.
    const end = warned ? text.indexOf("\n") : -1;
    $("answertext").replaceChildren(...(end > 0 ? [Object.assign(document.createElement("b"), { textContent: text.slice(0, end) }), text.slice(end)] : [text]));
    $("answer").style.maxHeight = warned ? "300px" : ""; $("answertext").scrollTop = 0;
  }
  // Replies to a message: the person picks one, and it goes into the field.
  const pick = phase === "answer" && others.length > 0;
  $("answertext").hidden = pick; $("putin").hidden = pick || warned; // what is said about a fraud is not for the field
   $("choices").hidden = !pick;
  $("choices").replaceChildren(...(pick ? [text, ...others] : []).map((t, i) => Object.assign(document.createElement("button"), { textContent: t, onclick: () => invoke("answer_click", { putIn: true, other: i ? i - 1 : null }) })));
  $("again").hidden = !again; $("near").hidden = !again || !near;
  const more = phase !== "error" ? null : text === "plan_required" ? "Plus" : text === "quota_exceeded" ? (usage ? month(usage).next : "Plus") : null;
  $("more").hidden = !more; $("more").textContent = `${more} үзэх`;
  $("undo").textContent = ["changed", "look", "cyrillic", "latin", "erased"].includes(phase) ? "Буцаах" : "Устгах";
  $("text").textContent = PUT.includes(phase) || phase === "kept" ? text : "";
  $("clock").textContent = ["done", "changed"].includes(phase) && took ? seconds(took) : "";
  wave.mode({ listening: "live", writing: "think" }[phase] || "idle");
  if (!["listening", "writing"].includes(phase)) wave.stop();
  $("cancel").ariaLabel = phase === "ask" ? "Хаах" : "Болих";
  requestAnimationFrame(() => $("pill").classList.add("on"));
  if (phase === "answer" && !open) invoke("ask_room", { height: $("pill").offsetHeight + 24 });
  if (open) {
    fit();
    if (phase === "ask") line.focus();
    if (phase === "answer") (pick ? $("choices").firstChild : $("answertext")).focus();
    // An error is said for a while, then the typed words are back.
    if (phase === "error") back = setTimeout(() => show({ phase: "ask", panel: true }), again || more ? 12_000 : 3500);
  }
  if (sounds && note) { sound[note].currentTime = 0; sound[note].play().catch(() => {}); }
  if (phase === "listening") {
    const since = Date.now();
    const tick = () => {
      const s = Math.floor((Date.now() - since) / 1000);
      const left = 300 - s, ending = left <= 15;
      $("clock").textContent = ending ? `−${Math.max(0, left)}` : `${text === "here" ? "Офлайн " : ""}${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`;
      $("pill").classList.toggle("ending", ending);
    };
    tick();
    clock = setInterval(tick, 250);
  }
}
/** The selected text speaks of money, a link or a code: then this fits better than a gentler tone. */
listen("risky", ({ payload }) => { $("polite").dataset.what = payload ? "scam" : "polite"; $("polite").textContent = payload ? "Залилан шалгах" : "Эелдэг болгох"; });
listen("bubble", ({ payload }) => show(payload));
/** The words so far: the end of them, because that is what was just said. */
listen("said", ({ payload }) => {
  if ($("pill").dataset.phase !== "listening" || $("pill").classList.contains("ask") || open) return;
  $("pill").classList.add("said");
  $("title").textContent = payload.length > 56 ? "…" + payload.slice(-55).replace(/^\S*\s/, "") : payload;
});
listen("level", ({ payload }) => $("pill").dataset.phase === "listening" && wave.push(payload));
$("stop").onclick = () => invoke("bubble_click", { stop: true });
$("more").onclick = () => { invoke("plans"); open ? invoke("ask_close") : invoke("bubble_click", { stop: false }); };
$("again").onclick = () => invoke("bubble_again", { near: false });
$("near").onclick = () => invoke("bubble_again", { near: true });
/** A wrong or offensive answer goes to the team only after a second tap, and nothing else goes along. The same words as on the phones. */
let flagging = false, answered = null;
function beside(text, yes, no) { // the answer makes room for a question about it
  $("choices").hidden = $("flag").hidden = true; $("answertext").hidden = false; $("answertext").textContent = text;
  $("putin").hidden = !yes; $("putin").textContent = yes; $("close").textContent = no;
  invoke("ask_room", { height: $("pill").offsetHeight + 24 }); $(yes ? "putin" : "close").focus();
}
$("flag").onclick = () => { flagging = true; beside("Энэ хариуг буруу, доромж гэж Zev-ийн багт илгээх үү? Зөвхөн энэ хариулт очно, хүн уншина.", "Илгээх", "Болих"); };
$("putin").onclick = async () => {
  if (!flagging) return reading ? invoke("answer_copy") : invoke("answer_click", { putIn: true });
  flagging = false; $("putin").hidden = true;
  const now = answered, sent = await invoke("report").catch(() => false);
  if (now === answered) beside(sent ? "Илгээлээ. Баярлалаа" : "Болсонгүй. Цагт нэг хариулт мэдэгдэж болно, дараа дахин оролдоорой", "", "Хаах");
};
$("close").onclick = () => (flagging ? show(answered) : invoke("answer_click", { putIn: false }));
for (const b of document.querySelectorAll(".mends button")) b.onclick = () => { warned = b.dataset.what === "scam"; invoke("ask_mend", { what: b.dataset.what }); };
$("undo").onclick = () => invoke("take_back");
$("cancel").onclick = () => (typing() ? invoke("ask_close") : invoke("bubble_click", { stop: false }));
$("speak").onclick = () => invoke("ask_speak");
