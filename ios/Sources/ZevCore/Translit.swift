import Foundation

/// Mongolian Cyrillic <-> the Latin spelling people type in chats. A port of Translit.java:
/// change both together, both run shared/translit.tsv. Works on UTF-16 units, like Java.
public enum Translit {
    typealias Units16 = [UInt16]
    struct Spelling { let text: Units16; let string: String; let cost: Double }

    /// Cyrillic unit -> Latin spellings with costs in tenths; the first is the default when writing Latin.
    private static let table: [(String, [(String, Double)])] = [
        ("а", [("a", 0)]), ("аа", [("aa", 0), ("a", 4), ("", 14)]),
        ("э", [("e", 0), ("a", 14)]), ("ээ", [("ee", 0), ("e", 4), ("", 14)]),
        ("о", [("o", 0), ("u", 10)]), ("оо", [("oo", 0), ("o", 4), ("u", 14)]),
        ("у", [("u", 0), ("v", 8), ("o", 12)]), ("уу", [("uu", 0), ("u", 4), ("vv", 8), ("v", 10)]),
        ("ө", [("u", 3), ("o", 3), ("ö", 0), ("v", 8)]), ("өө", [("uu", 3), ("oo", 3), ("öö", 0), ("u", 7), ("o", 7), ("ö", 4)]),
        ("ү", [("u", 0), ("v", 3), ("ü", 0), ("y", 7), ("e", 14)]), ("үү", [("uu", 0), ("u", 4), ("vv", 3), ("v", 6), ("üü", 0), ("ü", 4)]),
        ("и", [("i", 0), ("y", 10)]), ("ий", [("ii", 0), ("i", 3), ("y", 5), ("iy", 4), ("ee", 14)]),
        ("ы", [("y", 2), ("ii", 2), ("i", 4), ("yi", 5)]), ("й", [("i", 0), ("y", 2), ("", 6)]),
        ("ь", [("i", 3), ("", 1), ("y", 6)]), ("ъ", [("", 0), ("i", 4)]),
        ("я", [("ya", 0), ("ia", 5), ("y", 8), ("a", 12), ("i", 10)]), ("яа", [("yaa", 0), ("ya", 3)]),
        ("ё", [("yo", 0), ("yu", 7), ("io", 5), ("o", 12)]), ("ёо", [("yoo", 0), ("yo", 3)]),
        ("ю", [("yu", 0), ("yo", 8), ("iu", 6), ("u", 10)]), ("юу", [("yuu", 0), ("yu", 3), ("yo", 9)]),
        ("е", [("ye", 2), ("yu", 3), ("yo", 4), ("e", 3), ("y", 8)]), ("еэ", [("yee", 0), ("ye", 3)]),
        ("ж", [("j", 0), ("zh", 4), ("g", 13)]), ("з", [("z", 0), ("dz", 4), ("j", 12)]),
        ("ц", [("ts", 0), ("c", 2), ("tz", 4), ("s", 12)]), ("ч", [("ch", 0), ("c", 5), ("q", 7)]),
        ("ш", [("sh", 0), ("s", 7), ("w", 7)]), ("щ", [("sh", 2), ("shch", 0)]),
        ("х", [("h", 0), ("kh", 0), ("x", 2), ("k", 9)]), ("к", [("k", 0), ("c", 6)]),
        ("в", [("v", 0), ("w", 1), ("b", 8)]), ("б", [("b", 0), ("v", 12)]), ("ф", [("f", 0), ("ph", 4), ("p", 8)]),
        ("г", [("g", 0)]), ("д", [("d", 0)]), ("л", [("l", 0)]), ("м", [("m", 0)]), ("н", [("n", 0)]),
        ("п", [("p", 0)]), ("р", [("r", 0)]), ("с", [("s", 0)]), ("т", [("t", 0)]),
    ]
    static let spellings: [String: [Spelling]] = Dictionary(uniqueKeysWithValues: table.map { unit, list in
        (unit, list.map { Spelling(text: Array($0.0.utf16), string: $0.0, cost: $0.1) })
    })
    /// The same table keyed by one or two UTF-16 units packed into an integer: this lookup is the hot path.
    private static let packed: [UInt32: [Spelling]] = Dictionary(uniqueKeysWithValues: spellings.map { (pack(Array($0.key.utf16)[...]), $0.value) })
    static func name(_ unit: UInt32) -> String { String(decoding: unit >> 16 == 0 ? [UInt16(unit)] : [UInt16(unit >> 16), UInt16(unit & 0xFFFF)], as: UTF16.self) }
    static func pack(_ unit: String) -> UInt32 { pack(Array(unit.utf16)[...]) }
    private static func pack(_ u: ArraySlice<UInt16>) -> UInt32 { u.reduce(0) { $0 << 16 | UInt32($1) } }

