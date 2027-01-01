//! One dictation of up to five minutes. The server takes 30 seconds at a time, so the sound is cut at the pauses and
//! every piece is recognized while the user goes on speaking: after the last word only the last piece is left.
//! A piece that did not get through is kept in memory, so that nobody has to say it again.

use crate::live::{Own, Show};
use crate::mic::{self, RATE};
use crate::net::{Heard, Mode, Upload};
use crate::offline::{self, Take};
use serde_json::Value;
use std::sync::mpsc::Sender;
use std::sync::{Arc, Mutex};
use std::thread::JoinHandle;

pub type Answer = Result<Heard, String>;
/// Recognizes one whole piece, when sending it live did not work.
pub type Ask = Arc<dyn Fn(&[f32]) -> Answer + Send + Sync>;
/// Told the sound this computer heard by itself.
pub type Count = Arc<dyn Fn(&[f32]) + Send + Sync>;
/// Starts hearing the next piece on this computer too.
pub type Ear = Arc<dyn Fn() -> Option<Take> + Send + Sync>;
pub type Token = Arc<dyn Fn() -> Result<String, &'static str> + Send + Sync>;

const FRAME: usize = RATE as usize / 20;
/// From here on the next pause ends the piece, and here at the latest it ends anyway.
const SOFT: usize = 20 * RATE as usize;
const HARD: usize = 28 * RATE as usize;

/// Whether this is a good place to cut: it has been quiet for a moment, compared with the speech before.
fn pause(sound: &[f32]) -> bool {
    if sound.len() < SOFT {
        return false;
    }
    if sound.len() >= HARD {
        return true;
    }
    let loud = |s: &[f32]| (s.iter().map(|v| v * v).sum::<f32>() / s.len() as f32).sqrt();
    // The longer it lasts, the shorter a pause will do.
    let quiet = if sound.len() < SOFT + 4 * RATE as usize { 7 } else { 3 };
    let mut frames: Vec<f32> = sound.chunks_exact(FRAME).map(loud).collect();
    let last = sound[sound.len() - quiet * FRAME..].chunks_exact(FRAME).map(loud).fold(0.0, f32::max);
    frames.sort_by(f32::total_cmp);
    last < frames[frames.len() * 9 / 10] * 0.15
}

/// Nothing to recognize: too short, or nobody speaks.
fn empty(sound: &[f32]) -> bool {
    sound.len() < RATE as usize / 5 || mic::silent(sound)
}

/// A whole recording in pieces, cut at the same places as speech from the microphone. A silent piece needs no answer.
pub fn cut(sound: &[f32]) -> Vec<Piece> {
    let (mut pieces, mut from) = (Vec::new(), 0);
    while from < sound.len() {
        let mut to = sound.len().min(from + SOFT);
        while to < sound.len() && !pause(&sound[from..to]) {
            to = sound.len().min(to + FRAME);
        }
        let piece = sound[from..to].to_vec();
        pieces.push(Piece { answer: Err(if empty(&piece) { "audio_empty" } else { "waiting" }.into()), sound: piece });
        from = to;
    }
    pieces
}

struct Open {
    sound: Vec<f32>,
    pieces: Option<Sender<Vec<u8>>>,
    upload: Option<Upload>,
    /// This computer hears the same sound: the server joins the two.
    ear: Option<Take>,
}

pub struct Piece {
    pub sound: Vec<f32>,
    pub answer: Answer,
}

pub struct Speech {
    mode: Mode,
    words: String,
    token: Token,
    ask: Ask,
    open: Mutex<Open>,
    closed: Mutex<Vec<(Vec<f32>, JoinHandle<Answer>)>>,
    /// Heard on this computer: then nothing is sent, not even to get ready.
    here: Option<(Mutex<Option<Take>>, Count)>,
    /// This computer can do it too, so the server is not waited for long.
    ear: Option<Ear>,
    said: Arc<Said>,
}

/// The words so far, piece by piece, for the screen only.
struct Said {
    pieces: Mutex<Vec<String>>,
    show: Show,
}

