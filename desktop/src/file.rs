//! A recording that lies on this computer becomes text: «Бичлэгийг бичвэр болгох». The page reads the file and gives its
//! sound (ui/main.js); here it is cut at the pauses like a long dictation and sent, two pieces at a time. A voice in a
//! file never gives orders. All of it is in memory only, until the page is left.

use super::{asker, insert, lock, net, with_token, App, Mode};
use crate::apps::Kind;
use crate::mic::RATE;
use crate::speech::{self, failed, Ask, Piece, Whole};
use serde_json::{json, Value};
use std::sync::atomic::{AtomicBool, Ordering::Relaxed};
use std::sync::Mutex;
use std::time::Duration;
use tauri::ipc::{InvokeBody, Request};
use tauri::{AppHandle, Emitter, Manager};

/// Ten minutes, and a second for how files round it.
const LIMIT: usize = 601 * RATE as usize;
const AT_ONCE: usize = 2;
/// The server takes 20 requests a minute. "Too many" passes by itself, so the piece waits and goes again.
const WAIT: Duration = Duration::from_secs(5);
const TRIES: usize = 6;

/// `turn` is the page's own number for the file. It grows with every new one and when the page is left: what comes back for
/// an older one is thrown away.
#[derive(Default)]
pub struct File {
    turn: u64,
    sound: Vec<f32>,
    pieces: Vec<Piece>,
}

impl File {
    fn begin(&mut self, turn: u64) {
        if turn > self.turn {
            *self = Self { turn, ..Self::default() };
        }
    }
    fn add(&mut self, sound: &[u8]) -> Result<(), &'static str> {
        if self.sound.len() + sound.len() / 4 > LIMIT {
            self.sound = Vec::new();
            return Err("file_long");
        }
        self.sound.extend(sound.chunks_exact(4).map(|b| f32::from_le_bytes([b[0], b[1], b[2], b[3]])));
        Ok(())
    }
    /// Something is read or shown: the app must not restart by itself now.
    pub fn open(&self) -> bool {
        !self.sound.is_empty() || !self.pieces.is_empty()
    }
}

/// Sends the pieces that have no answer yet, and tells after each one how much is done. The first failure ends it: text
/// after a missing piece would not be shown anyway. None: the page was left.
fn read(file: &Mutex<File>, turn: u64, ask: &Ask, wait: &(dyn Fn(Duration) + Sync), tell: &(dyn Fn(usize, Whole) + Sync)) -> Option<Whole> {
    let left = || lock(file).turn != turn;
    let missing: Vec<usize> = {
        let mut f = lock(file);
        if f.turn != turn {
            return None;
        }
        if f.pieces.is_empty() {
            f.pieces = speech::cut(&std::mem::take(&mut f.sound));
        }
        (0..f.pieces.len()).filter(|n| failed(&f.pieces[*n].answer).is_some()).collect()
    };
    let (next, stop) = (Mutex::new(missing.into_iter()), AtomicBool::new(false));
    let work = || {
        while !stop.load(Relaxed) {
            let Some(n) = lock(&next).next() else { return };
            let Some(sound) = Some(lock(file)).filter(|f| f.turn == turn).map(|f| f.pieces[n].sound.clone()) else { return };
            let mut answer = ask(&sound);
            for _ in 0..TRIES {
                if answer.as_ref().err().is_none_or(|code| code != "rate_limited") {
                    break;
                }
                wait(WAIT);
                if left() {
                    return;
                }
                answer = ask(&sound);
            }
            let mut f = lock(file);
            if f.turn != turn {
                return;
            }
            if failed(&answer).is_some() {
                stop.store(true, Relaxed);
            }
            f.pieces[n].answer = answer;
            // Told while it is locked, so that the page never hears it in another order.
            tell(f.pieces.iter().filter(|p| failed(&p.answer).is_none()).map(|p| p.sound.len()).sum(), speech::whole(&f.pieces));
        }
    };
    std::thread::scope(|s| {
        for _ in 0..AT_ONCE {
            s.spawn(work);
        }
    });
    Some(lock(file)).filter(|f| f.turn == turn).map(|f| speech::whole(&f.pieces))
}

/// The same choices as for a dictation, but no «Товч үг».
fn written(app: &AppHandle, text: &str) -> String {
    let s = app.state::<App>();
    let c = lock(&s.config);
    if c.mode == Mode::English {
        return text.into();
    }
    let latin = c.script == "latin" || c.script == "keyboard" && insert::latin_keyboard(insert::front_window()) == Some(true);
    crate::style::Style { snippets: Vec::new(), ..c.style.clone() }.apply(text, Kind::Other, latin)
}