    private static let vowels = Set("аэиоуөүяёюеыйьъ".utf16)
    private static let dropVowel = 11.0, substitute = 26.0, extra = 22.0, missing = 24.0, infinite = 1e9

    static func cyrillic(_ c: UInt16) -> Bool {
        c >= 0x430 && c <= 0x44F || c >= 0x410 && c <= 0x42F || [0x451, 0x4E9, 0x4AF, 0x401, 0x4E8, 0x4AE].contains(c)
    }
    public static func hasCyrillic(_ s: String) -> Bool { s.utf16.contains(where: cyrillic) }
    public static func latinWord(_ s: String) -> Bool {
        !s.isEmpty && s.lowercased().utf16.allSatisfy { $0 >= 97 && $0 <= 122 || $0 == 0xF6 || $0 == 0xFC }
    }

    // MARK: consonant skeletons

    private static let consonants: [UInt16: String] = {
        var m: [UInt16: String] = [:]
        for (from, to) in [("цч", "c"), ("шщс", "s"), ("х", "h"), ("бв", "v"), ("жз", "j")] { for c in from.utf16 { m[c] = to } }
        for (a, b) in zip("гдлмнпртфк".utf16, "gdlmnprtfk") { m[a] = String(b) }
        return m
    }()
    static func key(ofCyrillic w: String) -> String {
        var out = ""
        for c in w.utf16 where !vowels.contains(c) {
            guard let k = consonants[c] else { return "" }
            out += k
        }
        return out
    }
    static func keys(ofLatin s: String) -> [String] {
        let c = Array(s); var keys = [""], i = 0
        while i < c.count {
            let two = i + 1 < c.count ? String(c[i...i + 1]) : ""
            var options: [String], length = 2
            switch two {
            case "kh": options = ["h"]
            case "sh": options = ["s", "sh"]
            case "ch": options = ["c"]
            case "ts", "tz": options = ["c", "ts"]
            case "zh", "dz": options = ["j"]
            default:
                length = 1
                switch c[i] {
                case "a", "e", "i", "o", "u", "y", "ö", "ü": options = [""]
                case "v": options = ["v", ""]
                case "w": options = ["v", "s"]
                case "b": options = ["v"]
                case "c": options = ["c", "k"]
                case "q": options = ["c"]
                case "z", "j": options = ["j"]
                case "x": options = ["h"]
                case "k": options = ["k", "h"]
                default: options = [String(c[i])]
                }
            }
            var grown: [String] = []
            for k in keys { for o in options where grown.count < 24 { grown.append(k + o) } }
            keys = grown; i += length
        }
        return keys
    }

    // MARK: alignment

