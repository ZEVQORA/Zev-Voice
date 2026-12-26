//! The user's own way of writing. Kept as a few choices, never as texts.

use crate::apps::Kind;
use crate::{letters, snippets};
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
    /// What is said for short, and the text that goes in. Never sent anywhere.
    pub snippets: Vec<(String, String)>,
    /// Without a full stop in chats, tidied and complete in mail and documents.
    pub fit: bool,
}

impl Style {
    /// The user's own names and terms, one a line, as a hint for the recognizer. Long replacements are no words.
    pub fn names(&self) -> String {
        let mut all: Vec<&str> = self.words.iter().map(|(_, w)| w.trim()).filter(|w| w.chars().count() <= 60).collect();
        all.dedup();
        all.truncate(100);
        all.join("\n")
    }

    /// `latin`: Mongolian comes out in Latin letters.
    pub fn apply(&self, text: &str, place: Kind, latin: bool) -> String {
        let place = if self.fit { place } else { Kind::Other };
        let mut out = snippets::mark(text, &self.snippets);
        for (heard, write) in &self.words {
            out = replace(&out, heard, write);
        }
        if self.small && place != Kind::Work {
            out = lower_starts(&out);
        }
        if (self.open && place != Kind::Work || place == Kind::Chat) && out.ends_with('.') && !out.ends_with("..") {
            out.pop();
        }
        if latin {
            out = letters::to_latin(&out);
        }
        snippets::fill(&out, &self.snippets)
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
        let me = Style { small: true, open: true, words, ..Style::default() };
        let apply = |s: &Style, t: &str| s.apply(t, Kind::Work, false);
        assert_eq!(apply(&me, "Маргааш 3:00 цагт ирнэ. Болоогүй. Клауд уу?"), "маргааш 3:00 цагт ирнэ. блоогүй. Claude уу?");
        assert_eq!(apply(&me, "GitHub дээр болоогүйгээ хий."), "GitHub дээр болоогүйгээ хий");
        assert_eq!(apply(&me, "АНУ 3.5 хувь..."), "АНУ 3.5 хувь...");
        assert_eq!(apply(&Style::default(), "Сайн уу."), "Сайн уу.");
        let fit = Style { fit: true, small: true, snippets: vec![("данс".into(), "Данс: 500.".into())], ..Style::default() };
        assert_eq!(fit.apply("Маргааш ирнэ.", Kind::Chat, false), "маргааш ирнэ");
        assert_eq!(fit.apply("Маргааш ирнэ.", Kind::Work, false), "Маргааш ирнэ.");
        assert_eq!(fit.apply("Маргааш ирнэ.", Kind::Other, false), "маргааш ирнэ.");
        assert_eq!(fit.apply("Данс.", Kind::Chat, true), "Данс: 500.");
        assert_eq!(fit.apply("Миний данс энэ.", Kind::Chat, true), "minii Данс: 500. ene");
        assert_eq!((me.names().as_str(), Style::default().names().as_str()), ("блоогүй\nClaude\nx", ""));
    }
}
