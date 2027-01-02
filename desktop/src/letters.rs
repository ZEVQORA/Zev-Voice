//! Mongolian in Latin letters ("bi margaash ochno") to Cyrillic and back. Offline, with the phones' own word list.
//! A port of Translit.java and Lexicon.java without the learned style: all three run shared/translit.tsv.

use crate::sounds;
use std::collections::HashMap;
use std::sync::OnceLock;

/// Cyrillic unit, then the Latin spellings people use and what each costs. The first one is the default.
const UNITS: &[(&str, &[(&str, i32)])] = &[
    ("а", &[("a", 0)]), ("аа", &[("aa", 0), ("a", 4), ("", 14)]), ("э", &[("e", 0), ("a", 14)]), ("ээ", &[("ee", 0), ("e", 4), ("", 14)]),
    ("о", &[("o", 0), ("u", 10)]), ("оо", &[("oo", 0), ("o", 4), ("u", 14)]), ("у", &[("u", 0), ("v", 8), ("o", 12)]), ("уу", &[("uu", 0), ("u", 4), ("vv", 8), ("v", 10)]),
    ("ө", &[("u", 3), ("o", 3), ("ö", 0), ("v", 8)]), ("өө", &[("uu", 3), ("oo", 3), ("öö", 0), ("u", 7), ("o", 7), ("ö", 4)]),
    ("ү", &[("u", 0), ("v", 3), ("ü", 0), ("y", 7), ("e", 14)]), ("үү", &[("uu", 0), ("u", 4), ("vv", 3), ("v", 6), ("üü", 0), ("ü", 4)]),
    ("и", &[("i", 0), ("y", 10)]), ("ий", &[("ii", 0), ("i", 3), ("y", 5), ("iy", 4), ("ee", 14)]), ("ы", &[("y", 2), ("ii", 2), ("i", 4), ("yi", 5)]), ("й", &[("i", 0), ("y", 2), ("", 6)]),
    ("ь", &[("i", 3), ("", 1), ("y", 6)]), ("ъ", &[("", 0), ("i", 4)]), ("я", &[("ya", 0), ("ia", 5), ("y", 8), ("a", 12), ("i", 10)]), ("яа", &[("yaa", 0), ("ya", 3)]),
    ("ё", &[("yo", 0), ("yu", 7), ("io", 5), ("o", 12)]), ("ёо", &[("yoo", 0), ("yo", 3)]), ("ю", &[("yu", 0), ("yo", 8), ("iu", 6), ("u", 10)]), ("юу", &[("yuu", 0), ("yu", 3), ("yo", 9)]),
    ("е", &[("ye", 2), ("yu", 3), ("yo", 4), ("e", 3), ("y", 8)]), ("еэ", &[("yee", 0), ("ye", 3)]), ("ж", &[("j", 0), ("zh", 4), ("g", 13)]), ("з", &[("z", 0), ("dz", 4), ("j", 12)]),
    ("ц", &[("ts", 0), ("c", 2), ("tz", 4), ("s", 12)]), ("ч", &[("ch", 0), ("c", 5), ("q", 7)]), ("ш", &[("sh", 0), ("s", 7), ("w", 7)]), ("щ", &[("sh", 2), ("shch", 0)]),
    ("х", &[("h", 0), ("kh", 0), ("x", 2), ("k", 9)]), ("к", &[("k", 0), ("c", 6)]), ("в", &[("v", 0), ("w", 1), ("b", 8)]), ("б", &[("b", 0), ("v", 12)]), ("ф", &[("f", 0), ("ph", 4), ("p", 8)]),
    ("г", &[("g", 0)]), ("д", &[("d", 0)]), ("л", &[("l", 0)]), ("м", &[("m", 0)]), ("н", &[("n", 0)]), ("п", &[("p", 0)]), ("р", &[("r", 0)]), ("с", &[("s", 0)]), ("т", &[("t", 0)]),
];
const VOWELS: &str = "аэиоуөүяёюеыйьъ";