impl Said {
    /// A place for the next piece.
    fn next(self: &Arc<Self>) -> Show {
        let (me, n) = (self.clone(), {
            let mut p = self.pieces.lock().unwrap();
            p.push(String::new());
            p.len() - 1
        });
        Arc::new(move |text: &str| {
            let all = {
                let mut p = me.pieces.lock().unwrap();
                p[n] = text.to_owned();
                p.iter().filter(|t| !t.is_empty()).cloned().collect::<Vec<_>>().join(" ")
            };
            (me.show)(&all);
        })
    }
}

impl Speech {
    /// One dictation on this computer alone.
    pub fn here(mode: Mode, take: Take, ask: Ask, count: Count) -> Arc<Self> {
        let (open, said) = (Open { sound: Vec::new(), pieces: None, upload: None, ear: None }, Arc::new(Said { pieces: Mutex::default(), show: Arc::new(|_: &str| {}) }));
        Arc::new(Self { mode, words: String::new(), token: Arc::new(|| Err("offline")), ask, open: Mutex::new(open), closed: Mutex::default(), here: Some((Mutex::new(Some(take)), count)), ear: None, said })
    }

    pub fn start(mode: Mode, words: String, token: Token, ask: Ask, show: Show, ear: Option<Ear>) -> Arc<Self> {
        let said = Arc::new(Said { pieces: Mutex::default(), show });
        let open = Mutex::new(Self::next(mode, &words, &token, &said, &ear));
        Arc::new(Self { mode, words, token, ask, open, closed: Mutex::default(), here: None, ear, said })
    }

    fn next(mode: Mode, words: &str, token: &Token, said: &Arc<Said>, ear: &Option<Ear>) -> Open {
        let token = token.clone();
        let (upload, pieces) = Upload::start(mode, words.into(), move || token(), said.next());
        Open { sound: Vec::new(), pieces: Some(pieces), upload: Some(upload), ear: ear.as_ref().and_then(|e| e()) }
    }

    pub fn mode(&self) -> Mode {
        self.mode
    }

    /// New sound from the microphone.
    pub fn hear(&self, sound: &[f32]) {
        if sound.is_empty() {
            return;
        }
        let mut open = self.open.lock().unwrap();
        open.sound.extend_from_slice(sound);
        if let Some((here, _)) = &self.here {
            return here.lock().unwrap().iter().for_each(|t| t.push(sound));
        }
        if let Some(p) = &open.pieces {
            let _ = p.send(mic::pcm(sound));
        }
        if let Some(e) = &open.ear {
            e.push(sound);
        }
        if pause(&open.sound) {
            let full = std::mem::replace(&mut *open, Self::next(self.mode, &self.words, &self.token, &self.said, &self.ear));
            self.close(full);
        }
    }

    fn close(&self, mut open: Open) {
        // Dropping the upload of a silent piece breaks it off: it is not counted.
        if empty(&open.sound) {
            return;
        }
        open.pieces = None;
        let (upload, ask, sound, spare, mode) = (open.upload.take(), self.ask.clone(), open.sound.clone(), self.ear.is_some(), self.mode);
        let own = open.ear.take().map(|e| Box::new(move || e.finish(Mode::Raw).map_or(String::new(), |h| h.text)) as Own);
        let take = self.here.as_ref().and_then(|(h, count)| Some((h.lock().unwrap().take()?, count.clone())));
        let work = std::thread::spawn(move || {
            if let Some((take, count)) = take {
                let answer = take.finish(mode);
                if answer.is_ok() {
                    count(&sound);
                }
                return answer;
            }
            let send = move || upload.and_then(|u| u.finish(own));
            let live = if spare { offline::within(send) } else { send() };
            live.unwrap_or_else(|| ask(&sound))
        });
        self.closed.lock().unwrap().push((open.sound, work));
    }

