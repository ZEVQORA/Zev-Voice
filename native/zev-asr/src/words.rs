//! English words inside Mongolian speech, written in English again: app/loanwords.py, the same rules on the device.
//! tests/text.tsv holds what the server answers; both must agree.
use regex::Regex;
use std::collections::HashMap;
use std::sync::OnceLock;

const VOCABULARY: &str = include_str!("../../../app/vocabulary.txt");
const ENGLISH: &str = include_str!("../../../app/english.tsv");
const CASE: &str = "(?:[гн]?(?:ийг|ыг|ийн|ын|аас|ээс|оос|өөс|аар|ээр|оор|өөр|аа|ээ|оо|өө)|г|ны|ний|н|[аэоө]?[дт]|т[аоэ]й|руу|рүү|луу|лүү|[дт](?:аа|ээ|оо|өө))";
const TAIL: &str = r"(?:д|р[аэоө]й|ж|х(?:гүй)?|с[аэоө]н(?:гүй)?|чих\w*|н[аэоө]?|д[аэоө]г(?:гүй)?|в[аэоө]л|в|м[аэоө]{2}р|л[аэоө]{2}|[яеё])";

pub(crate) struct Lists {
    spellings: Vec<(Vec<char>, &'static str)>, // the longest first
    exact: HashMap<&'static str, &'static str>,
    wide: HashMap<&'static str, &'static str>,
    ending: Regex,
    tail: Regex, // an ending or a verb, perhaps after a hyphen
    short: Regex,
}
fn lists() -> &'static Lists {
    static L: OnceLock<Lists> = OnceLock::new();
    L.get_or_init(|| {
        let mut spellings: Vec<(Vec<char>, &str)> = vec![];
        for line in VOCABULARY.lines().filter(|l| !l.trim().is_empty() && !l.starts_with('#')) {
            let (word, heard) = line.split_once('=').unwrap_or((line, ""));
            for s in heard.split(',').map(str::trim).filter(|s| !s.is_empty()) {
                let key: Vec<char> = s.to_lowercase().chars().collect();
                spellings.retain(|(k, _)| *k != key);
                spellings.push((key, word.trim()));
            }
        }
        spellings.sort_by_key(|(k, _)| std::cmp::Reverse(k.len()));
        let (mut exact, mut wide) = (HashMap::new(), HashMap::new());
        for line in ENGLISH.lines() {
            if let Some((sound, word)) = line.split_once('\t') {
                if let Some(s) = sound.strip_prefix('=') { exact.insert(s, word); } else { let mut c = sound.chars(); c.next(); wide.insert(c.as_str(), word); }
            }
        }
        let ending = format!("(?:{CASE}|н?(?:ууд|үүд){CASE}?)");
        let verb = format!("л(?:[аэоө]{{1,2}}{TAIL}?|{TAIL})");
        Lists { spellings, exact, wide, ending: Regex::new(&format!("^{ending}$")).unwrap(), tail: Regex::new(&format!("(?i)^-?({ending}|{verb})$")).unwrap(), short: Regex::new("^[аэоө][дт]$").unwrap() }
    })
}
fn single(s: impl Iterator<Item = char>) -> String {
    let mut out = String::new();
    for c in s { if !out.ends_with(c) { out.push(c) } }
    out
}
fn plain(word: &str) -> String {
    let s: String = word.to_lowercase().chars().filter_map(|c| Some(match c { 'э' => 'е', 'ы' | 'й' => 'и', 'ү' => 'у', 'ө' | 'ё' => 'о', 'ю' => 'у', 'я' => 'а', 'щ' => 'ш', 'ь' | 'ъ' => return None, c => c })).collect();
    single(s.replace("оу", "о").replace("дж", "ж").chars())
}
fn rough(word: &str) -> String {
    let (mut out, mut run) = (String::new(), None);
    for c in plain(word).chars() {
        if "аеиоу".contains(c) {
            if run.is_none() { run = Some(c); out.push(match c { 'а' => 'а', 'о' | 'у' => 'о', _ => 'е' }) }
        } else { run = None; out.push(if c == 'з' { 'с' } else { c }) }
    }
    single(out.chars())
}
/// The English word that this sounds like, and its Mongolian ending.
fn english(token: &str) -> Option<(&'static str, String)> {
    let l = lists();
    let low = token.to_lowercase();
    let c: Vec<char> = low.chars().collect();
    let cut = |n: usize| (c[..c.len() - n].iter().collect::<String>(), c[c.len() - n..].iter().collect::<String>());
    let mut whole = vec![(low.clone(), String::new())];
    whole.extend((1..9.min(c.len().saturating_sub(2))).map(cut).filter(|(_, e)| l.ending.is_match(e)));
    if ["аас", "ээс", "оос", "өөс"].iter().any(|e| low.ends_with(e)) { let first = whole.remove(0); whole.push(first) } // "from the device", not "devices"
    for (stem, end) in whole {
        let p = plain(&stem);
        if let Some(word) = l.exact.get(p.as_str()).or_else(|| l.wide.get(rough(&stem).as_str())).filter(|w| !w.is_empty()) {
            if stem == low || p.chars().count() > 4 { return Some((word, end)) } // "short word + ending" is too often a Mongolian word
        }
    }
    None
}
fn letter(c: char) -> bool { c.is_alphanumeric() || c == '_' }
fn part(c: char) -> bool { letter(c) || c == '-' }
fn cyrillic(c: char) -> bool { matches!(c, 'а'..='я' | 'А'..='Я' | 'ё' | 'Ё' | 'ө' | 'Ө' | 'ү' | 'Ү') }

