import Foundation

/// Key positions and long-press letters, on the grid of Apple's own keyboards. Mongolian has the standard rows of twelve,
/// as on Android and on computers: they fill the width and every letter is exactly as wide as the others. ё is under е and ъ under ь. Key areas touch, so no tap falls between keys.
public enum Keys {
    public enum Page { case mn, en, numbers, more, emoji }
    public enum Kind { case text, shift, delete, space, enter, page, language, emoji, globe }
    public struct Key: Equatable {
        public let kind: Kind; public let text: String; public let more: [String]
        public var x = 0.0, y = 0.0, width = 0.0, height = 0.0
        /// Room at the sides that types this key but is not drawn: "a" and "l" look like the others and reach to the edge.
        public var before = 0.0, after = 0.0
        init(_ kind: Kind, _ text: String, _ more: [String] = []) { self.kind = kind; self.text = text; self.more = more }
        func moved(_ from: Double, _ to: Double) -> Key { var k = self; let s = (to - from) / width; k.x = from; k.width = to - from; k.before *= s; k.after *= s; return k }
        public func contains(_ px: Double, _ py: Double) -> Bool { px >= x && px < x + width && py >= y && py < y + height }
    }
    static let rows: [Page: [String]] = [
        .mn: ["фцужэнгшүзкъ", "йыбөахролдпе", "ячёсмитьвю"], .en: ["qwertyuiop", "asdfghjkl", "zxcvbnm"],
        .numbers: ["1234567890", "-/:;()₮&@\"", ".,?!'"], .more: ["[]{}#%^*+=", "_\\|~<>$€£•", ".,?!'"],
    ]
    private static let digits = "1234567890"
    private static let samsung: [Page: [String]] = [.numbers: ["+×÷=/_<>[]", "!@#₮%^&*()", "-'\":;,?"], .more: ["`~\\|{}€£¥$", "°•○●□■♤♡◇♧", "☆▪¤《》¡¿"]]
    static let long: [String: String] = ["ш": "щ", "е": "ё", "ь": "ъ", "у": "ү", "о": "ө", "ү": "у", "ө": "о", "и": "й", "q": "1", "w": "2", "e": "3 é", "r": "4",
        "t": "5", "y": "6", "u": "7 ü ү", "i": "8", "o": "9 ö ө", "p": "0", "a": "á", "s": "ş", "c": "ç", "n": "ñ", ".": ", ? ! … :", "?": "¿", "!": "¡",
        "-": "– —", "'": "’ ‘", "\"": "« » “ ”", "₮": "$ € ¥", "0": "°"]
    /// Pages of emoji and signs, three rows each: shared/emoji.tsv, those for the user's age. One page until that is read.
    nonisolated(unsafe) public static var emoji: [[String]] = [["😂 😊 😍 😅 😭 👍 🙏 🎉", "❤️ 🔥 👏 💪 😎 🤔 🙄 😴", "✅ 💯 👌 👋 🎂 🌹 ☕"]]
    public static func pages(_ tsv: String, age: Int) -> [[String]] {
        tsv.split(separator: "\n").compactMap { line in
            let p = line.split(separator: "\t").map(String.init)
            guard !line.hasPrefix("#"), p.count == 4, p[0] == "*" || p[0].contains(String(age)) else { return nil }
            return Array(p[1...])
        }
    }
    static func key(_ t: String) -> Key { Key(.text, t, long[t]?.split(separator: " ").map(String.init) ?? []) }

