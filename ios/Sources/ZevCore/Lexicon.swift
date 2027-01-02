import Foundation

/// Offline word knowledge, read-only after loading. A port of Lexicon.java over the same shared/*.tsv files.
public final class Lexicon: @unchecked Sendable {
    public struct Word { public let text: String; public let score: Double; public let english: Bool }
    private static let scale = 184.0, cost = 2.8, english = 10.0, context = 26.0

    private var mn: [String: Int] = [:], en: [String: Int] = [:], pairs: [String: Int] = [:], chat: [String: String] = [:]
    /// The same by meaning, as they stand in the file: its short forms, the usual one first.
    private var shorts: [(meant: String, forms: [String])] = []
    private var byKey: [String: [String]] = [:], after: [String: [String]] = [:], mnSorted: [String] = [], enSorted: [String] = []
    /// Of the sorted words: looking up thousands of them held the first letter up.
    private var mnScore: [Int] = [], enScore: [Int] = [], mnLong: [Int] = []

    public init(words: Data, chat chatWords: Data, english: Data, sounds: Data) {
        mn.reserveCapacity(52_000); en.reserveCapacity(13_000); pairs.reserveCapacity(42_000)
        for line in words.split(separator: 10) {
            guard let a = line.firstIndex(of: 9), let z = line.lastIndex(of: 9), a < z, let score = Int(String(decoding: line[(z + 1)...], as: UTF8.self)) else { continue }
            let body = line[(a + 1)..<z], w = String(decoding: body, as: UTF8.self)
            switch line.first {
            case 109: mn[w] = score; byKey[Translit.key(ofCyrillic: w), default: []].append(w)
            case 101: en[w] = score
            default:
                pairs[w] = score
                if let t = body.firstIndex(of: 9) { after[String(decoding: body[..<t], as: UTF8.self), default: []].append(String(decoding: body[(t + 1)...], as: UTF8.self)) }
            }
        }
        mnSorted = mn.keys.sorted(by: Lexicon.before); enSorted = en.keys.sorted(by: Lexicon.before)
        mnLong = mnSorted.map(\.utf16.count); mnScore = mnSorted.map { mn[$0]! }; enScore = enSorted.map { en[$0]! }
        for line in String(decoding: chatWords, as: UTF8.self).split(separator: "\n") where !line.hasPrefix("#") {
            let p = line.split(separator: "\t"); if p.count == 2 { let forms = p[1].split(separator: " ").map(String.init); shorts.append((String(p[0]), forms)); for s in forms { chat[s] = String(p[0]) } }
        }
        var known: [String: String] = [:]
        for line in String(decoding: english, as: UTF8.self).split(separator: "\n") where !line.hasPrefix("#") {
            let p = line.split(separator: "\t"); if p.count == 2 { for s in p[1].split(separator: " ") { known[String(s)] = String(p[0]) } }
        }
        Translit.english = known
        Translit.proper = Dictionary(known.values.filter { $0 != $0.lowercased() }.map { ($0.lowercased(), $0) }, uniquingKeysWith: { a, _ in a })
        let sorted = mnSorted
        Translit.sounds = Sounds(sounds, common: mn) { start in
            var low = 0, high = sorted.count; while low < high { let mid = (low + high) / 2; if Lexicon.before(sorted[mid], start) { low = mid + 1 } else { high = mid } }
            return low < sorted.count && sorted[low].hasPrefix(start)
        }
    }
    private static func before(_ a: String, _ b: String) -> Bool { a.utf8.lexicographicallyPrecedes(b.utf8) }

    private func language(_ word: String, _ previous: String?) -> Double {
        // "шүү дээ" is as common as its rarer word.
        var s = Double(mn[word] ?? word.split(separator: " ").map { mn[String($0)] ?? 40 }.min() ?? 40)
        if let previous, let own = mn[previous], let pair = pairs[previous + "\t" + word] { s = max(s, Double(pair - own) + Lexicon.scale - 12) }
        return s
    }

