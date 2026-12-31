//! Text was selected with the mouse: a small Zev button comes up beside it. The pointer on it opens three buttons.
//! What is selected is read only after one of them is pressed. Until then only the mouse button, the place of the pointer
//! and whether it is over text are looked at, and none of that is kept.

use crate::{ask, bubble, fail, insert, letters, listen_for_escape, lock, net, answered, settle, show_bubble, with_token, App, Phase};
use std::thread::sleep;
use std::time::{Duration, Instant};
use tauri::{AppHandle, Emitter, Manager, PhysicalPosition, WebviewUrl, WebviewWindowBuilder};

type At = (i32, i32);

/// Dragging less than this is a click with an unsteady hand.
const DRAG: i32 = 8;
/// Two clicks this close in time and place select a word.
const DOUBLE: Duration = Duration::from_millis(500);
/// It goes away by itself, so that it is in nobody's way.
const STAY: Duration = Duration::from_millis(4500);
const SMALL: (f64, f64) = (44.0, 44.0);
const WIDE: (f64, f64) = (306.0, 48.0);

/// Tells from the mouse alone when something was selected.
#[derive(Default)]
struct Hand {
    down: Option<(At, bool)>,
    click: Option<(Instant, At)>,
    twice: bool,
}

#[derive(Debug, PartialEq)]
enum Did { Nothing, Pressed, Selected(At) }

fn near(a: At, b: At, by: i32) -> bool {
    (a.0 - b.0).abs() <= by && (a.1 - b.1).abs() <= by
}

impl Hand {
    /// `text`: the pointer is over text. It counts where the button went down: a window's edge or a picture is no selection.
    fn see(&mut self, pressed: bool, at: At, text: bool, now: Instant) -> Did {
        match (self.down, pressed) {
            (None, true) => {
                self.twice = self.click.is_some_and(|(then, there)| now.duration_since(then) < DOUBLE && near(there, at, 4));
                self.click = Some((now, at));
                self.down = Some((at, text));
                Did::Pressed
            }
            (Some((from, text)), false) => {
                self.down = None;
                if text && (self.twice || !near(from, at, DRAG)) { Did::Selected(at) } else { Did::Nothing }
            }
            _ => Did::Nothing,
        }
    }
}

/// Where the button is now, in points of the screen.
struct Shown { at: At, size: At, until: Instant, wide: bool, window: Option<u64> }

fn on(s: &Shown, p: At) -> bool {
    p.0 >= s.at.0 && p.1 >= s.at.1 && p.0 < s.at.0 + s.size.0 && p.1 < s.at.1 + s.size.1
}

/// Watches as long as the app runs. Where the system does not let us see the mouse it ends at once.
pub fn watch(app: &AppHandle) {
    let app = app.clone();
    std::thread::spawn(move || {
        let Some(mut mouse) = mouse::Mouse::new() else { return };
        let (mut hand, mut shown): (Hand, Option<Shown>) = Default::default();
        let (mut made, mut looked) = (false, Instant::now());
        loop {
            sleep(Duration::from_millis(30));
            if !lock(&app.state::<App>().config).spot {
                if shown.take().is_some() {
                    away(&app);
                }
                sleep(Duration::from_millis(500));
                continue;
            }
            // Made before it is needed: a window that is shown while it is still being made has the wrong size (GTK).
            if !made && looked.elapsed() > Duration::from_secs(2) {
                looked = Instant::now();
                made = ready(&app) && make(&app);
            }
            let Some((pressed, at)) = mouse.now() else { continue };
            if let Some(s) = &mut shown {
                if on(s, at) {
                    s.until = Instant::now() + STAY;
                    if !s.wide {
                        s.wide = true;
                        (s.at, s.size) = place(&app, s.at, WIDE);
                        let _ = app.emit("spot", true);
                    }
                    if app.get_webview_window("spot").is_some_and(|w| w.is_visible().unwrap_or(false)) {
                        continue; // this press is for the button
                    }
                    shown = None; // pressed: it is gone already
                } else if Instant::now() > s.until || insert::front_window() != s.window {
                    shown = None;
                    away(&app);
                }
            }
            match hand.see(pressed, at, pressed && mouse.text(at), Instant::now()) {
                Did::Pressed => {
                    mouse.pressed();
                    if shown.take().is_some() {
                        away(&app);
                    }
                }
                Did::Selected(at) if made && mouse.selected() && ready(&app) => {
                    let window = insert::front_window();
                    if window.is_some() && !ours(&app, window) {
                        let (at, size) = place(&app, (at.0 + 6, at.1 + 12), SMALL);
                        let _ = app.emit("spot", false);
                        if let Some(w) = app.get_webview_window("spot") {
                            let _ = w.show();
                        }
                        shown = Some(Shown { at, size, until: Instant::now() + STAY, wide: false, window });
                    }
                }
                _ => {}
            }
        }
    });
}

