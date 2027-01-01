//! The engine as the apps use it, on recorded clips: take <folder of models> <mn or mn,en> <threads> <speed: 0 at once, 1 as spoken> <words|-> <clip.wav>...
//! One JSON line per clip; `end` is the wait after the person stops. Scored by benchmark/offline.py.
use std::sync::Arc;
use std::time::{Duration, Instant};
use zev_asr::engine::{Engine, Lang, Setup};

fn status(key: &str) -> f64 {
    std::fs::read_to_string("/proc/self/status").ok().and_then(|s| s.lines().find(|l| l.starts_with(key)).and_then(|l| l.split_whitespace().nth(1)?.parse::<f64>().ok())).unwrap_or(0.0) / 1024.0
}
fn main() {
    let a: Vec<String> = std::env::args().collect();
    let dir = std::path::Path::new(&a[1]);
    let speed: f64 = a[4].parse().unwrap();
    let words = if a[5] == "-" { vec![] } else { std::fs::read_to_string(&a[5]).unwrap().lines().map(String::from).collect() };
    let langs = a[2].split(',').map(|c| Lang { code: c.into(), model: dir.join(if c == "mn" { "mn.tzf" } else { "en-ru-uk.tzf" }) }).collect();
    let setup = Setup { langs, vad: dir.join("silero_vad.onnx"), lid: dir.join("tinylid.bin"), words, threads: a[3].parse().unwrap() };
    let engine = Arc::new(Engine::new());
    let t = Instant::now();
    engine.warm(&setup).unwrap();
    eprintln!("warm {:.0} ms, {:.0} MB", t.elapsed().as_secs_f64() * 1e3, status("VmRSS"));
    for p in &a[6..] {
        let pcm = zev_asr::audio::wav(p).expect(p);
        let (t, take) = (Instant::now(), engine.start(setup.clone()));
        for (i, c) in pcm.chunks(1600).enumerate() {
            take.push(c);
            if speed > 0.0 { std::thread::sleep(Duration::from_secs_f64((i + 1) as f64 * 0.1 / speed).saturating_sub(t.elapsed())) }
        }
        let stop = Instant::now();
        let h = take.finish().unwrap();
        println!("{{\"id\":{:?},\"sec\":{:.2},\"work\":{:.4},\"end\":{:.4},\"first\":0,\"langs\":{:?},\"text\":{:?}}}", p.rsplit('/').next().unwrap(), pcm.len() as f64 / 16e3, t.elapsed().as_secs_f64(), stop.elapsed().as_secs_f64(), h.langs.join("+"), h.text);
    }
    eprintln!("peak {:.0} MB, after {:.0} MB, {} models", status("VmHWM"), status("VmRSS"), engine.loaded());
    engine.rest();
}
