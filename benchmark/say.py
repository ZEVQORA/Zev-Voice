"""Your own voice against the recogniser on the device. Nothing leaves this computer.

    python benchmark/say.py record <folder>            a page opens: read each sentence aloud (benchmark/say.tsv)
    python benchmark/say.py score <folder> <models>    hears them with native/zev-asr and counts what is right

<models>: python scripts/voices.py <models>. Recordings are somebody's voice: they stay out of Git (*.wav is ignored there),
and nobody is recorded who did not say yes.
"""
import http.server, json, re, subprocess, sys, webbrowser
from collections import defaultdict
from pathlib import Path

HERE = Path(__file__).parent
ROWS = [x.split("\t") for x in (HERE / "say.tsv").read_text(encoding="utf-8").splitlines() if x and not x.startswith("#")]
PAGE = """<!doctype html><meta charset=utf-8><title>Zev Voice: хэмжилт</title><style>body{font:22px system-ui;max-width:680px;margin:60px auto;padding:0 20px}button{font:inherit;padding:12px 22px;margin:18px 8px 0 0}</style>
<p id=n></p><h2 id=t></h2><button id=go>Ярих</button><button id=skip>Алгасах</button><script>
const rows=ROWS;let i=0,rec,sound=[];const $=x=>document.getElementById(x);
const show=()=>{if(i>=rows.length){$('t').textContent='Дууслаа. Баярлалаа!';$('go').hidden=$('skip').hidden=true;return}$('n').textContent=(i+1)+' / '+rows.length;$('t').textContent=rows[i][2];$('go').textContent='Ярих'};
$('skip').onclick=()=>{i++;show()};
$('go').onclick=async()=>{if(rec&&rec.state==='recording'){rec.stop();return}
 const m=await navigator.mediaDevices.getUserMedia({audio:true});sound=[];rec=new MediaRecorder(m);rec.ondataavailable=e=>sound.push(e.data);
 rec.onstop=async()=>{m.getTracks().forEach(x=>x.stop());const a=await new AudioContext().decodeAudioData(await new Blob(sound).arrayBuffer());
  const c=new OfflineAudioContext(1,Math.ceil(a.duration*16000),16000),s=c.createBufferSource();s.buffer=a;s.connect(c.destination);s.start();
  const f=(await c.startRendering()).getChannelData(0),b=Int16Array.from(f,x=>Math.max(-1,Math.min(1,x))*32767);await fetch('/'+rows[i][0],{method:'POST',body:b});i++;show()};
 rec.start();$('go').textContent='Дуусгах'};show()</script>"""


def record(folder: Path) -> None:
    import wave
    folder.mkdir(parents=True, exist_ok=True)
    names = {r[0] for r in ROWS}

    class Page(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            body = PAGE.replace("ROWS", json.dumps(ROWS, ensure_ascii=False)).encode()
            self.send_response(200); self.send_header("Content-Type", "text/html; charset=utf-8"); self.end_headers(); self.wfile.write(body)

        def do_POST(self):
            name, sound = self.path[1:], self.rfile.read(min(int(self.headers["Content-Length"]), 32_000 * 60))
            if name in names:
                with wave.open(str(folder / f"{name}.wav"), "wb") as w:
                    w.setnchannels(1); w.setsampwidth(2); w.setframerate(16000); w.writeframes(sound)
            self.send_response(204 if name in names else 404); self.end_headers()

        def log_message(self, *_): pass

    server = http.server.HTTPServer(("127.0.0.1", 8137), Page)
    print("http://localhost:8137 (Ctrl+C: дуусгах)"); webbrowser.open("http://localhost:8137")
    try: server.serve_forever()
    except KeyboardInterrupt: pass


def right(text: str, wanted: str) -> int:
    """Whether one word that must be right is there: "14:30|2:30" is either."""
    plain = lambda s: re.sub(r"\s+", " ", re.sub(r"[^\w%:\s]", "", s.lower()))
    return any(plain(w) in plain(text) for w in wanted.split("|"))


def score(folder: Path, models: Path) -> None:
    from offline import score as rate
    clips = {r[0]: r for r in ROWS if (folder / f"{r[0]}.wav").exists()}
    if not clips: sys.exit("no recordings here")
    core = HERE.parent / "native/zev-asr"
    out = subprocess.run(["cargo", "run", "--release", "--quiet", "--bin", "take", "--", str(models.resolve()), "mn,en", "4", "0", "-", *[str((folder / f"{i}.wav").resolve()) for i in clips]], cwd=core, capture_output=True, text=True, check=True)
    kinds = defaultdict(lambda: [0, 0, []])
    for g in map(json.loads, out.stdout.splitlines()):
        row = clips[g["id"][:-4]]; k = kinds[row[1]]; need = row[3].split(";"); ok = [right(g["text"], w) for w in need]
        k[0] += sum(ok); k[1] += len(ok); k[2].append((row[2], g["text"]))
        if not all(ok): print(f"{row[0]}  {row[2]}\n     {g['text']}\n     дутуу: {', '.join(w for w, o in zip(need, ok) if not o)}")
    for kind, (ok, all_, pairs) in kinds.items(): print(f"{kind:9} {ok}/{all_} words that must be right, {rate(pairs)}")


if __name__ == "__main__":
    if len(sys.argv) == 3 and sys.argv[1] == "record": record(Path(sys.argv[2]))
    elif len(sys.argv) == 4 and sys.argv[1] == "score": sys.path.insert(0, str(HERE)); score(Path(sys.argv[2]), Path(sys.argv[3]))
    else: sys.exit(__doc__)