fn unit(u: &str) -> Option<&'static [(&'static str, i32)]> {
    static MAP: OnceLock<HashMap<&'static str, &'static [(&'static str, i32)]>> = OnceLock::new();
    MAP.get_or_init(|| UNITS.iter().copied().collect()).get(u).copied()
}
fn cyrillic(c: char) -> bool {
    matches!(c, 'а'..='я' | 'А'..='Я') || "ёөүЁӨҮ".contains(c)
}
fn latin_word(s: &str) -> bool {
    !s.is_empty() && s.chars().all(|c| c.is_ascii_lowercase() || c == 'ö' || c == 'ü')
}
/// Long vowels stay together, so that "aa" and "a" both fit.
fn units(w: &str) -> Vec<&str> {
    let at: Vec<usize> = w.char_indices().map(|(i, _)| i).chain([w.len()]).collect();
    let (mut out, mut i) = (Vec::new(), 0);
    while i + 1 < at.len() {
        let two = at.get(i + 2).map(|e| &w[at[i]..*e]).filter(|t| unit(t).is_some());
        out.push(two.unwrap_or(&w[at[i]..at[i + 1]]));
        i += if two.is_some() { 2 } else { 1 };
    }
    out
}

/// Spelling variants of one word share a key: its consonants.
fn key_of(w: &str) -> String {
    let mut out = String::new();
    for c in w.chars().filter(|c| !VOWELS.contains(*c)) {
        out.push(match c {
            'ц' | 'ч' => 'c', 'ш' | 'щ' | 'с' => 's', 'х' => 'h', 'б' | 'в' => 'v', 'ж' | 'з' => 'j',
            'г' => 'g', 'д' => 'd', 'л' => 'l', 'м' => 'm', 'н' => 'n', 'п' => 'p', 'р' => 'r', 'т' => 't', 'ф' => 'f', 'к' => 'k',
            _ => return String::new(),
        });
    }
    out
}
fn keys_of(s: &str) -> Vec<String> {
    let (mut keys, mut rest) = (vec![String::new()], s);
    while let Some(c) = rest.chars().next() {
        let one = c.to_string();
        let (options, len): (Vec<&str>, usize) = match rest.get(..2).unwrap_or("") {
            "kh" => (vec!["h"], 2), "sh" => (vec!["s", "sh"], 2), "ch" => (vec!["c"], 2), "ts" | "tz" => (vec!["c", "ts"], 2), "zh" | "dz" => (vec!["j"], 2),
            _ => (match c {
                'a' | 'e' | 'i' | 'o' | 'u' | 'y' | 'ö' | 'ü' => vec![""], 'v' => vec!["v", ""], 'w' => vec!["v", "s"], 'b' => vec!["v"], 'c' => vec!["c", "k"],
                'q' => vec!["c"], 'z' | 'j' => vec!["j"], 'x' => vec!["h"], 'k' => vec!["k", "h"], _ => vec![one.as_str()],
            }, c.len_utf8()),
        };
        keys = keys.iter().flat_map(|k| options.iter().map(move |o| format!("{k}{o}"))).take(24).collect();
        rest = &rest[len..];
    }
    keys
}

/// The lowest cost of reading `latin` as `word`, in tenths. `limit` stops early.
fn cost(latin: &str, word: &str, limit: f64) -> f64 {
    const NO: f64 = 1e9;
    let (l, parts): (Vec<char>, _) = (latin.chars().collect(), units(word));
    let mut row = vec![NO; l.len() + 1];
    row[0] = 0.0;
    for i in 0..=parts.len() {
        let (mut next, mut best) = (vec![NO; l.len() + 1], NO);
        for j in 0..=l.len() {
            let here = row[j];
            if here >= NO {
                continue;
            }
            if j < l.len() {
                let extra = here + if j > 0 && l[j] == l[j - 1] { 8.0 } else { 22.0 };
                row[j + 1] = row[j + 1].min(extra);
            }
            best = best.min(here);
            let Some(u) = parts.get(i) else { continue };
            for (s, c) in unit(u).unwrap_or(&[]) {
                let n = s.chars().count();
                if j + n <= l.len() && s.chars().eq(l[j..j + n].iter().copied()) {
                    next[j + n] = next[j + n].min(here + *c as f64);
                }
            }
            let vowel = u.chars().next().is_some_and(|c| VOWELS.contains(c));
            next[j] = next[j].min(here + if !vowel { 24.0 } else if i == 0 { 20.0 } else { 11.0 });
            if j < l.len() {
                next[j + 1] = next[j + 1].min(here + 26.0);
            }
        }
        if best > limit {
            return NO;
        }
        if i == parts.len() {
            break;
        }
        row = next;
    }
    row[l.len()]
}

/// Words outside the list: letter by letter, with vowel harmony.
fn by_rule(s: &str) -> String {
    const MAP: &[(&str, &str)] = &[("shch", "щ"), ("kh", "х"), ("sh", "ш"), ("ch", "ч"), ("ts", "ц"), ("tz", "ц"), ("zh", "ж"), ("dz", "з"), ("ya", "я"), ("yo", "ё"), ("yu", "ю"), ("ye", "е"), ("ii", "ий"),
        ("a", "а"), ("b", "б"), ("c", "ц"), ("d", "д"), ("e", "э"), ("f", "ф"), ("g", "г"), ("h", "х"), ("i", "и"), ("j", "ж"), ("k", "к"), ("l", "л"), ("m", "м"), ("n", "н"), ("p", "п"), ("q", "ч"), ("r", "р"),
        ("s", "с"), ("t", "т"), ("v", "в"), ("w", "в"), ("x", "х"), ("y", "й"), ("z", "з"), ("ö", "ө"), ("ü", "ү")];
    let front = s.contains(['e', 'ö', 'ü']) && !s.contains('a');
    let (mut out, mut rest, mut before) = (String::new(), s, ' ');
    while let Some(c) = rest.chars().next() {
        let (to, len) = match c {
            'o' => (if front { "ө" } else { "о" }, 1),
            'u' => (if front { "ү" } else { "у" }, 1),
            'i' if "aeouöü".contains(before) => ("й", 1),
            _ => MAP.iter().find(|(a, _)| rest.starts_with(a)).map_or((&rest[..c.len_utf8()], c.len_utf8()), |(a, b)| (*b, a.len())),
        };
        out.push_str(to);
        before = rest[..len].chars().last().unwrap_or(' ');
        rest = &rest[len..];
    }
    out
}

struct Lexicon {
    mn: HashMap<&'static str, f64>,
    en: HashMap<&'static str, f64>,
    pairs: HashMap<&'static str, f64>,
    chat: HashMap<&'static str, &'static str>,
    by_key: HashMap<String, Vec<&'static str>>,
}

fn lexicon() -> &'static Lexicon {
    static WORDS: OnceLock<Lexicon> = OnceLock::new();
    WORDS.get_or_init(|| {
        let mut x = Lexicon { mn: HashMap::new(), en: HashMap::new(), pairs: HashMap::new(), chat: HashMap::new(), by_key: HashMap::new() };
        for line in include_str!("../../shared/lexicon.tsv").lines() {
            let Some(((kind, word), score)) = line.rsplit_once('\t').and_then(|(a, s)| Some((a.split_once('\t')?, s.parse().ok()?))) else { continue };
            match kind {
                "m" => {
                    x.mn.insert(word, score);
                    x.by_key.entry(key_of(word)).or_default().push(word);
                }
                "e" => { x.en.insert(word, score); }
                _ => { x.pairs.insert(word, score); }
            }
        }
        for line in include_str!("../../shared/chat.tsv").lines().filter(|l| !l.starts_with('#')) {
            if let Some((word, typed)) = line.split_once('\t') {
                x.chat.extend(typed.split(' ').map(|t| (t, word)));
            }
        }
        x
    })
}

fn cut<'a>(s: &'a str, endings: &[&str]) -> Option<&'a str> {
    endings.iter().filter_map(|e| s.strip_suffix(e)).min_by_key(|r| r.len())
}
/// "githubd", "slackaar": a name with a Mongolian ending stays a name.
fn stem(s: &str) -> &str {
    let w = cut(s, &["d", "t", "iin", "iig", "aas", "ees", "oos", "taas", "tees", "toos", "daas", "dees", "doos", "aar", "eer", "oor", "tai", "tei", "toi", "ruu", "luu", "uud"]).unwrap_or(s);
    if w.chars().count() > 4 { w } else { s }
}
/// "medku", "bolkgui", "irehgu": spoken forms of -хгүй.
fn not(s: &str) -> Option<String> {
    let all: Vec<String> = ["", "k", "h", "q", "kh"].iter().flat_map(|a| ["gui", "gu", "gv", "gvi", "guu", "gue", "guee", "gvv", "ugui"].iter().map(move |b| format!("{a}{b}"))).collect();
    let known = cut(s, &all.iter().map(String::as_str).collect::<Vec<_>>());
    let short = Some(s.trim_end_matches('u')).filter(|t| t.len() < s.len()).and_then(|t| t.strip_suffix(['k', 'q'])).filter(|t| t.len() >= 2 && t.bytes().rev().take(2).all(|b| b.is_ascii_lowercase()));
    [known, short].into_iter().flatten().min_by_key(|r| r.len()).map(|r| format!("{r}hgui")).filter(|n| n != s && s.chars().count() > 3)
}

