//! Puts text where the user is typing: clipboard, paste, then the old clipboard comes back.
//! Never presses Enter.

use arboard::{Clipboard, ImageData};
use base64::Engine;
use enigo::{Direction::*, Enigo, Key, Keyboard, Settings};
use std::sync::Mutex;
use std::thread::sleep;
use std::time::{Duration, Instant};

/// On Linux the program that copied must stay to answer, so one clipboard is kept open.
static CLIPBOARD: Mutex<Option<Clipboard>> = Mutex::new(None);

fn clipboard<T>(work: impl FnOnce(&mut Clipboard) -> Result<T, arboard::Error>) -> Option<T> {
    let mut slot = CLIPBOARD.lock().unwrap_or_else(|e| e.into_inner());
    if slot.is_none() {
        *slot = Clipboard::new().ok();
    }
    work(slot.as_mut()?).ok()
}

/// How long the dictated text stays on the clipboard. A busy computer may read it late, and would then paste whatever the
/// user had copied before, which can be private. 0.6 seconds was too short on GitHub's Windows (2026-12-26).
const BACK: Duration = Duration::from_secs(3);

/// What was on the clipboard.
#[derive(Clone, Debug, PartialEq)]
enum Had { Text(String), Picture(usize, usize, Vec<u8>) }

fn had() -> Option<Had> {
    clipboard(|c| c.get_text()).map(Had::Text).or_else(|| clipboard(|c| c.get_image()).map(|p| Had::Picture(p.width, p.height, p.bytes.into_owned())))
}

fn give_back(had: Had) {
    match had {
        Had::Text(t) => { copy(&t); }
        Had::Picture(width, height, bytes) => { let _ = clipboard(|c| c.set_image(ImageData { width, height, bytes: bytes.into() })); }
    }
}

struct Lent { ours: String, theirs: Had, since: Instant }
/// The clipboard is ours for a moment. What the user had there waits here.
static LENT: Mutex<Option<Lent>> = Mutex::new(None);

/// What the user had copied, also when the last dictated text is still on the clipboard.
fn theirs(now: Had, lent: Option<Lent>) -> Had {
    match lent {
        Some(l) if matches!(&now, Had::Text(t) if *t == l.ours) => l.theirs,
        _ => now,
    }
}

/// What the user copied, for Zev to read. Only when they asked for it.
pub enum Copied {
    Text(String),
    /// A picture, such as a screenshot: JPEG in base64.
    Picture(String),
}

pub fn copied() -> Option<Copied> {
    let lent = LENT.lock().unwrap_or_else(|e| e.into_inner()).as_ref().map(|l| Lent { ours: l.ours.clone(), theirs: l.theirs.clone(), since: l.since });
    match theirs(had()?, lent) {
        Had::Text(t) => (!t.trim().is_empty()).then_some(Copied::Text(t)),
        Had::Picture(w, h, bytes) => picture(w, h, &bytes).map(Copied::Picture),
    }
}

/// Small enough to send at once, large enough to read: 1600 points on the longer side. See-through parts become white.
fn picture(w: usize, h: usize, rgba: &[u8]) -> Option<String> {
    let flat: Vec<u8> = rgba.chunks_exact(4).flat_map(|p| [0, 1, 2].map(|i| ((p[i] as u32 * p[3] as u32 + 255 * (255 - p[3] as u32)) / 255) as u8)).collect();
    let whole = image::RgbImage::from_raw(w as u32, h as u32, flat)?;
    [(1600.0, 82), (1200.0, 60)].into_iter().find_map(|(side, quality)| {
        let k = (side / w.max(h) as f32).min(1.0);
        let small = if k < 1.0 { image::imageops::resize(&whole, ((w as f32 * k) as u32).max(1), ((h as f32 * k) as u32).max(1), image::imageops::FilterType::Triangle) } else { whole.clone() };
        let mut out = Vec::new();
        image::codecs::jpeg::JpegEncoder::new_with_quality(&mut out, quality).encode_image(&small).ok()?;
        Some(base64::engine::general_purpose::STANDARD.encode(out)).filter(|t| t.len() <= 2_000_000)
    })
}

pub fn copy(text: &str) -> bool {
    clipboard(|c| c.set_text(text)).is_some()
}

