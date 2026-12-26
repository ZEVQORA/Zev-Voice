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
        public func contains(_ px: Double, _ py: Double) -> Bool { px >= x && px < x + width && py >= y && py < y + height }
    }
    static let rows: [Page: [String]] = [
        .mn: ["фцужэнгшүзкъ", "йыбөахролдпе", "ячёсмитьвю"], .en: ["qwertyuiop", "asdfghjkl", "zxcvbnm"],
        .numbers: ["1234567890", "-/:;()₮&@\"", ".,?!'"], .more: ["[]{}#%^*+=", "_\\|~<>$€£•", ".,?!'"],
    ]
    static let long: [String: String] = ["ш": "щ", "е": "ё", "ь": "ъ", "у": "ү", "о": "ө", "ү": "у", "ө": "о", "и": "й", "q": "1", "w": "2", "e": "3 é", "r": "4",
        "t": "5", "y": "6", "u": "7 ü ү", "i": "8", "o": "9 ö ө", "p": "0", "a": "á", "s": "ş", "c": "ç", "n": "ñ", ".": ", ? ! … :", "?": "¿", "!": "¡",
        "-": "– —", "'": "’ ‘", "\"": "« » “ ”", "₮": "$ € ¥", "0": "°"]
    public static let emoji: [[String]] = [
        ["😂 🤣 😊 😍 😘 😁 😅 😉", "😭 😢 😔 😎 🤔 😏 🙄 😴", "👍 🙏 👏 💪 🔥 🎉 ❤️"], ["😀 😃 😄 😆 😋 😜 🤪 🤗", "😇 🙂 🙃 😌 🤩 🤓 🤭 🤫", "😳 😱 😨 😰 😓 😩 😤"],
        ["😠 😡 🤬 😒 😑 😐 😬 😷", "🤒 🤢 🤮 🤯 💀 👻 🤡 💩", "👌 ✌️ 🤞 🤙 👋 🤝 🙌"], ["💔 💕 💖 💙 💚 💛 💜 🖤", "🌹 🌸 🌞 🌙 ⭐ ✨ ⚡ 🌈", "🎂 🎁 🎈 🏆 🎵 📚 💯"],
        ["☕ 🍺 🍕 🍔 🍜 🍖 🍎 🍰", "🐴 🐺 🐶 🐱 🐑 🐫 🦅 🐻", "🚗 🚌 🏠 💻 📱 💰 ✅"]]
    static func key(_ t: String) -> Key { Key(.text, t, long[t]?.split(separator: " ").map(String.init) ?? []) }

    /// `globe`: iOS asks some phones to show a key for the next keyboard.
    public static func layout(_ page: Page, emoji set: Int = 0, width: Double, top: Double, row h: Double, globe: Bool = false) -> [Key] {
        var out: [Key] = []
        func add(_ k: Key, _ a: Double, _ b: Double, _ r: Int) { var k = k; k.x = a; k.width = b - a; k.y = top + Double(r) * h; k.height = h; out.append(k) }
        func bottom(_ keys: [(Key, Double)]) {
            let total = keys.reduce(0) { $0 + $1.1 }; var x = 0.0
            for (i, k) in keys.enumerated() { let end = i == keys.count - 1 ? width : x + k.1 / total * width; add(k.0, x, end, 3); x = end }
        }
        let next = globe ? [(Key(.globe, "🌐"), 0.1)] : []
        if page == .emoji {
            for r in 0..<3 {
                let row = emoji[set][r].split(separator: " ").map(String.init), each = width / 8
                for (i, t) in row.enumerated() { add(Key(.text, t), Double(i) * each, Double(i + 1) * each, r) }
                if r == 2 { add(Key(.delete, "⌫"), Double(row.count) * each, width, r) }
            }
            bottom([(Key(.page, "АБВ"), 0.13)] + next + [(Key(.emoji, "‹"), 0.13), (Key(.space, " "), 0.44), (Key(.emoji, "›"), 0.13), (Key(.enter, "\n"), 0.17)])
            return out
        }
        let letters = page == .mn || page == .en, rows = rows[page]!, unit = width / Double(max(10, rows[0].count))
        for (r, line) in rows.enumerated() {
            let row = line.map(String.init), n = Double(row.count), last = r == 2
            let side = last ? max(unit, (width - n * (letters ? unit : unit * 1.4)) / 2) : 0
            let each = last ? (width - 2 * side) / n : unit, x = last ? side : (width - each * n) / 2
            if last { add(letters ? Key(.shift, "⇧") : Key(.page, page == .numbers ? "#+=" : "123"), 0, side, r) }
            for (i, t) in row.enumerated() {
                var k = key(t); let edge = !last && x > 0
                k.before = edge && i == 0 ? x : 0; k.after = edge && i == row.count - 1 ? x : 0
                add(k, !last && i == 0 ? 0 : x + Double(i) * each, i == row.count - 1 ? (last ? width - side : width) : x + Double(i + 1) * each, r)
            }
            if last { add(Key(.delete, "⌫"), width - side, width, r) }
        }
        bottom([(Key(.page, letters ? "123" : "АБВ"), 0.125)] + next + [(Key(.emoji, "😊"), 0.115), (Key(.language, "МН"), 0.115), (Key(.space, " "), 0.42), (Key(.enter, "\n"), 0.225)])
        return out
    }
    public static func at(_ keys: [Key], _ x: Double, _ y: Double) -> Key? {
        func far(_ k: Key) -> Double { let dx = max(0, k.x - x, x - k.x - k.width), dy = max(0, k.y - y, y - k.y - k.height); return dx * dx + dy * dy }
        return keys.first { $0.contains(x, y) } ?? keys.min { far($0) < far($1) }
    }
}
