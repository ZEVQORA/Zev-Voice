import Foundation

/// Offline word knowledge, read-only after loading. A port of Lexicon.java over the same shared/*.tsv files.
public final class Lexicon: @unchecked Sendable {
    public struct Word { public let text: String; public let score: Double; public let english: Bool }
    private static let scale = 184.0, cost = 2.8, english = 10.0, context = 26.0

    private var mn: [String: Int] = [:], en: [String: Int] = [:], pairs: [String: Int] = [:], chat: [String: String] = [:]
    private var byKey: [String: [String]] = [:], after: [String: [String]] = [:], mnSorted: [String] = [], enSorted: [String] = []
    /// Of the sorted words: looking up thousands of them held the first letter up.
    private var mnScore: [Int] = [], enScore: [Int] = []

    public init(words: Data, chat chatWords: Data, english: Data) {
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
        mnScore = mnSorted.map { mn[$0]! }; enScore = enSorted.map { en[$0]! }
        for line in String(decoding: chatWords, as: UTF8.self).split(separator: "\n") where !line.hasPrefix("#") {
            let p = line.split(separator: "\t"); if p.count == 2 { for s in p[1].split(separator: " ") { chat[String(s)] = String(p[0]) } }
        }
        var known: [String: String] = [:]
        for line in String(decoding: english, as: UTF8.self).split(separator: "\n") where !line.hasPrefix("#") {
            let p = line.split(separator: "\t"); if p.count == 2 { for s in p[1].split(separator: " ") { known[String(s)] = String(p[0]) } }
        }
        Translit.english = known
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
    public func next(_ previous: String?, max limit: Int = 3) -> [String] { Array((after[previous?.lowercased() ?? ""] ?? []).prefix(limit)) }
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