/// Only for somebody who can use it, and never while Zev is busy.
fn ready(app: &AppHandle) -> bool {
    let state = app.state::<App>();
    let free = matches!(lock(&state.phase).1, Phase::Idle) && lock(&state.panel).is_none();
    free && lock(&state.config).agreed && lock(&state.account).ready()
}

fn ours(app: &AppHandle, window: Option<u64>) -> bool {
    #[cfg(windows)]
    return app.webview_windows().values().any(|w| w.hwnd().is_ok_and(|h| Some(h.0 as usize as u64) == window));
    #[cfg(not(windows))]
    app.webview_windows().values().any(|w| window.is_some() && w.is_focused().unwrap_or(false))
}

fn make(app: &AppHandle) -> bool {
    if app.get_webview_window("spot").is_some() {
        return true;
    }
    WebviewWindowBuilder::new(app, "spot", WebviewUrl::App("spot.html".into()))
        .title("Zev Voice")
        .inner_size(SMALL.0, SMALL.1)
        .resizable(false)
        .decorations(false)
        .transparent(true)
        .shadow(false)
        .always_on_top(true)
        .skip_taskbar(true)
        .focusable(false)
        .focused(false)
        .visible(false)
        .build()
        .is_ok()
}

/// Puts it there, whole on that screen. Gives back where it is.
fn place(app: &AppHandle, at: At, size: (f64, f64)) -> (At, At) {
    let Some(w) = app.get_webview_window("spot") else { return (at, (0, 0)) };
    let monitor = app.monitor_from_point(at.0 as f64, at.1 as f64).ok().flatten();
    let scale = monitor.as_ref().map_or(1.0, |m| m.scale_factor());
    let own = ((size.0 * scale).round() as i32, (size.1 * scale).round() as i32);
    let at = monitor.map_or(at, |m| {
        let area = m.work_area();
        let fit = |v: i32, from: i32, all: u32, own: i32| v.min(from + all as i32 - own).max(from);
        (fit(at.0, area.position.x, area.size.width, own.0), fit(at.1, area.position.y, area.size.height, own.1))
    });
    let _ = w.set_size(tauri::PhysicalSize::new(own.0 as u32, own.1 as u32));
    let _ = w.set_position(PhysicalPosition::new(at.0, at.1));
    (at, own)
}

fn away(app: &AppHandle) {
    if let Some(w) = app.get_webview_window("spot") {
        let _ = w.hide();
    }
}

/// One of the three buttons: "explain", "translate" or "ask".
#[tauri::command(async)]
pub fn spot_click(app: AppHandle, what: &str) {
    away(&app);
    if what == "ask" {
        return ask(&app); // the same panel as the shortcut opens
    }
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
    *lock(&state.kept) = None;
    show_bubble(&app);
    listen_for_escape(&app, true);
    bubble(&app, "writing", "selected");
    let old = insert::selected(window).unwrap_or_default();
    let bare = old.trim();
    let latin = letters::mongolian(bare);
    let text = latin.as_deref().unwrap_or(bare);
    let result = if bare.is_empty() {
        Err("nothing_read".to_string())
    } else if text.chars().count() > if what == "explain" { insert::READ } else { insert::LONGEST } {
        Err(if what == "explain" { "text_long" } else { "selection_long" }.into())
    } else {
        with_token(&state, |token| net::rewrite(if what == "explain" { "explain" } else { letters::other(text) }, text, token))
    };
    settle(&app, id, |app| match result {
        Err(code) => fail(app, id, if code == "edit_failed" { "read_failed" } else { &code }),
        Ok(new) => {
            if new.usage.is_some() {
                *lock(&state.usage) = new.usage;
            }
            // It is there to be read. "And what does that word mean?" goes on from here in «Зэвээс асуух».
            answered(app, id, Vec::new(), bare, new.text, Vec::new());
        }
    });
}