    static func units(_ word: String) -> [String] { split(Array(word.utf16)).map { String(decoding: $0, as: UTF16.self) } }
    private static func split(_ w: Units16) -> [ArraySlice<UInt16>] {
        var out: [ArraySlice<UInt16>] = [], i = 0
        while i < w.count {
            let two = i + 1 < w.count && packed[pack(w[i...i + 1])] != nil
            out.append(w[i..<i + (two ? 2 : 1)]); i += two ? 2 : 1
        }
        return out
    }
    /// Lowest cost of reading `latin` as `word`, in tenths; stops early above `limit`.
    static func cost(_ latin: Units16, _ word: String, _ style: Style?, _ limit: Double) -> Double {
        let units = split(Array(word.utf16)), m = latin.count
        var row = [Double](repeating: infinite, count: m + 1); row[0] = 0
        for i in 0...units.count {
            var next = [Double](repeating: infinite, count: m + 1), best = infinite
            let last = i == units.count, unit = last ? 0 : pack(units[i]), spelled = last ? nil : packed[unit]
            let vowel = !last && vowels.contains(units[i].first!)
            let eases = last ? nil : style?.eases(unit)
            for j in 0...m {
                let here = row[j]
                if here >= infinite { continue }
                if j < m { row[j + 1] = min(row[j + 1], here + (j > 0 && latin[j] == latin[j - 1] ? 8 : extra)) }
                best = min(best, here)
                if last { continue }
                if let spelled { for k in 0..<spelled.count where fits(spelled[k].text, latin, j) {
                    let at = j + spelled[k].text.count
                    next[at] = min(next[at], here + spelled[k].cost * (eases?[k] ?? 1))
                } }
                next[j] = min(next[j], here + (vowel ? (i == 0 ? 20 : dropVowel) : missing))
                if j < m { next[j + 1] = min(next[j + 1], here + substitute) }
            }
            if best > limit { return infinite }
            if last { return row[m] }
            row = next
        }
        return infinite
    }
    private static func fits(_ s: Units16, _ latin: Units16, _ at: Int) -> Bool {
        if at + s.count > latin.count { return false }
        for k in 0..<s.count where latin[at + k] != s[k] { return false }
        return true
    }
    /// The same alignment, also telling which spelling each unit got (nil = typo). Used only while learning.
    static func align(_ latin: Units16, _ units: [String]) -> (cost: Double, used: [String?]) {
        enum Step { case extra, typo, spelled(String) }
        let m = latin.count, n = units.count
        var d = [[Double]](repeating: [Double](repeating: infinite, count: m + 1), count: n + 1)
        var how = [[Step?]](repeating: [Step?](repeating: nil, count: m + 1), count: n + 1)
        d[0][0] = 0
        for i in 0...n {
            for j in 0...m {
                let here = d[i][j]
                if here >= infinite { continue }
                if j < m {
                    let c = here + (j > 0 && latin[j] == latin[j - 1] ? 8 : extra)
                    if c < d[i][j + 1] { d[i][j + 1] = c; how[i][j + 1] = .extra }
                }
                if i == n { continue }
                for s in spellings[units[i]] ?? [] where fits(s.text, latin, j) {
                    let at = j + s.text.count
                    if here + s.cost < d[i + 1][at] { d[i + 1][at] = here + s.cost; how[i + 1][at] = .spelled(s.string) }
                }
                let miss = here + (vowels.contains(units[i].utf16.first!) ? (i == 0 ? 20 : dropVowel) : missing)
                if miss < d[i + 1][j] { d[i + 1][j] = miss; how[i + 1][j] = .spelled("") }
                if j < m && here + substitute < d[i + 1][j + 1] { d[i + 1][j + 1] = here + substitute; how[i + 1][j + 1] = .typo }
            }
        }
        var used = [String?](repeating: nil, count: n), i = n, j = m
        while i > 0 || j > 0, let step = how[i][j] {
            switch step {
            case .extra: j -= 1
            case .typo: i -= 1; j -= 1
            case .spelled(let s): i -= 1; used[i] = s; j -= s.utf16.count
            }
        }
        return (d[n][m], used)
    }

    // MARK: words outside the dictionary

