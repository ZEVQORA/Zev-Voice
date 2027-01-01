//! Spoken Mongolian numbers and clock times in digits: app/numbers.py, the same rules on the device.
//! The value never changes; a phrase that can mean something else stays as heard.
use regex::Regex;
use std::sync::OnceLock;

macro_rules! re { ($p:expr) => {{ static R: OnceLock<Regex> = OnceLock::new(); R.get_or_init(|| Regex::new($p).unwrap()) }} }
const MONEY: &str = r"төгрөг\w*|доллар\w*|юан\w*|евро\w*|вон\w*|рубл\w*";

fn unit(w: &str) -> Option<f64> {
    Some(match w { "нэг" | "нэгэн" => 1, "хоёр" => 2, "гурав" | "гурван" => 3, "дөрөв" | "дөрвөн" => 4, "тав" | "таван" => 5, "зургаа" | "зургаан" => 6, "долоо" | "долоон" => 7, "найм" | "найман" => 8, "ес" | "есөн" => 9, _ => return None } as f64)
}
fn ten(w: &str) -> Option<f64> {
    Some(match w { "арав" | "арван" => 10, "хорь" | "хорин" => 20, "гуч" | "гучин" => 30, "дөч" | "дөчин" => 40, "тавь" | "тавин" => 50, "жар" | "жаран" => 60, "дал" | "далан" => 70, "ная" | "наян" => 80, "ерэн" => 90, _ => return None } as f64)
}
fn scale(w: &str) -> Option<f64> { Some(match w { "мянга" | "мянган" => 1e3, "сая" => 1e6, "тэрбум" => 1e9, _ => return None }) }
fn digits(w: &str) -> Option<f64> {
    if !re!(r"^(?:\d{1,3}(?:[,'’]\d{3})+|\d+(?:[.,]\d{1,2})?)$").is_match(w) { return None }
    let c: Vec<char> = w.chars().collect();
    let mut s = String::new();
    for (i, &x) in c.iter().enumerate() {
        let three = ",'’".contains(x) && c[i + 1..].iter().take_while(|d| d.is_ascii_digit()).count() == 3;
        if !three { s.push(if x == ',' { '.' } else { x }) }
    }
    s.parse().ok()
}
pub fn group(value: f64) -> String {
    let whole = format!("{}", value.trunc() as i64);
    let mut s = String::new();
    for (i, c) in whole.chars().enumerate() { if i > 0 && (whole.len() - i) % 3 == 0 { s.push('\'') } s.push(c) }
    if value.fract() != 0.0 { s.push_str(&format!("{:.2}", value.fract()).trim_end_matches('0')[1..]) }
    s
}
#[derive(PartialEq, Clone, Copy)]
enum Kind { Digits, Unit, Ten, Scale, Hundred }
struct Number { end: usize, value: f64, scaled: bool, ending: String }
struct Text<'a> { text: &'a str, t: Vec<(usize, usize)>, low: Vec<String> }

