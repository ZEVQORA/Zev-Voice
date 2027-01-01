//! Speech heard on this computer, without the internet: native/zev-asr, the same as on the phones. Which languages are here,
//! how they come and go, and when this computer listens instead of the server. Sound and text are in memory only.

use crate::mic::RATE;
use crate::speech::{failed, Answer};
use crate::net::{Heard, Mode};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::io::{Read, Seek, SeekFrom, Write};
use std::path::Path;
use std::sync::atomic::{AtomicU64, Ordering::Relaxed};
use std::sync::{Mutex, MutexGuard};
use std::time::{Duration, Instant};
use zev_asr::{desk, store};

/// The one switch: false, and the app is as it was before.
pub const ON: bool = true;
/// How long the server has for the rest once the user has stopped, when this computer could do it too.
pub const PATIENCE: Duration = Duration::from_secs(8);
/// After the server failed this computer goes first for a while.
const TROUBLE: Duration = Duration::from_secs(120);

#[derive(Clone, Copy, PartialEq, Debug, Default, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Hear {
    #[default]
    Auto,
    Offline,
    Cloud,
}

fn lock<T>(m: &'static Mutex<T>) -> MutexGuard<'static, T> {
    m.lock().unwrap_or_else(|e| e.into_inner())
}

/// Who listens. By itself only when the server cannot: it writes English words inside Mongolian better, 35 of 37 against 18
/// (docs/hybrid-benchmark.md). The same rule as `Voices.phone` on Android.
pub fn first(hear: Hear, ready: bool, server: bool, trouble: bool) -> bool {
    hear == Hear::Offline || hear == Hear::Auto && ready && (!server || trouble)
}

static FELL: Mutex<Option<Instant>> = Mutex::new(None);
pub fn fell() {
    *lock(&FELL) = Some(Instant::now());
}
pub fn trouble() -> bool {
    lock(&FELL).is_some_and(|t| t.elapsed() < TROUBLE)
}

/// The languages that can be heard now, Mongolian first.
pub fn langs(dir: &Path) -> Vec<&'static str> {
    if !ON {
        return Vec::new();
    }
    store::items().into_iter().filter(|i| store::ready(dir, i.pack)).flat_map(|i| i.langs).collect()
}

fn threads() -> usize {
    std::thread::available_parallelism().map_or(1, |n| (n.get() / 2).clamp(1, 4))
}

/// One dictation heard here. Dropping it breaks it off.
pub struct Take(i64);

impl Take {
    pub fn start(dir: &Path, lang: &str, words: &str) -> Option<Self> {
        let id = desk::start(&dir.to_string_lossy(), lang, words, threads());
        (id != 0).then_some(Self(id))
    }
    pub fn push(&self, sound: &[f32]) {
        desk::push(self.0, sound);
    }
    /// `mode`: tidying and translating need the server, so then the text is said to be as spoken.
    pub fn finish(self, mode: Mode) -> Answer {
        let said = desk::finish(self.0);
        rest();
        match said.strip_prefix('+').map(str::trim) {
            Some("") => Err("no_speech_recognized".into()),
            Some(text) => Ok(Heard { text: text.into(), fallback: mode != Mode::Raw, usage: None }),
            None => Err(if said == "-model" { "voice_file" } else { "canceled" }.into()),
        }
    }
}
impl Drop for Take {
    fn drop(&mut self) {
        desk::cancel(self.0);
    }
}

/// A whole piece at once.
pub fn hear(dir: &Path, lang: &str, words: &str, sound: &[f32], mode: Mode) -> Answer {
    let take = Take::start(dir, lang, words).ok_or("voice_none")?;
    sound.chunks(RATE as usize).for_each(|s| take.push(s));
    take.finish(mode)
}

/// The server first, but not for long; then here. What the server said is told when nothing came of it here either.
/// `here` is told whether the server never got it, so nobody has counted it. When the month is gone it is gone here as well.
pub fn either(cloud: impl FnOnce() -> Answer + Send + 'static, here: impl FnOnce(bool) -> Answer) -> Answer {
    let (tell, told) = std::sync::mpsc::channel();
    std::thread::spawn(move || tell.send(cloud()));
    let answer = told.recv_timeout(PATIENCE).unwrap_or(Err("timeout".into()));
    let wrong = failed(&answer);
    if wrong.is_none() || wrong == Some("quota_exceeded") {
        return answer;
    }
    fell();
    let mine = here(wrong == Some("no_network"));
    if failed(&mine).is_some() { answer } else { mine }
}

