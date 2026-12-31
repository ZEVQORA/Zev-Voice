//! The one engine of a program, reached by numbers: what Java and Swift hold is never a pointer, so a late or second call does nothing.
use crate::engine::{Engine, Fail, Take};
use crate::store;
use std::collections::HashMap;
use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering::Relaxed};
use std::sync::{Arc, Mutex, OnceLock};

#[derive(Default)]
struct Desk { last: i64, open: HashMap<i64, Take>, stops: HashMap<i64, Arc<AtomicBool>> }
fn engine() -> &'static Arc<Engine> { static E: OnceLock<Arc<Engine>> = OnceLock::new(); E.get_or_init(|| Arc::new(Engine::new())) }
fn desk() -> std::sync::MutexGuard<'static, Desk> { static D: OnceLock<Mutex<Desk>> = OnceLock::new(); D.get_or_init(Default::default).lock().unwrap_or_else(|e| e.into_inner()) }
fn list(words: &str) -> Vec<String> { words.lines().map(str::trim).filter(|w| !w.is_empty()).map(String::from).collect() }

/// Loads what is needed before anybody speaks. False: a file is missing or damaged.
pub fn warm(dir: &str, lang: &str, threads: usize) -> bool { store::setup(Path::new(dir), lang, vec![], threads).is_some_and(|s| engine().warm(&s).is_ok()) }
/// 0: this language is not on the device.
pub fn start(dir: &str, lang: &str, words: &str, threads: usize) -> i64 {
    let Some(s) = store::setup(Path::new(dir), lang, list(words), threads) else { return 0 };
    let take = engine().start(s);
    let mut d = desk();
    d.last += 1;
    let id = d.last;
    d.stops.insert(id, take.canceller());
    d.open.insert(id, take);
    id
}
pub fn push(id: i64, sound: &[f32]) { if let Some(t) = desk().open.get(&id) { t.push(sound) } }
/// "+" and the text, or "-" and why there is none. Waits; call it off the main thread.
pub fn finish(id: i64) -> String {
    let take = desk().open.remove(&id);
    let r = take.map(Take::finish);
    desk().stops.remove(&id);
    match r { Some(Ok(h)) => format!("+{}", h.text), Some(Err(Fail::Model(_))) => "-model".into(), _ => "-cancelled".into() }
}
/// From any thread, also while `finish` waits. No text comes after it.
pub fn cancel(id: i64) {
    let mut d = desk();
    if let Some(s) = d.stops.get(&id) { s.store(true, Relaxed) }
    if let Some(t) = d.open.remove(&id) { d.stops.remove(&id); drop(d); drop(t) }
}
/// Gives the memory back when nobody has spoken for a while.
pub fn rest() { engine().rest() }
pub fn loaded() -> usize { engine().loaded() }
