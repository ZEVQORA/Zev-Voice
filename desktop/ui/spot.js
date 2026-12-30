// The small button beside a selected text (src/spot.rs). It opens when the pointer is on it.
const { invoke } = window.__TAURI__.core;
const open = (wide) => { document.body.classList.toggle("wide", wide); document.body.classList.remove("on"); requestAnimationFrame(() => document.body.classList.add("on")); };
window.__TAURI__.event.listen("spot", ({ payload }) => open(payload));
for (const b of document.querySelectorAll("button")) b.onclick = () => invoke("spot_click", { what: b.value });
const pet = async () => { document.getElementById("face").src = (await invoke("pet", { whose: "pet" })) || "gen/temuge_wink.webp"; };
window.__TAURI__.event.listen("look", pet);
pet(); open(false);
