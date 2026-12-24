const { invoke } = window.__TAURI__.core, { listen } = window.__TAURI__.event;
const $ = (id) => document.getElementById(id), bars = [...document.querySelectorAll(".bars i")];
const sound = Object.fromEntries(["start", "stop", "ready"].map((n) => [n, new Audio(`gen/voice_${n}.wav`)]));
for (const face of ["listen", "think", "happy", "wink"]) new Image().src = `gen/temuge_${face}.webp`;
let since = 0, clock, recent = [0, 0, 0, 0, 0];

const LOOK = {
  listening: ["listen", "Сонсож байна", "start"],
  writing: ["think", "Бичиж байна", "stop"],
  done: ["happy", "Орууллаа", "ready"],
  raw: ["happy", "Яг хэлснээр орууллаа", "ready"],
  copied: ["wink", "Хууллаа. Ctrl+V дарж оруулна уу", "ready"],
  error: ["wink", "", null],
};

listen("bubble", ({ payload: { phase, text, sounds } }) => {
  clearInterval(clock);
  if (phase === "gone") return $("pill").classList.remove("on");
  const [face, title, note] = LOOK[phase];
  $("pill").dataset.phase = phase;
  $("face").src = `gen/temuge_${face}.webp`;
  $("title").textContent = phase === "error" ? say(text) : title;
  $("text").textContent = phase === "error" ? "" : text;
  bars.forEach((b) => (b.style.transform = ""));
  requestAnimationFrame(() => $("pill").classList.add("on"));
  if (sounds && note) { sound[note].currentTime = 0; sound[note].play().catch(() => {}); }
  if (phase === "listening") {
    since = Date.now();
    const tick = () => {
      const s = Math.floor((Date.now() - since) / 1000);
      $("text").textContent = s < 20 ? `0:${String(s).padStart(2, "0")}` : `${Math.max(0, 29 - s)} секунд үлдлээ`;
    };
    tick();
    clock = setInterval(tick, 250);
  }
});
listen("level", ({ payload }) => {
  if ($("pill").dataset.phase !== "listening") return;
  recent = [...recent.slice(1), Math.min(1, 0.15 + Math.sqrt(payload) * 1.1)];
  bars.forEach((b, i) => (b.style.transform = `scaleY(${recent[i]})`));
});
$("stop").onclick = () => invoke("bubble_click", { stop: true });
$("cancel").onclick = () => invoke("bubble_click", { stop: false });
