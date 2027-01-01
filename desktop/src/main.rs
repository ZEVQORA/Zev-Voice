#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]
//! Zev Voice for Windows, Linux and Mac. One shortcut starts listening, the same one stops,
//! and the text appears where the user was typing. Nothing is ever sent for the user.

mod about;
mod account;
mod apps;
mod file;
mod google;
mod insert;
mod letters;
mod sounds;
mod live;
mod mic;
mod minutes;
mod net;
mod offline;
mod orders;
mod own;
mod snippets;
mod speech;
mod spot;
mod store;
mod style;
mod update;

use orders::Order;
use account::Account;
use insert::Outcome;
use net::Mode;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use offline::Hear;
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
/// Opens the line where the user types what Zev should do.
const ASK: &str = "Ctrl+Alt+A";
/// The longest request the server takes, in characters.
const LINE: usize = 500;
/// How wide the panel with that line is.
const PANEL: f64 = 380.0;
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
    ask: String,
    /// The microphone the user chose (mic::list) and its name. Empty: the computer's own choice.
    mic: (String, String),
    /// Which letters dictated Mongolian comes in: cyrillic, latin, or as the keyboard is set.
    script: String,
    mode: Mode,
    /// Where speech is heard: by itself, only on this computer, or on the server. And in which language, empty: any that is here.
    hear: Hear,
    voice: String,
    sounds: bool,
    /// What this computer heard by itself, and what the server last said is left (minutes.rs). Numbers only.
    minutes: minutes::Minutes,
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
    /// Selected text brings a small Zev button beside it (spot.rs).
    spot: bool,
    place: Option<(i32, i32)>,
    style: style::Style,
    /// Own words and short phrases on the user's other devices too, and what was the same everywhere last time.
    sync: bool,
    common: Option<Value>,
    /// Put new versions in by itself, where the system lets it.
    updates: bool,
    /// Set just before an update: the version it replaces, and whether the window was open.
    updated: Option<(String, bool)>,
    /// That update came by itself: the window must not take the keyboard from the program the user is in.
    unasked: bool,
    /// The user said yes to sending what they speak and give Zev to the server, Google and Anthropic.
    agreed: bool,
    /// `style` and `common` as they lie on the disk: locked (own.rs). In memory only until the key is there.
    own: Option<String>,
}

impl Config {
    /// What goes to the disk. Without a keyring on this computer the words stay readable, as before.
    fn locked(mut self, key: Option<&[u8]>) -> Self {
        let sealed = key.and_then(|k| own::seal(k, &serde_json::to_vec(&(&self.style, &self.common)).ok()?));
        if self.own.is_none() && sealed.is_some() {
            (self.own, self.style, self.common) = (sealed, Default::default(), None);
        }
        self
    }
    fn unlock(&mut self, key: &[u8]) {
        let Some(sealed) = self.own.take() else { return };
        let Some((mut style, common)) = own::open(key, &sealed).and_then(|b| serde_json::from_slice::<(style::Style, Option<Value>)>(&b).ok()) else { return };
        // Added in the moment before the key was there.
        style.words.append(&mut self.style.words);
        style.snippets.append(&mut self.style.snippets);
        (self.style, self.common) = (style, common);
    }
}

