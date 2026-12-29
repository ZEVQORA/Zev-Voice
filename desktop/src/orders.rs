//! What the user asks of Zev that needs no server: "Зэв ээ, буцаа". Same as Orders.java and Orders.swift: all three run
//! shared/orders.tsv. Only a whole instruction counts; anything more goes to the server.

#[derive(Debug, PartialEq)]
pub enum Order {
    /// Takes back what went in last.
    Undo,
    /// Empties what is selected, or the field.
    Clear,
    Latin,
    Cyrillic,
    /// Said for short, and the text that goes in from now on.
    Remember(String, String),
}

const IT: &str = "үүнийг энийг одоо нь please this it";
const POLITE: &str = "өгөөч өгөөрэй аа уу please";
const UNDO: &str = "буцаа буцаагаач буцаагаарай буцааж буцаачих буцаагаад болиулаач undo";
const DELETE: &str = "устга устгаач устгаарай устгаж устгачих устгаад арилга арилгаач арилгаарай арилгаж арилгачих арилгаад delete clear";
const ALL: &str = "бүгдийг бүх бичвэрийг юмыг everything all";
const MAKE: &str = "болго болгооч болгоорой болгож болгочих болгоод бич бичээч бичээрэй бичиж бичээд хөрвүүл хөрвүүлээч хөрвүүлээрэй хөрвүүлж хөрвүүлээд";
const LATIN: &str = "латин латинаар латиноор latin";
const CYRILLIC: &str = "кирилл кирил кириллээр кирилээр крилл криллээр cyrillic";
const KEEP: &str = "сана санаарай санаач тогтоо тогтоогоорой тогтоогооч хадгал хадгалаарай хадгалаач";

/// Whether it is about what the user copied: only then is the clipboard read. Same as Orders.java and Orders.swift, shared/copied.tsv.
pub fn copied(told: &str) -> bool {
    let small = told.to_lowercase();
    let w: Vec<&str> = small.split(|c: char| !c.is_alphanumeric()).filter(|w| !w.is_empty()).collect();
    let starts = |list: &str, w: &str| list.split(' ').any(|x| w.starts_with(x));
    if w.iter().find(|x| !one_of("энэ миний үүнийг энийг", x)).is_some_and(|x| starts("хуулс", x)) || w.iter().any(|x| starts("скриншот скрийншот screenshot", x)) {
        return true;
    }
    w.iter().enumerate().any(|(i, x)| starts("зураг зурга зурги", x) && (i > 0 && w[i - 1] == "энэ" || w.get(i + 1).is_some_and(|n| starts("дээр дах доторх орчуул унш тайлбарла", n))))
}

fn one_of(list: &str, w: &str) -> bool {
    list.split(' ').any(|x| x == w)
}

pub fn of(told: &str) -> Option<Order> {
    let small = told.to_lowercase();
    let all: Vec<&str> = small.split(|c: char| !c.is_alphanumeric()).filter(|w| !w.is_empty()).collect();
    if all.last().is_some_and(|w| one_of(KEEP, w)) {
        return remember(told);
    }
    let last = all.first() == Some(&"саяныхыг");
    let mut w: Vec<&str> = all.into_iter().skip(usize::from(last)).skip_while(|w| one_of(IT, w)).collect();
    while w.last().is_some_and(|x| one_of(POLITE, x)) {
        w.pop();
    }
    if w.len() == 1 && (one_of(UNDO, w[0]) || last && one_of(DELETE, w[0])) {
        return Some(Order::Undo);
    }
    if w.iter().any(|x| one_of(DELETE, x)) && w.iter().filter(|x| one_of(DELETE, x)).count() == 1 && w.iter().all(|x| one_of(DELETE, x) || one_of(ALL, x) || *x == "нь") {
        return Some(Order::Clear);
    }
    w.retain(|x| *x != "үсгээр");
    match w[..] {
        [a, b] if one_of(LATIN, a) && one_of(MAKE, b) => Some(Order::Latin),
        [a, b] if one_of(CYRILLIC, a) && one_of(MAKE, b) => Some(Order::Cyrillic),
        _ => None,
    }
}

/// "миний дугаар бол 99112233 гэж сана": the first words are what is said for short.
fn remember(told: &str) -> Option<Order> {
    let words: Vec<&str> = told.split_whitespace().collect();
    let small: Vec<String> = words.iter().map(|w| w.to_lowercase()).collect();
    let end = words.len().checked_sub(2)?;
    if !["гэж", "гэдгийг", "гэдгийг,", "гэж,"].contains(&small[end].as_str()) {
        return None;
    }
    let at = (1..end).find(|i| ["бол", "гэхэд", "гэвэл"].contains(&small[*i].as_str()) || small[*i] == "гэдэг" && small[*i + 1] == "нь")?;
    let from = at + if small[at] == "гэдэг" { 2 } else { 1 };
    let write = words.get(from..end)?.join(" ");
    let say = small[..at].join(" ").trim_matches(|c: char| !c.is_alphanumeric()).to_owned();
    (!write.is_empty() && !say.is_empty() && say.chars().count() <= 60).then_some(Order::Remember(say, write))
}

const RISKY: [&str; 26] = ["://", "www.", ".com", ".mn", "₮", "төгрөг", "мөнгө", "шилжүүл", "зээл", "хожсон", "хожлоо", "хонжвор", "нууц үг", "карт", "банк", "mungu", "mongo ", "shiljuul", "zeel", "password", "bitcoin", "crypto", "крипто", "prize", "loan", "bank"];

/// Money, a link, a code or an account number in it: worth the button «Залилан шалгах». Same as Clips.java and Clips.swift, shared/risky.tsv.
pub fn risky(text: &str) -> bool {
    let s = text.to_lowercase();
    let mut run = 0;
    s.split_whitespace().count() > 3
        && (RISKY.iter().any(|w| s.contains(w))
            || s.chars().any(|c| {
                run = if c.is_ascii_digit() { run + 1 } else { 0 };
                run == 8
            }))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn whole_instructions_only() {
        for line in include_str!("../../shared/orders.tsv").lines().filter(|l| !l.starts_with('#')) {
            let p: Vec<&str> = line.split('\t').collect();
            let want = match p[1] {
                "undo" => Some(Order::Undo),
                "clear" => Some(Order::Clear),
                "latin" => Some(Order::Latin),
                "cyrillic" => Some(Order::Cyrillic),
                "remember" => Some(Order::Remember(p[2].into(), p[3].into())),
                _ => None,
            };
            assert_eq!(of(p[0]), want, "{}", p[0]);
        }
        for line in include_str!("../../shared/copied.tsv").lines().filter(|l| !l.starts_with('#')) {
            let (said, want) = line.split_once('\t').unwrap();
            assert_eq!(copied(said), want == "yes", "{said}");
        }
        for line in include_str!("../../shared/risky.tsv").lines().filter(|l| !l.starts_with('#')) {
            let (text, want) = line.split_once('\t').unwrap();
            assert_eq!(risky(text), want == "yes", "{text}");
        }
        assert!(of("").is_none() && of("сана").is_none());
    }
}