/// Wayland lets no program press keys in another one's window.
pub fn wayland() -> bool {
    cfg!(target_os = "linux") && std::env::var_os("WAYLAND_DISPLAY").is_some()
}

#[derive(Debug, PartialEq)]
pub enum Outcome {
    Pasted,
    /// On the clipboard: the window changed meanwhile, or keys cannot be sent here.
    Copied,
    Failed,
}

/// `window` is the one that was in front when the user stopped speaking. `over`: the text takes the place of the selected one.
pub fn insert(text: &str, window: Option<u64>, over: bool) -> Outcome {
    let lent = LENT.lock().unwrap_or_else(|e| e.into_inner()).take();
    let before = had().map(|now| theirs(now, lent));
    if !put(text, over) {
        return Outcome::Failed;
    }
    // The shortcut's own keys may still be held down. Ctrl+Alt+V is not a paste.
    let waiting = Instant::now();
    while keys_held() && waiting.elapsed() < Duration::from_millis(1500) {
        sleep(Duration::from_millis(15));
    }
    if wayland() || window.is_none() || front_window() != window || keys_held() {
        return Outcome::Copied;
    }
    if paste().is_none() {
        return Outcome::Copied;
    }
    // The other program reads the clipboard a moment later. Nobody has to wait for the old text to come back.
    if let Some(theirs) = before {
        *LENT.lock().unwrap_or_else(|e| e.into_inner()) = Some(Lent { ours: text.into(), theirs, since: Instant::now() });
        std::thread::spawn(|| {
            sleep(BACK);
            let mut lent = LENT.lock().unwrap_or_else(|e| e.into_inner());
            // Dictated again meanwhile: the later one gives it back.
            if let Some(l) = lent.take_if(|l| l.since.elapsed() >= BACK) {
                if clipboard(|c| c.get_text()).as_ref() == Some(&l.ours) {
                    give_back(l.theirs);
                }
            }
        });
    }
    Outcome::Pasted
}

/// The longest text the server changes.
pub const LONGEST: usize = 2000;
/// The longest text it explains.
pub const READ: usize = 16_000;

/// The text the user has selected in the window in front. It is read through the clipboard, which gets its own content
/// back at once. None: nothing is selected, or the window changed.
pub fn selected(window: Option<u64>) -> Option<String> {
    selected_within(window, Duration::from_millis(700))
}

/// The same for somebody who waits to type: a program with something selected answers sooner than one with nothing.
pub fn selected_within(window: Option<u64>, time: Duration) -> Option<String> {
    let waiting = Instant::now();
    while keys_held() && waiting.elapsed() < Duration::from_millis(1500) {
        sleep(Duration::from_millis(15));
    }
    if wayland() || window.is_none() || front_window() != window || keys_held() {
        return None;
    }
    let lent = LENT.lock().unwrap_or_else(|e| e.into_inner()).take();
    let before = had().map(|now| theirs(now, lent));
    clipboard(|c| c.clear())?;
    let asked = Instant::now();
    let mut text = None;
    if copy_keys().is_some() {
        while text.is_none() && asked.elapsed() < time {
            sleep(Duration::from_millis(20));
            text = clipboard(|c| c.get_text()).filter(|t| !t.trim().is_empty());
        }
    }
    match before {
        Some(old) => give_back(old),
        None => { let _ = clipboard(|c| c.clear()); }
    }
    text
}

pub fn one_line(text: &str) -> String {
    text.split_whitespace().collect::<Vec<_>>().join(" ")
}

/// The new text with the spaces around the old one.
pub fn in_place_of(old: &str, new: &str) -> String {
    let new = new.trim();
    let start = &old[..old.len() - old.trim_start().len()];
    let end = &old[old.trim_end().len()..];
    format!("{start}{new}{end}")
}

/// In a Windows command window a pasted line break runs the command. Shells on Mac and Linux hold a paste back themselves.
#[cfg(windows)]
pub fn terminal(window: Option<u64>) -> bool {
    let mut name = [0u16; 64];
    let n = window.map_or(0, |w| unsafe { windows_sys::Win32::UI::WindowsAndMessaging::GetClassNameW(w as usize as _, name.as_mut_ptr(), 64) });
    ["ConsoleWindowClass", "CASCADIA_HOSTING_WINDOW_CLASS"].contains(&String::from_utf16_lossy(&name[..n.max(0) as usize]).as_str())
}
#[cfg(not(windows))]
pub fn terminal(_: Option<u64>) -> bool {
    false
}

