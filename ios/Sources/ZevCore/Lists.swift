import Foundation

/// The user's own words and short phrases as they travel between their devices, if they turned that on. The server merges
/// what every device changed. Same as Lists.java.
public struct Lists: Codable, Equatable, Sendable {
    public var words: [[String]] = []
    public var snippets: [[String]] = []
    public init(_ w: Words, _ s: Snippets) {
        words = w.pairs.map { [$0.heard, $0.write] }
        snippets = s.all.map { [$0.say, $0.write] }
    }
    public var own: Words { var w = Words(); for p in words where p.count == 2 { w.add(p[0], p[1]) }; return w }
    public var short: Snippets { var s = Snippets(); for p in snippets where p.count == 2 { s.add(p[0], p[1]) }; return s }
}
