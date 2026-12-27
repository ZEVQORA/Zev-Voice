#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]
//! Zev Voice for Windows, Linux and Mac. One shortcut starts listening, the same one stops,
//! and the text appears where the user was typing. Nothing is ever sent for the user.

mod account;
mod apps;
mod google;
mod insert;
mod letters;
mod live;
mod mic;
mod net;
mod orders;
mod snippets;
mod speech;
mod style;
mod update;

use orders::Order;
use account::Account;
use insert::Outcome;
use net::Mode;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use speech::{Ask, Piece, Speech};
use std::sync::{Arc, Mutex, MutexGuard};
use std::time::{Duration, Instant};
use tauri::menu::{Menu, MenuItem};
use tauri::tray::TrayIconBuilder;
use tauri::{AppHandle, Emitter, Manager, PhysicalPosition, WebviewUrl, WebviewWindowBuilder};
use tauri_plugin_autostart::ManagerExt;
use tauri_plugin_global_shortcut::{GlobalShortcutExt, ShortcutState};

const SHORTCUT: &str = "Ctrl+Alt+Z";
/// Next to it: says how to change the selected text.
const EDIT: &str = "Ctrl+Alt+X";
/// Turns Mongolian in Latin letters into Cyrillic, and back.
const LETTERS: &str = "Ctrl+Alt+C";
/// Answers what the user copied: a question, a message or a screenshot.
const COPIED: &str = "Ctrl+Alt+V";
/// Speech that did not get through waits in memory this long.
const KEEP: Duration = Duration::from_secs(600);
/// Holding the shortcut longer than this means "listen while I hold it".
const HOLD: Duration = Duration::from_millis(600);

#[derive(Clone, Serialize, Deserialize)]
#[serde(default)]
struct Config {
    shortcut: String,
    edit: String,
    letters: String,
    copied: String,
    /// The microphone the user chose (mic::list) and its name. Empty: the computer's own choice.
    mic: (String, String),
    /// Which letters dictated Mongolian comes in: cyrillic, latin, or as the keyboard is set.
    script: String,
    mode: Mode,
    sounds: bool,
    /// The Firebase Web key when the build has none. It is public: it only names the project.
    key: String,
    /// How many words were written so far. Only the number: the words themselves are never kept.
    words: u64,
    /// auto (as the computer), day or night.
    theme: String,
    /// The colour of the wave, switches and frames, "#rrggbb".
    color: String,
    /// The bubble without words, and where the user dragged it.
    small: bool,
    place: Option<(i32, i32)>,
    style: style::Style,
    /// Own words and short phrases on the user's other devices too, and what was the same everywhere last time.
    sync: bool,
    common: Option<Value>,
    /// Put new versions in by itself, where the system lets it.
    updates: bool,
    /// Set just before an update: the version it replaces, and whether the window was open.
    updated: Option<(String, bool)>,
}

impl Default for Config {
    fn default() -> Self {
        Self { shortcut: SHORTCUT.into(), edit: EDIT.into(), letters: LETTERS.into(), copied: COPIED.into(), mic: Default::default(), script: "cyrillic".into(), mode: Mode::Raw, sounds: true, key: String::new(), words: 0, theme: "auto".into(), color: "#179bfc".into(), small: false, place: None, style: style::Style::default(), sync: false, common: None, updates: true, updated: None }
    }
}

enum Phase {
    Idle,
    Listening { sound: mic::Recording, speech: Arc<Speech>, since: Instant, holding: bool, edit: bool },
    Writing,
}

struct App {
    config: Mutex<Config>,
    account: Mutex<Account>,
    phase: Mutex<(u64, Phase)>,
    last: Mutex<String>,
    /// The window the last text went into, while it can be taken back.
    pasted: Mutex<Option<u64>>,
    /// From the end of speaking to the text in place, in milliseconds.
    took: Mutex<Option<u64>>,
    /// How full the month is, as the server last said it.
    usage: Mutex<Option<Value>>,
    /// The user holds the bubble and moves it.
    dragging: Mutex<bool>,
    /// The kept session has been looked up.
    loaded: Mutex<bool>,
    problem: Mutex<Option<String>>,
    /// What the person and Zev said to each other in the last minutes, so that "and how high is it?" works. In memory only.
    talk: Mutex<(Option<Instant>, Vec<(String, String)>)>,
    updates: Mutex<update::Updates>,
    /// The last speech that did not get through, so that nobody has to say it again.
    kept: Mutex<Option<Kept>>,
}

struct Kept {
    pieces: Vec<Piece>,
    mode: Mode,
    edit: bool,
    since: Instant,
}

fn lock<T>(m: &Mutex<T>) -> MutexGuard<'_, T> {
    m.lock().unwrap_or_else(|e| e.into_inner())
}

fn built_in_key() -> &'static str {
    option_env!("ZEV_FIREBASE_KEY").unwrap_or("").trim()
}

// ---------- the small window: at the bottom, on a Mac at the top ----------

fn bubble(app: &AppHandle, phase: &str, text: &str) {
    let sounds = lock(&app.state::<App>().config).sounds;
    let took = *lock(&app.state::<App>().took);
    let usage = lock(&app.state::<App>().usage).clone();
    let _ = app.emit("bubble", json!({"phase": phase, "text": text, "sounds": sounds, "took": took, "usage": usage, "again": phase == "error" && lock(&app.state::<App>().kept).is_some()}));
}

fn show_bubble(app: &AppHandle) {
    let Some(w) = app.get_webview_window("bubble") else { return };
    let (small, place) = {
        let state = app.state::<App>();
        let c = lock(&state.config);
        (c.small, c.place)
    };
    let (wide, high) = if small { (212.0, 72.0) } else { (380.0, 96.0) };
    let _ = w.set_size(tauri::LogicalSize::new(wide, high));
    // A screen that is no longer connected must not hide it.
    if let Some((x, y)) = place.filter(|(x, y)| matches!(app.monitor_from_point(*x as f64 + 40.0, *y as f64 + 30.0), Ok(Some(_)))) {
        let _ = w.set_position(PhysicalPosition::new(x, y));
        let _ = w.show();
        return;
    }
    let monitor = app
        .cursor_position()
        .ok()
        .and_then(|p| app.monitor_from_point(p.x, p.y).ok().flatten())
        .or_else(|| app.primary_monitor().ok().flatten());
    if let Some(m) = monitor {
        // Not asked of the window: it may not have its new size yet.
        let size = tauri::LogicalSize::new(wide, high).to_physical::<u32>(m.scale_factor());
        let area = m.work_area();
        let x = area.position.x + (area.size.width as i32 - size.width as i32) / 2;
        // On a Mac it comes down from under the menu bar, where the Dock is not in the way.
        let y = if cfg!(target_os = "macos") {
            area.position.y + (6.0 * m.scale_factor()) as i32
        } else {
            area.position.y + area.size.height as i32 - size.height as i32 - (24.0 * m.scale_factor()) as i32
        };
        let _ = w.set_position(PhysicalPosition::new(x, y));
    }
    let _ = w.show();
}