    /// `row`: the height of four rows; Samsung's five share the same room. `globe`: iOS asks some phones to show a key for the next keyboard.
    public static func layout(_ page: Page, emoji set: Int = 0, width: Double, top: Double, row: Double, globe: Bool = false, form: KeyForm = KeyForm()) -> [Key] {
        let keys = build(page, emoji: set, width: width, top: top, row: row, globe: globe, make: form.make)
        return form.place == 0 ? keys : arrange(keys, form.place, width)
    }
    /// Moves a finished layout: two halves for two thumbs (1), or everything towards the left (2) or right (3) hand. A touch in the gap goes to the nearest key.
    static func arrange(_ keys: [Key], _ place: Int, _ width: Double) -> [Key] {
        let split = place == 1, k = split ? 0.82 : 0.8, gap = width * (1 - k), middle = width / 2
        var out: [Key] = []
        for a in keys {
            let from = a.x * k, to = (a.x + a.width) * k
            if split && a.kind == .space { out.append(a.moved(from, middle * k)); out.append(a.moved(middle * k + gap, to + gap)); continue } // one under each thumb
            let shift: Double = place == 3 || split && a.x + a.width / 2 > middle ? gap : 0
            out.append(a.moved(from + shift, to + shift))
        }
        return out
    }
    private static func build(_ page: Page, emoji set: Int, width: Double, top: Double, row room: Double, globe: Bool, make: Int) -> [Key] {
        let like = make == KeyForm.samsung && page != .emoji, h = like ? room * 4 / 5 : room, foot = like ? 4 : 3
        var out: [Key] = []
        func add(_ k: Key, _ a: Double, _ b: Double, _ r: Int) { var k = k; k.x = a; k.width = b - a; k.y = top + Double(r) * h; k.height = h; out.append(k) }
        func bottom(_ keys: [(Key, Double)]) {
            let total = keys.reduce(0) { $0 + $1.1 }; var x = 0.0
            for (i, k) in keys.enumerated() { let end = i == keys.count - 1 ? width : x + k.1 / total * width; add(k.0, x, end, foot); x = end }
        }
        let next = globe ? [(Key(.globe, "🌐"), 0.1)] : []
        if page == .emoji {
            for r in 0..<3 {
                let page = emoji[set % emoji.count].map { $0.split(separator: " ").map(String.init) }, row = page[r]
                let each = width / Double(r == 2 ? row.count + 1 : max(row.count, min(8, page.map(\.count).max() ?? 8)))
                for (i, t) in row.enumerated() { add(Key(.text, t), Double(i) * each, Double(i + 1) * each, r) }
                if r == 2 { add(Key(.delete, "⌫"), Double(row.count) * each, width, r) }
            }
            bottom([(Key(.page, "АБВ"), 0.13)] + next + [(Key(.emoji, "‹"), 0.13), (Key(.space, " "), 0.44), (Key(.emoji, "›"), 0.13), (Key(.enter, "\n"), 0.17)])
            return out
        }
        let letters = page == .mn || page == .en, unit = width / (page == .mn ? 12 : 10)
        let rows: [String] = like ? [digits] + (letters ? rows[page]! : samsung[page]!) : rows[page]!
        for (r, line) in rows.enumerated() {
            let row = line.map(String.init), n = Double(row.count), last = r == rows.count - 1, number = like && r == 0
            let side = last ? max(unit, (width - n * (letters || like ? unit : unit * 1.4)) / 2) : 0
            let each = last ? (width - 2 * side) / n : number ? width / 10 : unit, x = last ? side : (width - each * n) / 2
            if last { add(letters ? Key(.shift, "⇧") : Key(.page, page == .numbers ? "#+=" : "123"), 0, side, r) }
            for (i, t) in row.enumerated() {
                var k = number ? Key(.text, t) : key(t); let edge = !last && x > 0
                k.before = edge && i == 0 ? x : 0; k.after = edge && i == row.count - 1 ? x : 0
                add(k, !last && i == 0 ? 0 : x + Double(i) * each, i == row.count - 1 ? (last ? width - side : width) : x + Double(i + 1) * each, r)
            }
            if last { add(Key(.delete, "⌫"), width - side, width, r) }
        }
        let pages = Key(.page, letters ? "123" : "АБВ"), smile = Key(.emoji, "😊"), language = Key(.language, "МН"), space = Key(.space, " "), enter = Key(.enter, "\n")
        if like { bottom([(pages, 0.14)] + next + [(smile, 0.1), (language, 0.11), (key(","), 0.09), (space, 0.33), (key("."), 0.09), (enter, 0.14)]) }
        else if make == KeyForm.zev { bottom([(pages, 0.13)] + next + [(language, 0.11), (smile, 0.1), (space, 0.4), (key("."), 0.09), (enter, 0.17)]) }
        else { bottom([(Key(.page, letters ? "123" : "АБВ"), 0.125)] + next + [(Key(.emoji, "😊"), 0.115), (Key(.language, "МН"), 0.115), (Key(.space, " "), 0.42), (Key(.enter, "\n"), 0.225)]) }
        return out
    }
    public static func at(_ keys: [Key], _ x: Double, _ y: Double) -> Key? {
        func far(_ k: Key) -> Double { let dx = max(0, k.x - x, x - k.x - k.width), dy = max(0, k.y - y, y - k.y - k.height); return dx * dx + dy * dy }
        return keys.first { $0.contains(x, y) } ?? keys.min { far($0) < far($1) }
    }
}
