//! The version from the Microsoft Store is the same program in Microsoft's own package (store/). It finds out by itself where
//! it came from: the Store brings its updates, and Windows, not our own key in the registry, starts it with the computer.

#[cfg(windows)]
mod package {
    use std::sync::OnceLock;
    use windows::ApplicationModel::{Activation::ActivationKind, AppInstance, Package, StartupTask, StartupTaskState as State};

    /// The name in store/AppxManifest.xml.
    const TASK: &str = "ZevVoice";

    pub fn packaged() -> bool {
        static IN: OnceLock<bool> = OnceLock::new();
        *IN.get_or_init(|| Package::Current().is_ok())
    }

    /// Windows started it with the computer: its window stays closed.
    pub fn by_windows() -> bool {
        packaged() && AppInstance::GetActivatedEventArgs().and_then(|a| a.Kind()).is_ok_and(|k| k == ActivationKind::StartupTask)
    }

    fn task() -> windows::core::Result<StartupTask> {
        StartupTask::GetAsync(&TASK.into())?.get()
    }

    pub fn starts() -> bool {
        task().and_then(|t| t.State()).is_ok_and(|s| [State::Enabled, State::EnabledByPolicy].contains(&s))
    }

    /// Once the user has turned it off in Windows itself, only they can turn it on again, and only there.
    pub fn start(on: bool) -> Result<(), &'static str> {
        let done = task().and_then(|t| if on { t.RequestEnableAsync()?.get() } else { t.Disable().map(|_| State::Disabled) }).map_err(|_| "autostart")?;
        if on && done != State::Enabled { Err("autostart_windows") } else { Ok(()) }
    }
}

/// The plainest window Windows has.
#[cfg(windows)]
pub fn say(text: &str) {
    use windows_sys::Win32::UI::WindowsAndMessaging::{MessageBoxW, MB_ICONINFORMATION};
    let wide = |s: &str| s.encode_utf16().chain([0]).collect::<Vec<u16>>();
    // SAFETY: both texts end with a zero and live until the user has closed the window.
    unsafe { MessageBoxW(std::ptr::null_mut(), wide(text).as_ptr(), wide("Zev Voice").as_ptr(), MB_ICONINFORMATION) };
}

#[cfg(windows)]
pub use package::*;

#[cfg(not(windows))]
mod elsewhere {
    pub fn packaged() -> bool {
        false
    }
    pub fn by_windows() -> bool {
        false
    }
    pub fn starts() -> bool {
        false
    }
    pub fn start(_: bool) -> Result<(), &'static str> {
        Err("autostart")
    }
}

#[cfg(not(windows))]
pub use elsewhere::*;

#[cfg(all(test, windows))]
mod tests {
    use super::*;
    use windows::Security::Authorization::AppCapabilityAccess::AppCapability;

    #[test]
    fn a_program_outside_a_package_knows_it() {
        assert!(!packaged() && !by_windows());
    }

    /// Only means something inside the package: tests/store.ps1 runs it there and reads what it wrote.
    #[test]
    #[ignore]
    fn inside_the_package() {
        let mut said = format!("packaged {}\nstarts {}\n", packaged(), starts());
        said += &format!("on {:?} {}\n", start(true), starts());
        said += &format!("off {:?} {}\n", start(false), starts());
        said += &format!("microphone {:?}\n", AppCapability::Create(&"microphone".into()).and_then(|c| c.CheckAccess()));
        std::fs::write(std::env::var("ZEV_SAID").expect("ZEV_SAID"), said).expect("written");
    }
}