/// Hides the bubble after a while, unless something new started.
fn hide_later(app: &AppHandle, id: u64, after: Duration) {
    let app = app.clone();
    std::thread::spawn(move || {
        std::thread::sleep(after);
        if lock(&app.state::<App>().phase).0 == id {
            hide(&app);
        }
    });
}

fn hide(app: &AppHandle) {
    bubble(app, "gone", "");
    if std::mem::take(&mut *lock(&app.state::<App>().dragging)) {
        save(app);
    }
    if let Some(w) = app.get_webview_window("bubble") {
        let _ = w.hide();
    }
}

fn fail(app: &AppHandle, id: u64, code: &str) {
    bubble(app, "error", code);
    // Long enough to press "Дахин".
    let kept = lock(&app.state::<App>().kept).is_some();
    hide_later(app, id, Duration::from_millis(if kept { 12_000 } else { 3500 }));
    if matches!(code, "unauthorized" | "not_configured" | "unconfirmed") {
        open_main(app);
    }
}

fn open_main(app: &AppHandle) {
    if let Some(w) = app.get_webview_window("main") {
        let _ = w.unminimize();
        let _ = w.show();
        let _ = w.set_focus();
    }
}

// ---------- listening ----------

/// While listening, Enter means "done speaking". It goes no further, so it never sends the user's message.
fn listen_for_enter(app: &AppHandle, on: bool) {
    for key in ["Enter", "NumpadEnter"] {
        if on {
            let _ = app.global_shortcut().on_shortcut(key, |app, _, e| {
                if e.state == ShortcutState::Pressed {
                    spawn(app, finish);
                }
            });
        } else {
            let _ = app.global_shortcut().unregister(key);
        }
    }
}

/// Escape cancels, but belongs to other programs whenever nothing is going on.
fn listen_for_escape(app: &AppHandle, on: bool) {
    let keys = app.global_shortcut();
    if on {
        let _ = keys.on_shortcut("Escape", |app, _, e| {
            if e.state == ShortcutState::Pressed {
                spawn(app, cancel);
            }
        });
    } else {
        let _ = keys.unregister("Escape");
    }
}

/// Shortcut and tray events arrive on the window thread, which must stay free.
fn spawn(app: &AppHandle, work: fn(&AppHandle)) {
    let app = app.clone();
    std::thread::spawn(move || work(&app));
}

/// Recognizes a piece of sound the plain way, with a fresh sign-in token when the old one was withdrawn.
fn asker(app: &AppHandle, mode: Mode) -> Ask {
    let app = app.clone();
    Arc::new(move |sound| {
        let state = app.state::<App>();
        let words = lock(&state.config).style.names();
        with_token(&state, |token| net::transcribe(&mic::wav(sound), mode, &words, token))
    })
}

fn speak(app: &AppHandle) {
    start(app, false)
}

fn start(app: &AppHandle, edit: bool) {
    let state = app.state::<App>();
    let (configured, ready, known) = {
        let a = lock(&state.account);
        (a.configured(), a.ready(), a.email().is_some())
    };
    let mut phase = lock(&state.phase);
    if !matches!(phase.1, Phase::Idle) {
        return;
    }
    phase.0 += 1;
    let id = phase.0;
    show_bubble(app);
    if !configured || !ready {
        drop(phase);
        return fail(app, id, if !configured { "not_configured" } else if known { "unconfirmed" } else { "unauthorized" });
    }
    let (mode, words, microphone) = {
        let c = lock(&state.config);
        // Mail and documents get the tidied text, unless the user speaks English there anyway.
        let work = c.style.fit && c.mode == Mode::Raw && insert::front_app(insert::front_window()).is_some_and(|a| apps::kind(&a) == apps::Kind::Work);
        (if edit { Mode::Raw } else if work { Mode::Tidy } else { c.mode }, c.style.names(), c.mic.0.clone())
    };
    let (signed, saying) = (app.clone(), app.clone());
    let speech = Speech::start(mode, words, Arc::new(move || lock(&signed.state::<App>().account).token()), asker(app, mode), Arc::new(move |text: &str| {
        let _ = saying.emit("said", text);
    }));
    let (levels, full, ear) = (app.clone(), app.clone(), speech.clone());
    let sound = mic::start(
        microphone,
        move |v| {
            let _ = levels.emit("level", v);
        },
        move |sound| ear.hear(sound),
        move || spawn(&full, finish),
    );
    match sound {
        Ok(sound) => {
            phase.1 = Phase::Listening { sound, speech, since: Instant::now(), holding: true, edit };
            drop(phase);
            *lock(&state.kept) = None; // the user went on
            bubble(app, "listening", if edit { "edit" } else { "" });
            listen_for_escape(app, true);
            listen_for_enter(app, true);
        }
        Err(code) => {
            drop(phase);
            fail(app, id, code);
        }
    }
}

fn finish(app: &AppHandle) {
    let state = app.state::<App>();
    let window = insert::front_window();
    let stopped = Instant::now();
    let (id, sound, speech, edit) = {
        let mut phase = lock(&state.phase);
        match std::mem::replace(&mut phase.1, Phase::Writing) {
            Phase::Listening { sound, speech, edit, .. } => (phase.0, sound, speech, edit),
            other => {
                phase.1 = other;
                return;
            }
        }
    };
    listen_for_enter(app, false);
    bubble(app, "writing", "");
    let mode = speech.mode();
    let recorded = sound.finish();
    speech.end();
    // The selected text is read while the server still listens to how it should change.
    let chosen = edit.then(|| insert::selected(window));
    if let Err(code) = recorded {
        return settle(app, id, |app| fail(app, id, code));
    }
    write(app, id, Kept { pieces: speech.answers(), mode, edit, since: stopped }, window, chosen);
}

/// Back to idle, unless this dictation was cancelled while it waited: then whatever came back is thrown away.
fn settle(app: &AppHandle, id: u64, then: impl FnOnce(&AppHandle)) {
    {
        let state = app.state::<App>();
        let mut phase = lock(&state.phase);
        if phase.0 != id {
            return;
        }
        phase.1 = Phase::Idle;
    }
    listen_for_escape(app, false);
    then(app)
}

