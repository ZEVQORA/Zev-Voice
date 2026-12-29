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
    /// How a reply in this user's name is written: the usual number of words, their own short forms and emoji.
    pub length: u32,
    pub forms: Vec<String>,
    pub emoji: Vec<String>,
    /// Which of the four beginnings was chosen, 0 none. It stays on this computer.
    pub age: u8,
    /// Who the user is and how they write, as they told Zev on «Миний тухай». It goes along only when Zev writes.
    pub about: String,
}

/// Short forms of chats that no dictionary has. Only these, emoji and the number of words are looked at.
const FORMS: &str = include_str!("../../shared/forms.txt");
/// The same beginnings as in Style.java and Style.swift.
const BEGIN: [(bool, bool, u32, &str, &str); 4] =
    [(true, true, 6, "бна шд гж", "😂 😭 🔥 ❤️"), (true, true, 8, "бна гж", "😂 ❤️ 👍"), (false, true, 10, "", "🙂 👍"), (false, false, 14, "", "🙏 👍 😊")];

fn list(s: &str) -> Vec<String> {
    s.split_whitespace().map(String::from).collect()
}

/// What was there at least twice, the most frequent first.
fn often(all: Vec<String>, most: usize) -> Vec<String> {
    let mut count: std::collections::BTreeMap<String, usize> = Default::default();
    for one in all {
        *count.entry(one).or_default() += 1;
    }
    let mut out: Vec<(String, usize)> = count.into_iter().filter(|(_, n)| *n >= 2).collect();
    out.sort_by_key(|(_, n)| std::cmp::Reverse(*n)); // keeps the order of the letters among equals
    out.into_iter().take(most).map(|(s, _)| s).collect()
}

impl Style {
    /// The user's own names and terms, one a line, as a hint for the recognizer. Long replacements are no words.
    pub fn names(&self) -> String {
        let mut all: Vec<&str> = self.words.iter().map(|(_, w)| w.trim()).filter(|w| w.chars().count() <= 60).collect();
        all.dedup();
        all.truncate(100);
        all.join("\n")
    }

    /// Begins with one of the four ages; 0 forgets it all.
    pub fn begin(&mut self, age: u8) {
        let (small, open, length, forms, emoji) = if age == 0 { Default::default() } else { BEGIN[usize::from(age.min(4)) - 1] };
        (self.small, self.open, self.length, self.forms, self.emoji, self.age) = (small, open, length, list(forms), list(emoji), age.min(4));
    }

    /// Looks at the user's own messages, one a line, and keeps only counts of them. False when there are too few.
    pub fn learn(&mut self, text: &str) -> bool {
        let lines: Vec<&str> = text.lines().map(str::trim).filter(|l| l.chars().count() >= 4 && l.starts_with(char::is_alphabetic)).collect();
        if lines.len() < 3 {
            return false;
        }
        let most = |test: &dyn Fn(&str) -> bool| lines.iter().filter(|l| test(l)).count() * 10 >= lines.len() * 7;
        self.small = most(&|l| l.starts_with(char::is_lowercase));
        self.open = most(&|l| !l.ends_with(['.', '!', '?', '…']));
        let mut lengths: Vec<usize> = lines.iter().map(|l| l.split_whitespace().filter(|w| w.contains(char::is_alphanumeric)).count().min(40)).collect();
        lengths.sort_unstable();
        self.length = lengths[(lengths.len() - 1) / 2].max(1) as u32;
        let known: std::collections::HashSet<&str> = FORMS.split_whitespace().collect();
        let small = text.to_lowercase();
        self.forms = often(small.split(|c: char| !c.is_alphabetic()).filter(|w| known.contains(w)).map(String::from).collect(), 8);
        self.emoji = often(text.chars().filter_map(|c| match u32::from(c) {
            0x1F3FB..=0x1F3FF => None,
            0x1F300..=0x1FAFF => Some(c.to_string()),
            0x2600..=0x27BF | 0x2B50 => Some(format!("{c}\u{fe0f}")),
            _ => None,
        }).collect(), 4);
        self.age = 0;
        true
    }

    /// For a reply in this user's name: these few choices, never a message. None: nothing is known.
    pub fn manner(&self) -> Option<serde_json::Value> {
        let known = self.small || self.open || self.length > 0;
        let mut out = serde_json::json!({"small": self.small, "open": self.open, "forms": self.forms, "emoji": self.emoji});
        if self.length > 0 {
            out["length"] = self.length.into();
        }
        known.then_some(out)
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

    #[test]
    fn learns_how_a_person_writes() {
        for line in include_str!("../../shared/manner.tsv").lines().filter(|l| !l.starts_with('#')) {
            let p: Vec<&str> = line.split('\t').collect();
            let mut me = Style::default();
            assert!(me.manner().is_none() && me.learn(&p[0].replace(" | ", "\n")));
            let words = |s: &str| s.split(' ').filter(|w| !w.is_empty()).map(String::from).collect::<Vec<_>>();
            assert_eq!((me.small, me.open, me.length, &me.forms, &me.emoji), (p[1] == "1", p[2] == "1", p[3].parse().unwrap(), &words(p[4]), &words(p[5])), "{line}");
        }
        let mut me = Style::default();
        assert!(!me.learn("за\nок"));
        me.begin(1);
        assert_eq!(me.manner().unwrap()["forms"][0], "бна");
        me.begin(0);
        assert!(me.manner().is_none());
    }
}
