//! An English word written in Mongolian letters is known by how it sounds: "вэйт лист" is "waitlist", "роудмап" is "roadmap".
//! No list of spellings could hold them all, so the letters become sounds and are compared with the sounds of 12,000 words
//! (shared/sounds.tsv, tools/english/sounds.py). A Mongolian word, with or without an ending, is never changed.
//! A port of Sounds.java: both run shared/heard.tsv, and so do the iPhone and the server.

use crate::letters::ends;
use std::collections::HashMap;
use std::sync::OnceLock;

const MOST: usize = 17; // hundredths: 0 is the same sound, 100 nothing alike
const PAIR: usize = 14;
const LISTED: usize = 105;
const NEAR: &str = " bp dt gk sz bv fp xs cj xj cx jz gh kh mn zx vu tc ts pb td kg zs vb pf sx jc jx xc zj hg hk nm xz uv ct st ";

struct Word {
    text: &'static str,
    sound: &'static str,
    common: usize,
}
struct Lists {
    bones: HashMap<String, Vec<Word>>,
    mongolian: HashMap<&'static str, usize>,
    sorted: Vec<&'static str>,
}

fn lists() -> &'static Lists {
    static ALL: OnceLock<Lists> = OnceLock::new();
    ALL.get_or_init(|| {
        let mut bones: HashMap<String, Vec<Word>> = HashMap::new();
        for line in include_str!("../../shared/sounds.tsv").lines() {
            let mut p = line.split('\t');
            let (Some(text), Some(common), Some(said)) = (p.next(), p.next().and_then(|n| n.parse().ok()), p.next()) else { continue };
            for sound in said.split(' ') {
                bones.entry(bone(sound)).or_default().push(Word { text, sound, common });
            }
        }
        let mongolian: HashMap<&str, usize> = include_str!("../../shared/lexicon.tsv").lines().filter_map(|l| l.strip_prefix("m\t")?.split_once('\t')).filter_map(|(w, n)| Some((w, n.parse().ok()?))).collect();
        let mut sorted: Vec<&str> = mongolian.keys().copied().collect();
        sorted.sort_unstable();
        Lists { bones, mongolian, sorted }
    })
}