    /// The microphone is closed. The last piece goes off; `answers` waits for it.
    pub fn end(&self) {
        let last = std::mem::replace(&mut *self.open.lock().unwrap(), Open { sound: Vec::new(), pieces: None, upload: None, ear: None });
        self.close(last);
    }

    pub fn answers(&self) -> Vec<Piece> {
        let closed = std::mem::take(&mut *self.closed.lock().unwrap());
        closed.into_iter().map(|(sound, work)| Piece { sound, answer: work.join().unwrap_or(Err("engine_error".into())) }).collect()
    }
}

/// What the user asks of Zev: "Зэв ээ, үүнийг англиар болго" is "үүнийг англиар болго". Only when called by name with
/// "ээ", so that a sentence about Zev Voice stays a sentence.
pub fn told(text: &str) -> Option<&str> {
    fn word(text: &str) -> (String, &str) {
        let (w, rest) = text.split_at(text.find(|c: char| !c.is_alphabetic()).unwrap_or(text.len()));
        (w.to_lowercase(), rest)
    }
    let (name, mut rest) = word(text.trim_start());
    if ["зэв", "зев", "zev"].contains(&name.as_str()) {
        let (call, after) = word(rest.strip_prefix([' ', '-'])?);
        rest = ["ээ", "э", "ee", "эээ"].contains(&call.as_str()).then_some(after)?;
    } else if !["зэвээ", "зевээ", "зэвэ", "zevээ", "zevee"].contains(&name.as_str()) {
        return None;
    }
    let asked = rest.trim_start_matches(|c: char| !c.is_alphanumeric());
    (!asked.is_empty()).then_some(asked)
}

/// Asks again for the pieces that failed.
pub fn again(pieces: &mut [Piece], ask: &Ask) {
    for p in pieces.iter_mut().filter(|p| failed(&p.answer).is_some()) {
        p.answer = ask(&p.sound);
        if failed(&p.answer).is_some() {
            return;
        }
    }
}

/// A piece in which nobody spoke is not a failure.
pub fn failed(answer: &Answer) -> Option<&str> {
    answer.as_ref().err().map(String::as_str).filter(|c| !matches!(*c, "no_speech_recognized" | "audio_empty"))
}

/// The whole text up to the first piece that failed, and why it failed.
pub struct Whole {
    pub text: String,
    pub fallback: bool,
    pub usage: Option<Value>,
    pub failed: Option<String>,
}

pub fn whole(pieces: &[Piece]) -> Whole {
    let mut all = Whole { text: String::new(), fallback: false, usage: None, failed: None };
    for p in pieces {
        if let Some(code) = failed(&p.answer) {
            all.failed = Some(code.into());
            break;
        }
        let Ok(h) = &p.answer else { continue };
        if !all.text.is_empty() {
            all.text.push(' ');
        }
        all.text.push_str(&h.text);
        all.fallback |= h.fallback;
        all.usage = h.usage.clone().or(all.usage);
    }
    if all.failed.is_none() && all.text.is_empty() {
        all.failed = Some(if pieces.is_empty() { "silent" } else { "no_speech_recognized" }.into());
    }
    all
}

#[cfg(test)]
mod tests {
    use super::*;

    fn talk(seconds: f32) -> Vec<f32> {
        (0..(seconds * RATE as f32) as usize).map(|i| (i as f32 * 0.17).sin() * 0.3).collect()
    }
    fn heard(text: &str) -> Answer {
        Ok(Heard { text: text.into(), fallback: false, usage: None })
    }
    fn piece(answer: Answer) -> Piece {
        Piece { sound: vec![0.5; 10], answer }
    }

    #[test]
    fn it_is_cut_at_a_pause_and_never_later_than_the_server_allows() {
        let quiet = |mut s: Vec<f32>, seconds: f32| { s.extend(vec![0.002; (seconds * RATE as f32) as usize]); s };
        assert!(!pause(&quiet(talk(10.0), 1.0)), "too early");
        assert!(!pause(&talk(22.0)), "in the middle of a word");
        assert!(!pause(&quiet(talk(21.0), 0.2)) && pause(&quiet(talk(21.0), 0.4)));
        assert!(pause(&quiet(talk(25.0), 0.2)));
        assert!(pause(&talk(28.0)) && HARD < 30 * RATE as usize);
    }