/// Speech has become text, or not: puts it in, or keeps the sound for another try.
fn write(app: &AppHandle, id: u64, speech: Kept, window: Option<u64>, chosen: Option<Option<String>>) {
    let state = app.state::<App>();
    let mut heard = speech::whole(&speech.pieces);
    if heard.usage.is_some() {
        *lock(&state.usage) = heard.usage.take();
    }
    // The month ran out in the middle: another try would not help, so what came before goes in.
    let cut = !speech.edit && heard.failed.as_deref() == Some("quota_exceeded") && !heard.text.is_empty();
    if let Some(code) = heard.failed.filter(|_| !cut) {
        return settle(app, id, |app| {
            if !matches!(code.as_str(), "silent" | "no_speech_recognized" | "quota_exceeded") {
                keep(app, speech);
            }
            fail(app, id, &code)
        });
    }
    if let Some(chosen) = chosen {
        return match orders::of(&heard.text) {
            Some(order) => obey(app, id, order, chosen, window, speech.since),
            None => change(app, id, speech, &heard.text, chosen, window),
        };
    }
    // "Зэв ээ, ..." is for us, whichever shortcut was pressed. A translated text no longer has it.
    if let Some(told) = speech::told(&heard.text).filter(|_| speech.mode != Mode::English && !cut) {
        return match orders::of(told) {
            Some(order) => obey(app, id, order, insert::selected(window), window, speech.since),
            None => change(app, id, speech, told, insert::selected(window), window),
        };
    }
    settle(app, id, |app| {
        if speech.mode != Mode::English {
            let c = lock(&state.config);
            let latin = c.script == "latin" || c.script == "keyboard" && insert::latin_keyboard(window) == Some(true);
            let place = if c.style.fit { insert::front_app(window).map_or(apps::Kind::Other, |a| apps::kind(&a)) } else { apps::Kind::Other };
            heard.text = c.style.apply(&heard.text, place, latin);
        }
        if insert::terminal(window) {
            heard.text = insert::one_line(&heard.text); // a new line would run the command
        }
        // The space keeps the next spoken sentence apart from this one.
        let text = format!("{} ", heard.text);
        let good = if cut { "cut" } else if heard.fallback && speech.mode != Mode::Raw { "raw" } else { "done" };
        put(app, id, &text, window, false, speech.since, good);
    })
}

/// What needs no server: "Зэв ээ, буцаа". About the selected text, or everything in the field.
fn obey(app: &AppHandle, id: u64, order: Order, chosen: Option<String>, window: Option<u64>, since: Instant) {
    settle(app, id, |app| {
        let done = |phase: &str, text: &str| {
            bubble(app, phase, text);
            hide_later(app, id, Duration::from_millis(3000));
        };
        match order {
            Order::Undo => match window.filter(|w| insert::undo(*w)) {
                Some(_) => done("undone", ""),
                None => fail(app, id, "undo"),
            },
            Order::Clear => match chosen.or_else(|| insert::field(window)) {
                Some(_) if insert::erase(window) => {
                    *lock(&app.state::<App>().pasted) = window;
                    bubble(app, "erased", "");
                    hide_later(app, id, Duration::from_millis(5000));
                }
                _ => fail(app, id, "no_selection"),
            },
            Order::Latin | Order::Cyrillic => {
                let want = order == Order::Cyrillic;
                match chosen.or_else(|| insert::field(window)).map(|old| letters::turned(&old)) {
                    Some(Some((new, cyrillic))) if cyrillic == want => put(app, id, &new, window, true, since, if want { "cyrillic" } else { "latin" }),
                    Some(_) => {
                        insert::let_go();
                        fail(app, id, "same_letters")
                    }
                    None => fail(app, id, "no_selection"),
                }
            }
            Order::Remember(say, write) => {
                {
                    let mut style = lock(&app.state::<App>().config).style.clone();
                    style.snippets.push((say.clone(), write.clone()));
                    set_style(app.clone(), style);
                }
                let _ = app.emit("lists", ());
                done("kept", &format!("{say} → {write}"))
            }
        }
    })
}

/// Does what the user said with the selected text: changes it in its place, or writes something new, such as a reply.
fn change(app: &AppHandle, id: u64, speech: Kept, how: &str, chosen: Option<String>, window: Option<u64>) {
    let state = app.state::<App>();
    let manner = lock(&state.config).style.manner();
    let talk = Some(lock(&state.talk).clone()).filter(|t| t.0.is_some_and(|at| at.elapsed() < Duration::from_secs(300))).map(|t| t.1).unwrap_or_default();
    let ask = |old: &str, picture: Option<&str>| -> Result<net::Edited, String> {
        if old.trim().chars().count() > insert::LONGEST {
            return Err("selection_long".into());
        }
        let latin = letters::mongolian(old.trim());
        let mut new = with_token(&state, |token| net::edit(latin.as_deref().unwrap_or(old.trim()), how, picture, manner.clone(), &talk, token))?;
        let how = how.to_lowercase();
        if latin.is_some() && !new.new && !["кирил", "cyril", "kiril"].iter().any(|w| how.contains(w)) {
            new.text = letters::to_latin(&new.text); // in the letters it was written in
        }
        Ok(new)
    };
    let mut old = chosen.unwrap_or_default();
    // "Зэв ээ, хуулсныг орчуул": the clipboard is read only when it is asked for and nothing is selected.
    let copied = if old.is_empty() && orders::copied(how) { insert::copied() } else { None };
    let mut result = match &copied {
        Some(insert::Copied::Text(t)) => ask(t, None),
        Some(insert::Copied::Picture(p)) => ask("", Some(p)),
        None => ask(&old, None),
    };
    // "Make it gentler" with nothing selected: "it" is what stands in the field.
    let whole = old.is_empty() && copied.is_none() && matches!(&result, Err(code) if code == "no_selection");
    if whole {
        if let Some(all) = insert::field(window) {
            result = ask(&all, None);
            old = all;
            if !matches!(&result, Ok(new) if !new.new) && old.trim().chars().count() <= insert::LONGEST {
                insert::let_go();
            }
        }
    }
    settle(app, id, |app| match result {
        Err(code) => {
            if ["no_network", "timeout", "busy", "engine_not_ready"].contains(&code.as_str()) {
                keep(app, speech);
            }
            fail(app, id, &code)
        }
        Ok(new) => {
            if new.usage.is_some() {
                *lock(&state.usage) = new.usage;
            }
            if new.answer {
                return answered(app, id, talk, how, new.text);
            }
            // A reply to a selected chat: the cursor may be in the chat, so the user chooses where it goes.
            if new.new && !old.is_empty() {
                *lock(&state.last) = new.text.clone();
                bubble(app, if insert::copy(&new.text) { "copied" } else { "error" }, &new.text);
                return hide_later(app, id, Duration::from_millis(6000));
            }
            let text = if insert::terminal(window) { insert::one_line(&new.text) } else { insert::in_place_of(&old, &new.text) };
            put(app, id, &text, window, !old.is_empty(), speech.since, if copied.is_some() && new.look { "check" } else if new.new { "done" } else if new.look { "look" } else { "changed" });
        }
    })
}

