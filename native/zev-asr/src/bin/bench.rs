//! Measures the recogniser on recorded clips. One JSON line per clip; the scoring is benchmark/offline.py.
//! bench <model.tzf> <vad.onnx> <lang> <threads> <live|file> <beam> <words|-> <clip.wav>...
use std::time::Instant;
use zev_asr::audio::wav;
use tinyasr::{Event, Files, Models, Options, Session, Transcription, Word};

fn text(words: &[Word]) -> String {
    let mut s = String::new();
    for w in words { if !s.is_empty() && !w.join { s.push(' ') } s.push_str(&w.text) }
    s
}
fn status(key: &str) -> f64 {
    std::fs::read_to_string("/proc/self/status").ok().and_then(|s| s.lines().find(|l| l.starts_with(key)).and_then(|l| l.split_whitespace().nth(1)?.parse::<f64>().ok())).unwrap_or(0.0) / 1024.0
}
fn main() {
    let a: Vec<String> = std::env::args().collect();
    let t = Instant::now();
    let vad = std::fs::read(&a[2]).unwrap();
    let _ = Files { asr: &[], vad: &vad };
    let mut m = Models::load_file(&a[1], &a[2]).unwrap();
    m.set_threads(a[4].parse().unwrap());
    eprintln!("load {:.0} ms, {:.0} MB, languages {:?}", t.elapsed().as_secs_f64() * 1e3, status("VmRSS"), m.langs());
    let (live, beam) = (a[5] == "live", a[6].parse().unwrap());
    let words = if a[7] == "-" { String::new() } else { std::fs::read_to_string(&a[7]).unwrap() };
    let phrases: Vec<&str> = words.lines().map(str::trim).filter(|l| !l.is_empty()).collect();
    for p in &a[8..] {
        let pcm = wav(p).expect(p);
        let sec = pcm.len() as f64 / 16000.0;
        let t = Instant::now();
        let (mut out, mut end, mut first) = (String::new(), 0.0, 0.0);
        if live {
            let mut s = Session::new(&m, &a[3], Options { beam, ..Default::default() }).unwrap();
            if !phrases.is_empty() { s.set_context_phrases(&phrases, 1.5) }
            let mut all = vec![];
            for (i, c) in pcm.chunks(1600).enumerate() {
                for e in s.push(c) {
                    match e {
                        Event::Commit(w) => all.extend(w),
                        Event::Replace(w) => all = w,
                        Event::Partial { open, tail } if first == 0.0 && open.len() + tail.len() > 0 => first = (i + 1) as f64 * 0.1,
                        _ => {}
                    }
                }
            }
            let stop = Instant::now();
            for e in s.finish() { match e { Event::Commit(w) => all.extend(w), Event::Replace(w) => all = w, _ => {} } }
            end = stop.elapsed().as_secs_f64();
            out = text(&all);
        } else {
            let mut f = Transcription::new(&m, &a[3], beam).unwrap();
            if !phrases.is_empty() { f.set_context_phrases(&phrases, 1.5) }
            f.push(&pcm); f.finish();
            for w in f { if !out.is_empty() && !w[0].join { out.push(' ') } out.push_str(&text(&w)) }
        }
        let id = p.rsplit('/').next().unwrap();
        println!("{{\"id\":{id:?},\"sec\":{sec:.2},\"work\":{:.4},\"end\":{end:.4},\"first\":{first:.1},\"text\":{:?}}}", t.elapsed().as_secs_f64(), out);
    }
    eprintln!("peak {:.0} MB", status("VmHWM"));
}