/// Presses one key while the others are held, and gives the window a moment to follow.
fn chord(hold: &[Key], press: Key) -> Option<()> {
    let mut keys = Enigo::new(&Settings::default()).ok()?;
    for k in hold {
        keys.key(*k, Press).ok()?;
    }
    let pressed = keys.key(press, Click);
    for k in hold {
        keys.key(*k, Release).ok()?;
    }
    sleep(Duration::from_millis(60));
    pressed.ok()
}

/// Selects from the cursor to the start of its line, for a user who selected nothing. It moves nothing else.
pub fn select_line() -> Option<()> {
    #[cfg(target_os = "macos")]
    return chord(&[Key::Meta, Key::Shift], Key::LeftArrow);
    #[cfg(not(target_os = "macos"))]
    chord(&[Key::Shift], Key::Home)
}

/// Everything in the field, for a user who asked to change "it" and selected nothing. It is left selected, so that the
/// new text takes its place. A long document is not: the cursor stays where it was and the text comes back as it is, too
/// long. Never the whole page: where nothing can be written there is no cursor, and these keys select nothing.
pub fn field(window: Option<u64>) -> Option<String> {
    #[cfg(target_os = "macos")]
    let (go, start, end) = (Key::Meta, Key::UpArrow, Key::DownArrow);
    #[cfg(not(target_os = "macos"))]
    let (go, start, end) = (Key::Control, Key::Home, Key::End);
    if terminal(window) || wayland() || window.is_none() || front_window() != window {
        return None; // the keys would go to another window
    }
    let part = |to: Key, back: Key| -> Option<String> {
        chord(&[go, Key::Shift], to)?;
        let text = selected(window).unwrap_or_default();
        if !text.is_empty() {
            chord(&[], back)?; // the cursor is again where it was
        }
        Some(text)
    };
    let (before, after) = (part(start, Key::RightArrow)?, part(end, Key::LeftArrow)?);
    let all = before + &after;
    if all.trim().is_empty() || all.trim().chars().count() > LONGEST {
        return Some(all).filter(|a| !a.trim().is_empty());
    }
    chord(&[go], end)?;
    chord(&[go, Key::Shift], start)?;
    selected(window)
}

/// Deletes what is selected. Ctrl+Z brings it back, as after any other key.
pub fn erase(window: Option<u64>) -> bool {
    !wayland() && window.is_some() && front_window() == window && chord(&[], Key::Backspace).is_some()
}

/// Nothing stays selected after a change that did not come.
pub fn let_go() {
    let _ = chord(&[], Key::RightArrow);
}

/// Whether the keyboard of that window writes Latin letters now. None: this system does not say.
#[cfg(windows)]
pub fn latin_keyboard(window: Option<u64>) -> Option<bool> {
    use windows_sys::Win32::UI::{Input::KeyboardAndMouse::GetKeyboardLayout, WindowsAndMessaging::GetWindowThreadProcessId};
    let language = unsafe { GetKeyboardLayout(GetWindowThreadProcessId(window? as usize as _, std::ptr::null_mut())) } as usize & 0x3ff;
    // Mongolian, Russian, Kazakh, Kyrgyz, Tatar, Ukrainian, Belarusian, Bulgarian: Cyrillic letters.
    Some(![0x50, 0x19, 0x3f, 0x40, 0x44, 0x22, 0x23, 0x02].contains(&language))
}
#[cfg(not(windows))]
pub fn latin_keyboard(_: Option<u64>) -> Option<bool> {
    None
}

/// Not Ctrl+C: with nothing selected in a terminal that would stop the running program.
fn copy_keys() -> Option<()> {
    let mut keys = Enigo::new(&Settings::default()).ok()?;
    let hold = if cfg!(target_os = "macos") { Key::Meta } else { Key::Control };
    keys.key(hold, Press).ok()?;
    #[cfg(target_os = "macos")]
    let pressed = keys.raw(8, Click); // the place of C
    #[cfg(not(target_os = "macos"))]
    let pressed = keys.key(Key::Insert, Click);
    keys.key(hold, Release).ok()?;
    pressed.ok()
}