    /// Best readings of a word typed in Latin letters. `previous` is the Cyrillic word before it.
    public func read(_ typed: String, previous: String? = nil, englishBefore: Bool = false, style: Style? = nil, max limit: Int = 3) -> [Word] {
        let s = typed.lowercased().replacingOccurrences(of: "'", with: "")
        guard Translit.latinWord(s) else { return [] }
        let known = chat[s]
        if known == "=" || chat[Lexicon.stem(s)] == "=" { return [Word(text: typed, score: 200, english: true)] }
        var found: [String: Double] = [:], order: [String] = []
        func put(_ w: String, _ score: Double) { if let had = found[w] { found[w] = Swift.max(had, score) } else { found[w] = score; order.append(w) } }
        if let known { put(known, language(known, previous) + 25) }
        func collect(_ s: String, _ extra: Double) {
            let latin = Array(s.utf16), most = Double(14 + 7 * latin.count)
            for key in Translit.keys(ofLatin: s) {
                for w in byKey[key] ?? [] where w.utf16.count <= 2 * latin.count + 3 {
                    let c = Translit.cost(latin, w, style, most)
                    if c <= most { put(w, language(w, previous) - Lexicon.cost * (c + extra)) }
                }
            }
        }
        collect(s, 0)
        // "medku", "bolkgui", "irehgu": spoken forms of -хгүй
        if s.count > 3, let r = s.range(of: "(?:k|h|q|kh)?(?:gui|gu|gv|gvi|guu|gue|guee|gvv|ugui)$|(?<=[a-z]{2})[kq]u+$", options: .regularExpression) {
            let no = s.replacingCharacters(in: r, with: "hgui"); if no != s { collect(no, 6) }
        }
        if found.isEmpty && s.count > 1 { put(Translit.byRule(s), 0) }
        var out = order.map { Word(text: $0, score: found[$0]! + (style?.chosen(s, $0) ?? 0), english: false) }
        if let e = en[typed.lowercased()] { out.append(Word(text: typed, score: Double(e) - Lexicon.english + (englishBefore ? Lexicon.context : previous != nil ? -Lexicon.context : 0), english: true)) }
        let ranked = out.enumerated().sorted { ($1.element.score, $0.offset) < ($0.element.score, $1.offset) }.map(\.element)
        return Array(ranked.prefix(limit))
    }

    /// "githubd", "slackaar": a name with a Mongolian ending stays a name.
    private static func stem(_ s: String) -> String {
        guard let r = s.range(of: "(?:[dt]|iin|iig|[td]?(?:aas|ees|oos)|aar|eer|oor|tai|tei|toi|ruu|luu|uud)$", options: .regularExpression) else { return s }
        let w = String(s[..<r.lowerBound]); return w.count > 4 ? w : s
    }

    /// Whole text, word by word with context. English words, numbers and symbols stay as typed.
    public func toCyrillic(_ text: String, style: Style? = nil) -> String {
        var out = "", previous: String?, english = false, rest = Substring(text)
        while let c = rest.first {
            let w = String(rest.prefix { $0.isLetter || $0 == "'" })
            if w.isEmpty { if ".!?\n".contains(c) { previous = nil; english = false }; out.append(c); rest = rest.dropFirst(); continue }
            rest = rest.dropFirst(w.count)
            guard let r = read(w, previous: previous, englishBefore: english, style: style, max: 1).first, !r.english else {
                out += w; english = Translit.latinWord(w); if Translit.hasCyrillic(w) { previous = w.lowercased() }; continue
            }
            out += Lexicon.caseLike(w, r.text); previous = r.text.split(separator: " ").last.map(String.init); english = false
        }
        return out
    }
    /// Mongolian typed in Latin letters, in Cyrillic. Nil: it is English or Cyrillic already. At least half of the words
    /// have to be Mongolian ones. Same as Lexicon.java.
    public func mongolian(_ text: String) -> String? {
        func words(_ s: String) -> [Substring] { s.split { !$0.isLetter } }
        let typed = words(text); if typed.contains(where: { Translit.hasCyrillic(String($0)) }) { return nil }
        let made = toCyrillic(text), latin = typed.filter { $0.count > 1 }.count
        let now = words(made).filter { $0.count > 1 && Translit.hasCyrillic(String($0)) }.count
        return now > 0 && now * 2 >= latin ? made : nil
    }
    static func caseLike(_ typed: String, _ word: String) -> String {
        guard let f = typed.first, f.isUppercase, !word.isEmpty else { return word }
        if typed.count > 1 && typed == typed.uppercased() { return word.uppercased() }
        return word.prefix(1).uppercased() + word.dropFirst()
    }

