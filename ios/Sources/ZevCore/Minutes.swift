import Foundation

/// Speech this device heard by itself, in seconds. It is the user's own time like any other: it comes off at once, also without
/// the internet, and the server is told how much it was when it is asked the next time. Numbers only. Same as Minutes.java and
/// minutes.rs; shared/minutes.tsv.
public struct Minutes: Codable, Equatable, Sendable {
    /// The same numbers as app/plans.py.
    static let perDay = 60
    static func of(_ plan: String) -> Int { ["pro": 32_400, "plus": 7_200][plan] ?? 900 }
    private var month = 0, used = 0, owed = 0, day = "", today = 0, late = 0
    public init() {}

    /// The day in Ulaanbaatar, "2026-12-31": they compare like dates.
    public static func day(_ now: Date = Date()) -> String {
        var c = Calendar(identifier: .gregorian); c.timeZone = TimeZone(secondsFromGMT: 8 * 3600)!
        let d = c.dateComponents([.year, .month, .day], from: now)
        return String(format: "%04d-%02d-%02d", d.year!, d.month!, d.day!)
    }
    /// A new month or day begins with nothing. A clock that was set back changes nothing.
    private mutating func turn(_ now: String) {
        let m = Int(now.prefix(7).filter { $0 != "-" }) ?? 0
        if m > month { month = m; used = 0; owed = 0 }
        if now > day { day = now; today = 0; late = 0 }
    }
    private func turned(_ now: String) -> Minutes { var m = self; m.turn(now); return m }
    public mutating func heard(_ now: String, _ s: Int) { turn(now); used += s; owed += s; today += s; late += s }
    public mutating func told(_ now: String, _ s: Int) { turn(now); owed = max(0, owed - s); late = max(0, late - s) }
    public func owed(_ now: String) -> Int { turned(now).owed }

    private static func over(_ now: String, _ u: Usage) -> Bool { u.until.map { $0 > 0 && day(Date(timeIntervalSince1970: Double($0))) < now } ?? false }
    /// What the server said is still true: the month goes on and so does the plan.
    private static func stands(_ now: String, _ u: Usage?) -> Usage? { u.flatMap { now < $0.resets && !over(now, $0) ? $0 : nil } }
    public func left(_ now: String, _ u: Usage?) -> Int {
        let m = turned(now); if let s = Self.stands(now, u) { return max(0, s.left - m.owed) }
        return max(0, Self.of(u.map { Self.over(now, $0) ? "free" : $0.plan } ?? "free") - m.used)
    }
    public func today(_ now: String, _ u: Usage?) -> Int {
        let m = turned(now); if let s = Self.stands(now, u), s.day == now { return max(0, s.today - m.late) }
        return max(0, Self.perDay - m.today)
    }
    /// The last words go in whole, even when they are longer than what is left, as on the server.
    public func room(_ now: String, _ u: Usage?) -> Bool { left(now, u) > 0 || today(now, u) > 0 }
    /// What the screen shows.
    public func shown(_ now: String, _ u: Usage) -> Usage {
        let left = left(now, u); var out = u
        if left == 0 { out.share = 1 } else if u.left > 0 { out.share = 1 - (1 - u.share) * min(1, Double(left) / Double(u.left)) }
        out.left = left; out.today = today(now, u); return out
    }
    /// Seconds of a sound without the silence around it, as the server counts.
    public static func of(_ sound: [Int16]) -> Int { Wav.trim(sound).map { max(1, Int((Double($0.count) / Double(Speech.rate)).rounded())) } ?? 0 }
}
