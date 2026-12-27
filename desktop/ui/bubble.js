const { invoke } = window.__TAURI__.core, { listen } = window.__TAURI__.event;
const $ = (id) => document.getElementById(id), wave = voiceWave($("wave"), "#76c8fc", 23);
const sound = Object.fromEntries(["start", "stop", "ready"].map((n) => [n, new Audio(`gen/voice_${n}.wav`)]));
for (const face of ["listen", "think", "happy", "wink"]) new Image().src = `gen/temuge_${face}.webp`;
let clock, pet = null;

async function look() {
  const now = await invoke("state");
  pet = await invoke("pet", { whose: "pet" });
  document.body.classList.toggle("small", now.small);
  document.documentElement.style.setProperty("--blue", now.color);
  wave.color(now.color === "#179bfc" ? "#76c8fc" : now.color);
}
listen("look", look);
document.documentElement.classList.toggle("mac", /Mac/.test(navigator.userAgent));
look();
// Anywhere but the buttons: take the bubble and put it where you like.
$("pill").onmousedown = (e) => { if (e.button === 0 && !e.target.closest("button, .answer p")) invoke("bubble_drag"); };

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
};

const PUT = ["done", "raw", "copied", "cut", "changed", "look", "check", "cyrillic", "latin"];
listen("bubble", ({ payload: { phase, text, sounds, took, usage, again } }) => {
  clearInterval(clock);
  if (phase === "gone") { wave.stop(); return $("pill").classList.remove("on"); }
  const [face, title, note] = LOOK[phase];
  $("pill").dataset.phase = phase;
  $("face").src = pet || `gen/temuge_${face}.webp`;
  // Getting low: say so together with the good news, before it is a surprise.
  const left = PUT.includes(phase) && usage && month(usage).low ? ` · ${month(usage).brief}` : "";
  $("title").textContent = phase === "error" ? say(text) : phase === "listening" && text === "edit" ? "Юу хийх вэ? Хэл" : text === "copied" && phase === "writing" ? "Хуулсныг уншиж байна" : title + left;
  $("pill").classList.toggle("ask", phase === "listening" && text === "edit");
  $("pill").classList.toggle("said", phase === "writing" && $("pill").classList.contains("said"));
  $("answer").hidden = phase !== "answer";
  if (phase === "answer") { $("answertext").textContent = text; $("answertext").scrollTop = 0; }
  $("again").hidden = !again;
  const more = phase !== "error" ? null : text === "plan_required" ? "Plus" : text === "quota_exceeded" ? (usage ? month(usage).next : "Plus") : null;
  $("more").hidden = !more; $("more").textContent = `${more} үзэх`;
  $("undo").textContent = ["changed", "look", "cyrillic", "latin", "erased"].includes(phase) ? "Буцаах" : "Устгах";
  $("text").textContent = PUT.includes(phase) || phase === "kept" ? text : "";
  $("clock").textContent = ["done", "changed"].includes(phase) && took ? seconds(took) : "";
  wave.mode({ listening: "live", writing: "think" }[phase] || "idle");
  if (!["listening", "writing"].includes(phase)) wave.stop();
  requestAnimationFrame(() => $("pill").classList.add("on"));
  if (sounds && note) { sound[note].currentTime = 0; sound[note].play().catch(() => {}); }
  if (phase === "listening") {
    const since = Date.now();
    const tick = () => {
      const s = Math.floor((Date.now() - since) / 1000);
      const left = 300 - s, ending = left <= 15;
      $("clock").textContent = ending ? `−${Math.max(0, left)}` : `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`;
      $("pill").classList.toggle("ending", ending);
    };
    tick();
    clock = setInterval(tick, 250);
  }
});
/** The words so far: the end of them, because that is what was just said. */
listen("said", ({ payload }) => {
  if ($("pill").dataset.phase !== "listening" || $("pill").classList.contains("ask")) return;
  $("pill").classList.add("said");
  $("title").textContent = payload.length > 56 ? "…" + payload.slice(-55).replace(/^\S*\s/, "") : payload;
});
listen("level", ({ payload }) => $("pill").dataset.phase === "listening" && wave.push(payload));
$("stop").onclick = () => invoke("bubble_click", { stop: true });
$("more").onclick = () => { invoke("web", { page: "pricing" }); invoke("bubble_click", { stop: false }); };
$("again").onclick = () => invoke("bubble_again");
$("putin").onclick = () => invoke("answer_click", { putIn: true });
$("close").onclick = () => invoke("answer_click", { putIn: false });
$("undo").onclick = () => invoke("take_back");
$("cancel").onclick = () => invoke("bubble_click", { stop: false });