impl Lexicon {
    fn language(&self, word: &str, previous: Option<&str>) -> f64 {
        // "шүү дээ" is as common as its rarer word.
        let mut s = word.split(' ').map(|w| self.mn.get(w).copied().unwrap_or(40.0)).fold(f64::INFINITY, f64::min);
        if let Some(p) = previous {
            if let (Some(pair), Some(before)) = (self.pairs.get(format!("{p}\t{word}").as_str()), self.mn.get(p)) {
                s = s.max(pair - before + 184.0 - 12.0);
            }
        }
        s
    }
    fn collect(&self, best: &mut Option<(f64, &'static str)>, s: &str, extra: f64, previous: Option<&str>) {
        let n = s.chars().count();
        let limit = 14.0 + 7.0 * n as f64;
        for w in keys_of(s).iter().filter_map(|k| self.by_key.get(k)).flatten() {
            if w.chars().count() > 2 * n + 3 {
                continue;
            }
            let c = cost(s, w, limit);
            if c <= limit {
                let total = self.language(w, previous) - 2.8 * (c + extra);
                if best.is_none_or(|(b, _)| total > b) {
                    *best = Some((total, w));
                }
            }
        }
    }
    /// The most likely Cyrillic word, or None when it is English or no word at all.
    fn read(&self, typed: &str, previous: Option<&str>, english_before: bool) -> Option<String> {
        let s = typed.to_lowercase().replace('\'', "");
        if !latin_word(&s) || self.chat.get(s.as_str()) == Some(&"=") || self.chat.get(stem(&s)) == Some(&"=") {
            return None;
        }
        let known = self.chat.get(s.as_str()).copied();
        let mut best = known.map(|k| (self.language(k, previous) + 25.0, k));
        self.collect(&mut best, &s, 0.0, previous);
        if let Some(no) = not(&s) {
            self.collect(&mut best, &no, 6.0, previous);
        }
        let english = self.en.get(typed.to_lowercase().as_str()).map(|e| e - 10.0 + if english_before { 26.0 } else if previous.is_some() { -26.0 } else { 0.0 });
        match (best, english) {
            (Some((m, _)), Some(e)) if e > m => None,
            (Some((_, w)), _) => Some(w.into()),
            (None, Some(e)) if e > 0.0 => None,
            (None, _) if s.chars().count() > 1 => Some(by_rule(&s)),
            _ => None,
        }
    }
}

fn case_like(typed: &str, word: &str) -> String {
    let mut t = typed.chars();
    if !t.next().is_some_and(char::is_uppercase) {
        return word.into();
    }
    if t.next().is_some() && typed == typed.to_uppercase() {
        return word.to_uppercase();
    }
    let mut w = word.chars();
    w.next().map_or(String::new(), |c| c.to_uppercase().chain(w).collect())
}
fn pieces(text: &str, word: impl Fn(char) -> bool) -> Vec<(&str, bool)> {
    let (mut out, mut from) = (Vec::new(), 0);
    let mut last = None;
    for (i, c) in text.char_indices() {
        let now = word(c);
        if last.is_some_and(|l| l != now) {
            out.push((&text[from..i], !now));
            from = i;
        }
        last = Some(now);
    }
    if let Some(l) = last {
        out.push((&text[from..], l));
    }
    out
}

/// Word by word with context. English words, numbers and signs stay as typed.
pub fn to_cyrillic(text: &str) -> String {
    let (words, mut out) = (lexicon(), String::new());
    let (mut previous, mut english): (Option<String>, bool) = (None, false);
    for (piece, word) in pieces(text, |c| c.is_alphabetic() || c == '\'') {
        if !word {
            if piece.contains(['.', '!', '?', '\n']) {
                (previous, english) = (None, false);
            }
            out.push_str(piece);
            continue;
        }
        match words.read(piece, previous.as_deref(), english) {
            Some(c) => {
                out.push_str(&case_like(piece, &c));
                previous = c.rsplit(' ').next().map(str::to_owned);
                english = false;
            }
            None => {
                out.push_str(piece);
                english = latin_word(&piece.to_lowercase().replace('\'', "")) && piece.chars().count() > 1;
                if piece.chars().any(cyrillic) {
                    previous = Some(piece.to_lowercase());
                }
            }
        }
    }
    out
}

/// Cyrillic -> the English word it is: "сервер" is written "server" in Latin letters.
fn english() -> &'static HashMap<&'static str, &'static str> {
    static WORDS: OnceLock<HashMap<&'static str, &'static str>> = OnceLock::new();
    WORDS.get_or_init(|| include_str!("../../shared/english.tsv").lines().filter(|l| !l.starts_with('#')).filter_map(|l| l.split_once('\t')).flat_map(|(e, all)| all.split(' ').map(move |c| (c, e))).collect())
}
const ENDINGS: &str = "ууд үүд нууд нүүд чууд чүүд ийн ын йн ийг ыг йг г н д т ад эд од өд ат эт от өт ас эс ос өс аас ээс оос өөс гаас гээс гоос гөөс \
    аар ээр оор өөр гаар гээр гоор гөөр тай тэй той гүй руу рүү луу лүү аа ээ оо өө гаа гээ гоо гөө хан хэн хон ч ийнх ынх";
