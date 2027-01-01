import Foundation

/// An English word written in Mongolian letters is known by how it sounds: "вэйт лист" is "waitlist", "роудмап" is "roadmap".
/// No list of spellings could hold them all, so the letters become sounds and are compared with the sounds of 12,000 words
/// (shared/sounds.tsv, tools/english/sounds.py). A Mongolian word, with or without an ending, is never changed.
/// A port of Sounds.java: both run shared/heard.tsv, and so do the desktop and the server.
final class Sounds: @unchecked Sendable {
    typealias Found = (word: String, ending: String)
    private struct Word { let text: String; let sound: [UInt8]; let common: Int }
    private static let letters = Dictionary(uniqueKeysWithValues: zip("абвгдежзийклмнопрстуфхцчшщыэюяёөү".utf16, "abvgdejziiklmnoprstufhscxxieuaooou".utf8))
    private static let soft = Dictionary(uniqueKeysWithValues: zip("dgzvpjx".utf8, "tksbbcc".utf8)), vowels = Set("aeiou".utf8), dropped = Set("aeiouh".utf8), weak = Set("hrn".utf8)
    private static let near = Set("bp dt gk sz bv fp xs cj xj cx jz gh kh mn zx vu tc ts".split(separator: " ").flatMap { p -> [Int] in let c = Array(p.utf8).map(Int.init); return [c[0] << 8 | c[1], c[1] << 8 | c[0]] })
    /// Letters and groups of letters that hardly stand in a word of our own.
    private static let foreign = try! NSRegularExpression(pattern: "[кфпщ]|^[вр]|^[бвгджзйклмнпрстфхцчшщ]{2}|эй.|оу|ау|айл|шн|инг|[бвгджзклмнпрстфхцчш][вйлмнр]$")
    private static let most = 17, pair = 14, listed = 105 // hundredths: 0 is the same sound, 100 nothing alike

    private var bones: [[UInt8]: [Word]] = [:], known: [String: Found?] = [:]
    private let common: [String: Int], begins: (String) -> Bool, lock = NSLock()

    /// `common`: how common each Mongolian word is. `begins`: whether some Mongolian word begins like this.
    init(_ file: Data, common: [String: Int], begins: @escaping (String) -> Bool) {
        self.common = common; self.begins = begins; bones.reserveCapacity(9_000)
        for line in file.split(separator: 10) {
            let p = line.split(separator: 9); guard p.count == 3, let n = Int(String(decoding: p[1], as: UTF8.self)) else { continue }
            let text = String(decoding: p[0], as: UTF8.self)
            for s in p[2].split(separator: 32) { let sound = Array(s); bones[Self.bone(sound), default: []].append(Word(text: text, sound: sound, common: n)) }
        }
    }

    static func sound(_ word: String) -> [UInt8] {
        var out: [UInt8] = []; for c in word.utf16 { if let l = letters[c], out.last != l { out.append(l) } }; return out
    }
    /// Only the consonants, and those that are easily mixed up as one.
    private static func bone(_ sound: [UInt8]) -> [UInt8] {
        var out: [UInt8] = []; for c in sound where !dropped.contains(c) { let l = soft[c] ?? c; if out.last != l { out.append(l) } }; return out
    }
    private static func gap(_ c: UInt8) -> Int { vowels.contains(c) ? 35 : weak.contains(c) ? 50 : 80 }
    static func apart(_ a: [UInt8], _ b: [UInt8]) -> Int {
        var row = [0]; for y in b { row.append(row.last! + gap(y)) }
        for x in a {
            var next = [row[0] + gap(x)]
            for (j, y) in b.enumerated() {
                let change = x == y ? 0 : vowels.contains(x) && vowels.contains(y) ? 30 : near.contains(Int(x) << 8 | Int(y)) ? 45 : 100
                next.append(min(row[j] + change, row[j + 1] + gap(x), next[j] + gap(y)))
            }
            row = next
        }
        return row.last! * 2 / (a.count + b.count)
    }

    private func nearest(_ sound: [UInt8], _ most: Int, _ name: Bool) -> (word: String, apart: Int)? {
        let b = Self.bone(sound); guard sound.count > 2, b.count > 1, let all = bones[b] else { return nil }
        var most = most, best: String?
        for w in all where !name || w.common == Self.listed {
            let d = Self.apart(sound, w.sound) + (140 - w.common) / 8
            if d < most { most = d; best = w.text }
        }
        return best.map { ($0, most) }
    }
    private static func foreign(_ w: String) -> Bool { foreign.firstMatch(in: w, range: NSRange(location: 0, length: w.utf16.count)) != nil }
    /// A Mongolian word, with or without an ending.
    func own(_ w: String) -> Bool {
        let size = w.count
        for i in stride(from: size, to: 1, by: -1) {
            if let n = common[String(w.prefix(i))], i == size || (i > 3 || n > 70) && Translit.ends(w.dropFirst(i), 2) { return true }
        }
        return size > 4 && !Self.foreign(w) && begins(String(w.prefix(4)))
    }
    private func kept(_ key: String, _ make: () -> Found?) -> Found? {
        lock.lock(); defer { lock.unlock() }
        if let had = known[key] { return had }
        if known.count > 2000 { known.removeAll(keepingCapacity: true) }
        let made = make(); known[key] = .some(made); return made
    }

    /// `name`: a capital inside the sentence, so only a word that was listed by hand.
    func one(_ w: String, name: Bool) -> Found? {
        kept(name ? "^" + w : w) {
            if own(w) { return nil }
            var least = 99, r: Found?; let size = w.count
            for i in stride(from: size, to: 2, by: -1) {
                let stem = String(w.prefix(i)), end = w.dropFirst(i), more = end.isEmpty ? 0 : 2
                if more > 0, i < 4 || !Translit.ends(end) || own(stem) { continue }
                guard let n = nearest(Self.sound(stem), Self.most - (Self.foreign(stem) ? 0 : 9) - (i < 5 ? 3 : 0) - more, name), n.apart + more < least else { continue }
                least = n.apart + more; r = (n.word, String(end))
            }
            return r
        }
    }
    /// Two words that are one in English.
    func two(_ a: String, _ b: String) -> Found? {
        kept(a + " " + b) {
            if a.count < 3 || own(a) && own(b) { return nil }
            var least = 99, r: Found?
            for i in stride(from: b.count, to: 2, by: -1) {
                let end = b.dropFirst(i), more = end.isEmpty ? 0 : 2
                if more > 0, !Translit.ends(end) { continue }
                guard let n = nearest(Self.sound(a + b.prefix(i)), Self.pair - more, false), n.word.count > 6, n.apart + more < least else { continue }
                least = n.apart + more; r = (n.word, String(end))
            }
            return r
        }
    }
}