/// What the user copied is a question, a message or a screenshot: the answer comes up without a word being said. It goes
/// into the field only by «Оруулах».
fn reply(app: &AppHandle) {
    let state = app.state::<App>();
    let (configured, ready, known) = {
        let a = lock(&state.account);
        (a.configured(), a.ready(), a.email().is_some())
    };
    let id = {
        let mut phase = lock(&state.phase);
        if !matches!(phase.1, Phase::Idle) {
            return;
        }
        phase.0 += 1;
        phase.1 = Phase::Writing;
        phase.0
    };
    show_bubble(app);
    if !configured || !ready {
        return settle(app, id, |app| fail(app, id, if !configured { "not_configured" } else if known { "unconfirmed" } else { "unauthorized" }));
    }
    let Some(copied) = insert::copied() else { return settle(app, id, |app| fail(app, id, "nothing_copied")) };
    listen_for_escape(app, true);
    bubble(app, "writing", "copied");
    let (text, picture) = match &copied {
        insert::Copied::Text(t) => (t.trim(), None),
        insert::Copied::Picture(p) => ("", Some(p.as_str())),
    };
    let manner = lock(&state.config).style.manner();
    let result = if text.chars().count() > insert::LONGEST { Err("copied_long".into()) } else { with_token(&state, |token| net::reply(text, picture, manner.clone(), token)) };
    settle(app, id, |app| match result {
        Err(code) => fail(app, id, if code == "edit_failed" { "reply_failed" } else { &code }),
        Ok(new) => {
            if new.usage.is_some() {
                *lock(&state.usage) = new.usage;
            }
            answered(app, id, Vec::new(), if text.is_empty() { "(зураг)" } else { text }, new.text)
        }
    })
}

/// Zev answers the person. It stays on the screen until they close it or put it into the field.
fn answered(app: &AppHandle, id: u64, mut talk: Vec<(String, String)>, asked: &str, text: String) {
    let state = app.state::<App>();
    *lock(&state.last) = text.clone();
    talk.push((asked.chars().take(500).collect(), text.clone()));
    let old = talk.len().saturating_sub(4);
    talk.drain(..old);
    *lock(&state.talk) = (Some(Instant::now()), talk);
    room(app, 268.0);
    bubble(app, "answer", &text);
    let app = app.clone();
    std::thread::spawn(move || {
        std::thread::sleep(Duration::from_secs(90));
        if lock(&app.state::<App>().phase).0 == id {
            hide(&app);
        }
    });
}

/// "Оруулах" and "Хаах" under an answer.
#[tauri::command(async)]
fn answer_click(app: AppHandle, put_in: bool) {
    let state = app.state::<App>();
    let text = lock(&state.last).clone();
    let id = lock(&state.phase).0;
    hide(&app);
    if put_in {
        let window = insert::front_window();
        show_bubble(&app);
        put(&app, id, &format!("{text} "), window, false, Instant::now(), "done");
    }
}

/// Makes the little window taller for an answer, and keeps its lower edge where it was (on a Mac the upper one).
fn room(app: &AppHandle, height: f64) {
    let Some(w) = app.get_webview_window("bubble") else { return };
    let Ok(at) = w.outer_position() else { return };
    let was = if lock(&app.state::<App>().config).small { 72.0 } else { 96.0 };
    let _ = w.set_size(tauri::LogicalSize::new(380.0, height));
    let grown = ((height - was) * w.scale_factor().unwrap_or(1.0)) as i32;
    let y = if cfg!(target_os = "macos") { at.y } else { (at.y - grown).max(0) };
    *lock(&app.state::<App>().dragging) = false; // this move is ours, not the person's
    let _ = w.set_position(PhysicalPosition::new(at.x, y));
}

/// Pastes the text and says how it went.
fn put(app: &AppHandle, id: u64, text: &str, window: Option<u64>, over: bool, since: Instant, good: &str) {
    let state = app.state::<App>();
    let shown = text.trim();
    *lock(&state.last) = shown.to_owned();
    let outcome = insert::insert(text, window, over);
    let spoken = !matches!(good, "cyrillic" | "latin");
    if spoken {
        *lock(&state.took) = Some(since.elapsed().as_millis() as u64);
    }
    *lock(&state.pasted) = window.filter(|_| outcome == Outcome::Pasted);
    if spoken && outcome != Outcome::Failed {
        lock(&state.config).words += shown.split_whitespace().count() as u64;
        save(app);
    }
    match outcome {
        Outcome::Pasted => bubble(app, good, shown),
        Outcome::Copied => bubble(app, "copied", shown),
        Outcome::Failed => return fail(app, id, "clipboard"),
    }
    // Long enough to see the text and press "Устгах".
    hide_later(app, id, Duration::from_millis(if outcome == Outcome::Pasted { 5000 } else { 2500 }));
}

/// In memory only, for ten minutes or until the next dictation.
fn keep(app: &AppHandle, speech: Kept) {
    let since = speech.since;
    *lock(&app.state::<App>().kept) = Some(speech);
    let app = app.clone();
    std::thread::spawn(move || {
        std::thread::sleep(KEEP);
        lock(&app.state::<App>().kept).take_if(|k| k.since == since);
    });
}

/// Another try for speech that did not get through. Only the pieces that failed are sent again.
fn again(app: &AppHandle) {
    let state = app.state::<App>();
    let window = insert::front_window();
    let id = {
        let mut phase = lock(&state.phase);
        if !matches!(phase.1, Phase::Idle) {
            return;
        }
        phase.0 += 1;
        phase.1 = Phase::Writing;
        phase.0
    };
    show_bubble(app);
    let Some(mut speech) = lock(&state.kept).take() else { return settle(app, id, |app| fail(app, id, "nothing_kept")) };
    listen_for_escape(app, true);
    bubble(app, "writing", "");
    speech.since = Instant::now();
    let chosen = speech.edit.then(|| insert::selected(window));
    speech::again(&mut speech.pieces, &asker(app, speech.mode));
    write(app, id, speech, window, chosen);
}