impl Default for Config {
    fn default() -> Self {
        Self { shortcut: SHORTCUT.into(), edit: EDIT.into(), letters: LETTERS.into(), copied: COPIED.into(), ask: ASK.into(), mic: Default::default(), script: "cyrillic".into(), mode: Mode::Raw, hear: Hear::Auto, voice: String::new(), minutes: Default::default(), sounds: true, key: String::new(), words: 0, theme: "auto".into(), color: "#179bfc".into(), small: false, spot: true, place: None, style: style::Style::default(), sync: false, common: None, updates: true, updated: None, unasked: false, agreed: false, own: None }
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
    /// The other replies beside `last`, while they are on the screen.
    others: Mutex<Vec<String>>,
    /// The window the last text went into, while it can be taken back.
    pasted: Mutex<Option<u64>>,
    /// From the end of speaking to the text in place, in milliseconds.
    took: Mutex<Option<u64>>,
    /// How full the month is, as the server last said it.
    usage: Mutex<Option<Value>>,
    /// «Зэвээс асуух» is open, and for which window. In memory only.
    panel: Mutex<Option<Panel>>,
    /// Where the bubble's corner is when it is as small as a pill, and how large the window is now.
    seat: Mutex<((i32, i32), (f64, f64))>,
    /// The user holds the bubble and moves it.
    dragging: Mutex<bool>,
    /// The kept session has been looked up.
    loaded: Mutex<bool>,
    /// The key for `Config::own`, when the keyring has given it.
    own_key: Mutex<Option<Vec<u8>>>,
    /// What the person and Zev said to each other in the last minutes, so that "and how high is it?" works. In memory only.
    talk: Mutex<(Option<Instant>, Vec<(String, String)>)>,
    updates: Mutex<update::Updates>,
    /// The last speech that did not get through, so that nobody has to say it again.
    kept: Mutex<Option<Kept>>,
    /// The recording on the page «Бичлэгийг бичвэр болгох».
    file: Mutex<file::File>,
}

/// The window that was in front when the panel opened, and what was selected there: the panel itself has the keyboard now.
#[derive(Clone)]
struct Panel {
    window: Option<u64>,
    chosen: Option<String>,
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
    let usage = usage(app);
    let panel = lock(&app.state::<App>().panel).is_some();
    let _ = app.emit("bubble", json!({"panel": panel, "phase": phase, "text": text, "others": if phase == "answer" { lock(&app.state::<App>().others).clone() } else { Vec::new() }, "sounds": sounds, "took": took, "usage": usage, "again": phase == "error" && lock(&app.state::<App>().kept).is_some(), "near": lock(&app.state::<App>().config).hear == Hear::Cloud && near(app) && time(app)}));
}

/// How full the month is, less what this computer heard and the server does not know yet.
fn usage(app: &AppHandle) -> Option<Value> {
    let s = app.state::<App>();
    let said = lock(&s.usage).clone()?;
    let shown = lock(&s.config).minutes.shown(minutes::now(), said);
    Some(shown)
}
/// The server said it just now. `until`: when a paid plan ends, where the answer says so.
fn said(app: &AppHandle, usage: Value, until: Option<i64>) {
    let s = app.state::<App>();
    lock(&s.config).minutes.said(minutes::now(), &usage, until);
    *lock(&s.usage) = Some(usage);
}
/// There is time left to speak on this computer.
fn time(app: &AppHandle) -> bool {
    lock(&app.state::<App>().config).minutes.room(minutes::now())
}
/// This computer heard it: the user's time, like any other.
fn spent(app: &AppHandle, sound: &[f32]) {
    lock(&app.state::<App>().config).minutes.heard(minutes::now(), minutes::of_sound(sound));
    save(app);
}
/// Tells the server what it does not know yet: how many seconds, nothing else.
fn tell(app: &AppHandle, token: &str) {
    static ONE: Mutex<()> = Mutex::new(());
    let _one = lock(&ONE); // once, whoever asks
    loop {
        let owed = lock(&app.state::<App>().config).minutes.owed(minutes::now()).min(3600);
        if owed == 0 {
            return;
        }
        let Some(answer) = net::heard(owed, token) else { return };
        lock(&app.state::<App>().config).minutes.told(minutes::now(), owed);
        if answer["usage"].is_object() {
            said(app, answer["usage"].clone(), Some(answer["until"].as_i64().unwrap_or(0)));
        }
        save(app);
    }
}

fn pill(app: &AppHandle) -> (f64, f64) {
    if lock(&app.state::<App>().config).small { (212.0, 72.0) } else { (380.0, 96.0) }
}

/// Where a window of another size goes, so that its middle and its lower edge stay (on a Mac the upper one).
fn corner((x, y): (i32, i32), was: (f64, f64), now: (f64, f64), scale: f64) -> (i32, i32) {
    let down = if cfg!(target_os = "macos") { 0.0 } else { was.1 - now.1 };
    (x + ((was.0 - now.0) / 2.0 * scale).round() as i32, y + (down * scale).round() as i32)
}

/// Makes the little window as large as what it shows.
fn room(app: &AppHandle, wide: f64, high: f64) {
    let Some(w) = app.get_webview_window("bubble") else { return };
    let state = app.state::<App>();
    if std::mem::take(&mut *lock(&state.dragging)) {
        save(app); // this move is ours, not the person's
    }
    let small = pill(app);
    let at = {
        let mut seat = lock(&state.seat);
        seat.1 = (wide, high);
        seat.0
    };
    let monitor = app.monitor_from_point(at.0 as f64 + 40.0, at.1 as f64 + 30.0).ok().flatten();
    let scale = monitor.as_ref().map_or_else(|| w.scale_factor().unwrap_or(1.0), |m| m.scale_factor());
    let (mut x, mut y) = corner(at, small, (wide, high), scale);
    // Something larger than the pill may not fit where the person left the pill.
    if let Some(area) = monitor.as_ref().map(|m| m.work_area()).filter(|_| (wide, high) != small) {
        let fit = |v: i32, from: i32, all: u32, own: f64| v.min(from + all as i32 - (own * scale) as i32).max(from);
        x = fit(x, area.position.x, area.size.width, wide);
        y = fit(y, area.position.y, area.size.height, high);
    }
    let _ = w.set_size(tauri::LogicalSize::new(wide, high));
    let _ = w.set_position(PhysicalPosition::new(x, y));
}

fn show_bubble(app: &AppHandle) {
    let state = app.state::<App>();
    if lock(&state.panel).is_some() {
        return; // the panel says it in its own place
    }
    let Some(w) = app.get_webview_window("bubble") else { return };
    let (wide, high) = pill(app);
    let place = lock(&state.config).place;
    // A screen that is no longer connected must not hide it.
    let at = place.filter(|(x, y)| matches!(app.monitor_from_point(*x as f64 + 40.0, *y as f64 + 30.0), Ok(Some(_)))).or_else(|| {
        let monitor = app
            .cursor_position()
            .ok()
            .and_then(|p| app.monitor_from_point(p.x, p.y).ok().flatten())
            .or_else(|| app.primary_monitor().ok().flatten())?;
        let size = tauri::LogicalSize::new(wide, high).to_physical::<u32>(monitor.scale_factor());
        let area = monitor.work_area();
        let x = area.position.x + (area.size.width as i32 - size.width as i32) / 2;
        // On a Mac it comes down from under the menu bar, where the Dock is not in the way.
        let y = if cfg!(target_os = "macos") {
            area.position.y + (6.0 * monitor.scale_factor()) as i32
        } else {
            area.position.y + area.size.height as i32 - size.height as i32 - (24.0 * monitor.scale_factor()) as i32
        };
        Some((x, y))
    });
    if let Some(at) = at {
        lock(&state.seat).0 = at;
    }
    room(app, wide, high);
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
    no_panel(app);
    bubble(app, "gone", "");
    if std::mem::take(&mut *lock(&app.state::<App>().dragging)) {
        save(app);
    }
    if let Some(w) = app.get_webview_window("bubble") {
        let _ = w.hide();
    }
}

fn fail(app: &AppHandle, id: u64, code: &str) {
    let code = if ["silent", "microphone_unavailable"].contains(&code) && store::no_microphone() { "microphone_denied" } else { code };
    let account = matches!(code, "unauthorized" | "not_configured" | "unconfirmed" | "not_agreed");
    if lock(&app.state::<App>().panel).is_some() {
        if !account {
            bubble(app, "error", code); // the typed words stay in the line
            return come(app);
        }
        no_panel(app);
        show_bubble(app);
    }
    bubble(app, "error", code);
    // Long enough to press "Дахин", or to read where Windows keeps its switch.
    let kept = lock(&app.state::<App>().kept).is_some();
    hide_later(app, id, Duration::from_millis(if kept || code == "microphone_denied" { 12_000 } else { 3500 }));
    if account {
        open_main(app);
        let _ = app.emit("page", "speak");
    }
}

fn open_main(app: &AppHandle) {
    if let Some(w) = app.get_webview_window("main") {
        let _ = w.unminimize();
        let _ = w.show();
        let _ = w.set_focus();
    }
    update::seen(app);
}

// ---------- «Зэвээс асуух»: the panel with a line to type in ----------

/// The panel takes the keyboard. Every other time the little window leaves it where it is.
fn come(app: &AppHandle) {
    let Some(w) = app.get_webview_window("bubble") else { return };
    let _ = w.set_focusable(true);
    let _ = w.set_focus();
    let _ = AsRef::<tauri::Webview>::as_ref(&w).set_focus();
}

/// Gives the keyboard back to the window the panel was opened from. The panel stays on the screen. False: that window is
/// not there any more, or was never known.
fn back(app: &AppHandle) -> bool {
    let Some(window) = lock(&app.state::<App>().panel).as_ref().and_then(|p| p.window) else { return false };
    // A Mac knows only programs, not windows, and this one is in front already.
    if cfg!(target_os = "macos") && window == u64::from(std::process::id()) {
        let Some(main) = app.get_webview_window("main") else { return false };
        let _ = main.set_focus();
        std::thread::sleep(Duration::from_millis(150));
        return main.is_focused().unwrap_or(false);
    }
    !insert::wayland() && insert::bring(window)
}

fn no_panel(app: &AppHandle) {
    if lock(&app.state::<App>().panel).take().is_some() {
        if let Some(w) = app.get_webview_window("bubble") {
            let _ = w.set_focusable(false);
        }
    }
}

/// The field has the keyboard again and the panel closes. The little window stays, to say how it went.
fn leave(app: &AppHandle) {
    let state = app.state::<App>();
    if lock(&state.panel).is_none() {
        return;
    }
    let id = lock(&state.phase).0;
    back(app);
    if lock(&state.phase).0 != id {
        return; // opened again in that moment
    }
    no_panel(app);
    bubble(app, "gone", "");
    let (wide, high) = pill(app);
    room(app, wide, high);
}

/// Where a new text goes in place of `old`. The person was away from the field: if the old text is not selected there any
/// more, the new one would come next to it, so it goes nowhere by itself.
fn still(app: &AppHandle, window: Option<u64>, old: &str) -> Option<u64> {
    if lock(&app.state::<App>().panel).is_none() {
        return window;
    }
    leave(app);
    window.filter(|_| insert::selected(window).as_deref() == Some(old))
}

/// "×", Escape, "Хаах", or the shortcut once more.
fn shut(app: &AppHandle) {
    let state = app.state::<App>();
    let id = lock(&state.phase).0;
    back(app);
    if lock(&state.phase).0 == id {
        hide(app); // otherwise it was opened again in that moment
    }
}

/// Whether the little window has the keyboard.
#[cfg(windows)]
fn has_keys(w: &tauri::WebviewWindow) -> bool {
    // `is_focused` says no as soon as the page inside it has the keyboard.
    w.hwnd().is_ok_and(|h| insert::front_window() == Some(h.0 as usize as u64))
}
#[cfg(target_os = "macos")]
fn has_keys(w: &tauri::WebviewWindow) -> bool {
    w.is_focused().unwrap_or(false)
}
#[cfg(target_os = "linux")]
fn has_keys(w: &tauri::WebviewWindow) -> bool {
    use raw_window_handle::{HasWindowHandle, RawWindowHandle};
    // While a shortcut is held down X11 says that the window has lost the keyboard. Which window is in front stays true.
    let own = || match w.window_handle().ok()?.as_raw() {
        RawWindowHandle::Xlib(h) => Some(h.window as u64),
        _ => None,
    };
    w.is_focused().unwrap_or(false) || !insert::wayland() && own().is_some_and(|w| insert::front_window() == Some(w))
}

/// Whether the person is in the panel. One they left for another window closes: what they do now is about that window.
fn in_panel(app: &AppHandle) -> bool {
    let state = app.state::<App>();
    if lock(&state.panel).is_none() {
        return false;
    }
    if !matches!(lock(&state.phase).1, Phase::Idle) || app.get_webview_window("bubble").as_ref().is_some_and(has_keys) {
        return true;
    }
    no_panel(app);
    false
}

/// Opens the panel. What was in front and what is selected there is read first: afterwards the panel has the keyboard.
fn ask(app: &AppHandle) {
    let state = app.state::<App>();
    if matches!(lock(&state.phase).1, Phase::Listening { .. }) {
        return finish(app);
    }
    if in_panel(app) {
        if matches!(lock(&state.phase).1, Phase::Idle) {
            shut(app);
        }
        return;
    }
    let window = insert::place();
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
    *lock(&state.kept) = None; // the user went on
    *lock(&state.panel) = Some(Panel { window, chosen: None });
    room(app, PANEL, 96.0);
    bubble(app, "ask", "");
    let warming = app.clone();
    std::thread::spawn(move || {
        let token = lock(&warming.state::<App>().account).token();
        if let Ok(token) = token {
            net::warm(&token);
        }
    });
    // From the tray's menu that window is not in front yet.
    let chosen = window.filter(|w| !insert::wayland() && insert::bring(*w)).and_then(|w| insert::selected_within(Some(w), Duration::from_millis(400)));
    let _ = app.emit("risky", chosen.as_deref().is_some_and(orders::risky)); // which button fits the text
    if let Some(p) = &mut *lock(&state.panel) {
        p.chosen = chosen;
    }
    settle(app, id, come);
}

/// What was typed goes the same way as what is said: orders first, then `change`.
fn typed(app: &AppHandle, text: &str) {
    let state = app.state::<App>();
    let text: String = text.trim().chars().take(LINE).collect();
    let told = speech::told(&text).unwrap_or(&text);
    let Some(panel) = lock(&state.panel).clone().filter(|_| !told.is_empty()) else { return };
    let id = {
        let mut phase = lock(&state.phase);
        if !matches!(phase.1, Phase::Idle) {
            return;
        }
        phase.0 += 1;
        phase.1 = Phase::Writing;
        phase.0
    };
    *lock(&state.kept) = None;
    listen_for_escape(app, true);
    bubble(app, "writing", "");
    let since = Instant::now();
    match orders::of(told) {
        Some(order) => obey(app, id, order, panel.chosen, panel.window, since),
        None if !lock(&state.config).agreed => settle(app, id, |app| fail(app, id, "not_agreed")),
        None => change(app, id, Kept { pieces: Vec::new(), mode: Mode::Raw, edit: true, since }, told, panel.chosen, panel.window),
    }
}

#[tauri::command(async)]
fn ask_send(app: AppHandle, text: &str) {
    typed(&app, text);
}

/// One of the buttons over the empty line: what is selected, or else all that is in the field, is changed in its place.
#[tauri::command(async)]
fn ask_mend(app: AppHandle, what: &str) {
    let state = app.state::<App>();
    let Some(panel) = lock(&state.panel).clone() else { return };
    let id = {
        let mut phase = lock(&state.phase);
        if !matches!(phase.1, Phase::Idle) {
            return;
        }
        phase.0 += 1;
        phase.1 = Phase::Writing;
        phase.0
    };
    *lock(&state.kept) = None;
    listen_for_escape(&app, true);
    bubble(&app, "writing", "");
    let since = Instant::now();
    let chosen = panel.chosen.filter(|t| !t.trim().is_empty());
    let whole = chosen.is_none();
    let old = chosen.or_else(|| back(&app).then(|| insert::selected(panel.window).or_else(|| insert::field(panel.window))).flatten()).unwrap_or_default();
    let bare = old.trim();
    let latin = letters::mongolian(bare);
    let result = if bare.is_empty() {
        Err("nothing_to_mend".to_string())
    } else if bare.chars().count() > insert::LONGEST {
        Err("selection_long".into())
    } else if !lock(&state.config).agreed {
        Err("not_agreed".into())
    } else {
        let text = latin.as_deref().unwrap_or(bare);
        with_token(&state, |token| match what {
            "scam" => net::rewrite("scam", bare, token),
            "polite" => net::edit(text, "Илүү эелдэг болго", None, None, "", &[], token),
            "translate" => net::rewrite(letters::other(text), text, token),
            _ => net::rewrite("proofread", text, token),
        })
        .and_then(|mut new| {
            if new.text == text {
                return Err(if what == "proofread" { "no_mistakes" } else { "nothing_changed" }.into());
            }
            if latin.is_some() && !["translate", "scam"].contains(&what) {
                new.text = letters::to_latin(&new.text); // in the letters it was written in
            }
            Ok(new)
        })
    };
    if whole && result.is_err() && !bare.is_empty() {
        insert::let_go();
    }
    settle(&app, id, |app| match result {
        Err(code) => fail(app, id, &code),
        Ok(new) => {
            if let Some(u) = new.usage {
                said(app, u, None);
            }
            if what == "scam" {
                return answered(app, id, Vec::new(), bare, new.text, Vec::new()); // to be read, the message stays as it is
            }
            let text = if insert::terminal(panel.window) { insert::one_line(&new.text) } else { insert::in_place_of(&old, &new.text) };
            let window = if whole { panel.window } else { still(app, panel.window, &old) };
            put(app, id, &text, window, true, since, if new.look { "look" } else { "changed" });
        }
    })
}

/// The voice button beside the line: the same request, spoken.
#[tauri::command]
fn ask_speak(app: AppHandle) {
    spawn(&app, toggle_edit);
}

#[tauri::command(async)]
fn ask_close(app: AppHandle) {
    let state = app.state::<App>();
    if matches!(lock(&state.phase).1, Phase::Idle) && lock(&state.panel).is_some() {
        shut(&app);
    }
}

/// The panel grew or became smaller: another line, an answer.
#[tauri::command(async)]
fn ask_room(app: AppHandle, height: f64) {
    if lock(&app.state::<App>().panel).is_some() {
        room(&app, PANEL, height.clamp(72.0, 352.0));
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
        // On X11 the last key is given back only with the next request (global-hotkey 0.8.0): until then Escape is dead
        // for every program.
        #[cfg(target_os = "linux")]
        let _ = keys.unregister("Escape");
    }
}

/// Shortcut and tray events arrive on the window thread, which must stay free.
fn spawn(app: &AppHandle, work: fn(&AppHandle)) {
    let app = app.clone();
    std::thread::spawn(move || work(&app));
}

/// Recognizes a piece of sound the plain way, with a fresh sign-in token when the old one was withdrawn; or on this computer,
/// when the user wants that (`how`: just now, for this one) or the server does not answer.
fn asker(app: &AppHandle, mode: Mode, how: Option<Hear>) -> Ask {
    let app = app.clone();
    Arc::new(move |sound| {
        let (hear, voice, words, agreed) = {
            let state = app.state::<App>();
            let c = lock(&state.config);
            (how.unwrap_or(c.hear), c.voice.clone(), c.style.names(), c.agreed)
        };
        // `ours`: nobody has counted it. When the server may have, it is not counted twice.
        let here = |ours: bool| {
            if !time(&app) {
                return Err("quota_exceeded".into());
            }
            let answer = offline::hear(&voices(&app), &voice, &words, sound, mode);
            if ours && answer.is_ok() {
                spent(&app, sound);
            }
            answer
        };
        if hear == Hear::Offline || hear == Hear::Auto && first(&app) {
            return here(true);
        }
        if !agreed {
            return Err("not_agreed".into());
        }
        let (asking, wav, names) = (app.clone(), mic::wav(sound), words.clone());
        let cloud = move || with_token(&asking.state::<App>(), |token| net::transcribe(&wav, mode, &names, token));
        if hear == Hear::Auto && near(&app) { offline::either(cloud, here) } else { cloud() }
    })
}

/// Where the languages lie. A build on a developer's computer may use another folder, for tests.
fn voices(app: &AppHandle) -> std::path::PathBuf {
    match std::env::var_os("ZEV_VOICES").filter(|_| cfg!(debug_assertions)) {
        Some(d) => d.into(),
        None => app.path().app_local_data_dir().unwrap_or_default().join("voices"),
    }
}
/// This computer can hear a language by itself.
fn near(app: &AppHandle) -> bool {
    !offline::langs(&voices(app)).is_empty()
}
/// This computer listens, not the server.
fn first(app: &AppHandle) -> bool {
    let s = app.state::<App>();
    let (hear, agreed) = {
        let c = lock(&s.config);
        (c.hear, c.agreed)
    };
    let server = agreed && lock(&s.account).ready();
    offline::first(hear, near(app), server, offline::trouble())
}

fn start(app: &AppHandle, edit: bool) {
    let state = app.state::<App>();
    let (configured, ready, known) = {
        let a = lock(&state.account);
        (a.configured(), a.ready(), a.email().is_some())
    };
    let here = first(app);
    if here || ready && lock(&state.config).agreed {
        store::ask_microphone(app);
    }
    let mut phase = lock(&state.phase);
    if !matches!(phase.1, Phase::Idle) {
        return;
    }
    phase.0 += 1;
    let id = phase.0;
    show_bubble(app);
    if !here && (!configured || !ready) {
        drop(phase);
        return fail(app, id, if !configured { "not_configured" } else if known { "unconfirmed" } else { "unauthorized" });
    }
    if !here && !lock(&state.config).agreed {
        drop(phase);
        return fail(app, id, "not_agreed");
    }
    if here && near(app) && !time(app) {
        drop(phase);
        return fail(app, id, "quota_exceeded");
    }
    let (mode, words, microphone, voice) = {
        let c = lock(&state.config);
        // Mail and documents get the tidied text, unless the user speaks English there anyway.
        let work = c.style.fit && c.mode == Mode::Raw && insert::front_app(insert::front_window()).is_some_and(|a| apps::kind(&a) == apps::Kind::Work);
        (if edit { Mode::Raw } else if work { Mode::Tidy } else { c.mode }, c.style.names(), c.mic.0.clone(), c.voice.clone())
    };
    let (signed, saying) = (app.clone(), app.clone());
    let speech = if here {
        let Some(take) = offline::Take::start(&voices(app), &voice, &words) else {
            drop(phase);
            return fail(app, id, "voice_none");
        };
        let mine = app.clone();
        Speech::here(mode, take, asker(app, mode, None), Arc::new(move |sound: &[f32]| spent(&mine, sound)))
    } else {
        // Both hear it, and the server joins the two: ours knows Mongolian better, Gemini English (docs/two-ears.md).
        let ear = (lock(&state.config).hear == Hear::Auto && near(app)).then(|| {
            let (dir, names) = (voices(app), words.clone());
            Arc::new(move || offline::Take::start(&dir, &voice, &names)) as speech::Ear
        });
        Speech::start(mode, words, Arc::new(move || lock(&signed.state::<App>().account).token()), asker(app, mode, None), Arc::new(move |text: &str| {
            let _ = saying.emit("said", text);
        }), ear)
    };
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
            bubble(app, "listening", if edit { "edit" } else if here { "here" } else { "" });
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
    let panel = lock(&state.panel).clone();
    let window = panel.as_ref().map_or_else(insert::front_window, |p| p.window);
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
    let chosen = panel.map(|p| p.chosen).or_else(|| edit.then(|| insert::selected(window)));
    let pieces = speech.answers();
    if let (Err(code), true) = (recorded, pieces.is_empty()) {
        return settle(app, id, |app| fail(app, id, code));
    }
    write(app, id, Kept { pieces, mode, edit, since: stopped }, window, chosen);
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
    if let Some(u) = heard.usage.take() {
        said(app, u, None);
        let app = app.clone();
        std::thread::spawn(move || { let _ = with_token(&app.state::<App>(), |token| { tell(&app, token); Ok::<_, String>(()) }); });
    }
    // The month ran out in the middle: another try would not help, so what came before goes in.
    let cut = !speech.edit && heard.failed.as_deref() == Some("quota_exceeded") && !heard.text.is_empty();
    if let Some(code) = heard.failed.filter(|_| !cut) {
        return settle(app, id, |app| {
            if !matches!(code.as_str(), "silent" | "no_speech_recognized" | "voice_none" | "quota_exceeded") {
                keep(app, speech);
            }
            fail(app, id, &code)
        });
    }
    // Only on this computer: what was said is not sent either.
    let alone = lock(&state.config).hear == Hear::Offline;
    if let Some(chosen) = chosen {
        return match orders::of(&heard.text) {
            Some(order) => obey(app, id, order, chosen, window, speech.since),
            None if alone => settle(app, id, |app| fail(app, id, "voice_only")),
            None => change(app, id, speech, &heard.text, chosen, window),
        };
    }
    // "Зэв ээ, ..." is for us, whichever shortcut was pressed. A translated text no longer has it.
    if let Some(told) = speech::told(&heard.text).filter(|_| speech.mode != Mode::English && !cut) {
        return match orders::of(told) {
            Some(order) => obey(app, id, order, insert::selected(window), window, speech.since),
            None if alone => settle(app, id, |app| fail(app, id, "voice_only")),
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
            leave(app);
            bubble(app, phase, text);
            hide_later(app, id, Duration::from_millis(3000));
        };
        if !matches!(order, Order::Remember(..)) {
            back(app); // the keys are for the field
        }
        match order {
            Order::Undo => match window.filter(|w| insert::undo(*w)) {
                Some(_) => done("undone", ""),
                None => fail(app, id, "undo"),
            },
            Order::Clear => match chosen.map(|old| still(app, window, &old).is_some()).unwrap_or_else(|| insert::field(window).is_some()) {
                true if insert::erase(window) => {
                    leave(app);
                    *lock(&app.state::<App>().pasted) = window;
                    bubble(app, "erased", "");
                    hide_later(app, id, Duration::from_millis(5000));
                }
                _ => fail(app, id, "no_selection"),
            },
            Order::Latin | Order::Cyrillic => {
                let want = order == Order::Cyrillic;
                let window = chosen.as_ref().map_or(window, |old| still(app, window, old));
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
    let (manner, about) = { let c = lock(&state.config); (c.style.manner(), c.style.about.clone()) };
    let talk = Some(lock(&state.talk).clone()).filter(|t| t.0.is_some_and(|at| at.elapsed() < Duration::from_secs(300))).map(|t| t.1).unwrap_or_default();
    let ask = |old: &str, picture: Option<&str>| -> Result<net::Edited, String> {
        if old.trim().chars().count() > insert::LONGEST {
            return Err("selection_long".into());
        }
        let latin = letters::mongolian(old.trim());
        let mut new = with_token(&state, |token| net::edit(latin.as_deref().unwrap_or(old.trim()), how, picture, manner.clone(), &about, &talk, token))?;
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
    let panel = lock(&state.panel).is_some();
    if whole && (!panel || back(app)) {
        // The panel did not wait long for a selection. Now there is time to look again, before the whole field is taken.
        let late = if panel { insert::selected(window) } else { None };
        if let Some(all) = late.or_else(|| insert::field(window)) {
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
            if let Some(u) = new.usage {
                said(app, u, None);
            }
            if new.answer {
                return answered(app, id, talk, how, new.text, Vec::new());
            }
            // A reply to a selected chat: the cursor may be in the chat, so the user chooses where it goes.
            if new.new && !old.is_empty() {
                leave(app);
                *lock(&state.last) = new.text.clone();
                bubble(app, if insert::copy(&new.text) { "copied" } else { "error" }, &new.text);
                return hide_later(app, id, Duration::from_millis(6000));
            }
            let text = if insert::terminal(window) { insert::one_line(&new.text) } else { insert::in_place_of(&old, &new.text) };
            let window = if whole || old.is_empty() { window } else { still(app, window, &old) };
            put(app, id, &text, window, !old.is_empty(), speech.since, if copied.is_some() && new.look { "check" } else if new.new { "done" } else if new.look { "look" } else { "changed" });
        }
    })
}

/// What the user copied is a question, a message or a screenshot: the answer comes up without a word being said. It goes
/// into the field only by «Оруулах».
fn reply(app: &AppHandle) {
    let state = app.state::<App>();
    in_panel(app);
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
    if !lock(&state.config).agreed {
        return settle(app, id, |app| fail(app, id, "not_agreed"));
    }
    let Some(copied) = insert::copied() else { return settle(app, id, |app| fail(app, id, "nothing_copied")) };
    listen_for_escape(app, true);
    bubble(app, "writing", "copied");
    let (text, picture) = match &copied {
        insert::Copied::Text(t) => (t.trim(), None),
        insert::Copied::Picture(p) => ("", Some(p.as_str())),
    };
    let (manner, about) = { let c = lock(&state.config); (c.style.manner(), c.style.about.clone()) };
    let result = if text.chars().count() > insert::LONGEST { Err("copied_long".into()) } else { with_token(&state, |token| net::reply(text, picture, manner.clone(), &about, token)) };
    settle(app, id, |app| match result {
        Err(code) => fail(app, id, if code == "edit_failed" { "reply_failed" } else { &code }),
        Ok(new) => {
            if let Some(u) = new.usage {
                said(app, u, None);
            }
            answered(app, id, Vec::new(), if text.is_empty() { "(зураг)" } else { text }, new.text, new.others)
        }
    })
}

/// Zev answers the person. It stays on the screen until they close it or put it into the field.
fn answered(app: &AppHandle, id: u64, mut talk: Vec<(String, String)>, asked: &str, text: String, others: Vec<String>) {
    let state = app.state::<App>();
    *lock(&state.last) = text.clone();
    *lock(&state.others) = others;
    talk.push((asked.chars().take(500).collect(), text.clone()));
    let old = talk.len().saturating_sub(4);
    talk.drain(..old);
    *lock(&state.talk) = (Some(Instant::now()), talk);
    if lock(&state.panel).is_some() {
        bubble(app, "answer", &text);
        return come(app);
    }
    room(app, 380.0, 268.0);
    bubble(app, "answer", &text);
    let app = app.clone();
    std::thread::spawn(move || {
        std::thread::sleep(Duration::from_secs(90));
        if lock(&app.state::<App>().phase).0 == id {
            hide(&app);
        }
    });
}

/// "Оруулах" and "Хаах" under an answer. `other`: one of the other replies was picked.
#[tauri::command(async)]
fn answer_click(app: AppHandle, put_in: bool, other: Option<usize>) {
    let state = app.state::<App>();
    let panel = lock(&state.panel).clone();
    if panel.is_some() && !put_in {
        return shut(&app);
    }
    if let Some(picked) = other.and_then(|i| lock(&state.others).get(i).cloned()) {
        *lock(&state.last) = picked;
    }
    let text = lock(&state.last).clone();
    let id = lock(&state.phase).0;
    let window = match panel {
        Some(p) => p.window,
        None => {
            hide(&app);
            insert::front_window()
        }
    };
    if put_in {
        show_bubble(&app);
        let text = if insert::terminal(window) { insert::one_line(&text) } else { text }; // a new line would run the command
        put(&app, id, &format!("{text} "), window, false, Instant::now(), "done");
    }
}

/// "Хуулах" under what was read to the person: the text it is about stays as it is.
#[tauri::command(async)]
fn answer_copy(app: AppHandle) {
    let state = app.state::<App>();
    let (id, text) = (lock(&state.phase).0, lock(&state.last).clone());
    show_bubble(&app);
    bubble(&app, if insert::copy(&text) { "copied" } else { "error" }, &text);
    hide_later(&app, id, Duration::from_millis(2500));
}

/// The person has just said yes to sending this one answer. Nothing else goes along.
#[tauri::command(async)]
fn report(app: AppHandle) -> bool {
    let state = app.state::<App>();
    let mut all = vec![lock(&state.last).clone()];
    all.extend(lock(&state.others).iter().cloned());
    let text = all.join("\n");
    with_token(&state, |token| net::report(&text, token)).is_ok()
}

/// Pastes the text and says how it went.
fn put(app: &AppHandle, id: u64, text: &str, window: Option<u64>, over: bool, since: Instant, good: &str) {
    leave(app);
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
    if speech.pieces.is_empty() {
        return; // typed: it is still in the line
    }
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
    another(app, None)
}
/// The same speech on this computer: the user asked for it after the server did not answer.
fn again_here(app: &AppHandle) {
    another(app, Some(Hear::Offline))
}
fn another(app: &AppHandle, how: Option<Hear>) {
    let state = app.state::<App>();
    let panel = if in_panel(app) { lock(&state.panel).clone() } else { None };
    let window = panel.as_ref().map_or_else(insert::front_window, |p| p.window);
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
    let chosen = panel.map(|p| p.chosen).or_else(|| speech.edit.then(|| insert::selected(window)));
    speech::again(&mut speech.pieces, &asker(app, speech.mode, how));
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
    if lock(&app.state::<App>().panel).is_some() {
        bubble(app, "ask", ""); // back to the line, with what was typed
        return come(app);
    }
    hide(app);
}

fn toggle(app: &AppHandle) {
    let listening = matches!(lock(&app.state::<App>().phase).1, Phase::Listening { .. });
    if listening { finish(app) } else { let edit = in_panel(app); start(app, edit) } // in the panel it is a request
}

/// The same for changing the selected text.
fn toggle_edit(app: &AppHandle) {
    let listening = matches!(lock(&app.state::<App>().phase).1, Phase::Listening { .. });
    if listening { finish(app) } else { in_panel(app); start(app, true) }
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
    if in_panel(app) {
        return;
    }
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
    Ask,
}

impl Keys {
    fn of(self, c: &mut Config) -> &mut String {
        match self {
            Keys::Speak => &mut c.shortcut,
            Keys::Edit => &mut c.edit,
            Keys::Letters => &mut c.letters,
            Keys::Copied => &mut c.copied,
            Keys::Ask => &mut c.ask,
        }
    }
}

fn bind(app: &AppHandle, shortcut: &str, what: Keys) -> Result<(), String> {
    app.global_shortcut()
        .on_shortcut(shortcut, move |app, _, e| match (what, e.state) {
            (Keys::Letters | Keys::Copied | Keys::Ask, ShortcutState::Released) => {}
            (_, ShortcutState::Released) => spawn(app, released),
            (Keys::Speak, _) => spawn(app, toggle),
            (Keys::Edit, _) => spawn(app, toggle_edit),
            (Keys::Letters, _) => spawn(app, turn),
            (Keys::Copied, _) => spawn(app, reply),
            (Keys::Ask, _) => spawn(app, ask),
        })
        .map_err(|_| "shortcut_taken".to_string())
}

// ---------- settings window ----------

fn save(app: &AppHandle) {
    static ONE: Mutex<()> = Mutex::new(());
    let _one = lock(&ONE); // the last one to write is the last one to read
    if let Ok(dir) = app.path().app_config_dir() {
        let state = app.state::<App>();
        let (config, key) = (lock(&state.config).clone(), lock(&state.own_key).clone());
        let _ = keep_file(&dir, "settings.json", &serde_json::to_vec_pretty(&config.locked(key.as_deref())).unwrap_or_default());
    }
}

/// Beside it first, then in its place: a computer that goes off in the middle leaves the old one whole.
fn keep_file(dir: &std::path::Path, name: &str, bytes: &[u8]) -> std::io::Result<()> {
    use std::io::Write;
    std::fs::create_dir_all(dir)?;
    let new = dir.join(format!("{name}.new"));
    let mut file = std::fs::File::create(&new)?;
    file.write_all(bytes)?;
    file.sync_all()?;
    drop(file);
    std::fs::rename(new, dir.join(name))
}

/// Yes or no to sending. No stops speaking and Zev; what works on this computer alone goes on.
#[tauri::command(async)]
fn agree(app: AppHandle, yes: bool) {
    lock(&app.state::<App>().config).agreed = yes;
    save(&app);
    if yes {
        store::ask_microphone(&app);
    }
}

#[tauri::command(async)]
fn state(app: AppHandle) -> Value {
    let s = app.state::<App>();
    let update = if store::packaged() { json!({ "state": "store" }) } else { update::view(&app) };
    let mut config = lock(&s.config).clone();
    // Another program has them: pressing them does nothing here.
    let taken: Vec<&str> = [("speak", Keys::Speak), ("edit", Keys::Edit), ("letters", Keys::Letters), ("copied", Keys::Copied), ("ask", Keys::Ask)]
        .into_iter().filter(|(_, k)| !app.global_shortcut().is_registered(k.of(&mut config).as_str())).map(|(name, _)| name).collect();
    let account = lock(&s.account);
    json!({
        "agreed": config.agreed, "taken": taken,
        "configured": account.configured(), "email": account.email(), "google": account.google(), "ready": account.ready(),
        "shortcut": config.shortcut, "edit": config.edit, "letters": config.letters, "copied": config.copied, "ask": config.ask, "mic": config.mic, "script": config.script, "follows": cfg!(windows), "mode": config.mode, "hear": config.hear, "voice": config.voice, "sounds": config.sounds,
        "autostart": starts(&app),
        "wayland": insert::wayland(), "words": config.words, "theme": config.theme, "loaded": *lock(&s.loaded), "color": config.color, "small": config.small, "spot": spot::can().then_some(config.spot), "moved": config.place.is_some(), "style": config.style, "sync": config.sync, "took": *lock(&s.took), "version": app.package_info().version.to_string(), "update": update,
    })
}

#[tauri::command(async)]
fn account(app: AppHandle, action: &str, email: &str, password: &str) -> Result<(), String> {
    let s = app.state::<App>();
    if action == "reset" {
        let nobody = lock(&s.account).nobody(); // the email takes a few seconds: nothing else waits for it
        return nobody.reset_password(email).map_err(String::from);
    }
    let mut a = lock(&s.account);
    match action {
        "sign_in" => a.enter(false, email, password),
        "create" => a.enter(true, email, password),
        "resend" => a.send_link(),
        "confirm" => a.confirm(),
        "sign_out" | "sign_out_clean" | "delete" => {
            // The own words on our server go first. When that fails nothing is deleted, so that nothing stays behind.
            if action == "delete" {
                a.prove(password).map_err(String::from)?;
                let token = a.token().map_err(String::from)?;
                net::lists(None, &token).map_err(|e| if e == "no_network" { e } else { "not_deleted".into() })?;
                a.delete().map_err(String::from)?;
            }
            a.sign_out();
            *lock(&s.usage) = None;
            lock(&s.config).minutes.leave();
            let _ = set_pet(app.clone(), "me", "");
            let mut c = lock(&s.config);
            (c.sync, c.common) = (false, None);
            if action != "sign_out" {
                (c.style, c.own) = Default::default();
            }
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

/// The pages of our own site that the app may open, and nothing else.
fn site(page: &str) -> Option<String> {
    ["privacy", "terms", "refund"].contains(&page).then(|| format!("https://zev-voice.xyz/{page}"))
}

#[tauri::command(async)]
fn web(page: &str) {
    if let Some(address) = site(page) {
        browse(&address);
    }
}

/// Takes the question of «Миний тухай» to the user's own assistant: copied, and its page opened.
#[tauri::command(async)]
fn ask_about(who: &str) -> bool {
    about::place(who).is_some_and(|address| insert::copy(about::ASK) && browse(address))
}

/// The answer the user copied there. Read only on their tap.
#[tauri::command(async)]
fn about_copied() -> Option<String> {
    match insert::copied() {
        Some(insert::Copied::Text(t)) => about::brought(&t),
        _ => None,
    }
}

/// What their assistant sent through the link that the user added there. Looked for when the page is opened.
#[tauri::command(async)]
fn about_came(app: AppHandle) -> Option<String> {
    with_token(&app.state::<App>(), net::came).ok().flatten().and_then(|t| about::brought(&t))
}

#[tauri::command(async)]
fn about_read(app: AppHandle) {
    let _ = with_token(&app.state::<App>(), net::came_read);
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
fn has_google() -> Option<bool> {
    net::offer().map(|o| o["google"] == true)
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
    let _ = app.emit("lists", ());
    if let Some(key) = account::own_key() {
        lock(&s.config).unlock(&key);
        *lock(&s.own_key) = Some(key);
        save(&app);
        let _ = app.emit("lists", ());
    }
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
    tell(&app, &token);
    let answer = net::plan(&token)?;
    said(&app, answer.get("usage").filter(|u| u.is_object())?.clone(), Some(answer["until"].as_i64().unwrap_or(0)));
    save(&app); // what is left is known without the internet too
    let mut usage = usage(&app)?;
    usage["until"] = answer["until"].clone();
    Some(usage)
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
    style.about = about::cut(style.about.trim());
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
        if [Keys::Speak, Keys::Edit, Keys::Letters, Keys::Copied, Keys::Ask].into_iter().any(|k| k != what && k.of(&mut c) == shortcut) {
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

/// Where speech is heard and in which language. The page «Яриа таних горим».
#[tauri::command(async)]
fn set_hear(app: AppHandle, hear: Hear, voice: String) {
    {
        let s = app.state::<App>();
        let mut c = lock(&s.config);
        (c.hear, c.voice) = (hear, voice);
    }
    save(&app);
}

/// Null when this build has no such page.
#[tauri::command(async)]
fn voice_list(app: AppHandle) -> Option<Value> {
    offline::ON.then(|| offline::view(&voices(&app)))
}

/// Fetches a language, stops that, or takes it off this computer.
#[tauri::command(async)]
fn voice_file(app: AppHandle, action: &str, pack: String) {
    let dir = voices(&app);
    match action {
        "get" => {
            std::thread::spawn(move || offline::fetch(&dir, &pack, || {
                let _ = app.emit_to("main", "voices", offline::view(&dir));
            }));
        }
        "stop" => offline::stop(),
        _ => offline::remove(&dir, &pack),
    }
}

#[tauri::command(async)]
fn set_options(app: AppHandle, mode: Mode, sounds: bool, spot: bool, autostart: bool) -> Result<(), String> {
    {
        let s = app.state::<App>();
        let mut c = lock(&s.config);
        (c.mode, c.sounds, c.spot) = (mode, sounds, spot);
    }
    save(&app);
    if starts(&app) == autostart {
        return Ok(());
    }
    if store::packaged() {
        return store::start(autostart).map_err(String::from);
    }
    let launch = app.autolaunch();
    if autostart { launch.enable() } else { launch.disable() }.map_err(|_| "autostart".to_string())
}

/// Whether it starts with the computer.
fn starts(app: &AppHandle) -> bool {
    if store::packaged() { store::starts() } else { app.autolaunch().is_enabled().unwrap_or(false) }
}

/// The update part of the settings: look for one, put it in, or choose whether that happens by itself.
#[tauri::command(async)]
fn update(app: AppHandle, action: &str) {
    match action {
        _ if store::packaged() => {}
        "look" => update::look(&app),
        "install" => update::install(&app, true, true),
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
fn bubble_again(app: AppHandle, near: bool) {
    spawn(&app, if near { again_here } else { again });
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
    // Our installer brings it, the Store cannot. Nearly every Windows has it, and without it there is no window to say this in.
    #[cfg(windows)]
    if tauri::webview_version().is_err() {
        store::say("Zev Voice нээгдэхэд Microsoft Edge WebView2 хэрэгтэй. OK дарахад татаж эхэлнэ. Суулгаад Zev Voice-оо дахин нээгээрэй.");
        browse("https://go.microsoft.com/fwlink/p/?LinkId=2124703");
        return;
    }
    tauri::Builder::default()
        // Must come first: a second start only passes its request to the running app.
        .plugin(tauri_plugin_single_instance::init(|app, args, _| {
            let asked = |what: &str| args.iter().any(|a| a == what);
            spawn(app, if asked("--toggle") { toggle } else if asked("--ask") { ask } else { open_main })
        }))
        .plugin(tauri_plugin_global_shortcut::Builder::new().build())
        .plugin(tauri_plugin_updater::Builder::new().build())
        .plugin(tauri_plugin_autostart::init(tauri_plugin_autostart::MacosLauncher::LaunchAgent, Some(vec!["--hidden"])))
        .invoke_handler(tauri::generate_handler![state, agree, account, restore, connect, web, ask_about, about_copied, about_came, about_read, plans, prices, buy, paid, has_google, google, plan, set_look, set_style, learn, set_sync, pet, set_pet, bubble_drag, set_key, set_shortcut, set_script, mics, set_mic, set_options, set_hear, voice_list, voice_file, update, bubble_again, bubble_click, answer_click, answer_copy, report, take_back, ask_send, ask_mend, ask_speak, ask_close, ask_room, spot::spot_click, file::file_open, file::file_sound, file::file_read, file::file_close, file::file_copy, file::file_gist])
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
            let (shortcut, edit, letters, copied, asking) = (config.shortcut.clone(), config.edit.clone(), config.letters.clone(), config.copied.clone(), config.ask.clone());
            let unasked = std::mem::take(&mut config.unasked) && config.updated.is_some();
            let updated = update::after(config.updated.take(), &app.package_info().version.to_string());
            app.manage(App {
                config: Mutex::new(config),
                account: Mutex::new(Account::new(key)),
                phase: Mutex::new((0, Phase::Idle)),
                last: Mutex::default(),
                others: Mutex::default(),
                took: Mutex::default(),
                usage: Mutex::default(),
                pasted: Mutex::default(),
                dragging: Mutex::default(),
                panel: Mutex::default(),
                seat: Mutex::default(),
                loaded: Mutex::default(),
                own_key: Mutex::default(),
                talk: Mutex::default(),
                updates: Mutex::default(),
                kept: Mutex::default(),
                file: Mutex::default(),
            });
            // Taken by another program: the settings show it as not working, speaking is not held up.
            let _ = bind(&handle, &edit, Keys::Edit);
            let _ = bind(&handle, &letters, Keys::Letters);
            let _ = bind(&handle, &copied, Keys::Copied);
            let _ = bind(&handle, &asking, Keys::Ask);
            let _ = bind(&handle, &shortcut, Keys::Speak);

            // The window people wait for comes first: the first one starts WebView2, which can take many seconds.
            // After an update it comes back the way it was.
            let hidden = updated.map_or_else(|| std::env::args().any(|a| ["--hidden", "--toggle", "--ask"].contains(&a.as_str())) || store::by_windows(), |show| !show);
            let main = WebviewWindowBuilder::new(app, "main", WebviewUrl::App("index.html".into()));
            // The sky reaches the top edge; the three round buttons sit on it.
            #[cfg(target_os = "macos")]
            let main = main.title_bar_style(tauri::TitleBarStyle::Overlay).hidden_title(true);
            main.title("Zev Voice")
                .inner_size(1060.0, 720.0)
                .min_inner_size(380.0, 520.0)
                .background_color(tauri::window::Color(207, 227, 251, 255))
                .center()
                .visible(!hidden)
                .focused(!hidden && !unasked)
                .disable_drag_drop_handler() // the page takes a dropped recording itself
                .build()?;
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

            let item = |id: &str, text: &str| MenuItem::with_id(app, id, text, true, None::<&str>);
            let menu = Menu::with_items(
                app,
                &[&item("speak", "Ярих")?, &item("ask", "Зэвээс асуух")?, &item("copy", "Сүүлийн бичвэрийг хуулах")?, &item("again", "Бүтэлгүйтсэн яриаг дахин бичих")?, &item("open", "Тохиргоо")?, &item("quit", "Гарах")?],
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
                    "ask" => spawn(app, ask),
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
            spot::watch(&handle);
            // A build on a developer's computer is not an installed app, and the Store brings its own updates.
            if !cfg!(debug_assertions) && !store::packaged() {
                update::watch(&handle);
            }
            Ok(())
        })
        .on_window_event(|w, e| {
            if let (tauri::WindowEvent::Moved(p), "bubble") = (e, w.label()) {
                let state = w.state::<App>();
                if *lock(&state.dragging) {
                    let small = pill(w.app_handle());
                    let mut seat = lock(&state.seat);
                    seat.0 = corner((p.x, p.y), seat.1, small, w.scale_factor().unwrap_or(1.0));
                    lock(&state.config).place = Some(seat.0);
                }
            }
            // Closing the window leaves the shortcut working. "Гарах" in the tray quits.
            if let (tauri::WindowEvent::CloseRequested { api, .. }, "main") = (e, w.label()) {
                api.prevent_close();
                let _ = w.hide();
                let _ = w.emit_to("main", "closed", ());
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
    use super::{corner, find_key, Config, site};

    #[test]
    fn the_panel_grows_from_where_the_pill_was() {
        for scale in [1.0, 1.5, 2.0] {
            let (pill, panel) = ((212.0, 72.0), (380.0, 268.0));
            let at = corner((500, 900), pill, panel, scale);
            assert_eq!(at.0, 500 - (84.0 * scale) as i32);
            assert_eq!(at.1, if cfg!(target_os = "macos") { 900 } else { 900 - (196.0 * scale) as i32 });
            assert_eq!(corner(at, panel, pill, scale), (500, 900), "and back, also when the panel was dragged");
        }
    }

    #[test]
    fn older_settings_get_the_new_shortcut_and_no_two_are_the_same() {
        let c: Config = serde_json::from_str(r#"{"shortcut":"F9"}"#).unwrap();
        assert_eq!((c.shortcut.as_str(), c.ask.as_str()), ("F9", "Ctrl+Alt+A"));
        let c = Config::default();
        let all = std::collections::HashSet::from([c.shortcut, c.edit, c.letters, c.copied, c.ask]);
        assert_eq!(all.len(), 5);
    }

    #[test]
    fn own_words_lie_locked_and_come_back() {
        let key = super::own::new_key();
        let mut c = Config::default();
        c.style.words.push(("клауд".into(), "Claude".into()));
        c.style.snippets.push(("миний хаяг".into(), "Сүхбаатар дүүрэг".into()));
        c.style.about = "Дарханы сурагч".into();
        let text = |c: &Config| serde_json::to_string(c).unwrap();
        assert!(text(&c.clone().locked(None)).contains("Claude"), "no keyring: as before");
        let disk = text(&c.clone().locked(Some(&key)));
        assert!(!disk.contains("сурагч") && !disk.contains("Claude") && !disk.contains("Сүхбаатар") && !disk.contains("клауд"));
        let mut back: Config = serde_json::from_str(&disk).unwrap();
        // Saved before the key is there: what is locked stays, what is new is not lost.
        back.style.words.push(("витэ".into(), "Vite".into()));
        let mut back: Config = serde_json::from_str(&text(&back.locked(None))).unwrap();
        back.unlock(&key);
        assert_eq!((back.style.words.len(), back.style.snippets.len(), back.own.is_none(), back.style.about.as_str()), (2, 1, true, "Дарханы сурагч"));
        // Another key: the settings open all the same.
        let mut other: Config = serde_json::from_str(&disk).unwrap();
        other.unlock(&super::own::new_key());
        assert!(other.style.words.is_empty() && other.own.is_none() && other.shortcut == c.shortcut);
    }

    #[test]
    fn the_settings_are_never_half_written() {
        let dir = std::env::temp_dir().join(format!("zev-settings-{}", std::process::id()));
        for text in ["one", "two"] {
            super::keep_file(&dir, "settings.json", text.as_bytes()).unwrap();
            assert_eq!(std::fs::read_to_string(dir.join("settings.json")).unwrap(), text);
        }
        assert_eq!(std::fs::read_dir(&dir).unwrap().count(), 1);
        std::fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn only_three_pages_of_our_site_open() {
        for page in ["privacy", "terms", "refund"] {
            assert_eq!(site(page), Some(format!("https://zev-voice.xyz/{page}")));
        }
        for other in ["", "admin", "privacy/../admin", "Privacy", "https://example.com", "terms?x=1"] {
            assert_eq!(site(other), None);
        }
    }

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
