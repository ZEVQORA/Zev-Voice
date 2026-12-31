import Foundation

/// How this user spells Mongolian in Latin letters. Opt-in, on the device only: spellings and counts, never sentences.
/// A port of Style.java with the same storage format.
public final class Style {
    private static let maxWords = 600, sure = 3
    private var units: [String: [String: Int]] = [:], words: [String: [String: Int]] = [:]
    var sentences = 0, lowered = 0, unstopped = 0
    /// Short forms of chats that no dictionary has, shared/forms.txt. Only these, emoji and the number of words are counted.
    static let forms = Set("бна бнаа бнуу бгаа бгаан бгаам бсан бсын бхгүй бхдаа бдаг бдгүй бж бх шд шдэ шдээ шдтээ гж гсэн гсээ гээд гдэг тгд тгээд тгвэл тгээ тгсэн мдку мдэхку мдхгүй мдхүү чдку хйку бку зза зэ ок окей нтр снуу сну брлаа бярлаа баярлаа ямр яаж яахвэ ккк хаха хахаха хэхэ".split(separator: " ").map(String.init))
    private var chat: [String: [String: Int]] = [:]
    /// Where to begin before enough was learned: 0 nowhere, 1-4 by the age the user chose. It stays on the phone.
    public var start = 0
    private static let begin: [(words: Int, forms: String, emoji: String)] = [(0, "", ""), (6, "бна шд гж", "😂 😭 🔥 ❤️"), (8, "бна гж", "😂 ❤️ 👍"), (10, "", "🙂 👍"), (14, "", "🙏 👍 😊")]
    private var learned: Bool { sentences >= 5 }
    private var open: Bool { learned ? unstopped * 10 >= sentences * 7 : (1...3).contains(start) }

    private func observeChat(_ text: String) {
        func one(_ kind: String, _ what: String) { chat[kind, default: [:]][what, default: 0] += 1 }
        one("n", String(min(40, text.split(whereSeparator: \.isWhitespace).filter { $0.contains { $0.isLetter || $0.isNumber } }.count)))
        for w in text.lowercased().split(whereSeparator: { !$0.isLetter }) where Style.forms.contains(String(w)) { one("f", String(w)) }
        for s in text.unicodeScalars {
            let c = s.value
            if (0x1F300...0x1FAFF).contains(c), !(0x1F3FB...0x1F3FF).contains(c) { one("e", String(Character(s))) }
            else if (0x2600...0x27BF).contains(c) || c == 0x2B50 { one("e", String(Character(s)) + "\u{FE0F}") }
        }
    }
    private func often(_ kind: String, _ most: Int) -> [String] {
        let all = (chat[kind] ?? [:]).filter { $0.value >= 2 }
        let sorted = all.sorted { a, b in a.value != b.value ? a.value > b.value : a.key < b.key }
        return sorted.prefix(most).map(\.key)
    }
    private var length: Int {
        let all = (chat["n"] ?? [:]).compactMap { k, v in Int(k).map { ($0, v) } }.sorted { $0.0 < $1.0 }
        let total = all.reduce(0) { $0 + $1.1 }; var seen = 0
        for (words, n) in all { seen += n; if seen * 2 >= total { return max(1, words) } }
        return 0
    }
    /// How this person writes in chats, for a reply in their name: these few choices, never a message. Nil: nothing is known.
    public func manner() -> Manner? {
        if !learned, start == 0 { return nil }
        let b = Style.begin[start]
        func list(_ s: String) -> [String] { s.split(separator: " ").map(String.init) }
        let words = learned ? length : b.words
        return Manner(small: writesLowerCase, open: open, length: words > 0 ? words : nil, forms: learned ? often("f", 8) : list(b.forms), emoji: learned ? often("e", 4) : list(b.emoji))
    }
    public init() {}

    private static func sum(_ m: [String: Int]?) -> Int { m?.values.reduce(0, +) ?? 0 }
    private static func top(_ m: [String: Int]) -> String { m.max { ($0.value, $1.key) < ($1.value, $0.key) }!.key }

