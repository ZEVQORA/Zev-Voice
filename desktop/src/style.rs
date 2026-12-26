//! The user's own way of writing. Kept as a few choices, never as texts.

use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct Style {
    /// Sentences start with a small letter.
    pub small: bool,
    /// No full stop at the very end, as in a chat.
    pub open: bool,
    /// What is heard, and how this user writes it.
    pub words: Vec<(String, String)>,
}

impl Style {
    /// The user's own names and terms, one a line, as a hint for the recognizer. Long replacements are no words.
    pub fn names(&self) -> String {
        let mut all: Vec<&str> = self.words.iter().map(|(_, w)| w.trim()).filter(|w| w.chars().count() <= 60).collect();
        all.dedup();
        all.truncate(100);
        all.join("\n")
    }

    pub fn apply(&self, text: &str) -> String {
        let mut out = text.to_string();
        for (heard, write) in &self.words {
            out = replace(&out, heard, write);
        }
        if self.small {
            out = lower_starts(&out);
        }
        if self.open && out.ends_with('.') && !out.ends_with("..") {
            out.pop();
        }
        out
    }
}

/// Whole words only, whatever the capitals.
fn replace(text: &str, heard: &str, write: &str) -> String {
    let find: Vec<char> = heard.trim().chars().collect();
    if find.is_empty() {
        return text.into();
    }
    let all: Vec<char> = text.chars().collect();
    let same = |a: char, b: char| a == b || a.to_lowercase().eq(b.to_lowercase());
    let (mut out, mut i) = (String::new(), 0);
    while i < all.len() {
        let end = i + find.len();
        let edge = |k: Option<&char>| k.is_none_or(|c| !c.is_alphanumeric());
        if end <= all.len()
            && (i == 0 || edge(all.get(i - 1)))
            && edge(all.get(end))
            && all[i..end].iter().zip(&find).all(|(a, b)| same(*a, *b))
        {
            out.push_str(write.trim());
            i = end;
        } else {
            out.push(all[i]);
            i += 1;
        }
    }
    out
}

/// "Маргааш ирнэ. Чи?" -> "маргааш ирнэ. чи?" Latin words keep their capitals: GitHub, Zoom.
fn lower_starts(text: &str) -> String {
    let (mut out, mut start) = (String::new(), true);
    let all: Vec<char> = text.chars().collect();
    for (i, c) in all.iter().enumerate() {
        let next_small = all.get(i + 1).is_none_or(|n| !n.is_uppercase());
        if start && c.is_alphabetic() {
            if ('\u{400}'..='\u{4ff}').contains(c) && next_small { out.extend(c.to_lowercase()) } else { out.push(*c) }
            start = false;
        } else {
            start = start && !c.is_alphanumeric() || ".!?…".contains(*c);
            out.push(*c);
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn writes_the_way_the_user_does() {
        let words = vec![("болоогүй".into(), "блоогүй".into()), ("клауд".into(), "Claude".into()), (" ".into(), "x".into())];
        let me = Style { small: true, open: true, words };
        assert_eq!(me.apply("Маргааш 3:00 цагт ирнэ. Болоогүй. Клауд уу?"), "маргааш 3:00 цагт ирнэ. блоогүй. Claude уу?");
        assert_eq!(me.apply("GitHub дээр болоогүйгээ хий."), "GitHub дээр болоогүйгээ хий");
        assert_eq!(me.apply("АНУ 3.5 хувь..."), "АНУ 3.5 хувь...");
        assert_eq!(Style::default().apply("Сайн уу."), "Сайн уу.");
        assert_eq!((me.names().as_str(), Style::default().names().as_str()), ("блоогүй\nClaude\nx", ""));
    }
}
