//! The page «Миний тухай»: who the user is and how they write, brought from the assistant that knows them. The words are the
//! same on every device (shared/about.tsv).

/// As the server takes it.
pub const LONGEST: usize = 1500;
/// What the user takes to their own assistant.
pub const ASK: &str = "Намайг хэр мэддэгээрээ миний тухай товч бич. Үүнийг миний өмнөөс мессеж бичдэг туслахад өгнө.\n\nИйм мөрүүдтэй:\nХэн бэ: нэр, юу хийдэг\nЯаж бичдэг: найз, гэр бүл, багш эсвэл даргадаа ямар өнгөөр, хэр урт, байнга хэрэглэдэг үг\nСүүлийн үед: юу хийж, юуны тухай ярьж байгаа\nДуртай, дургүй зүйл\n\nЗөвхөн мэдэж байгаагаа бич, бүү таа. Мэдэхгүй мөрөө орхи. Монголоор, энгийн бичвэрээр, 1000 тэмдэгтээс бага. Нууц үг, хаяг, утас, дансны дугаар, эрүүл мэнд, бусдын хувийн зүйл бүү оруул.";

/// Where each assistant is. Nothing else is opened.
pub fn place(who: &str) -> Option<&'static str> {
    Some(match who {
        "ChatGPT" => "https://chatgpt.com/",
        "Gemini" => "https://gemini.google.com/app",
        "Claude" => "https://claude.ai/new",
        _ => return None,
    })
}

/// What was brought back, short enough for the server. None: that was no answer.
pub fn brought(copied: &str) -> Option<String> {
    let text = copied.replace('\r', "");
    let text = text.trim();
    (!text.is_empty() && text != ASK).then(|| cut(text))
}

/// Ends with a whole line or sentence where it can.
pub fn cut(text: &str) -> String {
    let Some((most, _)) = text.char_indices().nth(LONGEST) else { return text.into() };
    let head = &text[..most];
    let end = head.rfind('\n').max(head.rfind(". ").map(|at| at + 1)).filter(|at| *at > most / 2).unwrap_or(most);
    head[..end].trim().into()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn what_comes_back_is_short_and_not_the_question() {
        assert_eq!((brought("  \r\n"), brought(&ASK.replace('\n', "\r\n"))), (None, None));
        assert_eq!(brought(" Би сурагч\n").as_deref(), Some("Би сурагч"));
        let long = brought(&"Нэг өгүүлбэр байна. ".repeat(200)).unwrap();
        assert!(long.chars().count() <= LONGEST && long.ends_with("байна."));
        assert_eq!(cut(&"ө".repeat(2000)).chars().count(), LONGEST);
        assert!(place("ChatGPT").is_some() && place("https://example.com").is_none());
    }
}
