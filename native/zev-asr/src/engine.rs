//! One recording to text, on a thread of its own: sound goes in while the person speaks, so little is left to do when they stop.
//! Nothing is written anywhere and nothing is logged. There is no confidence: the recogniser gives none, and none is made up.
use crate::text;
use std::cell::RefCell;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering::Relaxed};
use std::sync::mpsc::{channel, Receiver, Sender};
use std::sync::{Arc, Mutex};
use std::thread::JoinHandle;
use tinyasr::{lid, Models, Transcription, VadState, Word};

const RATE: usize = 16_000;
const CHUNK: usize = 512; // 32 ms, what the voice detector takes
const LEAD: usize = RATE / 2; // silence before the first word: without it a very short recording can come out empty
const PAUSE: usize = 18; // chunks, 0.58 s: a new sentence, which may be in another language
const DECIDE: f32 = 3.0; // seconds of speech after which the language is certain enough not to wait for the pause
const LEAVE: f32 = 2.0; // the main language is left only after so much speech
const SURE: f32 = 0.5;
const AGAIN: usize = 30 * RATE;

/// A language on the device: its code and the model file that knows it.
#[derive(Clone, Debug, PartialEq)]
pub struct Lang { pub code: String, pub model: PathBuf }
/// What the person chose. The first language is theirs; with more than one, each sentence is heard in its own.
#[derive(Clone, Debug, Default)]
pub struct Setup { pub langs: Vec<Lang>, pub vad: PathBuf, pub lid: PathBuf, pub words: Vec<String>, pub threads: usize }
#[derive(Clone, Debug, PartialEq)]
pub enum Fail { Cancelled, Model(String) }
/// `langs`: the language of each stretch, in order. `seconds`: how much sound there was.
#[derive(Clone, Debug, Default, PartialEq)]
pub struct Heard { pub text: String, pub langs: Vec<String>, pub seconds: f32 }

/// The loaded models. They stay until `rest`, so the next recording starts at once.
#[derive(Default)]
pub struct Engine { kept: Mutex<Kept> }
#[derive(Default)]
struct Kept { models: Vec<(PathBuf, Arc<Models>)>, lid: Option<(PathBuf, Arc<lid::Model>)> }

impl Engine {
    pub fn new() -> Engine { Engine::default() }
    fn model(&self, path: &Path, s: &Setup) -> Result<Arc<Models>, Fail> {
        let mut k = self.kept.lock().unwrap_or_else(|e| e.into_inner());
        if let Some((_, m)) = k.models.iter().find(|(p, _)| p == path) { return Ok(m.clone()) }
        let mut m = Models::load_file(path, &s.vad).map_err(|e| Fail::Model(e.into()))?;
        m.set_threads(s.threads.max(1));
        let m = Arc::new(m);
        k.models.push((path.into(), m.clone()));
        Ok(m)
    }
    fn lid(&self, s: &Setup) -> Result<Arc<lid::Model>, Fail> {
        let mut k = self.kept.lock().unwrap_or_else(|e| e.into_inner());
        if let Some((p, m)) = &k.lid { if *p == s.lid { return Ok(m.clone()) } }
        let mut m = lid::Model::from_file(&s.lid).map_err(|e| Fail::Model(e.into()))?;
        m.set_threads(s.threads.max(1));
        let m = Arc::new(m);
        k.lid = Some((s.lid.clone(), m.clone()));
        Ok(m)
    }
    /// Loads what the first words need, before anybody speaks.
    pub fn warm(&self, s: &Setup) -> Result<(), Fail> {
        let first = s.langs.first().ok_or_else(|| Fail::Model("no language".into()))?;
        self.model(&first.model, s)?;
        if s.langs.len() > 1 { self.lid(s)?; }
        Ok(())
    }
    /// Gives the memory back. A recording that is running keeps what it uses until it ends.
    pub fn rest(&self) { *self.kept.lock().unwrap_or_else(|e| e.into_inner()) = Kept::default() }
    /// Keeps only the main language after a recording in several: for phones.
    pub fn trim(&self, main: &Path) { self.kept.lock().unwrap_or_else(|e| e.into_inner()).models.retain(|(p, _)| p == main) }
    pub fn loaded(&self) -> usize { self.kept.lock().unwrap_or_else(|e| e.into_inner()).models.len() }

    pub fn start(self: &Arc<Engine>, setup: Setup) -> Take {
        let (tx, rx) = channel();
        let stop = Arc::new(AtomicBool::new(false));
        let (engine, cancelled) = (self.clone(), stop.clone());
        let work = std::thread::Builder::new().name("zev-asr".into()).spawn(move || Run { engine: &engine, setup: &setup, stop: &cancelled, rx, held: RefCell::default() }.go()).ok();
        Take { tx: Some(tx), stop, work }
    }
}

