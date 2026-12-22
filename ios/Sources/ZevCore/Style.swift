import Foundation

/// How this user spells Mongolian in Latin letters. Opt-in, on the device only: spellings and counts, never sentences.
/// A port of Style.java with the same storage format.
public final class Style {
    private static let maxWords = 600, sure = 3
    private var units: [String: [String: Int]] = [:], words: [String: [String: Int]] = [:]
    var sentences = 0, lowered = 0, unstopped = 0
    public init() {}

    private static func sum(_ m: [String: Int]?) -> Int { m?.values.reduce(0, +) ?? 0 }
    private static func top(_ m: [String: Int]) -> String { m.max { ($0.value, $1.key) < ($1.value, $0.key) }!.key }

    func ease(_ unit: String, _ spelling: String) -> Double {
        let m = units[unit], n = Style.sum(m)
        if n < Style.sure { return 1 }
        guard let k = m?[spelling] else { return 1.1 }
        return k * 2 >= n ? 0.4 : 0.8
    }
    func write(_ unit: String) -> String {
        guard let m = units[unit], Style.sum(m) >= Style.sure else { return Translit.standard(unit) }
        return Style.top(m)
    }
    func spelling(_ cyrillic: String) -> String? {
        guard let m = words[cyrillic] else { return nil }
        let t = Style.top(m), n = Style.sum(m)
        return m[t]! >= 2 && m[t]! * 10 >= n * 6 ? t : nil
    }
    func chosen(_ latin: String, _ cyrillic: String) -> Double { Double(min(60, 20 * (words[cyrillic]?[latin] ?? 0))) }

    func observe(_ latin: String, _ cyrillic: String) {
        guard Translit.latinWord(latin), Translit.hasCyrillic(cyrillic), !cyrillic.contains(" "), latin.count <= 24 else { return }
        let parts = Translit.units(cyrillic), fit = Translit.align(Array(latin.utf16), parts)
        // Heavy abbreviations ("bna") teach the word, not the letters.
        if fit.cost <= Double(6 + 3 * parts.count) { for (p, u) in zip(parts, fit.used) { if let u { units[p, default: [:]][u, default: 0] += 1 } } }
        words[cyrillic, default: [:]][latin, default: 0] += 1
        if words.count > Style.maxWords, let rare = words.filter({ $0.key != cyrillic }).min(by: { Style.sum($0.value) < Style.sum($1.value) }) { words[rare.key] = nil }
    }
    func observeMessage(_ text: String) {
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard t.count >= 4, let first = t.first, first.isLetter else { return }
        sentences += 1
        if first.isLowercase { lowered += 1 }
        if !".!?…".contains(t.last!) { unstopped += 1 }
    }
    var writesLowerCase: Bool { sentences >= 5 && lowered * 10 >= sentences * 7 }
    /// Dictated text in the user's chat habits. Words, numbers and question marks are never changed.
    func finish(_ text: String) -> String {
        var c = Array(text)
        if writesLowerCase {
            var start = true
            for i in c.indices {
                if start && c[i].isLetter {
                    if !(i + 1 < c.count && c[i + 1].isUppercase) { c[i] = Character(c[i].lowercased()) }
                    start = false
                } else if ".!?\n".contains(c[i]) { start = true } else if !c[i].isWhitespace { start = false }
            }
        }
        if sentences >= 5 && unstopped * 10 >= sentences * 7 && c.last == "." && c.dropLast().last != "." { c.removeLast() }
        return String(c)
    }
    public var learnedWords: Int { words.count }

    public func encode() -> String {
        var out = "s\t\(sentences)\t\(lowered)\t\(unstopped)\n"
        for (g, m) in [("u", units), ("w", words)] { for (a, s) in m { for (b, n) in s { out += "\(g)\t\(a)\t\(b)\t\(n)\n" } } }
        return out
    }
    public static func decode(_ text: String?) -> Style {
        let s = Style()
        for line in (text ?? "").split(separator: "\n") {
            let p = line.split(separator: "\t", omittingEmptySubsequences: false).map(String.init)
            guard p.count == 4, let n = Int(p[3]) else { continue }
            if p[0] == "s", let a = Int(p[1]), let b = Int(p[2]) { s.sentences = a; s.lowered = b; s.unstopped = n }
            else if p[0] == "u" { s.units[p[1], default: [:]][p[2], default: 0] += n }
            else if p[0] == "w" { s.words[p[1], default: [:]][p[2], default: 0] += n }
        }
        return s
    }
}