#[cfg(windows)]
mod mouse {
    use super::At;
    use windows_sys::Win32::Foundation::POINT;
    use windows_sys::Win32::UI::Input::KeyboardAndMouse::{GetAsyncKeyState, VK_LBUTTON, VK_RBUTTON};
    use windows_sys::Win32::UI::WindowsAndMessaging::{GetClassNameW, GetCursorInfo, GetCursorPos, GetSystemMetrics, LoadCursorW, WindowFromPoint, CURSORINFO, IDC_IBEAM, SM_SWAPBUTTON};

    pub struct Mouse;
    impl Mouse {
        pub fn new() -> Option<Self> {
            Some(Self)
        }
        pub fn now(&mut self) -> Option<(bool, At)> {
            let mut p = POINT { x: 0, y: 0 };
            // The key state names the button itself, not what the user made of it.
            let main = if unsafe { GetSystemMetrics(SM_SWAPBUTTON) } != 0 { VK_RBUTTON } else { VK_LBUTTON };
            (unsafe { GetCursorPos(&mut p) } != 0).then(|| (unsafe { GetAsyncKeyState(main.into()) } < 0, (p.x, p.y)))
        }
        /// Over text the pointer is the upright line. Word draws its own, so there its page counts.
        pub fn text(&self, at: At) -> bool {
            let mut c: CURSORINFO = unsafe { std::mem::zeroed() };
            c.cbSize = std::mem::size_of::<CURSORINFO>() as u32;
            if unsafe { GetCursorInfo(&mut c) } != 0 && c.hCursor == unsafe { LoadCursorW(std::ptr::null_mut(), IDC_IBEAM) } {
                return true;
            }
            let mut name = [0u16; 16];
            let n = unsafe { GetClassNameW(WindowFromPoint(POINT { x: at.0, y: at.1 }), name.as_mut_ptr(), 16) };
            String::from_utf16_lossy(&name[..n.max(0) as usize]) == "_WwG"
        }
        pub fn pressed(&mut self) {}
        pub fn selected(&mut self) -> bool {
            true
        }
    }
}

/// X11 says itself when a program has selected something, but not what.
#[cfg(target_os = "linux")]
mod mouse {
    use super::At;
    use x11rb::connection::Connection;
    use x11rb::protocol::{xfixes::{ConnectionExt as _, SelectionEventMask}, xproto::{AtomEnum, ConnectionExt as _, KeyButMask}, Event};
    use x11rb::rust_connection::RustConnection;

    pub struct Mouse { x: RustConnection, root: u32 }
    impl Mouse {
        pub fn new() -> Option<Self> {
            if crate::insert::wayland() {
                return None;
            }
            let (x, screen) = x11rb::connect(None).ok()?;
            let root = x.setup().roots[screen].root;
            x.xfixes_query_version(5, 0).ok()?.reply().ok()?;
            x.xfixes_select_selection_input(root, AtomEnum::PRIMARY.into(), SelectionEventMask::SET_SELECTION_OWNER).ok()?.check().ok()?;
            Some(Self { x, root })
        }
        pub fn now(&mut self) -> Option<(bool, At)> {
            let p = self.x.query_pointer(self.root).ok()?.reply().ok()?;
            Some((u16::from(p.mask) & u16::from(KeyButMask::BUTTON1) != 0, (p.root_x.into(), p.root_y.into())))
        }
        pub fn text(&self, _: At) -> bool {
            true // `selected` knows
        }
        fn told(&mut self) -> bool {
            let mut any = false;
            while let Ok(Some(e)) = self.x.poll_for_event() {
                any |= matches!(e, Event::XfixesSelectionNotify(_));
            }
            any
        }
        pub fn pressed(&mut self) {
            self.told();
        }
        /// Browsers say it a moment after the button is up.
        pub fn selected(&mut self) -> bool {
            (0..8).any(|_| {
                std::thread::sleep(std::time::Duration::from_millis(25));
                self.told()
            })
        }
    }
}