    private static let letters: [(String, String)] = [("shch", "щ"), ("kh", "х"), ("sh", "ш"), ("ch", "ч"), ("ts", "ц"), ("tz", "ц"), ("zh", "ж"), ("dz", "з"),
        ("ya", "я"), ("yo", "ё"), ("yu", "ю"), ("ye", "е"), ("ii", "ий"), ("a", "а"), ("b", "б"), ("c", "ц"), ("d", "д"), ("e", "э"), ("f", "ф"), ("g", "г"),
        ("h", "х"), ("i", "и"), ("j", "ж"), ("k", "к"), ("l", "л"), ("m", "м"), ("n", "н"), ("p", "п"), ("q", "ч"), ("r", "р"), ("s", "с"), ("t", "т"),
        ("v", "в"), ("w", "в"), ("x", "х"), ("y", "й"), ("z", "з"), ("ö", "ө"), ("ü", "ү")]
    static func byRule(_ latin: String) -> String {
        let s = latin.lowercased(), front = s.contains { "eöü".contains($0) } && !s.contains("a")
        var rest = Substring(s), previous: Character?, out = ""
        while let c = rest.first {
            var length = 1
            if c == "o" { out += front ? "ө" : "о" } else if c == "u" { out += front ? "ү" : "у" }
            else if c == "i", let p = previous, "aeouöü".contains(p) { out += "й" }
            else if let (from, to) = letters.first(where: { rest.hasPrefix($0.0) }) { out += to; length = from.count }
            else { out.append(c) }
            previous = rest[rest.index(rest.startIndex, offsetBy: length - 1)]
            rest = rest.dropFirst(length)
        }
        return out
    }

    // MARK: Cyrillic -> Latin in the user's own spelling

    /// Cyrillic -> the English word it is, shared/english.tsv: "сервер" is written "server" in Latin letters. Set once, with the word list.
    nonisolated(unsafe) static var english: [String: String] = [:]
    /// English words with capitals of their own: "iphone" is written "iPhone".
    nonisolated(unsafe) static var proper: [String: String] = [:]
    /// The English words known by their sound, shared/sounds.tsv. Nil until they are read.
    nonisolated(unsafe) static var sounds: Sounds?
    private static let endings = Set(("ууд үүд нууд нүүд чууд чүүд ийн ын йн ийг ыг йг г н д т ад эд од өд ат эт от өт ас эс ос өс аас ээс оос өөс гаас гээс гоос гөөс "
        + "аар ээр оор өөр гаар гээр гоор гөөр тай тэй той гүй руу рүү луу лүү аа ээ оо өө гаа гээ гоо гөө хан хэн хон ч ийнх ынх").split(separator: " "))

    /// Mongolian endings, at most three after each other ("ууд" + "аас" + "аа"), or a verb made of the word ("тест" + "лэх").
    static func ends(_ rest: Substring, _ most: Int = 3) -> Bool {
        if rest.isEmpty || most == 3 && rest.count > 2 && rest.first == "л" && "аэиоуөүяёюеыйьъ".contains(rest.dropFirst().first!) { return true }
        guard most > 0 else { return false }
        return stride(from: min(4, rest.count), to: 0, by: -1).contains { endings.contains(rest.prefix($0)) && ends(rest.dropFirst($0), most - 1) }
    }
    /// "site" + "iin" is hard to read, so people leave a space after a vowel: "site iin", but "serveriin", "sited". So is
    /// "waitlistd": a "d" or "t" after two consonants stands apart.
    private static func join(_ word: String, _ ending: String) -> String {
        guard let a = ending.first, let z = word.last?.lowercased() else { return word + ending }
        func vowel(_ c: String) -> Bool { "aeiouy".contains(c) }
        let y = word.dropLast().last?.lowercased() ?? "a"
        let apart = vowel(z) ? vowel(String(a)) : (a == "d" || a == "t") && (z == "d" || z == "t" || !vowel(y))
        return apart ? word + " " + ending : word + ending
    }
    /// An ending behind an English word. The vowel before a "d" is only there to say it: "листэд" is "list d".
    private static func behind(_ word: String, _ ending: String, _ style: Style?) -> String {
        let said = ending.count == 2 && "аэоө".contains(ending.first!) && "дт".contains(ending.last!)
        return join(word, letters(said ? String(ending.dropFirst()) : ending, style))
    }
    /// Letter by letter, as most people spell it: counted in public Mongolian text in Latin letters, docs/latin.md.
    private static func letters(_ word: String, _ style: Style?) -> String { letters(word, style, "") }
    /// The letters people spell in different ways.
    static let habits = "өүухцчв"
    /// `habits`: how the beginning of the same word was spelled, "өu хkh ".
    static func letters(_ word: String, _ style: Style?, _ habits: String) -> String {
        let all = units(word); var w = ""
        for (i, u) in all.enumerated() {
            if u == "ь", i + 1 < all.count, "яёю".contains(all[i + 1].first!) { continue } // "тавья" is "tavya"
            if u == "е", i > 0, all[i - 1] == "ээ" { w += "ye"; continue } // "нээе" is "neeye"
            if let h = habits.lastIndex(of: u.first!) { let own = habits[habits.index(after: h)...].prefix { $0 != " " }; w += u.count == 2 ? own + own : own; continue }
            w += style?.write(u) ?? standard(u)
        }
        return w
    }
    private static func word(_ lower: String, name: Bool, _ style: Style?) -> String {
        if let own = style?.spelling(lower) { return own }
        if !english.isEmpty {
            for n in stride(from: lower.count, to: 1, by: -1) {
                if let e = english[String(lower.prefix(n))], ends(lower.dropFirst(n)) { return behind(e, String(lower.dropFirst(n)), style) }
            }
        }
        if let heard = sounds?.one(lower, name: name) { return behind(heard.word, heard.ending, style) }
        return letters(lower, style)
    }