/// Mongolian endings, at most three after each other ("ууд" + "аас" + "аа"), or a verb made of the word ("тест" + "лэх").
pub(crate) fn ends(rest: &str, most: u8) -> bool {
    let mut c = rest.chars();
    rest.is_empty()
        || most == 3 && rest.chars().count() > 2 && c.next() == Some('л') && c.next().is_some_and(|v| VOWELS.contains(v))
        || most > 0 && ENDINGS.split(' ').any(|e| rest.strip_prefix(e).is_some_and(|r| ends(r, most - 1)))
}
/// "site" + "iin" is hard to read, so people leave a space after a vowel: "site iin", but "serveriin", "sited". So is
/// "waitlistd": a "d" or "t" after two consonants stands apart.
fn join(word: &str, ending: &str) -> String {
    let vowel = |c: char| "aeiouy".contains(c);
    let mut back = word.chars().rev().map(|c| c.to_ascii_lowercase());
    let (z, y) = (back.next().unwrap_or('a'), back.next().unwrap_or('a'));
    let apart = ending.chars().next().is_some_and(|a| if vowel(z) { vowel(a) } else { matches!(a, 'd' | 't') && (matches!(z, 'd' | 't') || !vowel(y)) });
    format!("{word}{}{ending}", if apart { " " } else { "" })
}
/// An ending behind an English word. The vowel before a "d" is only there to say it: "листэд" is "list d".
fn behind(word: &str, ending: &str) -> String {
    let said = matches!(ending, "ад" | "эд" | "од" | "өд" | "ат" | "эт" | "от" | "өт");
    join(word, &spelled(if said { &ending[2..] } else { ending }))
}
/// Not at the beginning of a sentence.
fn inside(before: &str) -> bool {
    before.trim_end_matches([' ', '"', '\'', '«', '(']).chars().last().is_some_and(|c| !".!?\n".contains(c))
}
/// Letter by letter, as most people spell it: counted in public Mongolian text in Latin letters, docs/latin.md.
fn spelled(word: &str) -> String {
    let all = units(word);
    all.iter().enumerate().map(|(i, u)| match *u {
        "ь" if all.get(i + 1).is_some_and(|n| n.starts_with(['я', 'ё', 'ю'])) => "", // "тавья" is "tavya"
        "е" if i > 0 && all[i - 1] == "ээ" => "ye", // "нээе" is "neeye"
        "ө" => "o", "өө" => "oo", "ы" => "ii", "е" => "e", "еэ" => "ee", "яа" => "ya", "юу" => "yu", "щ" => "sh", "ь" => "i",
        _ => unit(u).map_or(*u, |s| s[0].0),
    }).collect()
}
fn latin_of(lower: &str, name: bool) -> String {
    let cuts = lower.char_indices().map(|(i, _)| i).skip(2).chain([lower.len()]).collect::<Vec<_>>();
    if let Some(known) = cuts.into_iter().rev().find_map(|i| english().get(&lower[..i]).filter(|_| ends(&lower[i..], 3)).map(|e| behind(e, &lower[i..]))) {
        return known;
    }
    sounds::one(lower, name).map_or_else(|| spelled(lower), |(word, ending)| behind(word, ending))
}

