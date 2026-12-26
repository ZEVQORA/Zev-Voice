//! "миний хаяг" is said, the whole address goes in. The texts stay on this computer: unlike the user's own words they are
//! never sent to the recognizer. Same as Snippets.java and Snippets.swift: all three run shared/snippets.tsv.

/// Where a snippet will stand while the rest of the text gets the user's style. No text has these characters.
const FIRST: u32 = 0xE000;
pub const MOST: usize = 100;

/// Drops what cannot be used: nothing said or nothing to write, too long, or said twice (the last one stays).
pub fn clean(all: Vec<(String, String)>) -> Vec<(String, String)> {
    let mut out: Vec<(String, String)> = Vec::new();
    for (say, write) in all {
        let (say, write) = (say.split_whitespace().collect::<Vec<_>>().join(" "), write.trim().to_owned());
        if say.is_empty() || write.is_empty() || say.chars().count() > 60 || write.chars().count() > 1000 || !say.chars().any(char::is_alphanumeric) {
            continue;
        }
        out.retain(|(s, _)| s.to_lowercase() != say.to_lowercase());
        out.push((say, write));
    }
    out.truncate(MOST);
    out
}

/// Puts a mark where each snippet was said, as whole words and whatever the capitals. The longest one first, so that
/// "миний хаяг хот" is not taken for "миний хаяг".
pub fn mark(text: &str, all: &[(String, String)]) -> String {
    let mut order: Vec<usize> = (0..all.len()).collect();
    order.sort_by_key(|i| std::cmp::Reverse(all[*i].0.chars().count()));
    let mut chars: Vec<char> = text.chars().collect();
    for i in order {
        let find: Vec<char> = all[i].0.chars().collect();
        let mut at = 0;
        while at < chars.len() {
            let free = at == 0 || !chars[at - 1].is_alphanumeric();
            match fits(&chars[at..], &find).filter(|n| free && chars.get(at + n).is_none_or(|c| !c.is_alphanumeric())) {
                Some(n) => drop(chars.splice(at..at + n, char::from_u32(FIRST + i as u32))),
                None => {}
            }
            at += 1;
        }
    }
    // Nothing else was said: no full stop after an address or an account number.
    let mut said = chars.iter().filter(|c| c.is_alphanumeric() || marked(**c));
    match (said.next(), said.next()) {
        (Some(c), None) if marked(*c) => c.to_string(),
        _ => chars.into_iter().collect(),
    }
}

fn marked(c: char) -> bool {
    (FIRST..FIRST + MOST as u32).contains(&(c as u32))
}

/// How many characters `find` takes at the start of `text`. A space in it stands for any number of them.
fn fits(text: &[char], find: &[char]) -> Option<usize> {
    let mut n = 0;
    for f in find {
        if *f == ' ' {
            let gap = text[n..].iter().take_while(|c| c.is_whitespace()).count();
            if gap == 0 {
                return None;
            }
            n += gap;
        } else {
            let c = text.get(n)?;
            if c != f && !c.to_lowercase().eq(f.to_lowercase()) {
                return None;
            }
            n += 1;
        }
    }
    Some(n)
}

/// The texts themselves in place of the marks.
pub fn fill(text: &str, all: &[(String, String)]) -> String {
    text.chars().fold(String::new(), |mut out, c| {
        match all.get((c as u32).wrapping_sub(FIRST) as usize).filter(|_| marked(c)) {
            Some((_, write)) => out.push_str(write),
            None => out.push(c),
        }
        out
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn mine() -> Vec<(String, String)> {
        clean([("миний хаяг", "СБД, 1-р хороо, 5-р байр"), ("Миний хаяг  хот", "Дархан, 7-р баг"), ("данс", "5001234567"), ("гарын үсэг", "Хүндэтгэсэн,\nНэро"), ("", "x"), ("...", "x"), ("данс", " 5001234567 ")].map(|(a, b)| (a.into(), b.into())).into())
    }

    #[test]
    fn the_same_cases_as_on_the_phones() {
        let all = mine();
        assert_eq!(all.len(), 4);
        for line in include_str!("../../shared/snippets.tsv").lines().filter(|l| !l.starts_with('#')) {
            let (heard, want) = line.split_once('\t').unwrap();
            assert_eq!(fill(&mark(heard, &all), &all), want.replace("\\n", "\n"), "{heard}");
        }
    }

    #[test]
    fn the_style_does_not_touch_a_snippet() {
        let all = vec![("данс".to_owned(), "Хаан банк. ДАНС 500".to_owned())];
        let latin = crate::letters::to_latin(&mark("Миний данс энэ", &all));
        assert_eq!(fill(&latin, &all), "Minii Хаан банк. ДАНС 500 ene");
    }
}
