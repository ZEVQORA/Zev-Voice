import Foundation

/// Emoji by a word, Mongolian, English or Mongolian in Latin letters: shared/emojifind.tsv, on the phone. The same as Find.java.
public final class Find {
    /// `words`: everyday ones, those of its name, others. `sounds`: the same by their sound, made when Latin letters first ask for them.
    private final class One {
        let emoji: String, words: [[String]]
        lazy var sounds: [[(word: String, key: String)]] = words.map { part in part.filter { Translit.hasCyrillic($0) }.map { ($0, Translit.key(ofCyrillic: $0)) } }
        init(_ e: String, _ w: [[String]]) { emoji = e; words = w }
    }
    private let all: [One]
    public init(_ text: String) {
        all = text.split(separator: "\n").compactMap { line in
            let p = line.split(separator: "\t", omittingEmptySubsequences: false)
            guard !line.hasPrefix("#"), p.count == 4 else { return nil }
            return One(String(p[0]), p.dropFirst().map { $0.split(separator: " ").map(String.init) })
        }
    }
    /// The best first. A word with an ending that is not in the list is tried without its last letters.
    public func find(_ said: String, _ most: Int) -> [String] {
        var q = said.lowercased().split(whereSeparator: \.isWhitespace).map(String.init)
        guard !q.isEmpty else { return [] }
        while true {
            var by = [[String]](repeating: [], count: 15 * q.count + 1)
            let sounds: [[String]] = q.map { $0.count < 3 || Translit.hasCyrillic($0) ? [] : Translit.keys(ofLatin: $0) }
            for o in all {
                var score = 0
                for i in q.indices { guard let s = Self.rank(o, q[i], sounds[i]) else { score = -1; break }; score += s }
                if score >= 0 { by[score].append(o.emoji) }
            }
            let out = Array(by.joined().prefix(most)), last = q[q.count - 1]
            if !out.isEmpty || last.count < 4 { return out }
            q[q.count - 1] = String(last.dropLast())
        }
    }
    /// 0: the first everyday word of this emoji. 1 to 3: a whole word. 4 to 6: a whole word, spelled in Latin letters. 7 to 9: how a word begins. 10 to 12: how it begins, by its sound. 13 to 15: only the consonants are the same.
    private static func rank(_ o: One, _ w: String, _ sounds: [String]) -> Int? {
        if o.words[0].first == w { return 0 }
        for i in 0..<3 where o.words[i].contains(w) { return 1 + i }
        if !sounds.isEmpty { let latin = Array(w.utf16); for i in 0..<3 where o.sounds[i].contains(where: { sounds.contains($0.key) && Translit.cost(latin, $0.word, nil, 10) <= 10 }) { return 4 + i } }
        for i in 0..<3 where o.words[i].contains(where: { $0.hasPrefix(w) }) { return 7 + i }
        if !sounds.isEmpty, w.count > 3 { let long = sounds.filter { $0.count > 2 }; for i in 0..<3 where o.sounds[i].contains(where: { x in long.contains { x.key.hasPrefix($0) } }) { return 10 + i } }
        if !sounds.isEmpty { for i in 0..<3 where o.sounds[i].contains(where: { sounds.contains($0.key) }) { return 13 + i } }
        return nil
    }
}
