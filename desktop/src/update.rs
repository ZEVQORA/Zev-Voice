//! Keeps the app new. Every hour, and when its window is opened, it asks our site for a newer version, downloads it and checks its signature.
//! On Windows it then puts it in by itself while nobody uses the app. A Mac and Linux may ask the user for a password
//! or a permission, so there it waits for the button.
//!
//! The site cannot pass off anything else as an update: the file and its version number are signed with a key that is
//! neither in the repository nor on a server (docs/desktop-updates.md).

use crate::{lock, save, App, Phase};
use serde_json::{json, Value};
use std::time::{Duration, Instant};
use tauri::{AppHandle, Emitter, Manager};
use tauri_plugin_updater::{Update, UpdaterExt};

/// The test build does it everywhere, see tests/update.sh.
const BY_ITSELF: bool = cfg!(windows) || option_env!("ZEV_UPDATE_QUIET").is_some();
const EVERY: Duration = Duration::from_secs(60 * 60);

/// How many seconds nobody may have used the app before it is replaced. Only the test build sets another number.
fn quiet() -> u64 {
    option_env!("ZEV_UPDATE_QUIET").and_then(|s| s.parse().ok()).unwrap_or(300)
}

#[derive(Default)]
pub struct Updates {
    ready: Option<(Update, Vec<u8>)>,
    busy: bool,
    failed: bool,
    looked: bool,
    /// The user has just opened the window: a good moment to look again.
    soon: bool,
}

/// What the settings window shows.
pub fn view(app: &AppHandle) -> Value {
    let s = app.state::<App>();
    let auto = lock(&s.config).updates;
    let u = lock(&s.updates);
    let state = if u.busy { "busy" } else if u.failed { "failed" } else if u.ready.is_some() { "ready" } else if u.looked { "newest" } else { "" };
    json!({ "state": state, "version": u.ready.as_ref().map(|(n, _)| &n.version), "can": BY_ITSELF, "auto": auto })
}

/// Looks for a newer version and downloads it.
pub fn look(app: &AppHandle) {
    let s = app.state::<App>();
    let have = {
        let mut u = lock(&s.updates);
        if u.busy {
            return;
        }
        (u.busy, u.failed) = (true, false);
        u.ready.as_ref().map(|(n, _)| n.version.clone())
    };
    let _ = app.emit("update", ());
    let found = tauri::async_runtime::block_on(async {
        let Some(mut new) = app.updater_builder().timeout(Duration::from_secs(20)).build()?.check().await? else { return Ok(None) };
        if have.as_ref() == Some(&new.version) {
            return Ok(None);
        }
        new.timeout = Some(Duration::from_secs(15 * 60));
        let file = new.download(|_, _| {}, || {}).await?;
        Ok::<_, tauri_plugin_updater::Error>(Some((new, file)))
    });
    {
        let mut u = lock(&s.updates);
        u.busy = false;
        match found {
            Ok(new) => {
                u.looked = true;
                if new.is_some() {
                    u.ready = new;
                }
            }
            Err(_) => u.failed = true,
        }
    }
    let _ = app.emit("update", ());
}

/// The window was opened. The next round of `watch` looks for a newer version.
pub fn seen(app: &AppHandle) {
    lock(&app.state::<App>().updates).soon = true;
}

/// Puts the downloaded version in and starts it. `show`: with its window open, `asked`: the user pressed the button. Returns only when it did not work.
pub fn install(app: &AppHandle, show: bool, asked: bool) {
    let s = app.state::<App>();
    let (new, file) = {
        let mut u = lock(&s.updates);
        let Some(ready) = u.ready.take() else { return };
        (u.busy, u.failed) = (true, false);
        ready
    };
    let _ = app.emit("update", ());
    {
        let mut c = lock(&s.config);
        (c.updated, c.unasked) = (Some((app.package_info().version.to_string(), show)), !asked);
    }
    save(app);
    // On Windows the installer takes over here and this program ends.
    if new.install(&file).is_ok() {
        app.restart();
    }
    {
        let mut c = lock(&s.config);
        (c.updated, c.unasked) = (None, false);
    }
    save(app);
    {
        let mut u = lock(&s.updates);
        (u.busy, u.failed, u.ready) = (false, true, Some((new, file)));
    }
    let _ = app.emit("update", ());
}

/// After an update: whether to open the window. None when this is an ordinary start.
pub fn after(updated: Option<(String, bool)>, now: &str) -> Option<bool> {
    updated.filter(|(old, _)| old != now).map(|(_, show)| show)
}

/// Runs for as long as the app does.
pub fn watch(app: &AppHandle) {
    let app = app.clone();
    std::thread::spawn(move || {
        let step = Duration::from_secs(quiet().min(30));
        std::thread::sleep(step);
        let (mut next, mut looked) = (Instant::now(), None::<Instant>);
        let mut last = (0, Instant::now());
        loop {
            let soon = std::mem::take(&mut lock(&app.state::<App>().updates).soon) && looked.is_none_or(|t| t.elapsed().as_secs() >= 2 * quiet());
            if soon || Instant::now() >= next {
                look(&app);
                looked = Some(Instant::now());
                // Often there is no network yet when the computer has just started: then again in ten minutes.
                let failed = lock(&app.state::<App>().updates).failed;
                next = Instant::now() + if failed { Duration::from_secs(2 * quiet()) } else { EVERY };
            }
            std::thread::sleep(step);
            let s = app.state::<App>();
            let open = app.get_webview_window("main").is_some_and(|w| w.is_visible().unwrap_or(true) && !w.is_minimized().unwrap_or(false));
            // A window that is only left open behind other programs is not being used.
            let used = open && app.get_webview_window("main").is_some_and(|w| w.is_focused().unwrap_or(true));
            let auto = BY_ITSELF && lock(&s.config).updates;
            // Held while installing, so that nobody starts to speak into a program that is about to close.
            let phase = lock(&s.phase);
            if used || lock(&s.file).open() || !matches!(phase.1, Phase::Idle) || phase.0 != last.0 {
                last = (phase.0, Instant::now());
            } else if auto && last.1.elapsed().as_secs() >= quiet() && !lock(&s.updates).failed {
                install(&app, open, false);
            }
        }
    });
}

#[cfg(test)]
mod tests {
    use super::after;

    #[test]
    fn only_a_new_version_counts_as_updated() {
        assert_eq!(after(None, "0.4.0"), None);
        assert_eq!(after(Some(("0.4.0".into(), false)), "0.4.0"), None, "the installer failed: a start by hand must open the window");
        assert_eq!(after(Some(("0.4.0".into(), false)), "0.4.1"), Some(false));
        assert_eq!(after(Some(("0.4.0".into(), true)), "0.4.1"), Some(true));
    }
}