    public func complete(_ prefix: String, previous: String? = nil, max limit: Int = 3) -> [String] {
        let p = prefix.lowercased(), cyr = Translit.hasCyrillic(p), all = cyr ? mnSorted : enSorted, score = cyr ? mnScore : enScore
        func place(_ w: String) -> Int { var lo = 0, hi = all.count; while lo < hi { let mid = (lo + hi) / 2; if Lexicon.before(all[mid], w) { lo = mid + 1 } else { hi = mid } }; return lo }
        // Only the best few are kept: a first letter begins thousands of words. Of two equal ones the first in the alphabet comes first.
        var best: [(at: Int, score: Double)] = []
        func keep(_ i: Int, _ s: Double) {
            if let k = best.firstIndex(where: { $0.at == i }) { if best[k].score >= s { return }; best.remove(at: k) }
            var k = best.count; while k > 0, best[k - 1].score < s || best[k - 1].score == s && best[k - 1].at > i { k -= 1 }
            if k < limit { best.insert((i, s), at: k); if best.count > limit { best.removeLast() } }
        }
        let size = p.utf16.count, bytes = Array(p.utf8)
        func begins(_ w: String) -> Bool { w.utf8.starts(with: bytes) }
        func less(_ w: String) -> Double { 2.5 * Double(w.utf16.count - size) }
        var i = place(p)
        while i < all.count, begins(all[i]) { if all[i] != p { keep(i, Double(score[i]) - less(all[i])) }; i += 1 }
        // Only a word that is known to follow the one before can be worth more than that.
        if cyr, let previous, mn[previous] != nil { for w in after[previous] ?? [] where begins(w) && w != p {
            let i = place(w); if i < all.count, all[i] == w { keep(i, language(w, previous) - less(w)) }
        } }
        return best.map { Lexicon.caseLike(prefix, all[$0.at]) }
    }

    /// Known words one slip away from a word that is not known: a letter beside the right one, two that changed places, one too few or too many.
    /// Offered, never put in by itself.
    public func near(_ typed: String, previous: String? = nil, max limit: Int = 3) -> [String] {
        let s = Array(typed.lowercased()), cyr = Translit.hasCyrillic(typed), known = cyr ? mn : en, n = s.count
        guard n >= 4, known[String(s)] == nil, s.allSatisfy(\.isLetter) else { return [] }
        let rows = Keys.rows[cyr ? .mn : .en]!.map { Array($0) }, letters = rows.flatMap { $0 }; var spots: [Character: (Double, Int)] = [:], found: [String: Double] = [:]
        for (r, row) in rows.enumerated() { for (i, c) in row.enumerated() { spots[c] = (Double(i) - Double(row.count) / 2, r) } }
        func beside(_ a: Character, _ b: Character) -> Bool { guard let p = spots[a], let q = spots[b] else { return false }; return abs(p.0 - q.0) <= 1 && abs(p.1 - q.1) <= 1 }
        func add(_ w: [Character], _ cost: Double) { let w = String(w); if known[w] != nil { found[w] = Swift.min(found[w] ?? cost, cost) } }
        for i in 0...n {
            let first: Double = i == 0 ? 15 : 0, here = i < n ? s[i] : nil, last = i > 0 ? s[i - 1] : nil
            if i < n { var w = s; w.remove(at: i); add(w, first + (here == last ? 5 : 14)) }
            if i + 1 < n { var w = s; w.swapAt(i, i + 1); add(w, first + 5) }
            for c in letters {
                var w = s; w.insert(c, at: i); add(w, first + (c == last || c == here ? 5 : 12))
                if let here { w = s; w[i] = c; add(w, first + (beside(c, here) ? 8 : 20)) }
            }
        }
        var out: [Word] = []
        for (w, cost) in found { guard let often = known[w], Double(often) - cost > 25 else { continue }; out.append(Word(text: w, score: (cyr ? language(w, previous) : Double(often)) - cost, english: !cyr)) }
        out.sort { a, b in a.score != b.score ? a.score > b.score : Lexicon.before(a.text, b.text) }
        return out.prefix(limit).map { Lexicon.caseOf(typed, cyr ? $0.text : Translit.proper[$0.text] ?? $0.text) }
    }

