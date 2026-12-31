import Foundation

/// What went through Zev lately: what the user put in or had answered. In memory only, for an hour; what they pinned stays on
/// this phone. Same as Clips.java. iOS lets a keyboard read the clipboard only after a tap, so nothing gets here by itself.
public struct Clips: Sendable {
    public static let most = 20, life = 3600.0
    public struct Clip: Equatable, Identifiable, Sendable { public let text: String; public let at: Double; public var pinned: Bool; public var id: String { text } }
    private var all: [Clip] = []
    public init(pinned: [String] = []) { all = pinned.map { Clip(text: $0, at: 0, pinned: true) } }

    public mutating func add(_ text: String, now: Double = Date().timeIntervalSince1970) {
        guard !text.allSatisfy(\.isWhitespace), text.utf16.count <= 20_000 else { return }
        let pinned = all.contains { $0.text == text && $0.pinned }
        all.removeAll { $0.text == text }; all.insert(Clip(text: text, at: now, pinned: pinned), at: 0)
    }
    /// The pinned ones first, then the newest.
    public mutating func list(now: Double = Date().timeIntervalSince1970) -> [Clip] {
        let pinned = all.filter(\.pinned), rest = all.filter { !$0.pinned && now - $0.at <= Clips.life && now > $0.at - 60 }.prefix(Clips.most)
        all.removeAll { c in !c.pinned && !rest.contains(c) }
        return pinned + rest
    }
    /// False when there is no room for one more.
    @discardableResult public mutating func pin(_ text: String, _ on: Bool) -> Bool {
        guard let i = all.firstIndex(where: { $0.text == text }), !on || all.filter(\.pinned).count < Clips.most else { return false }
        all[i].pinned = on; return true
    }
    public mutating func drop(_ text: String) { all.removeAll { $0.text == text } }
    public var pinned: [String] { all.filter(\.pinned).map(\.text) }

    private static let risks = ["://", "www.", ".com", ".mn", "₮", "төгрөг", "мөнгө", "шилжүүл", "зээл", "хожсон", "хожлоо", "хонжвор", "нууц үг", "карт", "банк", "mungu", "mongo ", "shiljuul", "zeel", "password", "bitcoin", "crypto", "крипто", "prize", "loan", "bank"]
    /// Money, a link, a code or an account number in it: worth the button «Залилан шалгах». shared/risky.tsv
    public static func risky(_ text: String) -> Bool {
        let s = text.lowercased(); guard s.split(whereSeparator: \.isWhitespace).count > 3 else { return false }
        if risks.contains(where: s.contains) { return true }
        var run = 0; for c in s.unicodeScalars { run = (48...57).contains(c.value) ? run + 1 : 0; if run == 8 { return true } }
        return false
    }
    /// Written in another language: worth a button that turns it into Mongolian. A link, a code or one word is not.
    public static func foreign(_ text: String) -> Bool {
        let s = text.trimmingCharacters(in: .whitespacesAndNewlines), letters = s.unicodeScalars.filter(\.properties.isAlphabetic)
        if letters.contains(where: { (0x400...0x52f).contains($0.value) }) || !s.contains(where: \.isWhitespace) && ["://", "www.", "@"].contains(where: s.lowercased().contains) { return false }
        return letters.contains { $0.value > 0x24f } || s.split(whereSeparator: { !$0.isLetter }).filter { $0.count > 1 }.count > 1
    }
    /// Two words or more: enough text to mend.
    public static func several(_ text: String) -> Bool { text.split(whereSeparator: { !$0.isLetter }).count > 1 }
}
