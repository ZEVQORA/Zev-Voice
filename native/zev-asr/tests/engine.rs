//! The real recogniser on real files: ZEV_MODELS is a folder with the files of shared/voices.tsv (and their .gz), ZEV_SPEECH one
//! recorded Mongolian sentence. scripts/voices.py fetches both. Without them these tests fail: a stub is not a recogniser.
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::time::Duration;
use zev_asr::engine::{Engine, Fail};
use zev_asr::{audio, desk, store};

fn dir() -> PathBuf { std::env::var("ZEV_MODELS").expect("ZEV_MODELS: python scripts/voices.py <folder>").into() }
fn speech() -> Vec<f32> { audio::wav(&std::env::var("ZEV_SPEECH").expect("ZEV_SPEECH")).unwrap() }
fn setup(lang: &str) -> zev_asr::engine::Setup { store::setup(&dir(), lang, vec![], 2).expect("files") }
fn folder(name: &str) -> PathBuf { let d = std::env::temp_dir().join(format!("zev-asr-{name}-{}", std::process::id())); let _ = std::fs::remove_dir_all(&d); std::fs::create_dir_all(&d).unwrap(); d }
fn say(e: &Arc<Engine>, lang: &str, a: &[f32]) -> Result<zev_asr::engine::Heard, Fail> { let t = e.start(setup(lang)); for c in a.chunks(800) { t.push(c) } t.finish() }

#[test]
fn hears_mongolian_alone_and_among_languages_the_same() {
    let e = Arc::new(Engine::new());
    let one = say(&e, "mn", &speech()).unwrap();
    assert!(one.text.split(' ').count() > 5 && one.text.chars().any(|c| "өүӨҮ".contains(c)), "{one:?}");
    let all = say(&e, "", &speech()).unwrap();
    assert_eq!(all.langs, ["mn"]);
    assert_eq!(e.loaded(), 1, "another language was loaded for nothing");
    e.rest();
    assert_eq!(e.loaded(), 0);
}
#[test]
fn silence_and_noise_give_no_words() {
    let e = Arc::new(Engine::new());
    for lang in ["mn", ""] {
        assert_eq!(say(&e, lang, &[]).unwrap().text, "");
        assert_eq!(say(&e, lang, &vec![0.0; 32000]).unwrap().text, "");
        let mut x = 1u32;
        let noise: Vec<f32> = (0..48000).map(|_| { x = x.wrapping_mul(1664525).wrapping_add(1013904223); (x >> 16) as f32 / 65536.0 * 0.04 - 0.02 }).collect();
        assert_eq!(say(&e, lang, &noise).unwrap().text, "");
    }
}
#[test]
fn a_cancelled_one_never_gives_text() {
    let e = Arc::new(Engine::new());
    let t = e.start(setup("mn"));
    t.push(&speech());
    t.cancel();
    assert_eq!(t.finish(), Err(Fail::Cancelled));
    // While it waits for the last words, from another thread.
    let id = desk::start(dir().to_str().unwrap(), "mn", "", 1);
    for _ in 0..4 { desk::push(id, &speech()) }
    let w = std::thread::spawn(move || desk::finish(id));
    std::thread::sleep(Duration::from_millis(60));
    desk::cancel(id);
    assert_eq!(w.join().unwrap(), "-cancelled");
    assert_eq!(desk::finish(id), "-cancelled"); // a second time, and one that never was
    assert_eq!(desk::finish(999), "-cancelled");
    desk::push(id, &[0.0; 100]);
}
#[test]
fn two_at_once_do_not_mix() {
    let a = speech();
    let half = a[..a.len() / 2].to_vec();
    let e = Arc::new(Engine::new());
    let (x, y) = (say(&e, "mn", &a).unwrap().text, say(&e, "mn", &half).unwrap().text);
    assert_ne!(x, y);
    let (e1, e2) = (e.clone(), e.clone());
    let t1 = std::thread::spawn(move || say(&e1, "mn", &a).unwrap().text);
    let t2 = std::thread::spawn(move || say(&e2, "mn", &half).unwrap().text);
    assert_eq!((t1.join().unwrap(), t2.join().unwrap()), (x, y));
}
#[test]
fn a_file_is_whole_or_not_there() {
    let (d, down) = (folder("store"), folder("down"));
    assert!(!store::ready(&d, "mn") && store::setup(&d, "mn", vec![], 1).is_none());
    assert_eq!(desk::start(d.to_str().unwrap(), "mn", "", 1), 0);
    let gz = |n: &str| std::fs::read(dir().join(format!("{n}.gz"))).unwrap();
    let got = down.join("x");
    let vad = gz("silero_vad.onnx");
    for bad in [vec![], vad[..vad.len() / 2].to_vec(), { let mut b = vad.clone(); let n = b.len() / 2; b[n] ^= 1; b }] {
        std::fs::write(&got, bad).unwrap();
        assert_eq!(store::install(&d, "silero_vad.onnx", &got), Err("wrong file"));
        assert!(!got.exists() && std::fs::read_dir(&d).unwrap().next().is_none(), "something was left");
    }
    assert_eq!(store::install(&d, "../evil", &got), Err("unknown file"));
    for i in store::missing(&d, "en") { std::fs::write(&got, gz(i.name)).unwrap(); store::install(&d, i.name, &got).unwrap(); }
    assert!(store::ready(&d, "en") && !store::ready(&d, "mn"));
    std::fs::write(&got, gz("mn.tzf")).unwrap();
    store::install(&d, "mn.tzf", &got).unwrap();
    assert_eq!(store::setup(&d, "", vec![], 1).unwrap().langs.iter().map(|l| l.code.as_str()).collect::<Vec<_>>(), ["mn", "en", "ru"]);
    store::remove(&d, "en");
    assert!(store::ready(&d, "mn") && !store::ready(&d, "en"), "Mongolian lost a file it needs");
    // Damaged on the device, the size unchanged: an error, not a crash.
    let f = d.join("mn.tzf");
    let mut b = std::fs::read(&f).unwrap();
    for x in b[..4096].iter_mut() { *x = 0xAA }
    std::fs::write(&f, b).unwrap();
    let id = desk::start(d.to_str().unwrap(), "mn", "", 1);
    desk::push(id, &[0.1; 1600]);
    assert_eq!(desk::finish(id), "-model");
    for x in [d, down] { std::fs::remove_dir_all(x).unwrap() }
}
#[test]
fn the_list_says_where_everything_is() {
    assert!(store::base().starts_with("https://huggingface.co/TelegramMessenger/TinyASR/resolve/") && store::base().ends_with('/'));
    assert!(store::items().iter().all(|i| i.sha.len() == 64 && i.whole.len() == 64 && !i.name.contains('/')));
    assert!(!store::ready(Path::new("/nowhere"), "xx"));
}