/// Speech is private: keep it out of the clipboard history and the cloud clipboard.
#[cfg(windows)]
fn put(text: &str, _over: bool) -> bool {
    use arboard::SetExtWindows;
    clipboard(|c| c.set().exclude_from_history().exclude_from_cloud().text(text)).is_some()
}

/// Shift+Insert works in terminals too, but some programs read the "primary" selection for it. Taking that one away
/// from a program also takes away what is selected there, so not when the selection is to be replaced.
#[cfg(target_os = "linux")]
fn put(text: &str, over: bool) -> bool {
    use arboard::{LinuxClipboardKind, SetExtLinux};
    if !over {
        let _ = clipboard(|c| c.set().clipboard(LinuxClipboardKind::Primary).text(text));
    }
    clipboard(|c| c.set().exclude_from_history().text(text)).is_some()
}

/// Speech is private: clipboard managers are asked not to keep it.
#[cfg(target_os = "macos")]
fn put(text: &str, _over: bool) -> bool {
    use arboard::SetExtApple;
    clipboard(|c| c.set().exclude_from_history().text(text)).is_some()
}

/// The first time, the Mac asks the user to let Zev Voice press keys (Privacy & Security, Accessibility).
/// Until then the text waits on the clipboard.
#[cfg(target_os = "macos")]
fn paste() -> Option<()> {
    const V: u16 = 9; // the place of V on the keyboard, whatever the layout
    let mut keys = Enigo::new(&Settings::default()).ok()?;
    keys.key(Key::Meta, Press).ok()?;
    let pressed = keys.raw(V, Click);
    keys.key(Key::Meta, Release).ok()?;
    pressed.ok()
}

/// Takes the last paste back with the program's own "undo", only while the same window is still in front.
pub fn undo(window: u64) -> bool {
    if wayland() || front_window() != Some(window) || keys_held() {
        return false;
    }
    let press = || -> Option<()> {
        let mut keys = Enigo::new(&Settings::default()).ok()?;
        let hold = if cfg!(target_os = "macos") { Key::Meta } else { Key::Control };
        keys.key(hold, Press).ok()?;
        #[cfg(target_os = "macos")]
        let pressed = keys.raw(6, Click); // the place of Z
        #[cfg(windows)]
        let pressed = keys.key(Key::Z, Click);
        #[cfg(target_os = "linux")]
        let pressed = keys.key(Key::Unicode('z'), Click);
        keys.key(hold, Release).ok()?;
        pressed.ok()
    };
    press().is_some()
}

#[cfg(not(target_os = "macos"))]
fn paste() -> Option<()> {
    let mut keys = Enigo::new(&Settings::default()).ok()?;
    // V by its key code: "v" does not exist on a Cyrillic layout.
    #[cfg(windows)]
    let (hold, press) = (Key::Control, Key::V);
    #[cfg(not(windows))]
    let (hold, press) = (Key::Shift, Key::Insert);
    keys.key(hold, Press).ok()?;
    let pressed = keys.key(press, Click);
    keys.key(hold, Release).ok()?;
    pressed.ok()
}

#[cfg(windows)]
pub fn front_window() -> Option<u64> {
    let w = unsafe { windows_sys::Win32::UI::WindowsAndMessaging::GetForegroundWindow() };
    (!w.is_null()).then_some(w as usize as u64)
}