pub fn to_latin(text: &str) -> String {
    let (mut out, mut at) = (String::new(), 0);
    let all: Vec<(&str, bool)> = pieces(text, cyrillic);
    let mut i = 0;
    while let Some(&(piece, word)) = all.get(i) {
        let before = &text[..at];
        at += piece.len();
        i += 1;
        if !word {
            out.push_str(piece);
            continue;
        }
        let lower = piece.to_lowercase();
        // "sprint-ийн" is "sprintiin", "API-ийн" keeps its line.
        if out.strip_suffix('-').is_some_and(|o| o.ends_with(|c: char| c.is_ascii_lowercase())) && ends(&lower, 3) {
            out.pop();
            out = behind(&out, &lower);
            continue;
        }
        let mut made = None;
        if let (Some((" ", _)), Some(&(next, true))) = (all.get(i), all.get(i + 1)) { // "вэйт лист" is "waitlist"
            let next_low = next.to_lowercase();
            if let Some((both, ending)) = sounds::two(&lower, &next_low) {
                made = Some(behind(both, ending));
                at += 1 + next.len();
                i += 2;
            }
        }
        let made = made.unwrap_or_else(|| latin_of(&lower, piece.starts_with(char::is_uppercase) && inside(before)));
        let own = made != made.to_lowercase() && piece != piece.to_uppercase(); // iPhone
        out.push_str(&if own { made } else { case_like(piece, &made) });
    }
    out
}