/// On a Mac the shortcuts do the same. Seeing a selection there needs its own way, which is not made yet.
#[cfg(target_os = "macos")]
mod mouse {
    use super::At;
    pub struct Mouse;
    impl Mouse {
        pub fn new() -> Option<Self> {
            None
        }
        pub fn now(&mut self) -> Option<(bool, At)> {
            None
        }
        pub fn text(&self, _: At) -> bool {
            false
        }
        pub fn pressed(&mut self) {}
        pub fn selected(&mut self) -> bool {
            false
        }
    }
}

/// Whether this computer can show it.
pub fn can() -> bool {
    !cfg!(target_os = "macos") && !insert::wayland()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_a_selection_brings_the_button() {
        let start = Instant::now();
        // Each: is the button down, where, over text, after how many milliseconds.
        let go = |steps: &[(bool, At, bool, u64)]| {
            let mut hand = Hand::default();
            steps.iter().map(|(p, at, text, ms)| hand.see(*p, *at, *text, start + Duration::from_millis(*ms))).filter(|d| matches!(d, Did::Selected(_))).count()
        };
        assert_eq!(go(&[(true, (10, 10), true, 0), (true, (90, 10), true, 200), (false, (90, 12), false, 400)]), 1, "dragged over text");
        assert_eq!(go(&[(true, (10, 10), true, 0), (false, (12, 11), true, 90)]), 0, "a click");
        assert_eq!(go(&[(true, (10, 10), false, 0), (false, (300, 200), true, 400)]), 0, "a window or a file was moved");
        assert_eq!(go(&[(true, (10, 10), true, 0), (false, (10, 10), true, 60), (true, (11, 10), true, 200), (false, (11, 10), true, 260)]), 1, "a word, by a double click");
        assert_eq!(go(&[(true, (10, 10), true, 0), (false, (10, 10), true, 60), (true, (11, 10), true, 900), (false, (11, 10), true, 960)]), 0, "two slow clicks");
        assert_eq!(go(&[(true, (10, 10), true, 0), (false, (10, 10), true, 60), (true, (60, 10), true, 200), (false, (60, 10), true, 260)]), 0, "two clicks in two places");
    }

    /// Needs a desktop with a text box in front, full of text: desktop/tests/windows.ps1. The mouse there is a real one.
    #[cfg(windows)]
    #[test]
    #[ignore]
    fn sees_text_selected_with_the_mouse() {
        use enigo::{Button, Coordinate::Abs, Direction::*, Enigo, Mouse as _, Settings};
        let mut keys = Enigo::new(&Settings::default()).unwrap();
        let w = insert::front_window().unwrap();
        let mut r: windows_sys::Win32::Foundation::RECT = unsafe { std::mem::zeroed() };
        unsafe { windows_sys::Win32::UI::WindowsAndMessaging::GetWindowRect(w as usize as _, &mut r) };
        // The text's first line, and the window's title bar.
        for (y, text) in [(r.top + 42, true), (r.top + 12, false)] {
            let (mut mouse, mut hand, mut got) = (mouse::Mouse::new().unwrap(), Hand::default(), Did::Nothing);
            keys.move_mouse(r.left + 12, y, Abs).unwrap();
            sleep(Duration::from_millis(400));
            for step in 0..12 {
                match step {
                    2 => keys.button(Button::Left, Press).unwrap(),
                    4 => keys.move_mouse(r.left + 90, y, Abs).unwrap(),
                    6 => keys.move_mouse(r.left + 160, y, Abs).unwrap(),
                    8 => keys.button(Button::Left, Release).unwrap(),
                    _ => {}
                }
                sleep(Duration::from_millis(40));
                let (pressed, at) = mouse.now().unwrap();
                match hand.see(pressed, at, pressed && mouse.text(at), Instant::now()) {
                    d @ Did::Selected(_) => got = d,
                    _ => {}
                }
            }
            assert_eq!(matches!(got, Did::Selected(_)), text, "{got:?} at {y}");
            if text {
                assert!(insert::selected(Some(w)).is_some_and(|t| t.starts_with("GitHub")), "and it can be read");
            }
        }
    }

    #[test]
    fn the_pointer_on_the_button_is_found() {
        let s = Shown { at: (100, 50), size: (44, 44), until: Instant::now(), wide: false, window: None };
        assert!(on(&s, (100, 50)) && on(&s, (143, 93)) && !on(&s, (144, 60)) && !on(&s, (99, 60)));
    }
}
