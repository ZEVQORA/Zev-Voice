import Foundation

/// What each plan gives, in the same words on every device (shared/plans.tsv). The server says what it costs now.
public enum Plans {
    public static let ids = ["free", "plus", "pro"], names = ["Free", "Plus", "Pro"], usual = [0, 3900, 14900]
    public static let time = ["Сард 15 минут ярина", "Сард 2 цаг ярина", "Сард 9 цаг ярина"]
    public static let zev = ["«Зэв ээ» сард 5 удаа", "«Зэв ээ» хүссэнээрээ", "«Зэв ээ» хүссэнээрээ"]
    public static let open = "Төлбөрийн хуудас хөтчид нээгдэнэ. Төлөөд апп руугаа буцаж ирээрэй. Дараа сард өөрөө мөнгө татахгүй."
    public static let shut = "Төлбөр хараахан нээгдээгүй. Нээгдмэгц эндээс авна."
    public static let check = "Төлбөрөө шалгах", unpaid = "Төлбөр хараахан ороогүй байна", failed = "Төлбөрийн хуудас нээгдсэнгүй. Дахин оролдоорой"

    public static func at(_ plan: String) -> Int { ids.firstIndex(of: plan) ?? 0 }
    public static func money(_ n: Int) -> String {
        if n == 0 { return "Үнэгүй" }
        var s = String(n), i = s.count - 3
        while i > 0 { s.insert(",", at: s.index(s.startIndex, offsetBy: i)); i -= 3 }
        return s + "₮"
    }
    /// What the button of a plan says. Nil: no button, because the user has this much or more.
    public static func button(_ plan: Int, mine: Int) -> String? { plan == 0 || plan < mine ? nil : plan == mine ? "30 хоног сунгах" : names[plan] + " авах" }
    /// «1 сарын 26 хүртэл», in Ulaanbaatar.
    public static func until(_ seconds: Int) -> String {
        var c = Calendar(identifier: .gregorian); c.timeZone = TimeZone(secondsFromGMT: 8 * 3600)!
        let d = c.dateComponents([.month, .day], from: Date(timeIntervalSince1970: Double(seconds)))
        return "\(d.month!) сарын \(d.day!) хүртэл"
    }
    /// A payment that was begun: the number to ask about, for two days.
    public static func begun(_ number: Int, _ now: Date = Date()) -> String { "\(number)|\(Int(now.timeIntervalSince1970))" }
    public static func waiting(_ kept: String?, _ now: Date = Date()) -> Int? {
        let p = (kept ?? "").split(separator: "|").compactMap { Int($0) }
        return p.count == 2 && now.timeIntervalSince1970 - Double(p[1]) < 172_800 ? p[0] : nil
    }
}