    #[test]
    fn a_whole_recording_is_cut_like_speech_and_loses_nothing() {
        let mut sound = talk(23.0);
        sound.extend(vec![0.001; RATE as usize]);
        sound.extend(talk(61.0));
        sound.extend(vec![0.0; 70 * RATE as usize]);
        sound.extend(talk(4.01));
        let pieces = cut(&sound);
        assert_eq!(pieces.iter().flat_map(|p| &p.sound).copied().collect::<Vec<_>>(), sound, "no sample lost or moved");
        assert!(pieces.iter().all(|p| p.sound.len() <= 28 * RATE as usize));
        let first = pieces[0].sound.len() as f32 / RATE as f32;
        assert!((23.0..24.0).contains(&first), "in the pause: {first}");
        assert!(pieces.iter().any(|p| failed(&p.answer).is_none()), "the silence in the middle is not sent");
        assert!(cut(&[]).is_empty() && cut(&talk(3.0)).len() == 1);
    }

    #[test]
    fn called_by_name() {
        for t in ["Зэв ээ, үүнийг засаач.", "зэвээ үүнийг засаач.", "Zev ээ: үүнийг засаач.", "Зев э үүнийг засаач."] {
            assert_eq!(told(t), Some("үүнийг засаач."), "{t}");
        }
        for t in ["Zev Voice дээр уулзъя", "Зэв маргааш ирнэ", "Зэв ээ.", "Зэвсэг ээ", "Сайн уу, Зэв ээ"] {
            assert_eq!(told(t), None, "{t}");
        }
    }

    #[test]
    fn a_lost_piece_is_asked_for_again_and_only_that_one() {
        let mut all = vec![piece(heard("Нэг.")), piece(Err("no_speech_recognized".into())), piece(Err("no_network".into())), piece(heard("Гурав."))];
        let w = whole(&all);
        assert_eq!((w.text.as_str(), w.failed.as_deref()), ("Нэг.", Some("no_network")), "never a text with a hole in it");
        let asked = Arc::new(Mutex::new(0));
        let count = asked.clone();
        let ask: Ask = Arc::new(move |_| { *count.lock().unwrap() += 1; heard("Хоёр.") });
        again(&mut all, &ask);
        let w = whole(&all);
        assert_eq!((w.text.as_str(), w.failed, *asked.lock().unwrap()), ("Нэг. Хоёр. Гурав.", None, 1));
        assert_eq!(whole(&[]).failed.as_deref(), Some("silent"));
        assert_eq!(whole(&[piece(Err("audio_empty".into()))]).failed.as_deref(), Some("no_speech_recognized"));
    }

    #[test]
    fn long_speech_becomes_pieces_that_fit() {
        // No sign-in here, so nothing is sent live and every piece goes through `ask`.
        let lengths = Arc::new(Mutex::new(Vec::new()));
        let seen = lengths.clone();
        let ask: Ask = Arc::new(move |s| { seen.lock().unwrap().push(s.len()); heard("үг") });
        let speech = Speech::start(Mode::Raw, String::new(), Arc::new(|| Err("unauthorized")), ask, Arc::new(|_: &str| {}), None);
        let mut sound = talk(23.0);
        sound.extend(vec![0.001; RATE as usize]);
        sound.extend(talk(40.0));
        for s in sound.chunks(FRAME) {
            speech.hear(s);
        }
        speech.end();
        let pieces = speech.answers();
        assert_eq!(pieces.iter().map(|p| p.sound.len()).sum::<usize>(), sound.len(), "nothing is lost");
        assert_eq!((pieces.len(), whole(&pieces).text.as_str()), (3, "үг үг үг"));
        assert!(lengths.lock().unwrap().iter().all(|n| *n <= HARD));
    }
}
