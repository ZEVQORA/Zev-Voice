//! Which language is heard after so many seconds of speech, a line for each clip (docs/hybrid-benchmark.md): lid <tinylid.bin> <vad.onnx> <mn,en,ru> <mn> <clip.wav>...
use zev_asr::audio::wav;
fn main() {
    let a: Vec<String> = std::env::args().collect();
    let mut m = tinyasr::lid::Model::from_file(&a[1]).unwrap();
    m.set_vad(&std::fs::read(&a[2]).unwrap()).unwrap();
    let list: Vec<&str> = a[3].split(',').collect();
    for sec in [1.0f64, 1.5, 2.0, 3.0, 5.0, 30.0] {
        for p in &a[5..] {
            let Some(speech) = wav(p).and_then(|x| m.speech(&x)) else { continue };
            if (speech.len() as f64) < sec.min(4.0f64) * 16000.0 * 0.98 { continue }
            let cut = &speech[..speech.len().min((sec * 16000.0) as usize)];
            let Some((l, p)) = m.detect(cut, &list) else { continue };
            println!("{} {sec} {l} {p:.3}", a[4]);
        }
    }
}