/// The window the person was in. Behind the tray's menu that is not the one in front but the next one, as with Alt+Tab.
#[cfg(windows)]
pub fn place() -> Option<u64> {
    use windows_sys::Win32::Foundation::HWND;
    use windows_sys::Win32::Graphics::Dwm::{DwmGetWindowAttribute, DWMWA_CLOAKED};
    use windows_sys::Win32::UI::WindowsAndMessaging::{GetClassNameW, GetShellWindow, GetTopWindow, GetWindow, GetWindowLongW, GetWindowTextLengthW, IsIconic, IsWindowVisible, GWL_EXSTYLE, GW_HWNDNEXT, WS_EX_NOACTIVATE, WS_EX_TOOLWINDOW};
    let taskbar = |w: HWND| {
        let mut name = [0u16; 64];
        let n = unsafe { GetClassNameW(w, name.as_mut_ptr(), 64) }.max(0) as usize;
        ["Shell_TrayWnd", "Shell_SecondaryTrayWnd", "NotifyIconOverflowWindow", "TopLevelWindowForOverflowXamlIsland"].contains(&String::from_utf16_lossy(&name[..n]).as_str())
    };
    if let Some(w) = front_window().filter(|w| unsafe { IsWindowVisible(*w as usize as HWND) } != 0 && !taskbar(*w as usize as HWND)) {
        return Some(w);
    }
    let real = |w: HWND| unsafe {
        let mut hidden = 0u32; // a Store app that is open somewhere, but not on the screen
        DwmGetWindowAttribute(w, DWMWA_CLOAKED as u32, (&mut hidden as *mut u32).cast(), 4);
        hidden == 0 && IsWindowVisible(w) != 0 && IsIconic(w) == 0 && GetWindowTextLengthW(w) > 0 && GetWindowLongW(w, GWL_EXSTYLE) as u32 & (WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE) == 0 && !taskbar(w)
    };
    let mut w = unsafe { GetTopWindow(std::ptr::null_mut()) };
    for _ in 0..1000 {
        if w.is_null() || w == unsafe { GetShellWindow() } {
            break;
        }
        if real(w) {
            return Some(w as usize as u64);
        }
        w = unsafe { GetWindow(w, GW_HWNDNEXT) };
    }
    None
}
#[cfg(not(windows))]
pub fn place() -> Option<u64> {
    front_window()
}

/// Gives the keyboard back to the window the person was in. False: it is gone or did not come, so nothing may be typed.
pub fn bring(window: u64) -> bool {
    if front_window() != Some(window) {
        raise(window);
    }
    let asked = Instant::now();
    while front_window() != Some(window) {
        if asked.elapsed() > Duration::from_millis(800) {
            return false;
        }
        sleep(Duration::from_millis(15));
    }
    // In front already, but its text field gets the keyboard a moment later.
    sleep(Duration::from_millis(60));
    true
}

#[cfg(windows)]
fn raise(window: u64) {
    unsafe { windows_sys::Win32::UI::WindowsAndMessaging::SetForegroundWindow(window as usize as _) };
}

#[cfg(target_os = "macos")]
fn raise(window: u64) {
    use objc2_app_kit::{NSApplicationActivationOptions, NSRunningApplication};
    if let Some(app) = NSRunningApplication::runningApplicationWithProcessIdentifier(window as i32) {
        #[allow(deprecated)] // before macOS 14 it does nothing without this
        app.activateWithOptions(NSApplicationActivationOptions::ActivateIgnoringOtherApps);
    }
}

/// As a click on the taskbar does. Without a window manager the keyboard is given directly.
#[cfg(target_os = "linux")]
fn raise(window: u64) {
    use x11rb::protocol::xproto::{AtomEnum, ClientMessageEvent, ConnectionExt, EventMask, InputFocus};
    x11(|c, root| {
        let name = c.intern_atom(false, b"_NET_ACTIVE_WINDOW").ok()?.reply().ok()?.atom;
        let managed = c.get_property(false, root, name, AtomEnum::WINDOW, 0, 1).ok()?.reply().ok()?.value_len > 0;
        if managed {
            let ask = ClientMessageEvent::new(32, window as u32, name, [2, 0, 0, 0, 0]);
            c.send_event(false, root, EventMask::SUBSTRUCTURE_REDIRECT | EventMask::SUBSTRUCTURE_NOTIFY, ask).ok()?;
        } else {
            c.set_input_focus(InputFocus::PARENT, window as u32, x11rb::CURRENT_TIME).ok()?;
        }
        c.get_input_focus().ok()?.reply().ok().map(|_| ()) // it has arrived
    });
}

/// The name of the program that window belongs to. Not its title.
#[cfg(windows)]
pub fn front_app(window: Option<u64>) -> Option<String> {
    use windows_sys::Win32::Foundation::CloseHandle;
    use windows_sys::Win32::System::Threading::{OpenProcess, QueryFullProcessImageNameW, PROCESS_QUERY_LIMITED_INFORMATION};
    let (mut process, mut path, mut size) = (0u32, [0u16; 520], 520u32);
    let known = unsafe {
        windows_sys::Win32::UI::WindowsAndMessaging::GetWindowThreadProcessId(window? as usize as _, &mut process);
        let handle = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, 0, process);
        if handle.is_null() {
            return None;
        }
        let known = QueryFullProcessImageNameW(handle, 0, path.as_mut_ptr(), &mut size);
        CloseHandle(handle);
        known
    };
    let path = String::from_utf16_lossy(&path[..size as usize]);
    path.rsplit('\\').next().filter(|_| known != 0).map(str::to_owned)
}