fn with_token<T>(state: &App, ask: impl Fn(&str) -> Result<T, String>) -> Result<T, String> {
    let token = lock(&state.account).token()?;
    match ask(&token) {
        // The token may have been withdrawn early. One fresh one, then give up.
        Err(code) if code == "unauthorized" => {
            let token = {
                let mut a = lock(&state.account);
                a.forget_access();
                a.token()?
            };
            ask(&token)
        }
        other => other,
    }
}

fn cancel(app: &AppHandle) {
    let state = app.state::<App>();
    {
        let mut phase = lock(&state.phase);
        if matches!(phase.1, Phase::Idle) {
            return;
        }
        phase.0 += 1;
        phase.1 = Phase::Idle; // drops the recording, nothing is sent
    }
    listen_for_enter(app, false);
    listen_for_escape(app, false);
    hide(app);
}

fn toggle(app: &AppHandle) {
    let listening = matches!(lock(&app.state::<App>().phase).1, Phase::Listening { .. });
    if listening { finish(app) } else { speak(app) }
}

/// The same for changing the selected text.
fn toggle_edit(app: &AppHandle) {
    let listening = matches!(lock(&app.state::<App>().phase).1, Phase::Listening { .. });
    if listening { finish(app) } else { start(app, true) }
}

fn released(app: &AppHandle) {
    let held = match &mut lock(&app.state::<App>().phase).1 {
        Phase::Listening { since, holding, .. } => std::mem::take(holding) && since.elapsed() > HOLD,
        _ => false,
    };
    if held {
        finish(app);
    }
}

/// Latin Mongolian to Cyrillic or back, in its place: the selected text, or else the line up to the cursor. Offline.
/// With nothing written there it changes the letters that speech comes in.
fn turn(app: &AppHandle) {
    let state = app.state::<App>();
    let id = {
        let mut phase = lock(&state.phase);
        if !matches!(phase.1, Phase::Idle) {
            return;
        }
        phase.0 += 1;
        phase.0
    };
    show_bubble(app);
    bubble(app, "writing", "");
    let (window, since) = (insert::front_window(), Instant::now());
    let old = insert::selected(window).or_else(|| {
        insert::select_line().filter(|_| !insert::terminal(window))?;
        insert::selected(window)
    });
    let Some(old) = old else {
        let latin = {
            let mut c = lock(&state.config);
            let latin = c.script == "cyrillic" || c.script == "keyboard" && insert::latin_keyboard(window) != Some(true);
            c.script = if latin { "latin" } else { "cyrillic" }.into();
            latin
        };
        save(app);
        bubble(app, if latin { "speak_latin" } else { "speak_cyrillic" }, "");
        return hide_later(app, id, Duration::from_millis(2500));
    };
    match letters::turned(&old) {
        Some((new, cyrillic)) => put(app, id, &new, window, true, since, if cyrillic { "cyrillic" } else { "latin" }),
        None => fail(app, id, "same_letters"),
    }
}

/// What each shortcut does.
#[derive(Clone, Copy, PartialEq, Deserialize)]
#[serde(rename_all = "lowercase")]
enum Keys {
    Speak,
    Edit,
    Letters,
    Copied,
}

impl Keys {
    fn of(self, c: &mut Config) -> &mut String {
        match self {
            Keys::Speak => &mut c.shortcut,
            Keys::Edit => &mut c.edit,
            Keys::Letters => &mut c.letters,
            Keys::Copied => &mut c.copied,
        }
    }
}

fn bind(app: &AppHandle, shortcut: &str, what: Keys) -> Result<(), String> {
    app.global_shortcut()
        .on_shortcut(shortcut, move |app, _, e| match (what, e.state) {
            (Keys::Letters | Keys::Copied, ShortcutState::Released) => {}
            (_, ShortcutState::Released) => spawn(app, released),
            (Keys::Speak, _) => spawn(app, toggle),
            (Keys::Edit, _) => spawn(app, toggle_edit),
            (Keys::Letters, _) => spawn(app, turn),
            (Keys::Copied, _) => spawn(app, reply),
        })
        .map_err(|_| "shortcut_taken".to_string())
}

// ---------- settings window ----------

fn save(app: &AppHandle) {
    if let Ok(dir) = app.path().app_config_dir() {
        let _ = std::fs::create_dir_all(&dir);
        let config = lock(&app.state::<App>().config).clone();
        let _ = std::fs::write(dir.join("settings.json"), serde_json::to_vec_pretty(&config).unwrap_or_default());
    }
}

#[tauri::command(async)]
fn state(app: AppHandle) -> Value {
    let s = app.state::<App>();
    let update = update::view(&app);
    let config = lock(&s.config).clone();
    let account = lock(&s.account);
    json!({
        "configured": account.configured(), "email": account.email(), "google": account.google(), "ready": account.ready(),
        "shortcut": config.shortcut, "edit": config.edit, "letters": config.letters, "copied": config.copied, "mic": config.mic, "script": config.script, "follows": cfg!(windows), "mode": config.mode, "sounds": config.sounds,
        "autostart": app.autolaunch().is_enabled().unwrap_or(false),
        "wayland": insert::wayland(), "problem": *lock(&s.problem), "words": config.words, "theme": config.theme, "loaded": *lock(&s.loaded), "color": config.color, "small": config.small, "moved": config.place.is_some(), "style": config.style, "sync": config.sync, "took": *lock(&s.took), "version": app.package_info().version.to_string(), "update": update,
    })
}

#[tauri::command(async)]
fn account(app: AppHandle, action: &str, email: &str, password: &str) -> Result<(), String> {
    let s = app.state::<App>();
    let mut a = lock(&s.account);
    match action {
        "sign_in" => a.enter(false, email, password),
        "create" => a.enter(true, email, password),
        "reset" => a.reset_password(email),
        "resend" => a.send_link(),
        "confirm" => a.confirm(),
        "sign_out" | "delete" => {
            // The own words on our server go first. When that fails nothing is deleted, so that nothing stays behind.
            if action == "delete" {
                a.prove(password).map_err(String::from)?;
                let token = a.token().map_err(String::from)?;
                net::lists(None, &token).map_err(|e| if e == "no_network" { e } else { "not_deleted".into() })?;
                a.delete().map_err(String::from)?;
            }
            a.sign_out();
            *lock(&s.usage) = None;
            let _ = set_pet(app.clone(), "me", "");
            let mut c = lock(&s.config);
            (c.sync, c.common) = (false, None);
            drop(c);
            save(&app);
            Ok(())
        }
        _ => Err("engine_error"),
    }
    .map_err(String::from)
}