fn put(before: &[char], heard: char, word: &str, ending: &str) -> String {
    let said = before.iter().rev().find(|c| !c.is_whitespace());
    let mut w = word.to_string();
    if heard.is_uppercase() && said.is_none_or(|c| ".!?".contains(*c)) {
        let mut c = word.chars();
        w = c.next().map(|f| f.to_uppercase().collect::<String>() + c.as_str()).unwrap_or_default();
    }
    if ending.is_empty() { return w }
    let e = if lists().short.is_match(ending) { ending.chars().skip(1).collect() } else { ending.to_string() };
    format!("{w}-{e}")
}
/// "пушлаарай" becomes "push-лаарай", "вулнерабилитис" becomes "vulnerabilities". Everything else stays as heard.
pub fn restore(text: &str) -> String {
    let l = lists();
    let t: Vec<char> = text.chars().collect();
    let low: Vec<char> = t.iter().map(|c| c.to_lowercase().next().unwrap_or(*c)).collect();
    let (mut out, mut i): (Vec<char>, usize) = (vec![], 0);
    'text: while i < t.len() {
        if letter(t[i]) && (i == 0 || !part(t[i - 1])) {
            for (s, word) in &l.spellings {
                let n = i + s.len();
                if n > t.len() || !s.iter().zip(&low[i..n]).all(|(a, b)| a == b || *a == ' ' && *b == '-') { continue }
                let end = n + t[n..].iter().take_while(|c| part(**c)).count();
                let rest: String = t[n..end].iter().collect();
                let ending = match l.tail.captures(&rest) { _ if rest.is_empty() => String::new(), Some(m) => m[1].to_string(), None => continue };
                out.extend(put(&t[..i], t[i], word, &ending).chars());
                i = end;
                continue 'text;
            }
        }
        out.push(t[i]);
        i += 1;
    }
    let (t, mut out, mut i) = (out, String::new(), 0);
    while i < t.len() {
        let n = t[i..].iter().take_while(|c| cyrillic(**c)).count();
        if n > 0 && (i == 0 || !part(t[i - 1])) && t.get(i + n).is_none_or(|c| !part(*c)) {
            let heard: String = t[i..i + n].iter().collect();
            match english(&heard) { Some((w, e)) => out.push_str(&put(&t[..i], t[i], w, &e)), None => out.push_str(&heard) }
            i += n;
        } else { out.push(t[i]); i += 1 }
    }
    out
}