fn once(out: &mut String, c: char) {
    if !out.ends_with(c) {
        out.push(c);
    }
}
fn sound(word: &str) -> String {
    let mut out = String::new();
    for c in word.chars() {
        if let Some(l) = "абвгдежзийклмнопрстуфхцчшщыэюяёөү".chars().position(|m| m == c).and_then(|i| "abvgdejziiklmnoprstufhscxxieuaooou".chars().nth(i)) {
            once(&mut out, l);
        }
    }
    out
}
/// Only the consonants, and those that are easily mixed up as one.
fn bone(sound: &str) -> String {
    let mut out = String::new();
    for c in sound.chars().filter(|c| !"aeiouh".contains(*c)) {
        once(&mut out, "dgzvpjx".find(c).map_or(c, |i| char::from(b"tksbbcc"[i])));
    }
    out
}
fn vowel(c: char) -> bool {
    "aeiou".contains(c)
}
fn gap(c: char) -> usize {
    if vowel(c) { 35 } else if "hrn".contains(c) { 50 } else { 80 }
}
fn apart(a: &str, b: &str) -> usize {
    let mut row = vec![0];
    for y in b.chars() {
        row.push(row[row.len() - 1] + gap(y));
    }
    for x in a.chars() {
        let mut next = vec![row[0] + gap(x)];
        for (j, y) in b.chars().enumerate() {
            let near = || NEAR.as_bytes().windows(4).any(|w| w == [b' ', x as u8, y as u8, b' ']);
            let change = if x == y { 0 } else if vowel(x) && vowel(y) { 30 } else if near() { 45 } else { 100 };
            next.push((row[j] + change).min(row[j + 1] + gap(x)).min(next[j] + gap(y)));
        }
        row = next;
    }
    row[row.len() - 1] * 2 / (a.len() + b.len())
}
/// Letters and groups of letters that hardly stand in a word of our own.
fn foreign(w: &str) -> bool {
    let c: Vec<char> = w.chars().collect();
    let hard = |c: char| "бвгджзклмнпрстфхцчш".contains(c);
    let first = |c: char| hard(c) || matches!(c, 'й' | 'щ');
    w.contains(['к', 'ф', 'п', 'щ']) || w.starts_with(['в', 'р']) || c.len() > 1 && first(c[0]) && first(c[1])
        || w.find("эй").is_some_and(|i| i + 4 < w.len()) || ["оу", "ау", "айл", "шн", "инг"].iter().any(|g| w.contains(g))
        || c.len() > 1 && hard(c[c.len() - 2]) && "вйлмнр".contains(c[c.len() - 1])
}
fn nearest(sound: &str, mut most: usize, name: bool) -> Option<(&'static str, usize)> {
    let b = bone(sound);
    if sound.len() < 3 || b.len() < 2 {
        return None;
    }
    let mut best = None;
    for w in lists().bones.get(&b)?.iter().filter(|w| !name || w.common == LISTED) {
        let d = apart(sound, w.sound) + (140 - w.common) / 8;
        if d < most {
            (most, best) = (d, Some(w.text));
        }
    }
    best.map(|w| (w, most))
}
/// Where the word may be cut, the whole word first: (letters before it, its place).
fn cuts(w: &str, least: usize) -> Vec<(usize, usize)> {
    let mut all: Vec<(usize, usize)> = w.char_indices().map(|(at, _)| at).chain([w.len()]).enumerate().filter(|(n, _)| *n >= least).collect();
    all.reverse();
    all
}
/// A Mongolian word, with or without an ending.
fn own(w: &str) -> bool {
    let all = lists();
    let size = w.chars().count();
    cuts(w, 2).into_iter().any(|(n, at)| all.mongolian.get(&w[..at]).is_some_and(|often| n == size || (n > 3 || *often > 70) && ends(&w[at..], 2)))
        || size > 4 && !foreign(w) && {
            let start = &w[..w.char_indices().nth(4).map_or(w.len(), |(i, _)| i)];
            all.sorted.get(all.sorted.partition_point(|m| *m < start)).is_some_and(|m| m.starts_with(start))
        }
}

/// The English word and the Mongolian ending behind it. `name`: a capital inside the sentence, so only a word that was listed by hand.
pub fn one(w: &str, name: bool) -> Option<(&'static str, &str)> {
    if own(w) {
        return None;
    }
    let (mut least, mut found) = (99, None);
    for (n, at) in cuts(w, 3) {
        let (stem, end) = w.split_at(at);
        let more = if end.is_empty() { 0 } else { 2 };
        if more > 0 && (n < 4 || !ends(end, 3) || own(stem)) {
            continue;
        }
        let most = MOST - if foreign(stem) { 0 } else { 9 } - if n < 5 { 3 } else { 0 } - more;
        if let Some((word, d)) = nearest(&sound(stem), most, name).filter(|(_, d)| d + more < least) {
            (least, found) = (d + more, Some((word, end)));
        }
    }
    found
}
/// Two words that are one in English.
pub fn two<'a>(a: &str, b: &'a str) -> Option<(&'static str, &'a str)> {
    if a.chars().count() < 3 || own(a) && own(b) {
        return None;
    }
    let (mut least, mut found) = (99, None);
    for (_, at) in cuts(b, 3) {
        let (stem, end) = b.split_at(at);
        let more = if end.is_empty() { 0 } else { 2 };
        if more > 0 && !ends(end, 3) {
            continue;
        }
        if let Some((word, d)) = nearest(&sound(&format!("{a}{stem}")), PAIR - more, false).filter(|(w, d)| w.len() > 6 && d + more < least) {
            (least, found) = (d + more, Some((word, end)));
        }
    }
    found
}