/// Finds the key in whatever was pasted: with quotes, spaces, or the whole Firebase snippet around it.
fn find_key(pasted: &str) -> Option<String> {
    let text: String = pasted.chars().filter(|c| !c.is_whitespace() && !"\u{200b}\u{200c}\u{200d}\u{2060}\u{feff}\u{ad}".contains(*c)).collect();
    let key: String = text[text.find("AIza")?..].chars().take_while(|c| c.is_ascii_alphanumeric() || "-_".contains(*c)).collect();
    (key.len() == 39).then_some(key)
}

/// Asks our server for the web key. False when it has none to give or cannot be reached.
#[tauri::command(async)]
fn connect(app: AppHandle) -> bool {
    let s = app.state::<App>();
    if lock(&s.account).configured() {
        return true;
    }
    net::web_key().is_some_and(|key| set_key(app.clone(), &key).is_ok())
}

/// Opens an address in the user's own browser.
fn browse(address: &str) -> bool {
    #[cfg(windows)]
    let (program, before) = ("rundll32", vec!["url.dll,FileProtocolHandler"]);
    #[cfg(target_os = "macos")]
    let (program, before) = ("open", vec![]);
    #[cfg(not(any(windows, target_os = "macos")))]
    let (program, before) = ("xdg-open", vec![]);
    std::process::Command::new(program).args::<Vec<&str>, _>(before).arg(address).spawn().is_ok()
}

/// A page of our own site, and nothing else.
#[tauri::command(async)]
fn web(page: &str) {
    if page == "privacy" {
        browse(&format!("https://zev-voice.vercel.app/{page}"));
    }
}

/// From the small window: the plans page of the app.
#[tauri::command(async)]
fn plans(app: AppHandle) {
    open_main(&app);
    let _ = app.emit_to("main", "page", "plans");
}

/// What Plus and Pro cost now. None while nothing is sold.
#[tauri::command(async)]
fn prices() -> Option<Value> {
    net::offer().map(|o| o["prices"].clone()).filter(Value::is_object)
}

/// Opens the payment page in the browser. Nothing about cards or banks passes through this app. Gives the number to ask about.
#[tauri::command(async)]
fn buy(app: AppHandle, plan: &str) -> Result<u64, &'static str> {
    let token = lock(&app.state::<App>().account).token()?;
    let (number, page) = net::checkout(plan, &token)?;
    if browse(&page) { Ok(number) } else { Err("not_opened") }
}

/// Back from the payment page: the server asks the payment service. Then a new sign-in token brings the plan.
#[tauri::command(async)]
fn paid(app: AppHandle, number: u64) -> Result<Option<String>, &'static str> {
    let token = lock(&app.state::<App>().account).token()?;
    let plan = net::paid(number, &token)?;
    if plan.is_some() {
        lock(&app.state::<App>().account).confirm()?;
    }
    Ok(plan)
}

#[tauri::command(async)]
fn has_google() -> bool {
    net::offer().is_some_and(|o| o["google"] == true)
}

/// Signs in with Google: its page in the browser, and the answer back to this computer only (google.rs).
#[tauri::command(async)]
fn google(app: AppHandle) -> Result<(), String> {
    let s = app.state::<App>();
    let door = google::Door::open().ok_or("google")?;
    let (address, session) = lock(&s.account).ask_google(google::PAGE)?;
    if !browse(&address) {
        return Err("google".into());
    }
    let query = door.wait(Duration::from_secs(300))?;
    let done = lock(&s.account).enter_google(google::PAGE, &query, &session);
    open_main(&app);
    done.map_err(String::from)
}

/// Looks up the kept session. The window asks for it once it is open: telling the window from another thread
/// while it is still being made could stop the app before it showed anything (Windows, 0.2.0).
#[tauri::command(async)]
fn restore(app: AppHandle) {
    let saved = Account::saved();
    let s = app.state::<App>();
    if let Some(saved) = saved {
        lock(&s.account).restore(saved);
    }
    *lock(&s.loaded) = true;
    let sync = lock(&s.config).sync;
    if sync {
        share(&app);
    }
}

#[tauri::command(async)]
fn plan(app: AppHandle) -> Option<Value> {
    let token = {
        let s = app.state::<App>();
        let mut a = lock(&s.account);
        if !a.ready() {
            return None;
        }
        a.token().ok()?
    };
    let answer = net::plan(&token)?;
    let mut usage = answer.get("usage").filter(|u| u.is_object()).cloned();
    *lock(&app.state::<App>().usage) = usage.clone();
    if let Some(u) = &mut usage {
        u["until"] = answer["until"].clone();
    }
    usage
}

#[tauri::command(async)]
fn set_look(app: AppHandle, theme: &str, color: &str, small: bool, home: bool) {
    {
        let s = app.state::<App>();
        let mut c = lock(&s.config);
        c.theme = if ["day", "night"].contains(&theme) { theme } else { "auto" }.into();
        if color.len() == 7 && color.starts_with('#') && color[1..].bytes().all(|b| b.is_ascii_hexdigit()) {
            c.color = color.into();
        }
        c.small = small;
        if home {
            c.place = None;
        }
    }
    save(&app);
    let _ = app.emit("look", ());
}

#[tauri::command(async)]
fn set_style(app: AppHandle, mut style: style::Style) {
    style.words.retain(|(a, b)| !a.trim().is_empty() && !b.trim().is_empty() && a.len() < 200 && b.len() < 400);
    style.words.truncate(200);
    style.snippets = snippets::clean(style.snippets);
    let changed = {
        let s = app.state::<App>();
        let mut c = lock(&s.config);
        let changed = c.style.words != style.words || c.style.snippets != style.snippets;
        c.style = style;
        changed && c.sync
    };
    save(&app);
    if changed {
        std::thread::spawn(move || share(&app));
    }
}

/// Learns from the user's own messages, or begins with an age. The messages go nowhere and are not kept.
#[tauri::command(async)]
fn learn(app: AppHandle, text: &str, age: u8) -> bool {
    let done = {
        let s = app.state::<App>();
        let mut c = lock(&s.config);
        if text.is_empty() {
            c.style.begin(age);
            true
        } else {
            c.style.learn(text)
        }
    };
    save(&app);
    done
}

