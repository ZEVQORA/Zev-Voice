//! Signs a person says instead of types ("шинэ мөр", "зүрхэн эможи") and Zev's name: app/spoken.py on the device.
use regex::{Captures, Regex};
use std::sync::OnceLock;

const EMOJI: &[(&str, &str)] = &[
    ("инээмсэглэж байгаа", "😊"), ("алга ташиж байгаа", "👏"), ("залбирч байгаа", "🙏"), ("инээж байгаа", "😂"), ("уурлаж байгаа", "😡"), ("зүрхэн нүдтэй", "😍"),
    ("нүдээ ирмэсэн", "😉"), ("унтаж байгаа", "😴"), ("бодож байгаа", "🤔"), ("инээмсэглэсэн", "😊"), ("уйлж байгаа", "😭"), ("нүд ирмэсэн", "😉"), ("эрхий хуруу", "👍"),
    ("алга ташсан", "👏"), ("булчингийн", "💪"), ("инээдтэй", "😂"), ("залбирсан", "🙏"), ("гунигтай", "😢"), ("баяртай", "😊"), ("дурласан", "😍"), ("уурласан", "😡"),
    ("инээсэн", "😂"), ("зүрхний", "❤️"), ("гайхсан", "😮"), ("хүчтэй", "💪"), ("зүрхэн", "❤️"), ("уйлсан", "😭"), ("бодсон", "🤔"), ("унтсан", "😴"), ("баярын", "🎉"),
    ("булчин", "💪"), ("галтай", "🔥"), ("галын", "🔥"), ("зүрх", "❤️"), ("лайк", "👍"), ("like", "👍"), ("зуун", "💯"), ("100", "💯"), ("гал", "🔥"),
];
const NOT_AFTER: &[&str] = &["энэ", "тэр", "нэг", "ямар", "хэдэн", "олон", "бас", "бүр", "a", "the", "this", "that", "one", "each", "every", "your", "my"];
struct Signs { mark: Regex, line: Regex, face: Regex, about: Regex, called: Regex, name: Regex }

fn signs_re() -> &'static Signs {
    static S: OnceLock<Signs> = OnceLock::new();
    S.get_or_init(|| {
        let names = EMOJI.iter().map(|(n, _)| *n).collect::<Vec<_>>().join("|");
        let of = |words: &str| Regex::new(&format!(r"(?i)(?P<gap>\A|[\s,.!?…]+)(?P<words>{words})")).unwrap();
        Signs {
            mark: of(r"(?P<ask>асуултын тэмдэг|question mark)|(?:анхаарлын|анхааруулах|анхааруулгын|дуудлагын) тэмдэг|exclamation mark"),
            line: of(r"(?P<far>(?:шинэ )?догол мөр|new paragraph)|шинэ мөр|new line"),
            face: of(&format!("(?P<face>{names}) (?:эможи|иможи|имоожи|emoji)")),
            about: Regex::new(r"(?i)^\s*(?:тавь|тави|нэм|явуул|илгээ|хий|бич|ав|уст|арилга|эхл|гар|оруул|ашигла|гэ[жсдвх]|гэдэг|гэх|нь|бол|биш|байна|байг|байх|дээр|доор|руу|рүү|хаана|хэдэн|юу|шиг|хэрэг|ба|болон|эсвэл|of|for|in|is|was)").unwrap(),
            called: Regex::new(r"(?i)^\s*(?:зэв|зев|zev)(?:э+|ee)?(?:[\W_]|$)").unwrap(),
            name: Regex::new(r"(?i)^\W*(?:(?:зэв|зев|зав|zev)[ -](?:э{1,3}|ээй|эй|е|ee|хөө)|(?:зэв|зев|зав|zev)(?:э|е|ээ|еэ|эй|ей|ээй|ee|e))\b\W*(?P<rest>\w)").unwrap(),
        }
    })
}
/// Replaces every phrase that stands by itself; `new` gets the match, where it starts, and gives the text.
fn each(text: &str, re: &Regex, tail: &[char], once: bool, new: impl Fn(&Captures, usize) -> String) -> String {
    let (mut out, mut done, mut at) = (String::new(), 0, 0);
    while let Some(m) = re.captures_at(text, at) {
        let (all, gap, words) = (m.get(0).unwrap(), m.name("gap").unwrap(), m.name("words").unwrap());
        let before = text[..words.start()].to_lowercase();
        let after = &text[words.end()..];
        let named = NOT_AFTER.iter().any(|w| before.strip_suffix(' ').and_then(|b| b.strip_suffix(w)).is_some_and(|b| !b.ends_with(|c: char| c.is_alphanumeric() || c == '_')));
        let inside = after.starts_with(char::is_alphanumeric) || gap.is_empty() && words.start() != 0;
        if named || inside || signs_re().about.is_match(after) { at = words.end(); continue }
        out.push_str(&text[done..all.start()]);
        out.push_str(&new(&m, all.start()));
        done = all.end() + if once { after.chars().next().filter(|c| tail.contains(c)).map_or(0, char::len_utf8) } else { after.len() - after.trim_start_matches(tail).len() };
        at = done;
    }
    out + &text[done..]
}
/// The name the way the apps know it, when somebody calls Zev at the beginning.
pub fn called(text: &str) -> String {
    match signs_re().name.captures(text) { Some(m) => format!("Зэв ээ, {}", &text[m.name("rest").unwrap().start()..]), None => text.into() }
}
pub fn signs(text: &str) -> String {
    let s = signs_re();
    if s.called.is_match(text) { return text.into() } // what Zev is asked to do stays in words
    const TAIL: &[char] = &[' ', ',', '.', '!', '?'];
    let whole = text.to_string();
    let out = each(&whole, &s.mark, TAIL, false, |m, at| {
        if whole[..at].trim().is_empty() { let end = m.get(0).unwrap().end(); let rest = &whole[end..]; return whole[at..end + rest.len() - rest.trim_start_matches(TAIL).len()].into() }
        (if m.name("ask").is_some() { "? " } else { "! " }).into()
    });
    let out = each(&out, &s.line, TAIL, false, |m, _| m["gap"].trim().trim_end_matches(',').to_string() + if m.name("far").is_some() { "\n\n" } else { "\n" });
    let out = each(&out, &s.face, &['.', ','], true, |m, _| {
        let face = m["face"].to_lowercase();
        let gap = &m["gap"];
        (if gap.is_empty() { String::new() } else { gap.trim_end_matches([' ', ',']).to_string() + " " }) + EMOJI.iter().find(|(n, _)| *n == face).map_or("", |(_, e)| e)
    });
    let out = if out == text { out } else {
        let c: Vec<char> = out.chars().collect();
        c.iter().enumerate().flat_map(|(i, x)| if i > 0 && c[i - 1] == '\n' || i > 1 && c[i - 1] == ' ' && "?!".contains(c[i - 2]) { x.to_uppercase().collect::<Vec<_>>() } else { vec![*x] }).collect()
    };
    let t = out.trim();
    if t.is_empty() { text.into() } else { t.into() }
}
