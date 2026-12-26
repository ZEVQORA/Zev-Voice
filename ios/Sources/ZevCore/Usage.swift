import Foundation

/// How full the month is, as the server last said it. Numbers only. The server and the database hold the limits.
public struct Usage: Codable, Equatable, Sendable {
    public let plan: String, share: Double, left: Int, today: Int, resets: String
    enum CodingKeys: String, CodingKey { case plan, share, left = "left_seconds", today = "today_seconds", resets }

    /// Never says full while something is left.
    public var percent: Int { left <= 0 ? 100 : min(99, Int(share * 100)) }
    public var low: Bool { percent >= 80 }
    public var name: String { ["pro": "Pro", "plus": "Plus"][plan] ?? "Free" }
    static func time(_ s: Int) -> String {
        let m = s / 60
        return s < 60 ? "\(s) секунд" : m < 60 ? "\(m) минут" : "\(m / 60) цаг" + (m % 60 == 0 ? "" : " \(m % 60) минут")
    }
    /// What is left, in one sentence. Same words as Usage.java and words.js.
    public var line: String {
        if left > 0 { return Self.time(left) + " үлдсэн. \(Int(resets.dropFirst(5).prefix(2)) ?? 1) сарын 1-нд шинэчлэгдэнэ." }
        return today > 0 ? "Сарынх дууссан ч өнөөдөр \(Self.time(today)) ярьж болно." : "Өнөөдрийнх дууссан. Маргааш 1 минут нэмэгдэнэ."
    }
    /// For the keyboard.
    public var brief: String { let s = left > 0 ? left : today; return s < 60 ? "\(s) сек үлдсэн" : s < 3600 ? "\(s / 60) мин үлдсэн" : "\(s / 3600) цаг үлдсэн" }
    /// False once the month it speaks of is over. The month is counted in Ulaanbaatar, as the server does.
    public func stands(_ now: Date = Date()) -> Bool {
        var c = Calendar(identifier: .gregorian); c.timeZone = TimeZone(secondsFromGMT: 8 * 3600)!
        let d = c.dateComponents([.year, .month, .day], from: now)
        return String(format: "%04d-%02d-%02d", d.year!, d.month!, d.day!) < resets
    }
}