/// A file was chosen. An error says why nothing can be sent.
#[tauri::command(async)]
pub fn file_open(app: AppHandle, turn: u64) -> Result<(), &'static str> {
    let s = app.state::<App>();
    let here = super::first(&app);
    let token = {
        let mut a = lock(&s.account);
        if here {
            drop(a);
            lock(&s.file).begin(turn);
            return Ok(()); // nothing is asked of the server
        }
        if !a.configured() || !a.ready() {
            return Err(if !a.configured() { "not_configured" } else if a.email().is_some() { "unconfirmed" } else { "unauthorized" });
        }
        if !lock(&s.config).agreed {
            return Err("not_agreed");
        }
        a.token()
    };
    lock(&s.file).begin(turn);
    if let Ok(token) = token {
        net::warm(&token); // also says whether the server takes the own words as a hint
    }
    Ok(())
}

/// The next part of its sound: 16 kHz, one channel, 32-bit floats. The number of the file is in the header.
#[tauri::command(async)]
pub fn file_sound(app: AppHandle, request: Request<'_>) -> Result<(), &'static str> {
    let turn = request.headers().get("turn").and_then(|t| t.to_str().ok()?.parse().ok());
    let s = app.state::<App>();
    let mut f = lock(&s.file);
    if turn != Some(f.turn) {
        return Ok(()); // the page was left
    }
    match request.body() {
        InvokeBody::Raw(b) => f.add(b),
        // Where the WebView does not let bytes through, they come as a list of numbers.
        InvokeBody::Json(v) => f.add(&serde_json::from_value::<Vec<u8>>(v.clone()).map_err(|_| "file_unread")?),
    }
}

/// Turns it into text; the second time only what is missing. None: the page was left.
#[tauri::command(async)]
pub fn file_read(app: AppHandle, turn: u64) -> Option<Value> {
    let s = app.state::<App>();
    let mode = lock(&s.config).mode;
    let ask = asker(&app, mode, None);
    let whole = read(&s.file, turn, &ask, &std::thread::sleep, &|done, w| {
        let _ = app.emit_to("main", "file", json!({"turn": turn, "done": done as f32 / RATE as f32, "text": written(&app, &w.text)}));
    })?;
    if whole.usage.is_some() {
        *lock(&s.usage) = whole.usage.clone();
    }
    Some(json!({"text": written(&app, &whole.text), "failed": whole.failed, "usage": whole.usage}))
}

/// The page was left, or «Болих».
#[tauri::command(async)]
pub fn file_close(app: AppHandle, turn: u64) {
    lock(&app.state::<App>().file).begin(turn);
}

/// The same in a few lines, after a tap.
#[tauri::command(async)]
pub fn file_gist(app: AppHandle, text: &str) -> Result<String, String> {
    let s = app.state::<App>();
    if !lock(&s.config).agreed {
        return Err("not_agreed".into());
    }
    let new = with_token(&s, |token| net::rewrite("gist", text, token)).map_err(|code| if code == "edit_failed" { "gist_failed".into() } else { code })?;
    Ok(written(&app, &new.text))
}

#[tauri::command(async)]
pub fn file_copy(text: &str) -> bool {
    insert::copy(text)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::net::Heard;
    use std::sync::Arc;

    const SECOND: usize = RATE as usize;

    /// Each piece of this sound says which one it is: its loudness.
    fn file(pieces: usize) -> Mutex<File> {
        let one = |n: usize| Piece { sound: vec![n as f32 / 100.0; 10], answer: Err("waiting".into()) };
        Mutex::new(File { turn: 1, sound: Vec::new(), pieces: (1..=pieces).map(one).collect() })
    }
    fn number(sound: &[f32]) -> usize {
        (sound[0] * 100.0).round() as usize
    }
    fn heard(n: usize) -> Result<Heard, String> {
        Ok(Heard { text: format!("үг{n}"), fallback: false, usage: None })
    }
    /// Answers with `say(piece, how often it was asked before)` and keeps the numbers of the pieces it was asked for.
    fn asked(say: impl Fn(usize, usize) -> Result<Heard, String> + Send + Sync + 'static) -> (Ask, Arc<Mutex<Vec<usize>>>) {
        let all = Arc::new(Mutex::new(Vec::new()));
        let seen = all.clone();
        let ask: Ask = Arc::new(move |sound| {
            let n = number(sound);
            let before = {
                let mut s = lock(&seen);
                s.push(n);
                s.iter().filter(|m| **m == n).count() - 1
            };
            say(n, before)
        });
        (ask, all)
    }
    fn quick(_: Duration) {}
    fn quiet(_: usize, _: Whole) {}

    #[test]
    fn the_text_is_in_order_however_the_answers_come() {
        let (ask, all) = asked(|n, _| {
            std::thread::sleep(Duration::from_millis(if n % 2 == 1 { 30 } else { 1 }));
            heard(n)
        });
        let told = Mutex::new(Vec::new());
        let whole = read(&file(7), 1, &ask, &quick, &|done, w| lock(&told).push((done, w.text))).unwrap();
        assert_eq!((whole.text.as_str(), whole.failed), ("үг1 үг2 үг3 үг4 үг5 үг6 үг7", None));
        assert_eq!(lock(&all).len(), 7);
        let told = lock(&told);
        assert_eq!(told.iter().map(|t| t.0).collect::<Vec<_>>(), [10, 20, 30, 40, 50, 60, 70]);
        assert!(told.iter().all(|(_, t)| whole.text.starts_with(t.as_str())), "never a hole on the way: {told:?}");
    }

    #[test]
    fn never_more_than_two_at_once() {
        let now = Arc::new(Mutex::new((0, 0)));
        let count = now.clone();
        let ask: Ask = Arc::new(move |s| {
            {
                let mut c = lock(&count);
                *c = (c.0 + 1, c.1.max(c.0 + 1));
            }
            std::thread::sleep(Duration::from_millis(5));
            lock(&count).0 -= 1;
            heard(number(s))
        });
        read(&file(9), 1, &ask, &quick, &quiet).unwrap();
        assert_eq!(lock(&now).1, 2);
    }

    #[test]
    fn no_hole_when_a_middle_piece_fails_and_only_the_missing_go_again() {
        let f = file(6);
        let (ask, all) = asked(|n, before| if n == 3 && before == 0 { Err("no_network".into()) } else { heard(n) });
        let whole = read(&f, 1, &ask, &quick, &quiet).unwrap();
        assert_eq!((whole.text.as_str(), whole.failed.as_deref()), ("үг1 үг2", Some("no_network")));
        let first = lock(&all).clone();
        let whole = read(&f, 1, &ask, &quick, &quiet).unwrap();
        assert_eq!((whole.text.as_str(), whole.failed), ("үг1 үг2 үг3 үг4 үг5 үг6", None));
        let mut again = lock(&all)[first.len()..].to_vec();
        again.sort_unstable();
        assert_eq!(again, (1..=6).filter(|n| *n == 3 || !first.contains(n)).collect::<Vec<_>>());
    }

    #[test]
    fn too_many_requests_wait_five_seconds_and_six_times_at_most() {
        let waited = Mutex::new(Vec::new());
        let wait = |d: Duration| lock(&waited).push(d);
        let (ask, _) = asked(|n, before| if n == 2 && before < 6 { Err("rate_limited".into()) } else { heard(n) });
        assert_eq!(read(&file(3), 1, &ask, &wait, &quiet).unwrap().text, "үг1 үг2 үг3");
        assert_eq!(*lock(&waited), [WAIT; 6]);

        lock(&waited).clear();
        let (ask, all) = asked(|_, _| Err("rate_limited".into()));
        assert_eq!(read(&file(1), 1, &ask, &wait, &quiet).unwrap().failed.as_deref(), Some("rate_limited"));
        assert_eq!((lock(&waited).len(), lock(&all).len()), (6, 7));

        // The month is used up: waiting would not help. What there is stays.
        lock(&waited).clear();
        let (ask, _) = asked(|n, _| if n >= 3 { Err("quota_exceeded".into()) } else { heard(n) });
        let whole = read(&file(9), 1, &ask, &wait, &quiet).unwrap();
        assert_eq!((whole.text.as_str(), whole.failed.as_deref(), lock(&waited).len()), ("үг1 үг2", Some("quota_exceeded"), 0));
    }

    #[test]
    fn leaving_the_page_ends_it_and_frees_the_sound() {
        let f = Arc::new(file(8));
        let page = f.clone();
        let (ask, all) = asked(move |n, _| {
            if n == 2 {
                lock(&page).begin(2);
            }
            // The page is left while the second is asked for. On a busy computer that thread may be slow: the others wait for it.
            while n > 2 && lock(&page).turn == 1 {
                std::thread::yield_now();
            }
            heard(n)
        });
        assert!(read(&f, 1, &ask, &quick, &quiet).is_none());
        assert!(!lock(&f).open() && lock(&all).len() <= 4, "{:?}", lock(&all));
        // Left while it waited: it does not ask again.
        let f = Arc::new(file(1));
        let (ask, all) = asked(|_, _| Err("rate_limited".into()));
        assert!(read(&f, 1, &ask, &|_| lock(&f).begin(2), &quiet).is_none());
        assert_eq!(lock(&all).len(), 1);
        // A slow «open» of an older file does not end a newer one.
        lock(&f).begin(1);
        assert_eq!(lock(&f).turn, 2);
    }

    #[test]
    fn a_whole_file_of_ten_minutes_and_not_more() {
        let second: Vec<u8> = (0..SECOND).flat_map(|i| ((i as f32 * 0.17).sin() * 0.3).to_le_bytes()).collect();
        let mut f = File::default();
        for _ in 0..601 {
            f.add(&second).unwrap();
        }
        assert_eq!(f.sound.len(), LIMIT);
        assert_eq!(f.add(&second[..4]), Err("file_long"));
        assert!(!f.open(), "nothing is left to send");
    }

    #[test]
    fn silence_is_not_sent() {
        let f = Mutex::new(File { turn: 1, sound: vec![0.0; 70 * SECOND], pieces: Vec::new() });
        let (ask, all) = asked(|n, _| heard(n));
        let whole = read(&f, 1, &ask, &quick, &quiet).unwrap();
        assert_eq!((whole.failed.as_deref(), lock(&all).len()), (Some("no_speech_recognized"), 0));
    }
}
