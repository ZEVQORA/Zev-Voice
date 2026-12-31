//! What the recogniser heard, written the way the server writes it.

/// Mongolian speech: English words in English, numbers in digits, spoken signs as signs.
pub fn tidy(heard: &str) -> String {
    let t = crate::spoken::called(&crate::words::restore(heard.trim()));
    crate::spoken::signs(&crate::numbers::write_digits(&t))
}