/// The live way to the server: when it hangs, `either` goes on here at once.
pub fn within(live: impl FnOnce() -> Option<Answer> + Send + 'static) -> Option<Answer> {
    let (tell, told) = std::sync::mpsc::channel();
    std::thread::spawn(move || tell.send(live()));
    told.recv_timeout(PATIENCE).unwrap_or_else(|_| {
        fell();
        None
    })
}

/// Two minutes after the last speech the memory goes back.
fn rest() {
    static LAST: AtomicU64 = AtomicU64::new(0);
    let mine = LAST.fetch_add(1, Relaxed) + 1;
    std::thread::spawn(move || {
        std::thread::sleep(Duration::from_secs(120));
        if LAST.load(Relaxed) == mine {
            desk::rest();
        }
    });
}

// ---------- the files ----------

#[derive(Default)]
struct Getting {
    /// Grows with every download and when one is stopped: what an older one still does is thrown away.
    turn: u64,
    pack: &'static str,
    done: u64,
    all: u64,
    failed: Option<(&'static str, &'static str)>,
}
static GETTING: Mutex<Getting> = Mutex::new(Getting { turn: 0, pack: "", done: 0, all: 0, failed: None });

/// For the page «Яриа таних горим»: every pack with its languages, what is still to come, and how far it is.
pub fn view(dir: &Path) -> Value {
    let g = lock(&GETTING);
    let mut packs: Vec<&str> = store::items().iter().map(|i| i.pack).collect();
    packs.dedup();
    packs.into_iter().map(|p| {
        let langs: Vec<_> = store::items().into_iter().filter(|i| i.pack == p).flat_map(|i| i.langs).collect();
        let bytes: u64 = store::missing(dir, p).iter().map(|i| i.bytes).sum();
        json!({ "pack": p, "langs": langs, "ready": bytes == 0, "bytes": bytes, "coming": (g.pack == p).then(|| 100 * g.done / g.all.max(1)), "failed": g.failed.filter(|f| f.0 == p).map(|f| f.1) })
    }).collect()
}

/// Fetches a pack. What came stays, so the next try goes on from there. `tell` is called when there is something new to show.
pub fn fetch(dir: &Path, pack: &str, tell: impl Fn()) {
    let need = store::missing(dir, pack);
    let Some(name) = need.first().map(|i| i.pack) else { return };
    let turn = {
        let mut g = lock(&GETTING);
        if !g.pack.is_empty() {
            return;
        }
        *g = Getting { turn: g.turn + 1, pack: name, all: need.iter().map(|i| i.bytes).sum(), ..Default::default() };
        g.turn
    };
    tell();
    let mut before = 0;
    let done = need.iter().try_for_each(|i| {
        let part = dir.join(format!("{}.part", i.name));
        get(&format!("{}{}.gz", store::base(), i.name), &part, i.bytes, |n| {
            let mut g = lock(&GETTING);
            if g.turn != turn {
                return false;
            }
            g.done = before + n;
            drop(g);
            tell();
            true
        })?;
        before += i.bytes;
        store::install(dir, i.name, &part).map_err(|e| if e == "no space" { "voice_space" } else { "voice_wrong" })
    });
    let mut g = lock(&GETTING);
    if g.turn == turn {
        *g = Getting { turn, failed: done.err().map(|e| (name, e)), ..Default::default() };
        drop(g);
        tell();
    }
}
pub fn stop() {
    let mut g = lock(&GETTING);
    *g = Getting { turn: g.turn + 1, ..Default::default() };
}
pub fn remove(dir: &Path, pack: &str) {
    desk::rest(); // Windows does not delete a file that is open
    store::remove(dir, pack);
}