/// One recording. Dropped without `finish` it is cancelled.
pub struct Take { tx: Option<Sender<Vec<f32>>>, stop: Arc<AtomicBool>, work: Option<JoinHandle<Result<Heard, Fail>>> }
impl Take {
    pub fn push(&self, sound: &[f32]) { if let Some(tx) = &self.tx { let _ = tx.send(sound.to_vec()); } }
    pub fn canceller(&self) -> Arc<AtomicBool> { self.stop.clone() }
    pub fn cancel(&self) { self.stop.store(true, Relaxed) }
    /// Waits for the rest. After a cancel there is never a text, however late it came.
    pub fn finish(mut self) -> Result<Heard, Fail> {
        self.tx = None;
        let out = self.work.take().map(|w| w.join().unwrap_or_else(|_| Err(Fail::Model("stopped".into())))).unwrap_or_else(|| Err(Fail::Model("no thread".into())));
        if self.stop.load(Relaxed) { Err(Fail::Cancelled) } else { out }
    }
}
impl Drop for Take { fn drop(&mut self) { if self.work.is_some() { self.cancel() } } }

struct Run<'a> { engine: &'a Engine, setup: &'a Setup, stop: &'a AtomicBool, rx: Receiver<Vec<f32>>, held: RefCell<Vec<f32>> }
enum Next { Sound(Vec<f32>), End }

impl Run<'_> {
    /// The sound that has come, at most `most` samples of it.
    fn next(&self, most: usize) -> Result<Next, Fail> {
        if self.stop.load(Relaxed) { return Err(Fail::Cancelled) }
        let mut held = self.held.borrow_mut();
        if held.is_empty() { match self.rx.recv() { Ok(a) => *held = a, Err(_) => return Ok(Next::End) } }
        while held.len() < most { match self.rx.try_recv() { Ok(b) => held.extend(b), Err(_) => break } }
        let n = held.len().min(most);
        let rest = held.split_off(n);
        Ok(Next::Sound(std::mem::replace(&mut *held, rest)))
    }
    fn go(&self) -> Result<Heard, Fail> {
        let s = self.setup;
        let main = s.langs.first().ok_or_else(|| Fail::Model("no language".into()))?;
        let m = self.engine.model(&main.model, s)?;
        if s.langs.len() == 1 { self.one(&m, &main.code) } else { self.many() }
    }
    fn begin<'m>(&self, m: &'m Models, lang: &str, beam: usize) -> Result<Transcription<'m>, Fail> {
        let mut t = Transcription::new(m, lang, beam).map_err(Fail::Model)?;
        if beam > 1 && lang == "mn" && !s_empty(&self.setup.words) {
            t.set_context_phrases(&self.setup.words.iter().map(String::as_str).collect::<Vec<_>>(), 1.5);
        }
        t.push(&[0.0; LEAD]);
        Ok(t)
    }
    fn drain(&self, t: &mut Transcription, out: &mut String) -> Result<(), Fail> {
        loop {
            if self.stop.load(Relaxed) { return Err(Fail::Cancelled) }
            let Some(w) = t.next() else { return Ok(()) };
            add(out, &w);
        }
    }
    /// The beam can prefer silence for a very short recording: read once more, the plain way.
    fn again(&self, m: &Models, lang: &str, sound: &[f32], out: &mut String) -> Result<(), Fail> {
        if !out.is_empty() || sound.is_empty() || sound.len() > AGAIN || !self.spoke(sound) { return Ok(()) }
        let mut t = self.begin(m, lang, 1)?;
        t.push(sound);
        t.finish();
        self.drain(&mut t, out)
    }
    /// A quarter of a second of speech is in it: a knock or a breath is not read again, or words would be made up for it.
    fn spoke(&self, sound: &[f32]) -> bool { Cutter::new(&self.setup.vad).is_ok_and(|mut c| { c.hear(sound); c.speech() >= 0.25 }) }
    fn one(&self, m: &Models, lang: &str) -> Result<Heard, Fail> {
        let mut t = self.begin(m, lang, tinyasr::DEFAULT_BEAM)?;
        let (mut out, mut head, mut n) = (String::new(), vec![], 0);
        while let Next::Sound(a) = self.next(10 * RATE)? {
            n += a.len();
            if head.len() <= AGAIN { head.extend_from_slice(&a) }
            t.push(&a);
            self.drain(&mut t, &mut out)?;
        }
        t.finish();
        self.drain(&mut t, &mut out)?;
        self.again(m, lang, &head, &mut out)?;
        Ok(Heard { text: written(lang, &out), langs: vec![lang.into()], seconds: n as f32 / RATE as f32 })
    }
    fn many(&self) -> Result<Heard, Fail> {
        let s = self.setup;
        let lid = self.engine.lid(s)?;
        let first = self.engine.model(&s.langs[0].model, s)?;
        let mut cut = Cutter::new(&s.vad)?;
        let codes: Vec<&str> = s.langs.iter().map(|l| l.code.as_str()).collect();
        let (mut parts, mut n, mut now): (Vec<(usize, String)>, usize, usize) = (vec![], 0, 0);
        let mut model = first;
        // A stretch of one language keeps one transcription, so a sentence is read with what came before it.
        'stretch: loop {
            let m = model.clone();
            let lang = codes[now];
            let mut t = self.begin(&m, lang, tinyasr::DEFAULT_BEAM)?;
            let (mut out, mut head) = (String::new(), vec![]);
            let mut chosen = !cut.sound.is_empty(); // the sound that made us change language is still here
            loop {
                if chosen {
                    let a = std::mem::take(&mut cut.sound);
                    if head.len() <= AGAIN { head.extend_from_slice(&a) }
                    t.push(&a);
                    self.drain(&mut t, &mut out)?;
                    if cut.quiet >= PAUSE { chosen = false; cut.marks.clear() }
                }
                let end = match self.next(RATE / 5)? { Next::Sound(a) => { n += a.len(); cut.hear(&a); false } Next::End => true };
                if !chosen {
                    let secs = cut.speech();
                    let over = end || cut.quiet >= PAUSE;
                    if secs >= DECIDE || over && secs > 0.0 {
                        let want = self.choose(&lid, &cut, &codes, now, secs);
                        chosen = true;
                        if want != now {
                            t.finish();
                            self.drain(&mut t, &mut out)?;
                            self.again(&m, lang, &head, &mut out)?;
                            keep(&mut parts, now, out);
                            now = want;
                            drop(t);
                            model = self.engine.model(&s.langs[now].model, s)?;
                            continue 'stretch;
                        }
                    } else if over && cut.sound.len() > 2 * RATE { cut.forget() }
                }
                if end {
                    if chosen { let a = std::mem::take(&mut cut.sound); head.extend_from_slice(&a); t.push(&a); t.push(&cut.rest) }
                    t.finish();
                    self.drain(&mut t, &mut out)?;
                    self.again(&m, lang, &head, &mut out)?;
                    keep(&mut parts, now, out);
                    break 'stretch;
                }
            }
        }
        let mut text = String::new();
        for (k, p) in &parts {
            let w = written(codes[*k], p);
            if !text.is_empty() && !text.ends_with('\n') && !w.is_empty() { text.push(' ') }
            text.push_str(&w);
        }
        Ok(Heard { text, langs: parts.iter().map(|(k, _)| codes[*k].to_string()).collect(), seconds: n as f32 / RATE as f32 })
    }
    /// The language of a sentence. The main one unless there was enough speech and the detector is sure: measured, no
    /// Mongolian sentence of 84 was taken for another language (docs/hybrid-benchmark.md).
    fn choose(&self, lid: &lid::Model, cut: &Cutter, codes: &[&str], now: usize, secs: f32) -> usize {
        let Some((l, p)) = lid.detect(&cut.spoken(), codes) else { return 0 };
        let k = codes.iter().position(|c| *c == l).unwrap_or(0);
        let enough = if k == now { 1.0 } else { LEAVE };
        if k == 0 || p < SURE || secs < enough { 0 } else { k }
    }
}
fn s_empty(w: &[String]) -> bool { w.iter().all(|x| x.trim().is_empty()) }
fn add(out: &mut String, words: &[Word]) { for w in words { if !out.is_empty() && !w.join { out.push(' ') } out.push_str(&w.text) } }
fn keep(parts: &mut Vec<(usize, String)>, lang: usize, text: String) { if !text.trim().is_empty() { parts.push((lang, text)) } }
fn written(lang: &str, heard: &str) -> String {
    match lang { "mn" => text::tidy(heard), "en" => crate::spoken::signs(heard.trim()), _ => heard.trim().into() }
}

