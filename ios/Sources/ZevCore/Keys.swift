import Foundation

/// Key positions and long-press letters, on the grid of Apple's own keyboards. Mongolian has the standard rows of twelve,
/// as on Android and on computers: they fill the width and every letter is exactly as wide as the others. ё is under е and ъ under ь. Key areas touch, so no tap falls between keys.
public enum Keys {
    public enum Page { case mn, en, numbers, more, emoji }
    /// An address needs a sign that the letters do not have: @ or /, beside the space bar.
    public enum Field { case text, email, web }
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
    static let long: [String: String] = ["ф": "1", "ц": "2", "у": "ү 3", "ж": "4", "э": "5", "н": "6", "г": "7", "ш": "щ 8", "ү": "у 9", "з": "0", "е": "ё", "ь": "ъ", "о": "ө", "ө": "о", "и": "й", "q": "1", "w": "2", "e": "3 é", "r": "4",
        "t": "5", "y": "6", "u": "7 ü ү", "i": "8", "o": "9 ö ө", "p": "0", "a": "á", "s": "ş", "c": "ç", "n": "ñ", ".": ", ? ! … :", "?": "¿", "!": "¡",
        "-": "– —", "'": "’ ‘", "\"": "« » “ ”", "₮": "$ € ¥", "0": "°"]
    /// What stands under each key at the bottom of the emoji page: what was used last, the groups of shared/emoji.tsv, and signs put together.
    /// As `Keys.java`: names in the file, what VoiceOver says. `icons` are the symbols iOS has for them.
    public static let groups = ["start", "people", "nature", "food", "sport", "travel", "things", "symbols", "flags", "signs"]
    public static let icons = ["clock", "face.smiling", "teddybear", "fork.knife", "soccerball", "car", "lightbulb", "heart", "flag", ""]
    public static let said = ["Сүүлд хэрэглэсэн", "Царай, хүн", "Амьтан, байгаль", "Хоол, унд", "Спорт, баяр", "Аялал, газар", "Эд зүйл", "Тэмдэгт", "Далбаа", "Чимэг тэмдэг"]
    nonisolated(unsafe) public static var emoji: [[String]] = groups.map { _ in [] }
    /// Everything of the file for the user's age, by group.
    public static func pages(_ tsv: String, age: Int) -> [[String]] {
        var out: [[String]] = groups.map { _ in [] }
        for line in tsv.split(separator: "\n") where !line.hasPrefix("#") {
            let p = line.split(separator: "\t").map(String.init)
            guard p.count == 3, let g = groups.firstIndex(of: p[0]), p[1] == "*" || p[1].contains(String(age)) else { continue }
            out[g] += p[2].split(separator: " ").map(String.init)
        }
        return out
    }
    public static let recent = 32
    /// The newest first, each once. `used` is what was used, `start` fills up.
    public static func recent(_ used: [String], _ start: [String]) -> [String] {
        var seen = Set<String>(); return Array((used + start).filter { seen.insert($0).inserted }.prefix(recent))
    }
    /// One emoji or sign, as if it had a key.
    public static func sign(_ t: String) -> Key { Key(.text, t) }
    static func key(_ t: String) -> Key { Key(.text, t, long[t]?.split(separator: " ").map(String.init) ?? []) }

    /// `row`: the height of four rows; Samsung's five share the same room. `globe`: iOS asks some phones to show a key for the next keyboard.
    /// `margin`: room at the sides where nothing is drawn, though it still types the key beside it. The emoji themselves scroll in a view of
    /// their own over three rows: of that page only the last row is here.
    public static func layout(_ page: Page, width: Double, top: Double, row: Double, globe: Bool = false, form: KeyForm = KeyForm(), margin: Double = 0, field: Field = .text) -> [Key] {
        let keys = build(page, width: width, top: top, row: row, globe: globe, make: form.make, field: field)
        if form.place != 0 && page != .emoji { return arrange(keys, form.place, width) }
        guard margin > 0 else { return keys }
        let k = (width - 2 * margin) / width
        return keys.map { a in
            let left = a.x < 0.01, right = a.x + a.width > width - 0.01
            var b = a.moved(margin + a.x * k, margin + (a.x + a.width) * k)
            if left { b.width += b.x; b.before += b.x; b.x = 0 }
            if right { b.after += width - b.x - b.width; b.width = width - b.x }
            return b
        }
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
    private static func build(_ page: Page, width: Double, top: Double, row room: Double, globe: Bool, make: Int, field: Field) -> [Key] {
        let like = make == KeyForm.samsung && page != .emoji, h = like ? room * 4 / 5 : room, foot = like ? 4 : 3
        var out: [Key] = []
        func add(_ k: Key, _ a: Double, _ b: Double, _ r: Int) { var k = k; k.x = a; k.width = b - a; k.y = top + Double(r) * h; k.height = h; out.append(k) }
        func bottom(_ keys: [(Key, Double)]) {
            let total = keys.reduce(0) { $0 + $1.1 }; var x = 0.0
            for (i, k) in keys.enumerated() { let end = i == keys.count - 1 ? width : x + k.1 / total * width; add(k.0, x, end, foot); x = end }
        }
        let next = globe ? [(Key(.globe, "🌐"), 0.1)] : []
        if page == .emoji {
            var row: [(Key, Double)] = [(Key(.page, "АБВ"), 0.11)]; row += next
            for g in groups { row.append((Key(.emoji, g), 0.078)) }
            row.append((Key(.delete, "⌫"), 0.11)); bottom(row)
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
        let sign: String? = !letters || field == .text ? nil : field == .email ? "@" : "/", also = sign.map { [(key($0), 0.09)] } ?? []
        if like { bottom([(pages, 0.14)] + next + [(smile, 0.1), (language, 0.11), (key(sign ?? ","), 0.09), (space, 0.33), (key("."), 0.09), (enter, 0.14)]) }
        else if make == KeyForm.zev { bottom([(pages, 0.13)] + next + [(language, 0.11), (smile, 0.1), (space, sign == nil ? 0.4 : 0.31)] + also + [(key("."), 0.09), (enter, 0.17)]) }
        else { bottom([(pages, 0.125)] + next + [(smile, 0.115), (language, 0.115), (space, sign == nil ? 0.42 : 0.24)] + also + (sign == nil ? [] : [(key("."), 0.09)]) + [(enter, 0.225)]) }
        return out
    }
    public static func at(_ keys: [Key], _ x: Double, _ y: Double) -> Key? {
        func far(_ k: Key) -> Double { let dx = max(0, k.x - x, x - k.x - k.width), dy = max(0, k.y - y, y - k.y - k.height); return dx * dx + dy * dy }
        return keys.first { $0.contains(x, y) } ?? keys.min { far($0) < far($1) }
    }
}
