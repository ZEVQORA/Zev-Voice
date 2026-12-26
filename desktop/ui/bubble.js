const { invoke } = window.__TAURI__.core, { listen } = window.__TAURI__.event;
const $ = (id) => document.getElementById(id), wave = voiceWave($("wave"), "#76c8fc", 23);
const sound = Object.fromEntries(["start", "stop", "ready"].map((n) => [n, new Audio(`gen/voice_${n}.wav`)]));
for (const face of ["listen", "think", "happy", "wink"]) new Image().src = `gen/temuge_${face}.webp`;
let clock, pet = null;

async function look() {
  const now = await invoke("state");
  pet = await invoke("pet");
  document.body.classList.toggle("small", now.small);
  document.documentElement.style.setProperty("--blue", now.color);
  wave.color(now.color === "#179bfc" ? "#76c8fc" : now.color);
}
listen("look", look);
document.documentElement.classList.toggle("mac", /Mac/.test(navigator.userAgent));
look();
// Anywhere but the buttons: take the bubble and put it where you like.
$("pill").onmousedown = (e) => { if (e.button === 0 && !e.target.closest("button")) invoke("bubble_drag"); };

const LOOK = {
  listening: ["listen", "Сонсож байна", "start"],
  writing: ["think", "Бичиж байна", "stop"],
  done: ["happy", "Орууллаа", "ready"],
  raw: ["happy", "Яг хэлснээр орууллаа", "ready"],
  copied: ["wink", `Хууллаа. ${/Mac/.test(navigator.userAgent) ? "⌘V" : "Ctrl+V"} дарж оруулна уу`, "ready"],
  error: ["wink", "", null],
};

listen("bubble", ({ payload: { phase, text, sounds, took, usage } }) => {
  clearInterval(clock);
  if (phase === "gone") { wave.stop(); return $("pill").classList.remove("on"); }
  const [face, title, note] = LOOK[phase];
  $("pill").dataset.phase = phase;
  $("face").src = pet || `gen/temuge_${face}.webp`;
  // Getting low: say so together with the good news, before it is a surprise.
  const left = ["done", "raw", "copied"].includes(phase) && usage && month(usage).low ? ` · ${month(usage).brief}` : "";
  $("title").textContent = phase === "error" ? say(text) : title + left;
  $("text").textContent = ["done", "raw", "copied"].includes(phase) ? text : "";
  $("clock").textContent = phase === "done" && took ? seconds(took) : "";
  wave.mode({ listening: "live", writing: "think" }[phase] || "idle");
  if (!["listening", "writing"].includes(phase)) wave.stop();
  requestAnimationFrame(() => $("pill").classList.add("on"));
  if (sounds && note) { sound[note].currentTime = 0; sound[note].play().catch(() => {}); }
  if (phase === "listening") {
    const since = Date.now();
    const tick = () => {
      const s = Math.floor((Date.now() - since) / 1000);
      $("clock").textContent = s < 20 ? `0:${String(s).padStart(2, "0")}` : `−${Math.max(0, 29 - s)}`;
      $("pill").classList.toggle("ending", s >= 20);
    };
    tick();
    clock = setInterval(tick, 250);
  }
});
listen("level", ({ payload }) => $("pill").dataset.phase === "listening" && wave.push(payload));
$("stop").onclick = () => invoke("bubble_click", { stop: true });
$("undo").onclick = () => invoke("take_back");
$("cancel").onclick = () => invoke("bubble_click", { stop: false });