    public static func toLatin(_ text: String, _ style: Style?) -> String {
        let c = Array(text.utf16); var out = "", i = 0
        while i < c.count {
            var j = i; let inside = cyrillic(c[i])
            while j < c.count && cyrillic(c[j]) == inside { j += 1 }
            let piece = String(decoding: c[i..<j], as: UTF16.self), start = i; i = j
            if !inside { out += piece; continue }
            let lower = piece.lowercased()
            if start > 1, c[start - 1] == 45, (97...122).contains(c[start - 2]), ends(lower[...]) { // "sprint-ийн" is "sprintiin", "API-ийн" keeps its line
                out.removeLast(); let before = String(out.suffix(2)); out.removeLast(before.count); out += behind(before, lower, style); continue
            }
            var made: String?
            if let sounds, j + 1 < c.count, c[j] == 32, cyrillic(c[j + 1]) { // "вэйт лист" is "waitlist"
                var k = j + 1; while k < c.count && cyrillic(c[k]) { k += 1 }
                if let both = sounds.two(lower, String(decoding: c[(j + 1)..<k], as: UTF16.self).lowercased()) { made = behind(both.word, both.ending, style); i = k }
            }
            let w = made ?? word(lower, name: piece.first!.isUppercase && within(c, start), style)
            if piece.count > 1 && piece == piece.uppercased() { out += w.uppercased() }
            else if piece.first!.isUppercase && w == w.lowercased() { out += w.prefix(1).uppercased() + w.dropFirst() }
            else { out += w }
        }
        return out
    }
    /// Not at the beginning of a sentence.
    private static func within(_ c: [UInt16], _ at: Int) -> Bool {
        var at = at; while at > 0, " \"'«(".utf16.contains(c[at - 1]) { at -= 1 }
        return at > 0 && !".!?\n".utf16.contains(c[at - 1])
    }
    /// What a finger slides for a word on the Latin keys: its letters, ө as u, never an English word.
    static func slid(_ word: String) -> String { letters(word.replacingOccurrences(of: "ө", with: "ү"), nil) }

    static func standard(_ unit: String) -> String {
        switch unit {
        case "ө": return "o"
        case "өө": return "oo"
        case "ы": return "ii"
        case "е": return "e"
        case "еэ": return "ee"
        case "яа": return "ya"
        case "юу": return "yu"
        case "щ": return "sh"
        case "ь": return "i"
        default: return spellings[unit]?[0].string ?? unit
        }
    }
}