impl<'a> Text<'a> {
    fn new(text: &'a str) -> Self {
        let t: Vec<(usize, usize)> = re!(r"\d+(?:[.,:'’]\d+)*|[^\W\d_]+").find_iter(text).map(|m| (m.start(), m.end())).collect();
        let low = t.iter().map(|&(a, b)| text[a..b].to_lowercase()).collect();
        Text { text, t, low }
    }
    fn word(&self, i: usize) -> &str { self.low.get(i).map_or("", |s| s) }
    /// Only spaces between token i and the one before it.
    fn joined(&self, i: usize) -> bool {
        0 < i && i < self.t.len() && { let s = &self.text[self.t[i - 1].1..self.t[i].0]; !s.is_empty() && s.chars().all(char::is_whitespace) }
    }
    fn next(&self, i: usize) -> &str { if self.joined(i) { self.word(i) } else { "" } }
    fn read(&self, i: usize) -> Option<(Kind, f64, &str)> {
        let w = self.word(i);
        if let Some(d) = digits(w) { return Some((Kind::Digits, d, "")) }
        if let Some(v) = unit(w) { return Some((Kind::Unit, v, "")) }
        if let Some(v) = ten(w) { return Some((Kind::Ten, v, "")) }
        if let Some(v) = scale(w) { return Some((Kind::Scale, v, "")) }
        if w == "зуу" || w == "зуун" { return Some((Kind::Hundred, 100.0, "")) }
        let m = re!(r"^(?:(мянга?)|(сая)|(тэрбум)|(зуу(?:г)?))(аар|аас|ыг|ийг|ын|ийн|ны|д|тай|г)$").captures(w)?;
        let end = m.get(5)?.as_str();
        if let Some(h) = m.get(4) {
            let ok = !h.as_str().ends_with('г') || end.starts_with(['а', 'и']);
            return ok.then_some((Kind::Hundred, 100.0, end));
        }
        Some((Kind::Scale, if m.get(1).is_some() { 1e3 } else if m.get(2).is_some() { 1e6 } else { 1e9 }, end))
    }
    /// The number that starts at token i, and where the run of number words ends.
    fn number(&self, i: usize) -> (Option<Number>, usize) {
        let (mut total, mut part, mut last, mut level, mut ending, mut scaled, mut ok) = (0.0, None::<f64>, f64::INFINITY, 4, "", false, true);
        let mut k = i;
        while k < self.t.len() && (k == i || self.joined(k)) {
            let Some((kind, value, end)) = self.read(k) else { break };
            if !ending.is_empty() { break } // "мянгаас арван мянга": the next number is a new one
            match kind {
                Kind::Scale => {
                    if part.is_none() && !(value == 1e3 && total == 0.0 && k == i) || value >= last { ok = false }
                    total += part.unwrap_or(1.0) * value;
                    (part, last, level, scaled) = (None, value, 4, true);
                }
                Kind::Digits => { ok &= part.is_none() && (!scaled || value < last); (part, level) = (Some(value), 0) }
                Kind::Hundred => { ok &= level == 4 || level == 1 && part.is_some_and(|p| p < 10.0); (part, level) = (Some(part.filter(|p| *p != 0.0).unwrap_or(1.0) * 100.0), 3) }
                Kind::Ten => { ok &= level > 2; (part, level) = (Some(part.unwrap_or(0.0) + value), 2) }
                Kind::Unit => { ok &= level > 1; (part, level) = (Some(part.unwrap_or(0.0) + value), 1) }
            }
            ending = end;
            k += 1;
        }
        ((ok && k > i).then(|| Number { end: k, value: total + part.unwrap_or(0.0), scaled, ending: ending.into() }), k.max(i + 1))
    }
}
/// A time of day that starts with the hour `n`: the token after it, and its text.
fn clock(t: &Text, i: usize, n: &Number) -> Option<(usize, String)> {
    let h = n.value;
    if !n.ending.is_empty() || n.scaled || h.fract() != 0.0 || !(0.0..=24.0).contains(&h) { return None }
    let mut k = n.end;
    if let Some(e) = ["т", "аас"].into_iter().find(|e| t.next(k) == format!("хагас{e}")) { // "гурав хагаст"
        return (h >= 1.0).then(|| (k + 1, format!("{h}:30-{}", if e == "т" { "д" } else { e })));
    }
    let end = ["", "т", "аас", "ийн"].into_iter().find(|e| t.next(k) == format!("цаг{e}"))?;
    k += 1;
    if end.is_empty() {
        let minute = if t.joined(k) { t.number(k).0 } else { None };
        let (shown, end, after) = if let Some(e) = ["", "т", "аас"].into_iter().find(|e| t.next(k) == format!("хагас{e}")) {
            (format!("{h}:30"), e, k + 1)
        } else if let Some(m) = minute.filter(|m| !m.scaled && m.value.fract() == 0.0 && 0.0 < m.value && m.value < 60.0) {
            let e = ["", "ад", "анд", "т", "аас"].into_iter().find(|e| t.next(m.end) == format!("минут{e}"))?;
            (format!("{h}:{:02}", m.value), e, m.end + 1)
        } else if t.next(k) == "гэхэд" { return Some((k, format!("{h}:00 цаг"))) } else { return None };
        if !end.is_empty() { return Some((after, format!("{shown} цаг{}", if end == "аас" { "аас" } else { "т" }))) }
        // Without an ending it is a duration, unless the words around it say otherwise.
        let day = i > 0 && t.joined(i) && ["өглөөний", "өдрийн", "оройн", "шөнийн", "үүрийн", "үдийн"].contains(&t.word(i - 1));
        return (["гэхэд", "болж"].contains(&t.next(after)) || day).then(|| (after, format!("{shown} цаг")));
    }
    let follow = t.next(k);
    if end == "ийн" { return (follow == "үед").then(|| (k, format!("{h}:00 цагийн"))) }
    if end == "аас" && ["илүү", "их", "бага", "дээш", "доош", "урт", "богино", "цөөн"].contains(&follow) { return None }
    if end == "т" && t.joined(k) {
        if let (Some(late), _) = t.number(k) { let f = t.next(late.end); if f.starts_with("минут") || f.starts_with("удаа") { return None } } // "гурван цагт арван минут дутуу"
    }
    Some((k, format!("{h}:00 цаг{end}")))
}
fn plain(t: &Text, i: usize, n: &Number) -> Option<String> {
    static M: OnceLock<[Regex; 3]> = OnceLock::new();
    let [measure, million, money] = M.get_or_init(|| [
        Regex::new(&format!(r"^(?:{MONEY}|хув[ьи]\w*|процент\w*|минут\w*|секунд\w*|цаг(?:ийн|ийг|аар|аас|т|тай)?|километр\w*|метр\w*|км|кг|килограмм?\w*|литр\w*|градус\w*)$")).unwrap(),
        Regex::new(&format!(r"^(?:{MONEY}|хүн\w*|хэрэглэгч\w*|гаруй|орчим|шахам|илүү|удаа)$")).unwrap(),
        Regex::new(&format!("^(?:{MONEY})")).unwrap()]);
    let (value, follow) = (n.value, t.next(n.end));
    if follow == "хагас" && n.scaled { return None }
    let source = &t.text[t.t[i].0..t.t[n.end - 1].1];
    let (one, digit) = (n.end == i + 1, source.starts_with(|c: char| c.is_ascii_digit()));
    if n.scaled {
        if one { return None } // "мянган нуур", "сая ирсэн"
        if t.word(n.end - 1) == "сая" && ["нэг", "хоёр"].contains(&t.word(i)) && n.end == i + 2 && !follow.is_empty() && !million.is_match(follow) { return None } // "бид хоёр сая ирлээ"
        if value.fract() == 0.0 && re!("^он(?:ы|д|оос|ыг)?$").is_match(follow) && value < 2100.0 { return Some(format!("{value}")) }
        return Some(group(value) + &if n.ending.is_empty() { String::new() } else { format!("-{}", n.ending) });
    }
    if one && digit {
        let commas = re!(r"^\d{1,3}(?:,\d{3})+$").is_match(source);
        return (commas || source.bytes().all(|b| b.is_ascii_digit()) && value >= 1000.0 && money.is_match(follow)).then(|| group(value));
    }
    (n.ending.is_empty() && value != 1.0 && measure.is_match(follow) && !digit).then(|| group(value))
}
pub fn write_digits(text: &str) -> String {
    let t = Text::new(text);
    let (mut out, mut done, mut i) = (String::new(), 0, 0);
    while i < t.t.len() {
        let (n, mut after) = if t.read(i).is_some() { t.number(i) } else { (None, i + 1) };
        if let Some(n) = n {
            let start = t.t[i].0;
            let before = if t.joined(i) { t.word(i - 1) } else { "" };
            let left = text[..start].trim_end();
            // "100-200 мянга", "арав, хорин мянга", "таваас арван мянга": the scale belongs to both numbers.
            let shared = text[..start].ends_with(['-', '–', '.', ',', ':', '\'', '’', '$', '€'])
                || i > 0 && n.scaled && (left.ends_with(['-', '–', ',']) && t.read(i - 1).is_some()
                    || re!("^(?:нэг|хоёр|гурв|дөрв|тав|зургаа|долоо|найм|ес|арв|хорь?и?|зуу)г?(?:аас|ээс|оос|өөс)$").is_match(before));
            let guess = ["хэдэн", "хэд", "олон", "хагас", "аравны", "зууны", "мянганы", "бүхэл"].contains(&before);
            let pair = ["бид", "та", "тэд", "эд", "энэ", "тэр"].contains(&before) && t.word(i) == "хоёр"; // "the two of us"
            if !shared && !guess && !pair {
                if let Some((end, new)) = clock(&t, i, &n).or_else(|| plain(&t, i, &n).map(|p| (n.end, p))) {
                    out.push_str(&text[done..start]);
                    out.push_str(&new);
                    (after, done) = (end, t.t[end - 1].1);
                }
            }
        }
        i = after;
    }
    out + &text[done..]
}