    // MARK: what a word begun in Latin letters may become, in Latin letters

    /// Mongolian words that begin with what was typed: their place among the sorted ones, how many of their letters are typed, what is
    /// missing of the last spelling ("s" of "sh"), and how ө, ү, у, х and the like were spelled so far: "unu" goes on as "unuudur".
    private struct Way { let from: Int, to: Int, letters: Int, cost: Double, rest: String, habits: String }
    private func place(_ w: String, in all: [String]) -> Int { var lo = 0, hi = all.count; while lo < hi { let mid = (lo + hi) / 2; if Lexicon.before(all[mid], w) { lo = mid + 1 } else { hi = mid } }; return lo }
    private func ways(_ s: [UInt16], _ at: Int, _ word: String, _ from: Int, _ to: Int, _ cost: Double, _ silent: Bool, _ habits: String, _ style: Style?, _ out: inout [Way]) {
        if at == s.count { out.append(Way(from: from, to: to, letters: word.utf16.count, cost: cost, rest: "", habits: habits)); return }
        if out.count > 400 { return }
        for (unit, spelled) in Translit.spellings {
            if word.isEmpty, unit == "ы" || unit == "ь" || unit == "ъ" { continue } // no word begins with these
            let eases = style?.eases(Translit.pack(unit)); var range: (Int, Int)?
            for (k, one) in spelled.enumerated() {
                let t = one.text; if one.cost > 9 || t.isEmpty && (silent || one.cost > 6) { continue }
                let left = s.count - at, whole = t.count <= left && t.elementsEqual(s[at..<at + t.count]), part = !whole && t.count > left && t.prefix(left).elementsEqual(s[at...])
                if !whole && !part { continue }
                let c = cost + one.cost * (eases?[k] ?? 1); if c > Double(10 + 3 * s.count) { continue }
                let r = range ?? (place(word + unit, in: mnSorted), place(word + unit + "\u{FFFF}", in: mnSorted)); range = r; if r.0 >= r.1 { break }
                let first = unit.first!, twice = unit.count == 2 && unit.last == first
                let h = t.isEmpty || !Translit.habits.contains(first) ? habits : habits + String(first) + (twice ? String(one.string.prefix(1)) : one.string) + " "
                if part { out.append(Way(from: r.0, to: r.1, letters: word.utf16.count + unit.utf16.count, cost: c + 1, rest: String(decoding: t[left...], as: UTF16.self), habits: h)) }
                else { ways(s, at + t.count, word + unit, r.0, r.1, c, t.isEmpty, h, style, &out) }
            }
        }
    }
    /// The best few: word, score, and which way led to it. A word stands there once; of two equal ones the first in the alphabet comes first.
    private struct Best {
        var all: [(at: Int, score: Double, way: Int)] = []; let room: Int
        mutating func keep(_ i: Int, _ s: Double, _ way: Int) {
            if all.count == room, let worst = all.last, worst.score > s { return }
            if let k = all.firstIndex(where: { $0.at == i }) { if all[k].score >= s { return }; all.remove(at: k) }
            var k = all.count; while k > 0, all[k - 1].score < s || all[k - 1].score == s && all[k - 1].at > i { k -= 1 }
            if k < room { all.insert((i, s, way), at: k); if all.count > room { all.removeLast() } }
        }
    }
    /// English words, and Mongolian ones as this person spells them. Nothing in Cyrillic.
    public func latin(_ typed: String, previous: String? = nil, englishBefore: Bool = false, style: Style? = nil, max limit: Int = 3) -> [String] {
        let s = typed.lowercased(); guard Translit.latinWord(s) else { return complete(typed, max: limit) }
        let units = Array(s.utf16), size = units.count; var ways: [Way] = []; self.ways(units, 0, "", 0, mnSorted.count, 0, false, "", style, &ways)
        ways.sort { a, b in a.cost != b.cost ? a.cost < b.cost : a.letters != b.letters ? a.letters > b.letters : Lexicon.before(a.habits + a.rest, b.habits + b.rest) }
        var best = Best(room: limit * 3)
        for (n, y) in ways.enumerated() { for i in y.from..<y.to {
            let more = mnLong[i] - y.letters; if more > 0 || !y.rest.isEmpty { best.keep(i, Double(mnScore[i]) - 2.5 * Double(more) - Lexicon.cost * y.cost, n) }
        } }
        if let previous, mn[previous] != nil { for next in after[previous] ?? [] {
            let i = place(next, in: mnSorted); guard i < mnSorted.count, mnSorted[i] == next else { continue }
            for (n, y) in ways.enumerated() where i >= y.from && i < y.to {
                let more = mnLong[i] - y.letters; if more > 0 || !y.rest.isEmpty { best.keep(i, language(next, previous) - 2.5 * Double(more) - Lexicon.cost * y.cost, n) }
            }
        } }
        var all: [Word] = best.all.map { b in
            let y = ways[b.way], w = mnSorted[b.at], full = Translit.toLatin(w, style) // what was typed stays as it was typed
            return Word(text: full.lowercased().hasPrefix(s) ? full : s + y.rest + Translit.letters(String(w.dropFirst(y.letters)), style, y.habits), score: b.score, english: false)
        }
        // "bn": short forms that are no spelling of the whole word.
        if size > 1 { for (meant, forms) in shorts where meant != "=" {
            guard let form = forms.first(where: { f in f.hasPrefix(s) && f.count > s.count && !(chat[s] == meant && f.dropFirst(s.count).allSatisfy { $0 == s.last }) }) else { continue }
            if !Translit.toLatin(meant, style).hasPrefix(s) { all.append(Word(text: form, score: language(meant, previous) - 2.5 * Double(form.count - s.count), english: false)) }
        } }
        for own in style?.own(s) ?? [] { all.append(Word(text: own.spelling, score: language(own.meant, previous) + 20, english: false)) }
        let foreign = englishBefore ? Lexicon.context : previous != nil ? -Lexicon.context : 0, bytes = Array(s.utf8); best = Best(room: limit * 3); var i = place(s, in: enSorted)
        while i < enSorted.count, enSorted[i].utf8.starts(with: bytes) {
            let more = enSorted[i].utf16.count - size; if more > 0 { best.keep(i, Double(enScore[i]) - Lexicon.english + foreign - 2.5 * Double(more), 0) }; i += 1
        }
        all += best.all.map { Word(text: Translit.proper[enSorted[$0.at]] ?? enSorted[$0.at], score: $0.score, english: true) }
        all.sort { a, b in a.score != b.score ? a.score > b.score : Lexicon.before(a.text, b.text) }
        var out: [Word] = [], seen: Set<String> = [s]
        for w in all {
            let low = w.text.lowercased()
            if out.count < limit { if seen.insert(low).inserted { out.append(w) }; continue }
            if w.english || seen.contains(low) { continue }
            // Only English so far, and a Mongolian word is nearly as likely: it gets the last place.
            if out.allSatisfy(\.english), w.score > out[limit - 1].score - 12 { out[limit - 1] = w }; break
        }
        return out.map { Lexicon.caseOf(typed, $0.text) }
    }
    /// "iPhone" keeps its own capitals.
    static func caseOf(_ typed: String, _ word: String) -> String { word == word.lowercased() ? caseLike(typed, word) : word }
    public func next(_ previous: String?, max limit: Int = 3) -> [String] { Array((after[previous?.lowercased() ?? ""] ?? []).prefix(limit)) }
    func isMongolian(_ w: String) -> Bool { mn[w.lowercased()] != nil }
    public func isEnglish(_ w: String) -> Bool { en[w.lowercased()] != nil }

