use std::{fs, path::Path};

/// The font, sounds and pictures live in one place in the repository. `ui/gen` holds copies for this app only.
fn main() {
    let out = Path::new("ui/gen");
    fs::create_dir_all(out).expect("ui/gen");
    let art = "../android/app/src/main/res/drawable-nodpi";
    for from in [
        "../shared/fonts/Onest-Regular.ttf".into(),
        "../shared/fonts/Onest-Medium.ttf".into(),
        "../shared/fonts/Onest-Bold.ttf".into(),
        "../shared/sfx/voice_start.wav".into(),
        "../shared/sfx/voice_stop.wav".into(),
        "../shared/sfx/voice_ready.wav".into(),
        "../site/app/icon.svg".into(),
        format!("{art}/sky_day.webp"),
        format!("{art}/temuge_wink.webp"),
        format!("{art}/temuge_listen.webp"),
        format!("{art}/temuge_think.webp"),
        format!("{art}/temuge_happy.webp"),
    ] {
        println!("cargo:rerun-if-changed={from}");
        let (from, bytes) = (Path::new(&from), fs::read(&from).unwrap_or_else(|e| panic!("{from}: {e}")));
        let to = out.join(from.file_name().unwrap());
        if fs::read(&to).ok().as_ref() != Some(&bytes) {
            fs::write(to, bytes).expect("copy");
        }
    }
    println!("cargo:rerun-if-env-changed=ZEV_FIREBASE_KEY");
    tauri_build::build()
}