/// Mongolian typed in Latin letters, in Cyrillic: the server changes that without spoiling words. None: it is English, or
/// Cyrillic already. At least half of the words have to be Mongolian ones.
pub fn mongolian(text: &str) -> Option<String> {
    let new = to_cyrillic(text);
    let words = |t: &str, yes: fn(char) -> bool| t.split(|c: char| !c.is_alphabetic()).filter(|w| w.chars().count() > 1 && w.chars().any(yes)).count();
    let (latin, was, now) = (words(text, |c| c.is_ascii_alphabetic()), words(text, cyrillic), words(&new, cyrillic));
    (was == 0 && now > 0 && now * 2 >= latin).then_some(new)
}

/// Which way to translate: what is in Cyrillic into English, everything else into Mongolian.
pub fn other(text: &str) -> &'static str {
    if text.chars().any(|c| ('\u{400}'..='\u{52f}').contains(&c)) { "translate" } else { "mongolian" }
}

/// Whichever it is not yet, and whether it is Cyrillic now. English words among Cyrillic ones do not count as Latin.
pub fn turned(text: &str) -> Option<(String, bool)> {
    let (cyr, all) = text.chars().filter(|c| c.is_alphabetic()).fold((0, 0), |(c, n), x| (c + cyrillic(x) as usize, n + 1));
    if all == 0 {
        return None;
    }
    let read = Some(text).filter(|_| cyr * 2 < all).map(to_cyrillic).filter(|new| new != text);
    match read {
        Some(new) => Some((new, true)),
        None => Some((to_latin(text), false)).filter(|(new, _)| new != text),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_same_cases_as_on_the_phones() {
        for line in include_str!("../../shared/translit.tsv").lines().filter(|l| !l.starts_with('#')) {
            let p: Vec<&str> = line.split('\t').collect();
            assert_eq!(if p[0] == "read" { to_cyrillic(p[1]) } else { to_latin(p[1]) }, p[2], "{line}");
        }
    }

    #[test]
    fn english_is_known_by_its_sound() {
        for line in include_str!("../../shared/heard.tsv").lines().filter(|l| !l.starts_with('#')) {
            let (heard, latin) = line.split_once('\t').unwrap();
            assert_eq!(to_latin(heard), latin);
        }
    }

    #[test]
    fn english_is_not_taken_for_mongolian() {
        for (text, new) in [("Za okay, minii yariag oilgoj baina uu?", "За okay, миний яриаг ойлгож байна уу?"), ("margaash uulzy", "маргааш уулзъя"), ("GitHub deer push hiisen", "GitHub дээр push хийсэн")] {
            assert_eq!(mongolian(text).as_deref(), Some(new));
        }
        for text in ["Let's deploy it now and continue tomorrow.", "Can you send me the file before the meeting?", "I will be late, sorry about that.", "Маргааш GitHub дээр push хийнэ", "10:30", "OK"] {
            assert_eq!(mongolian(text), None, "{text}");
        }
    }

    #[test]
    fn one_key_turns_it_either_way() {
        assert_eq!(turned("sain bnuu, margaash 10 tsagt"), Some(("сайн байна уу, маргааш 10 цагт".into(), true)));
        assert_eq!(turned("GitHub руу push хийсэн"), Some(("GitHub ruu push hiisen".into(), false)));
        assert_eq!((turned("123 !"), turned("deploy")), (None, None));
    }
}