/// Takes over what the user's other devices changed, and gives them what changed here. False: it did not work.
fn share(app: &AppHandle) -> bool {
    static ONE: Mutex<()> = Mutex::new(());
    let _one = ONE.lock();
    let s = app.state::<App>();
    let (words, snippets, common) = {
        let c = lock(&s.config);
        (c.style.words.clone(), c.style.snippets.clone(), c.common.clone())
    };
    let mut ask = json!({"words": words, "snippets": snippets});
    if let Some(before) = common {
        ask["before"] = before;
    }
    let Ok(answer) = with_token(&s, |token| net::lists(Some(&ask), token)) else { return false };
    let list = |name: &str| serde_json::from_value::<Vec<(String, String)>>(answer[name].clone()).ok();
    let (Some(all), Some(short)) = (list("words"), list("snippets")) else { return false };
    {
        let mut c = lock(&s.config);
        // Changed here in the meantime: the next time takes that along.
        if c.style.words != words || c.style.snippets != snippets {
            return true;
        }
        c.common = Some(json!({"words": all, "snippets": short}));
        (c.style.words, c.style.snippets) = (all, short);
    }
    save(app);
    let _ = app.emit("lists", ());
    true
}

/// Turned off, the list goes from the server. It stays on this computer.
#[tauri::command(async)]
fn set_sync(app: AppHandle, on: bool) -> bool {
    let s = app.state::<App>();
    let done = if on { share(&app) } else { with_token(&s, |token| net::lists(None, token)).is_ok() };
    {
        let mut c = lock(&s.config);
        c.sync = on && done;
        if !c.sync {
            c.common = None;
        }
    }
    save(&app);
    done
}

/// "pet": in place of Temuge. "me": the profile picture. Both stay on this computer.
fn pet_file(app: &AppHandle, whose: &str) -> Option<std::path::PathBuf> {
    app.path().app_config_dir().ok().map(|d| d.join(if whose == "me" { "me" } else { "pet" }))
}

/// The user's own picture in place of Temuge, as a data address. The window makes a small PNG of it first.
#[tauri::command(async)]
fn pet(app: AppHandle, whose: &str) -> Option<String> {
    std::fs::read_to_string(pet_file(&app, whose)?).ok().filter(|t| t.starts_with("data:image/png;base64,"))
}

#[tauri::command(async)]
fn set_pet(app: AppHandle, whose: &str, picture: &str) -> Result<(), String> {
    let file = pet_file(&app, whose).ok_or("picture")?;
    if picture.is_empty() {
        let _ = std::fs::remove_file(file);
    } else if picture.starts_with("data:image/png;base64,") && picture.len() < 2_000_000 {
        let _ = std::fs::create_dir_all(file.parent().ok_or("picture")?);
        std::fs::write(file, picture).map_err(|_| "picture")?;
    } else {
        return Err("picture".into());
    }
    let _ = app.emit("look", ());
    Ok(())
}

/// The user took hold of the bubble. Where they leave it is where it opens next time.
#[tauri::command]
fn bubble_drag(app: AppHandle) {
    *lock(&app.state::<App>().dragging) = true;
    if let Some(w) = app.get_webview_window("bubble") {
        let _ = w.start_dragging();
    }
}

#[tauri::command(async)]
fn set_key(app: AppHandle, key: &str) -> Result<(), String> {
    let key = find_key(key).ok_or("bad_key")?;
    let s = app.state::<App>();
    lock(&s.config).key = key.clone();
    lock(&s.account).set_key(key);
    save(&app);
    Ok(())
}

#[tauri::command(async)]
fn set_shortcut(app: AppHandle, shortcut: &str, what: Keys) -> Result<(), String> {
    let s = app.state::<App>();
    let old = {
        let mut c = lock(&s.config);
        if [Keys::Speak, Keys::Edit, Keys::Letters, Keys::Copied].into_iter().any(|k| k != what && k.of(&mut c) == shortcut) {
            return Err("shortcut_taken".into());
        }
        what.of(&mut c).clone()
    };
    if old == shortcut && app.global_shortcut().is_registered(shortcut) {
        return Ok(());
    }
    let _ = app.global_shortcut().unregister(old.as_str());
    if let Err(e) = bind(&app, shortcut, what) {
        let _ = bind(&app, &old, what);
        return Err(e);
    }
    if what == Keys::Speak {
        *lock(&s.problem) = None;
    }
    *what.of(&mut lock(&s.config)) = shortcut.into();
    save(&app);
    Ok(())
}

#[tauri::command(async)]
fn set_script(app: AppHandle, script: &str) {
    if ["cyrillic", "latin", "keyboard"].contains(&script) {
        lock(&app.state::<App>().config).script = script.into();
        save(&app);
    }
}

/// The microphones to choose from. It opens none of them.
#[tauri::command(async)]
fn mics() -> Vec<(String, String)> {
    mic::list()
}

/// Empty: whatever the computer uses.
#[tauri::command(async)]
fn set_mic(app: AppHandle, id: &str, name: &str) {
    lock(&app.state::<App>().config).mic = (id.into(), name.into());
    save(&app);
}

#[tauri::command(async)]
fn set_options(app: AppHandle, mode: Mode, sounds: bool, autostart: bool) -> Result<(), String> {
    {
        let s = app.state::<App>();
        let mut c = lock(&s.config);
        (c.mode, c.sounds) = (mode, sounds);
    }
    save(&app);
    let launch = app.autolaunch();
    if launch.is_enabled().unwrap_or(false) != autostart {
        if autostart { launch.enable() } else { launch.disable() }.map_err(|_| "autostart".to_string())?;
    }
    Ok(())
}

/// The update part of the settings: look for one, put it in, or choose whether that happens by itself.
#[tauri::command(async)]
fn update(app: AppHandle, action: &str) {
    match action {
        "look" => update::look(&app),
        "install" => update::install(&app, true),
        "by_itself" | "by_hand" => {
            lock(&app.state::<App>().config).updates = action == "by_itself";
            save(&app);
        }
        _ => {}
    }
}

/// The text went straight in. This takes it out again.
#[tauri::command(async)]
fn take_back(app: AppHandle) {
    let window = lock(&app.state::<App>().pasted).take();
    if window.is_some_and(insert::undo) {
        hide(&app);
    } else {
        bubble(&app, "error", "undo");
    }
}

#[tauri::command]
fn bubble_again(app: AppHandle) {
    spawn(&app, again);
}

#[tauri::command]
fn bubble_click(app: AppHandle, stop: bool) {
    spawn(&app, if stop { toggle } else { cancel });
}