#[cfg(windows)]
fn keys_held() -> bool {
    use windows_sys::Win32::UI::Input::KeyboardAndMouse::{GetAsyncKeyState, VK_CONTROL, VK_LWIN, VK_MENU, VK_RWIN, VK_SHIFT};
    [VK_CONTROL, VK_MENU, VK_SHIFT, VK_LWIN, VK_RWIN].iter().any(|k| unsafe { GetAsyncKeyState(*k as i32) } < 0)
}

/// The program in front. A Mac does not tell which of its windows without one more permission.
#[cfg(target_os = "macos")]
pub fn front_window() -> Option<u64> {
    let app = objc2_app_kit::NSWorkspace::sharedWorkspace().frontmostApplication()?;
    u64::try_from(app.processIdentifier()).ok()
}

#[cfg(target_os = "macos")]
pub fn front_app(_: Option<u64>) -> Option<String> {
    let app = objc2_app_kit::NSWorkspace::sharedWorkspace().frontmostApplication()?;
    app.bundleIdentifier().or_else(|| app.localizedName()).map(|n| n.to_string())
}

#[cfg(target_os = "macos")]
fn keys_held() -> bool {
    #[link(name = "CoreGraphics", kind = "framework")]
    extern "C" {
        fn CGEventSourceFlagsState(state: i32) -> u64;
    }
    const SHIFT_CONTROL_OPTION_COMMAND: u64 = 0x1e_0000;
    unsafe { CGEventSourceFlagsState(0) & SHIFT_CONTROL_OPTION_COMMAND != 0 }
}

#[cfg(target_os = "linux")]
fn x11<T>(ask: impl FnOnce(&x11rb::rust_connection::RustConnection, u32) -> Option<T>) -> Option<T> {
    use x11rb::connection::Connection;
    let (conn, screen) = x11rb::connect(None).ok()?;
    let root = conn.setup().roots[screen].root;
    ask(&conn, root)
}

#[cfg(target_os = "linux")]
pub fn front_window() -> Option<u64> {
    use x11rb::protocol::xproto::{AtomEnum, ConnectionExt};
    x11(|c, root| {
        let name = c.intern_atom(false, b"_NET_ACTIVE_WINDOW").ok()?.reply().ok()?.atom;
        let reply = c.get_property(false, root, name, AtomEnum::WINDOW, 0, 1).ok()?.reply().ok()?;
        let active = reply.value32().and_then(|mut v| v.next()).filter(|w| *w != 0);
        // No window manager: ask who has the keyboard.
        active.or_else(|| Some(c.get_input_focus().ok()?.reply().ok()?.focus).filter(|w| *w > 1)).map(u64::from)
    })
}

#[cfg(target_os = "linux")]
pub fn front_app(window: Option<u64>) -> Option<String> {
    use x11rb::protocol::xproto::{AtomEnum, ConnectionExt};
    let window = window? as u32;
    x11(|c, _| {
        let class = c.get_property(false, window, AtomEnum::WM_CLASS, AtomEnum::STRING, 0, 64).ok()?.reply().ok()?.value;
        String::from_utf8_lossy(&class).split('\0').find(|n| !n.is_empty()).map(str::to_owned)
    })
}