    /// Grows with everything that was learned: what was worked out before that is worked out again.
    private(set) var version = 0
    private var known: [UInt32: [Double]] = [:]
    /// Cost multipliers of a unit's spellings, in the order of Translit.spellings: this user's habits become cheap, other
    /// spellings stay possible. Nil: nothing is known. Kept, because one key press asks thousands of times.
    func eases(_ unit: UInt32) -> [Double]? {
        if let e = known[unit] { return e.isEmpty ? nil : e }
        let name = Translit.name(unit), m = units[name], n = Style.sum(m)
        let e = n < Style.sure ? [] : (Translit.spellings[name] ?? []).map { s in m?[s.string].map { $0 * 2 >= n ? 0.4 : 0.8 } ?? 1.1 }
        known[unit] = e; return e.isEmpty ? nil : e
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
    /// Words this user spells in their own way, beginning with these letters: what is meant, and their spelling.
    func own(_ begun: String) -> [(meant: String, spelling: String)] {
        words.keys.sorted().compactMap { w in spelling(w).flatMap { $0.count > begun.count && $0.hasPrefix(begun) ? (w, $0) : nil } }
    }
    func chosen(_ latin: String, _ cyrillic: String) -> Double { Double(min(60, 20 * (words[cyrillic]?[latin] ?? 0))) }

    func observe(_ latin: String, _ cyrillic: String) {
        guard Translit.latinWord(latin), Translit.hasCyrillic(cyrillic), !cyrillic.contains(" "), latin.count <= 24 else { return }
        version += 1; known = [:]
        let parts = Translit.units(cyrillic), fit = Translit.align(Array(latin.utf16), parts)
        // Heavy abbreviations ("bna") teach the word, not the letters.
        if fit.cost <= Double(6 + 3 * parts.count) { for (p, u) in zip(parts, fit.used) { if let u { units[p, default: [:]][u, default: 0] += 1 } } }
        words[cyrillic, default: [:]][latin, default: 0] += 1
        if words.count > Style.maxWords, let rare = words.filter({ $0.key != cyrillic }).min(by: { Style.sum($0.value) < Style.sum($1.value) }) { words[rare.key] = nil }
    }
    func observeMessage(_ text: String) {
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard t.count >= 4, let first = t.first, first.isLetter else { return }
        sentences += 1; version += 1
        if first.isLowercase { lowered += 1 }
        if !".!?…".contains(t.last!) { unstopped += 1 }
        observeChat(t)
    }
    var writesLowerCase: Bool { learned ? lowered * 10 >= sentences * 7 : start == 1 || start == 2 }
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
        if open && c.last == "." && c.dropLast().last != "." { c.removeLast() }
        return String(c)
    }
    public var learnedWords: Int { words.count }

    public func encode() -> String {
        var out = "s\t\(sentences)\t\(lowered)\t\(unstopped)\n"
        for (g, m) in [("u", units), ("w", words), ("m", chat)] { for (a, s) in m { for (b, n) in s { out += "\(g)\t\(a)\t\(b)\t\(n)\n" } } }
        return out
    }
    public static func decode(_ text: String?) -> Style {
        let s = Style()
        for line in (text ?? "").split(separator: "\n") {
            let p = line.split(separator: "\t", omittingEmptySubsequences: false).map(String.init)
            guard p.count == 4, let n = Int(p[3]) else { continue }
            if p[0] == "s", let a = Int(p[1]), let b = Int(p[2]) { s.sentences = a; s.lowered = b; s.unstopped = n }
            else if p[0] == "u" { s.units[p[1], default: [:]][p[2], default: 0] += n }
            else if p[0] == "m" { s.chat[p[1], default: [:]][p[2], default: 0] += n }
            else if p[0] == "w" { s.words[p[1], default: [:]][p[2], default: 0] += n }
        }
        return s
    }
}

/// How a person writes in chats. This, and no message, goes along when Zev writes something in their name.
public struct Manner: Codable, Equatable, Sendable {
    public var small = false
    public var open = false
    public var length: Int?
    public var forms: [String] = []
    public var emoji: [String] = []
}
