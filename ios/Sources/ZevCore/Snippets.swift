import Foundation

/// "миний хаяг" is said, the whole address goes in. The texts stay on the phone: unlike the user's own words they are never
/// sent to the recognizer. Same as snippets.rs and Snippets.java: all three run shared/snippets.tsv.
public struct Snippets: Codable, Equatable, Sendable {
    public struct One: Codable, Equatable, Hashable, Sendable { public let say: String, write: String }
    public static let most = 100
    /// Where a snippet will stand while the rest of the text gets the user's style. No text has these characters.
    private static let first: UInt32 = 0xE000
    public private(set) var all: [One] = []
    public init() {}

    /// The same words again replace what they said before.
    @discardableResult public mutating func add(_ say: String, _ write: String) -> Bool {
        let a = say.split(whereSeparator: \.isWhitespace).joined(separator: " "), b = write.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !b.isEmpty, a.count <= 60, b.count <= 1000, a.contains(where: { $0.isLetter || $0.isNumber }) else { return false }
        all.removeAll { $0.say.lowercased() == a.lowercased() }; guard all.count < Self.most else { return false }
        all.append(One(say: a, write: b)); return true
    }
    public mutating func remove(_ one: One) { all.removeAll { $0 == one } }

    /// Puts a mark where each snippet was said, as whole words and whatever the capitals. The longest one first.
    public func mark(_ text: String) -> String {
        guard !all.isEmpty else { return text }
        var out = text
        for i in all.indices.sorted(by: { all[$0].say.count > all[$1].say.count }) {
            let find = all[i].say.split(separator: " ").map { NSRegularExpression.escapedPattern(for: String($0)) }.joined(separator: "\\s+")
            out = out.replacingOccurrences(of: "(?<![\\p{L}\\p{N}])" + find + "(?![\\p{L}\\p{N}])", with: String(Character(UnicodeScalar(Self.first + UInt32(i))!)), options: [.regularExpression, .caseInsensitive])
        }
        // Nothing else was said: no full stop after an address or an account number.
        let said = out.unicodeScalars.filter { CharacterSet.alphanumerics.contains($0) || at($0) != nil }
        if said.count == 1, let one = said.first, at(one) != nil { return String(Character(one)) }
        return out
    }
    private func at(_ s: UnicodeScalar) -> Int? { s.value >= Self.first && s.value < Self.first + UInt32(all.count) ? Int(s.value - Self.first) : nil }
    /// The texts themselves in place of the marks.
    public func fill(_ text: String) -> String {
        guard !all.isEmpty else { return text }
        var out = ""
        for s in text.unicodeScalars { if let i = at(s) { out += all[i].write } else { out.unicodeScalars.append(s) } }
        return out
    }
}