/// Two megabytes at a time, each within a minute: a connection that hangs is noticed, and nothing is fetched twice. Nobody is
/// told who asks. `on` says whether to go on.
const PART: u64 = 2 << 20;
fn get(url: &str, to: &Path, size: u64, on: impl Fn(u64) -> bool) -> Result<(), &'static str> {
    static AGENT: std::sync::LazyLock<ureq::Agent> = std::sync::LazyLock::new(|| {
        ureq::Agent::config_builder().http_status_as_error(false).timeout_global(Some(Duration::from_secs(60)))
            .tls_config(ureq::tls::TlsConfig::builder().root_certs(ureq::tls::RootCerts::PlatformVerifier).build()).build().into()
    });
    std::fs::create_dir_all(to.parent().ok_or("voice_space")?).map_err(|_| "voice_space")?;
    let mut file = std::fs::OpenOptions::new().create(true).append(true).open(to).map_err(|_| "voice_space")?;
    let mut have = file.seek(SeekFrom::End(0)).map_err(|_| "voice_space")?;
    let mut again = 0;
    while have != size {
        if have > size {
            (have, _) = (0, file.set_len(0).map_err(|_| "voice_space")?);
        }
        let before = have;
        let r = AGENT.get(url).header("Accept-Encoding", "identity").header("Range", format!("bytes={have}-{}", (have + PART).min(size) - 1)).call();
        if let Ok(mut r) = r {
            match r.status().as_u16() {
                206 => {}
                200 => (have, _) = (0, file.set_len(0).map_err(|_| "voice_space")?), // it does not know parts
                429 | 500.. => {}
                _ => return Err("voice_wrong"),
            }
            if r.status().is_success() {
                let mut from = r.body_mut().as_reader();
                let mut b = vec![0; 1 << 16];
                while let Ok(n @ 1..) = from.read(&mut b) {
                    if !on(have) {
                        return Err("canceled");
                    }
                    have += n as u64;
                    if have > size {
                        let _ = std::fs::remove_file(to);
                        return Err("voice_wrong");
                    }
                    file.write_all(&b[..n]).map_err(|_| "voice_space")?;
                }
            }
        }
        if !on(have) {
            return Err("canceled");
        }
        again = if have > before { 0 } else { again + 1 };
        if again == 3 {
            return Err("voice_net");
        }
        if again > 0 {
            std::thread::sleep(Duration::from_secs(again));
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::Arc;

    /// The folder scripts/voices.py made. Without it these tests fail: a stub is not a recogniser.
    fn models() -> std::path::PathBuf {
        std::env::var_os("ZEV_MODELS").expect("ZEV_MODELS: python scripts/voices.py <folder>").into()
    }
    /// native/zev-asr/tests/mn.wav: "Пирамидууд дээр дүрслэлийг харуулах…"
    fn said() -> Vec<f32> {
        include_bytes!("../../native/zev-asr/tests/mn.wav")[44..].chunks_exact(2).map(|b| f32::from(i16::from_le_bytes([b[0], b[1]])) / 32768.0).collect()
    }
    fn right(a: &Answer) -> bool {
        a.as_ref().is_ok_and(|h| h.text.starts_with("Пирамид") && h.text.contains("бүрийн") && h.text.contains("байдаг"))
    }

    #[test]
    fn who_listens() {
        use Hear::*;
        for (hear, ready, server, trouble, here) in [(Auto, true, true, false, false), (Auto, true, false, false, true), (Auto, true, true, true, true), (Auto, false, false, true, false), (Offline, false, true, false, true), (Cloud, true, false, true, false)] {
            assert_eq!(first(hear, ready, server, trouble), here, "{hear:?} {ready} {server} {trouble}");
        }
        assert_eq!(serde_json::to_string(&Offline).unwrap(), "\"offline\"");
    }

    #[test]
    fn a_dictation_is_heard_here_and_nothing_is_asked() {
        let (dir, asked) = (models(), Arc::new(AtomicU64::new(0)));
        let seen = asked.clone();
        let ask: crate::speech::Ask = Arc::new(move |_| { seen.fetch_add(1, Relaxed); Err("asked".into()) });
        let spent = Arc::new(AtomicU64::new(0));
        let sum = spent.clone();
        let count: crate::speech::Count = Arc::new(move |s: &[f32]| { sum.fetch_add(crate::minutes::of_sound(s) as u64, Relaxed); });
        let speech = crate::speech::Speech::here(Mode::Raw, Take::start(&dir, "", "").unwrap(), ask.clone(), count.clone());
        said().chunks(RATE as usize / 20).for_each(|s| speech.hear(s));
        speech.end();
        let pieces = speech.answers();
        assert!(pieces.len() == 1 && right(&pieces[0].answer), "{:?}", pieces[0].answer.as_ref().map(|h| &h.text));
        // Silence is not a dictation, and one that is broken off gives nothing.
        let quiet = crate::speech::Speech::here(Mode::Raw, Take::start(&dir, "mn", "").unwrap(), ask, count);
        quiet.hear(&vec![0.0; RATE as usize]);
        quiet.end();
        assert!(quiet.answers().is_empty());
        assert_eq!((asked.load(Relaxed), spent.load(Relaxed)), (0, 5), "a sentence of seven seconds, two of them silence");
        assert!(Take::start(&dir.join("nowhere"), "", "").is_none());
    }

    #[test]
    fn the_server_did_not_answer_so_it_is_heard_here_once() {
        let (dir, n) = (models(), std::cell::Cell::new(0));
        let here = |ours: bool| { n.set(n.get() + 1); assert!(ours); hear(&dir, "", "", &said(), Mode::Tidy) };
        let a = either(|| Err("no_network".into()), here);
        assert!(right(&a) && a.unwrap().fallback && n.get() == 1 && trouble());
        let good = || Ok(Heard { text: "үг".into(), fallback: false, usage: None });
        assert_eq!((either(good, here).unwrap().text.as_str(), n.get()), ("үг", 1));
        assert_eq!(either(|| Err("no_speech_recognized".into()), here).unwrap_err(), "no_speech_recognized", "nobody spoke: nothing to do again");
        assert_eq!(either(|| Err("busy".into()), |ours| { assert!(!ours, "it may have been counted"); Err("voice_file".into()) }).unwrap_err(), "busy");
        assert_eq!(either(|| Err("quota_exceeded".into()), here).unwrap_err(), "quota_exceeded", "the month is gone here too");
        assert_eq!(n.get(), 1);
    }

    /// A small server that breaks off, knows parts, and once sends the wrong thing.
    #[test]
    fn a_file_comes_in_parts_and_goes_on_after_a_break() {
        let body: Arc<Vec<u8>> = Arc::new((0..(PART + 700_000)).map(|i| (i * 31 % 251) as u8).collect());
        let (server, all) = (std::net::TcpListener::bind("127.0.0.1:0").unwrap(), body.clone());
        let at = format!("http://{}/f", server.local_addr().unwrap());
        let asked: Arc<Mutex<Vec<String>>> = Arc::default();
        let seen = asked.clone();
        std::thread::spawn(move || {
            for (n, s) in server.incoming().enumerate() {
                let (mut s, mut head) = (s.unwrap(), Vec::new());
                let mut b = [0; 1];
                while !head.ends_with(b"\r\n\r\n") && s.read(&mut b).unwrap_or(0) == 1 { head.push(b[0]); }
                let head = String::from_utf8(head).unwrap().to_lowercase();
                let range = head.lines().find_map(|l| l.strip_prefix("range: bytes=")).unwrap().to_owned();
                let (from, to) = range.split_once('-').map(|(a, b)| (a.parse::<usize>().unwrap(), b.parse::<usize>().unwrap() + 1)).unwrap();
                seen.lock().unwrap().push(range);
                let _ = write!(s, "HTTP/1.1 206 Partial Content\r\nContent-Length: {}\r\nConnection: close\r\n\r\n", to - from);
                let _ = s.write_all(&all[from..if n == 0 { from + 300_000 } else { to }]); // the first one breaks off
            }
        });
        let to = std::env::temp_dir().join(format!("zev-part-{}", std::process::id()));
        let _ = std::fs::remove_file(&to);
        assert_eq!(get(&at, &to, body.len() as u64, |have| have < PART), Err("canceled"));
        let kept = std::fs::metadata(&to).unwrap().len();
        assert!(kept >= 300_000);
        assert_eq!(get(&at, &to, body.len() as u64, |_| true), Ok(()));
        assert!(std::fs::read(&to).unwrap() == **body);
        assert!(asked.lock().unwrap().iter().any(|r| r.starts_with(&format!("{kept}-"))), "it went on from where it was");
        std::fs::remove_file(&to).unwrap();
    }
}
