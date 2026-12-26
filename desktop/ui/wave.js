/** The brand's voice bars, drawn live. `push` takes the loudness 20 times a second; `mode` is idle, live or think. */
function voiceWave(canvas, color, count) {
  const still = matchMedia("(prefers-reduced-motion: reduce)").matches, pen = canvas.getContext("2d");
  let levels = Array(count).fill(0), shown = Array(count).fill(0), mode = "idle", frame = 0;
  const target = (i, t) => {
    if (mode === "live") return Math.max(0.1, levels[i]);
    if (mode === "think") return still ? 0.3 : 0.16 + 0.34 * Math.max(0, Math.sin(t / 170 - i * 0.55));
    return still ? 0.14 : 0.12 + 0.06 * Math.sin(t / 900 + i * 0.6);
  };
  const draw = (t) => {
    frame = 0;
    const scale = devicePixelRatio || 1, w = canvas.clientWidth, h = canvas.clientHeight;
    if (!w || document.hidden) return;
    if (canvas.width !== Math.round(w * scale)) { canvas.width = Math.round(w * scale); canvas.height = Math.round(h * scale); }
    pen.setTransform(scale, 0, 0, scale, 0, 0);
    pen.clearRect(0, 0, w, h);
    pen.fillStyle = color;
    const step = w / count, bar = step * 0.58 > 7 ? Math.min(10, step * 0.5) : step * 0.58;
    for (let i = 0; i < count; i++) {
      shown[i] += (target(i, t) - shown[i]) * (still ? 1 : 0.28);
      // Tall in the middle, like the mark.
      const arch = 0.45 + 0.55 * Math.sin((Math.PI * (i + 0.5)) / count), high = Math.max(bar, shown[i] * arch * h);
      pen.beginPath();
      pen.roundRect(i * step + (step - bar) / 2, (h - high) / 2, bar, high, bar / 2);
      pen.fill();
    }
    if (!still || mode === "live") frame = requestAnimationFrame(draw);
  };
  const run = () => { if (!frame) frame = requestAnimationFrame(draw); };
  document.addEventListener("visibilitychange", run);
  addEventListener("resize", run);
  run();
  return {
    /** New sound enters in the middle and runs out to both sides. */
    push(v) {
      const loud = Math.min(1, 0.1 + Math.sqrt(v) * 1.15), half = Math.floor(count / 2);
      for (let i = 0; i < half; i++) levels[i] = levels[i + 1];
      for (let i = count - 1; i > half; i--) levels[i] = levels[i - 1];
      levels[half] = loud;
      run();
    },
    mode(next) { mode = next; if (next !== "live") levels.fill(0); run(); },
    color(next) { color = next; run(); },
    stop() { cancelAnimationFrame(frame); frame = 0; },
  };
}
/** 1234 -> "1.2 сек" */
const seconds = (ms) => `${(ms / 1000).toFixed(1)} сек`;
