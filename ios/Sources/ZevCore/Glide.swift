import Foundation

/// Which word a finger wrote by sliding over the letters without lifting. On the phone, from the word list alone; the way of
/// the finger is used once and kept nowhere. Same as Glide.java, shared/glide.tsv must pass in both.
/// Everything is measured in key widths, so it does not matter how large the phone or whose layout it is.
public final class Glide {
    public struct Found { public let word: Int; public let score: Double }
    /// Where the finger went, and the keys it went over: `letters`, each with its middle. `unit`: how wide a key is.
    public struct Way {
        let points: [CGPoint], letters: [UInt16], middle: [CGPoint], unit: Double
        public init(points: [CGPoint], letters: [Character], middle: [CGPoint], unit: Double) { self.points = points; self.letters = letters.map { $0.utf16.first! }; self.middle = middle; self.unit = unit }
    }
    private static let count = 32
    /// How far the finger may begin or end from the first and the last letter; how much a miss costs against how common the word is. Fitted: Glide.java.
    private static let near = 2.2, way = 12.0, letters = 7.0, ends = 0.8, common = 0.14, longer = 0.25

    /// All ways in one row, so that a keyboard, which gets little memory, has room for them.
    private var letters: [UInt16] = [], start: [Int32] = [0]
    private let common: [Int32]
    /// Words by their first and last letter.
    private var ends: [UInt32: [Int32]] = [:]

    /// `paths`: the letters of each word as they are on the keys. `common`: how often it is used, Lexicon's scale.
    public init(count: Int, path: (Int) -> String, common: [Int32]) {
        self.common = common; letters.reserveCapacity(count * 9); start.reserveCapacity(count + 1)
        for i in 0..<count {
            let from = letters.count
            for c in path(i).utf16 where letters.count == from || letters[letters.count - 1] != c { letters.append(c) } // the finger stays where it is for a double letter
            start.append(Int32(letters.count))
            if letters.count - from > 1 { ends[UInt32(letters[from]) << 16 | UInt32(letters[letters.count - 1]), default: []].append(Int32(i)) }
        }
    }

    /// `boost`: more for a word that fits what stands before it, on the scale of `common`.
    public func read(_ o: Way, max: Int, boost: (Int) -> Double = { _ in 0 }) -> [Found] {
        guard o.points.count > 1, !o.letters.isEmpty else { return [] }
        let n = Glide.count, unit = o.unit
        var gx = [Double](repeating: 0, count: n), gy = gx, wx = gx, wy = gx, row = gx
        let length = Glide.even(o.points.map { Double($0.x) }, o.points.map { Double($0.y) }, o.points.count, unit, &gx, &gy)
        let kx = o.middle.map { Double($0.x) }, ky = o.middle.map { Double($0.y) }
        func close(_ x: Double, _ y: Double) -> [Int] { kx.indices.filter { Glide.square(x - kx[$0] / unit, y - ky[$0] / unit) < Glide.near * Glide.near } }
        let from = close(gx[0], gy[0]), to = close(gx[n - 1], gy[n - 1])
        var key = [Int](repeating: -1, count: 0x530); for (i, c) in o.letters.enumerated() where Int(c) < key.count { key[Int(c)] = i }
        var best: [Found] = [], px = [Double](repeating: 0, count: 64), py = px
        for a in from { for z in to {
            words: for word in ends[UInt32(o.letters[a]) << 16 | UInt32(o.letters[z])] ?? [] {
                let w = Int(word), s = Int(start[w]), m = Int(start[w + 1]) - s; if m > 64 { continue }
                var way = 0.0
                for i in 0..<m {
                    let c = Int(letters[s + i]), k = c < key.count ? key[c] : -1; if k < 0 { continue words }
                    px[i] = kx[k]; py[i] = ky[k]; if i > 0 { way += Glide.square(px[i] - px[i - 1], py[i] - py[i - 1]).squareRoot() }
                }
                way /= unit; if abs(way - length) > 1.5 + Glide.longer * Swift.max(way, length) { continue }
                var score = (Double(common[w]) + boost(w)) * Glide.common
                func hopeless() -> Bool { best.count == max && score <= best[max - 1].score }
                if hopeless() { continue } // even without a miss it would be no better
                _ = Glide.even(px, py, m, unit, &wx, &wy)
                var off = 0.0; for i in 0..<n { off += Glide.square(gx[i] - wx[i], gy[i] - wy[i]) }
                score -= Glide.way * off / Double(n) / Double(m).squareRoot().squareRoot(); if hopeless() { continue }
                score -= Glide.letters * Glide.passed(gx, gy, px, py, m, unit, &row); if hopeless() { continue }
                if best.count == max { best.removeLast() }
                best.insert(Found(word: w, score: score), at: best.firstIndex { $0.score < score } ?? best.count)
            }
        } }
        return best
    }
    private static func square(_ a: Double, _ b: Double) -> Double { a * a + b * b }
    /// How far the finger passed from the letters, one after the other: the squares together, the two ends for more; a long word has more letters to miss.
    private static func passed(_ gx: [Double], _ gy: [Double], _ px: [Double], _ py: [Double], _ m: Int, _ unit: Double, _ row: inout [Double]) -> Double {
        let n = count, never = Double.greatestFiniteMagnitude / 4
        for i in 0..<m {
            let x = px[i] / unit, y = py[i] / unit; var before = i == 0 ? 0 : Double.greatestFiniteMagnitude
            for j in 0..<n {
                if i > 0 { before = min(before, row[j]) }
                row[j] = i == 0 && j > n / 4 ? never : before + square(gx[j] - x, gy[j] - y)
            }
        }
        var least = Double.greatestFiniteMagnitude; for j in (n * 3 / 4)..<n { least = min(least, row[j]) }
        return (least + ends * (square(gx[0] - px[0] / unit, gy[0] - py[0] / unit) + square(gx[n - 1] - px[m - 1] / unit, gy[n - 1] - py[m - 1] / unit))) / Double(m).squareRoot()
    }
    /// The same way as `count` points at equal distances, in key widths. Gives its length.
    private static func even(_ x: [Double], _ y: [Double], _ n: Int, _ unit: Double, _ ox: inout [Double], _ oy: inout [Double]) -> Double {
        func far(_ i: Int) -> Double { square(x[i] - x[i - 1], y[i] - y[i - 1]).squareRoot() }
        var all = 0.0; for i in 1..<n { all += far(i) }
        let step = all / Double(count - 1); var gone = 0.0, at = 1
        for k in 0..<count {
            let want = Double(k) * step
            while at < n - 1 { let d = far(at); if gone + d >= want { break }; gone += d; at += 1 }
            let d = far(at), t = d == 0 ? 0 : Swift.max(0, min(1, (want - gone) / d))
            ox[k] = (x[at - 1] + (x[at] - x[at - 1]) * t) / unit; oy[k] = (y[at - 1] + (y[at] - y[at - 1]) * t) / unit
        }
        return all / unit
    }
}