#[cfg(target_os = "linux")]
fn keys_held() -> bool {
    use x11rb::protocol::xproto::{ConnectionExt, KeyButMask as K};
    x11(|c, root| {
        let mask = c.query_pointer(root).ok()?.reply().ok()?.mask;
        Some(u16::from(mask) & u16::from(K::SHIFT | K::CONTROL | K::MOD1 | K::MOD4) != 0)
    })
    .unwrap_or(false)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn an_edit_keeps_the_place_of_the_old_text() {
        assert_eq!(in_place_of(" нэг хоёр\n", "- Нэг\n- Хоёр"), " - Нэг\n- Хоёр\n");
        assert_eq!(in_place_of("", " Сайн уу\n"), "Сайн уу");
        assert_eq!(one_line("нэг\nхоёр "), "нэг хоёр");
        assert_eq!(in_place_of("нэг\nхоёр", "Нэг\nХоёр "), "Нэг\nХоёр");
    }

    #[test]
    fn dictating_twice_in_a_row_gives_the_users_own_copy_back() {
        let text = |t: &str| Had::Text(t.into());
        let lent = || Some(Lent { ours: "нэг ".into(), theirs: text("old"), since: Instant::now() });
        assert_eq!(theirs(text("нэг "), lent()), text("old"));
        assert_eq!(theirs(text("copied since"), lent()), text("copied since"));
        assert_eq!(theirs(text("old"), None), text("old"));
        let shot = Had::Picture(1, 1, vec![1, 2, 3, 255]);
        assert_eq!(theirs(text("нэг "), Some(Lent { ours: "нэг ".into(), theirs: shot.clone(), since: Instant::now() })), shot);
    }

    #[test]
    fn a_picture_is_made_small_enough_to_send() {
        let (w, h) = (3840usize, 2160usize);
        let rgba: Vec<u8> = (0..w * h).flat_map(|i| [(i % 251) as u8, (i / w % 253) as u8, (i % 7 * 30) as u8, 255]).collect();
        let sent = picture(w, h, &rgba).unwrap();
        let small = image::load_from_memory(&base64::engine::general_purpose::STANDARD.decode(&sent).unwrap()).unwrap();
        assert!(sent.starts_with("/9j/") && sent.len() <= 2_000_000 && (small.width(), small.height()) == (1600, 900));
        let clear = image::load_from_memory(&base64::engine::general_purpose::STANDARD.decode(picture(8, 8, &[0; 256]).unwrap()).unwrap()).unwrap();
        assert!(clear.to_rgb8().get_pixel(4, 4).0.iter().all(|c| *c > 250), "see-through is white, not black");
        assert!(picture(8, 8, &[0; 3]).is_none());
    }

    /// Needs a desktop with a text box in front: desktop/tests/windows.ps1 opens one and reads it back.
    #[test]
    #[ignore]
    fn types_into_the_window_in_front() {
        assert!(copy("old"));
        assert_eq!(selected(front_window()), None, "nothing is selected in an empty box");
        assert!(place() == front_window() && bring(front_window().unwrap()) && !bring(1), "back to this window, and never to one that is gone");
        assert_eq!(insert("өмнөх бичвэр", front_window(), false), Outcome::Pasted);
        sleep(Duration::from_millis(1500));
        // Everything in the box: Ctrl+Home, Ctrl+Shift+End.
        let mut keys = Enigo::new(&Settings::default()).unwrap();
        keys.key(Key::Control, Press).unwrap();
        keys.key(Key::Home, Click).unwrap();
        keys.key(Key::Shift, Press).unwrap();
        keys.key(Key::End, Click).unwrap();
        keys.key(Key::Shift, Release).unwrap();
        keys.key(Key::Control, Release).unwrap();
        sleep(Duration::from_millis(300));
        assert_eq!(selected(front_window()).as_deref(), Some("өмнөх бичвэр"));
        assert_eq!(clipboard(|c| c.get_text()).as_deref(), Some("old"), "the user's own copy is back at once");
        assert_eq!(insert("margaash uulzy", front_window(), true), Outcome::Pasted);
        sleep(Duration::from_millis(1500));
        // Nothing is selected now: the letters shortcut takes the line.
        assert_eq!(selected(front_window()), None);
        select_line().unwrap();
        assert_eq!(selected(front_window()).as_deref(), Some("margaash uulzy"));
        // "Make it gentler" with the cursor inside a word and nothing selected: everything in the box changes.
        assert_eq!(insert("за ойлгож байна уу", front_window(), true), Outcome::Pasted);
        sleep(Duration::from_millis(1500));
        for _ in 0..12 {
            chord(&[], Key::LeftArrow).unwrap();
        }
        assert_eq!(field(front_window()).as_deref(), Some("за ойлгож байна уу"));
        assert_eq!(insert("GitHub дээр push хийлээ, 5% өслөө", front_window(), true), Outcome::Pasted);
        sleep(BACK + Duration::from_millis(500));
        assert_eq!(clipboard(|c| c.get_text()).as_deref(), Some("old"));
        assert_eq!(insert("өөр цонх", Some(1), false), Outcome::Copied);
    }
}