fn main() {
    #[cfg(target_os = "linux")]
    if std::env::var_os("GDK_BACKEND").is_none() {
        // Wayland does not let a window choose its place or stay on top; through XWayland both work.
        std::env::set_var("GDK_BACKEND", "x11,*");
    }
    tauri::Builder::default()
        // Must come first: a second start only passes its request to the running app.
        .plugin(tauri_plugin_single_instance::init(|app, args, _| {
            spawn(app, if args.iter().any(|a| a == "--toggle") { toggle } else { open_main })
        }))
        .plugin(tauri_plugin_global_shortcut::Builder::new().build())
        .plugin(tauri_plugin_updater::Builder::new().build())
        .plugin(tauri_plugin_autostart::init(tauri_plugin_autostart::MacosLauncher::LaunchAgent, Some(vec!["--hidden"])))
        .invoke_handler(tauri::generate_handler![state, account, restore, connect, web, plans, prices, buy, paid, has_google, google, plan, set_look, set_style, learn, set_sync, pet, set_pet, bubble_drag, set_key, set_shortcut, set_script, mics, set_mic, set_options, update, bubble_again, bubble_click, answer_click, take_back])
        .setup(|app| {
            let handle = app.handle().clone();
            let mut config: Config = app
                .path()
                .app_config_dir()
                .ok()
                .and_then(|d| std::fs::read(d.join("settings.json")).ok())
                .and_then(|b| serde_json::from_slice(&b).ok())
                .unwrap_or_default();
            let key = if built_in_key().is_empty() { config.key.clone() } else { built_in_key().into() };
            let (shortcut, edit, letters, copied) = (config.shortcut.clone(), config.edit.clone(), config.letters.clone(), config.copied.clone());
            let updated = update::after(config.updated.take(), &app.package_info().version.to_string());
            app.manage(App {
                config: Mutex::new(config),
                account: Mutex::new(Account::new(key)),
                phase: Mutex::new((0, Phase::Idle)),
                last: Mutex::default(),
                took: Mutex::default(),
                usage: Mutex::default(),
                pasted: Mutex::default(),
                dragging: Mutex::default(),
                loaded: Mutex::default(),
                problem: Mutex::default(),
                talk: Mutex::default(),
                updates: Mutex::default(),
                kept: Mutex::default(),
            });
            // Taken by another program: the settings show it as not working, speaking is not held up.
            let _ = bind(&handle, &edit, Keys::Edit);
            let _ = bind(&handle, &letters, Keys::Letters);
            let _ = bind(&handle, &copied, Keys::Copied);
            if let Err(e) = bind(&handle, &shortcut, Keys::Speak) {
                *lock(&app.state::<App>().problem) = Some(e);
            }

            WebviewWindowBuilder::new(app, "bubble", WebviewUrl::App("bubble.html".into()))
                .title("Zev Voice")
                .inner_size(380.0, 96.0)
                .resizable(false)
                .decorations(false)
                .transparent(true)
                .shadow(false)
                .always_on_top(true)
                .skip_taskbar(true)
                .focusable(false)
                .focused(false)
                .visible(false)
                .build()?;
            // After an update it comes back the way it was.
            let hidden = updated.map_or_else(|| std::env::args().any(|a| a == "--hidden" || a == "--toggle"), |show| !show);
            let main = WebviewWindowBuilder::new(app, "main", WebviewUrl::App("index.html".into()));
            // The sky reaches the top edge; the three round buttons sit on it.
            #[cfg(target_os = "macos")]
            let main = main.title_bar_style(tauri::TitleBarStyle::Overlay).hidden_title(true);
            main.title("Zev Voice")
                .inner_size(1060.0, 720.0)
                .min_inner_size(380.0, 520.0)
                .center()
                .visible(!hidden)
                .build()?;

            let item = |id: &str, text: &str| MenuItem::with_id(app, id, text, true, None::<&str>);
            let menu = Menu::with_items(
                app,
                &[&item("speak", "Ярих")?, &item("copy", "Сүүлийн бичвэрийг хуулах")?, &item("again", "Бүтэлгүйтсэн яриаг дахин бичих")?, &item("open", "Тохиргоо")?, &item("quit", "Гарах")?],
            )?;
            // The menu bar of a Mac colours the mark itself, light or dark.
            #[cfg(target_os = "macos")]
            let tray = TrayIconBuilder::with_id("zev").icon_templated(tauri::include_image!("icons/menubar.png"));
            #[cfg(not(target_os = "macos"))]
            let tray = TrayIconBuilder::with_id("zev").icon(app.default_window_icon().cloned().ok_or("no icon")?);
            tray
                .tooltip("Zev Voice")
                .menu(&menu)
                .on_menu_event(|app, e| match e.id().as_ref() {
                    "speak" => spawn(app, toggle),
                    "copy" => {
                        let last = lock(&app.state::<App>().last).clone();
                        if !last.is_empty() {
                            insert::copy(&last);
                        }
                    }
                    "again" => spawn(app, again),
                    "open" => open_main(app),
                    _ => app.exit(0),
                })
                .build(app)?;
            // A build on a developer's computer is not an installed app.
            if !cfg!(debug_assertions) {
                update::watch(&handle);
            }
            Ok(())
        })
        .on_window_event(|w, e| {
            if let (tauri::WindowEvent::Moved(p), "bubble") = (e, w.label()) {
                let state = w.state::<App>();
                if *lock(&state.dragging) {
                    lock(&state.config).place = Some((p.x, p.y));
                }
            }
            // Closing the window leaves the shortcut working. "Гарах" in the tray quits.
            if let (tauri::WindowEvent::CloseRequested { api, .. }, "main") = (e, w.label()) {
                api.prevent_close();
                let _ = w.hide();
            }
        })
        .build(tauri::generate_context!())
        .expect("Zev Voice could not start")
        .run(|_app, _event| {
            // A click on the Dock brings the closed window back.
            #[cfg(target_os = "macos")]
            if let tauri::RunEvent::Reopen { has_visible_windows: false, .. } = _event {
                open_main(_app);
            }
        });
}

#[cfg(test)]
mod tests {
    use super::find_key;

    #[test]
    fn a_pasted_key_is_found() {
        let key = format!("AIza{}", "Sy-_0".repeat(7));
        for pasted in [key.clone(), format!(" \"{key}\", "), format!("const c = {{ apiKey: \"{key}\", authDomain: \"x\" }};"), format!("\u{200b}{} {}", &key[..20], &key[20..])] {
            assert_eq!(find_key(&pasted).as_ref(), Some(&key), "{pasted}");
        }
        for wrong in ["", "AIza", "AQ.something", &key[..38], &format!("{key}x")] {
            assert_eq!(find_key(wrong), None, "{wrong}");
        }
    }
}