/// Where speech is, chunk by chunk, and the sound that no language has been chosen for.
struct Cutter { vad: tinyasr::Vad, state: VadState, rest: Vec<f32>, sound: Vec<f32>, marks: Vec<(usize, bool)>, speaking: bool, quiet: usize }
impl Cutter {
    fn new(file: &Path) -> Result<Cutter, Fail> {
        let vad = std::fs::read(file).map_err(|_| "vad file").and_then(|b| tinyasr::Vad::from_onnx(&b)).map_err(|e| Fail::Model(e.into()))?;
        Ok(Cutter { vad, state: VadState::new(), rest: vec![], sound: vec![], marks: vec![], speaking: false, quiet: 0 })
    }
    fn hear(&mut self, a: &[f32]) {
        self.rest.extend_from_slice(a);
        let whole = self.rest.len() / CHUNK * CHUNK;
        let rest = self.rest.split_off(whole);
        for c in std::mem::replace(&mut self.rest, rest).chunks_exact(CHUNK) {
            let p = self.vad.chunk(&mut self.state, c);
            self.speaking = p > 0.5 || self.speaking && p > 0.35;
            self.quiet = if self.speaking { 0 } else { self.quiet + 1 };
            self.marks.push((self.sound.len(), self.speaking));
            self.sound.extend_from_slice(c);
        }
    }
    fn speech(&self) -> f32 { (self.marks.iter().filter(|m| m.1).count() * CHUNK) as f32 / RATE as f32 }
    fn spoken(&self) -> Vec<f32> { self.marks.iter().filter(|m| m.1).flat_map(|m| self.sound.get(m.0..m.0 + CHUNK).unwrap_or(&[]).iter().copied()).collect() }
    /// A long silence is not kept, only its last half second.
    fn forget(&mut self) { let n = self.sound.len().saturating_sub(RATE / 2); self.sound.drain(..n); self.marks.clear() }
}
