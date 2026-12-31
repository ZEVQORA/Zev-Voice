//! What the program in front is for. Only its name is looked at, never the window's title or what is in it, and the name
//! is neither kept nor sent. The same list as on Android: shared/apps.tsv.

#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub enum Kind {
    #[default]
    Other,
    Chat,
    Work,
}

pub fn kind(name: &str) -> Kind {
    let name = name.trim().to_lowercase();
    let name = name.strip_suffix(".exe").unwrap_or(&name);
    include_str!("../../shared/apps.tsv")
        .lines()
        .filter_map(|l| l.split_once('\t'))
        .find(|(_, n)| n.strip_suffix('*').map_or(name == *n, |start| name.starts_with(start)))
        .map_or(Kind::Other, |(k, _)| if k == "chat" { Kind::Chat } else { Kind::Work })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_program_is_known_by_its_name() {
        for n in ["Telegram.exe", "WhatsApp.Root.exe", "com.facebook.archon.developerID", "discord", "LINE.exe"] {
            assert_eq!(kind(n), Kind::Chat, "{n}");
        }
        for n in ["OUTLOOK.EXE", "WINWORD.EXE", "thunderbird", "com.apple.mail", "libreoffice-writer"] {
            assert_eq!(kind(n), Kind::Work, "{n}");
        }
        for n in ["chrome.exe", "Code.exe", "linear.exe", "", "# Which programs"] {
            assert_eq!(kind(n), Kind::Other, "{n}");
        }
    }
}