    // MARK: sliding over the letters (Glide)

    /// The ways of all words. Read-only once made.
    public final class Slides: @unchecked Sendable { let cyrillic: Glide, latin: Glide, short: [String]; init(_ c: Glide, _ l: Glide, _ s: [String]) { cyrillic = c; latin = l; short = s } }
    /// Set on the thread that types. Until then sliding writes nothing.
    public var slides: Slides?
    /// It takes a moment, so not on the main thread.
    public func makeSlides() -> Slides {
        let m = mnSorted.count, e = enSorted.count, sh = String("ш"), mine = mnScore.map(Int32.init)
        let c = Glide(count: m, path: { mnSorted[$0].contains("щ") ? mnSorted[$0].replacingOccurrences(of: "щ", with: sh) : mnSorted[$0] }, common: mine) // no key of its own
        let short = chat.keys.filter { chat[$0] != "=" && Translit.latinWord($0) }.sorted(by: Lexicon.before)
        let l = Glide(count: m + e + short.count, path: { $0 < m ? Translit.slid(mnSorted[$0]) : $0 < m + e ? enSorted[$0 - m] : short[$0 - m - e] },
                      common: mine + enScore.map { Int32($0) - Int32(Lexicon.english) } + short.map { Int32((mn[chat[$0]!] ?? 60) + 10) }) // "bna"
        return Slides(c, l, short)
    }
    /// Words the finger may have written, most likely first. `made` turns a Mongolian word on the Latin keys into what is to be written;
    /// a chat spelling comes with what it means.
    public func slide(_ way: Glide.Way, english: Bool, previous: String?, englishBefore: Bool = false, max limit: Int = 4, made: (_ word: String, _ meant: String?) -> String) -> [String] {
        guard let slides else { return [] }
        let m = mnSorted.count, e = enSorted.count; var follow: [Int: Double] = [:]
        if let previous, mn[previous] != nil { for w in after[previous] ?? [] {
            var lo = 0, hi = m; while lo < hi { let mid = (lo + hi) / 2; if Lexicon.before(mnSorted[mid], w) { lo = mid + 1 } else { hi = mid } }
            if lo < m, mnSorted[lo] == w { follow[lo] = language(w, previous) - Double(mnScore[lo]) }
        } }
        let foreign = englishBefore ? Lexicon.context : previous != nil ? -Lexicon.context : 0
        var out: [String] = []
        for f in (english ? slides.latin : slides.cyrillic).read(way, max: limit * 2, boost: { (follow[$0] ?? 0) + (english && $0 >= m && $0 < m + e ? foreign : 0) }) {
            let i = f.word, w = !english ? mnSorted[i] : i < m ? made(mnSorted[i], nil) : i < m + e ? enSorted[i - m] : made(slides.short[i - m - e], chat[slides.short[i - m - e]])
            if !out.contains(w), out.count < limit { out.append(w) }
        }
        return out
    }
}
