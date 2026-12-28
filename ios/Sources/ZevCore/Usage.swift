import Foundation

/// How full the month is, as the server last said it. Numbers only. The server and the database hold the limits.
public struct Usage: Codable, Equatable, Sendable {
    public let plan: String, share: Double, left: Int, today: Int, resets: String
    /// How often Free can still call Zev this month. Nil: no such limit.
    public let zev: Int?
    enum CodingKeys: String, CodingKey { case plan, share, left = "left_seconds", today = "today_seconds", resets, zev = "zev_left" }

    /// Never says full while something is left.
    public var percent: Int { left <= 0 ? 100 : min(99, Int(share * 100)) }
    public var low: Bool { percent >= 80 }
    public var name: String { ["pro": "Pro", "plus": "Plus"][plan] ?? "Free" }
    /// The plan that gives more than this one. Nil: there is none.
    public var next: String? { Channel.store ? nil : ["pro": nil, "plus": "Pro"][plan] ?? "Plus" }
    /// Free: what is left of the taste of Zev, or what Plus gives. Same words on every device.
    public var zevLine: String? { zev.map { $0 > 0 ? (Channel.store ? "«Зэв ээ» \($0) удаа үлдсэн." : "«Зэв ээ» үнэгүй \($0) удаа үлдсэн.") : Channel.store ? "Энэ сарын «Зэв ээ» дууссан." : "Үнэгүй «Зэв ээ» дууссан. Plus-д хүссэнээрээ дуудна." } }
    static func time(_ s: Int) -> String {
        let m = s / 60
        return s < 60 ? "\(s) секунд" : m < 60 ? "\(m) минут" : "\(m / 60) цаг" + (m % 60 == 0 ? "" : " \(m % 60) минут")
    }
    /// What is left, in one sentence. Same words as Usage.java and words.js.
    public var line: String {
        if left > 0 { return Self.time(left) + " үлдсэн. \(Int(resets.dropFirst(5).prefix(2)) ?? 1) сарын 1-нд шинэчлэгдэнэ." }
        return today > 0 ? "Сарынх дууссан ч өнөөдөр \(Self.time(today)) ярьж болно." : "Өнөөдрийнх дууссан. Маргааш 1 минут нэмэгдэнэ."
    }
    /// The big number of the first screen, and what stands below it. Same words as Usage.java.
    public var amount: String {
        let s = left > 0 ? left : today
        return s < 60 ? "\(s) сек" : s < 3600 ? "\(s / 60) мин" : "\(s / 3600) цаг" + (s % 3600 < 60 ? "" : " \(s % 3600 / 60) мин")
    }
    public var rest: String { left > 0 ? "ярих хугацаа үлдсэн. \(Int(resets.dropFirst(5).prefix(2)) ?? 1) сарын 1-нд дүүрнэ." : line }
    /// For the keyboard.
    public var brief: String { let s = left > 0 ? left : today; return s < 60 ? "\(s) сек үлдсэн" : s < 3600 ? "\(s / 60) мин үлдсэн" : "\(s / 3600) цаг үлдсэн" }
    /// False once the month it speaks of is over. The month is counted in Ulaanbaatar, as the server does.
    public func stands(_ now: Date = Date()) -> Bool {
        var c = Calendar(identifier: .gregorian); c.timeZone = TimeZone(secondsFromGMT: 8 * 3600)!
        let d = c.dateComponents([.year, .month, .day], from: now)
        return String(format: "%04d-%02d-%02d", d.year!, d.month!, d.day!) < resets
    }
}
