import Foundation

/// What the user asks of Zev that needs no server: "Зэв ээ, буцаа". Same as orders.rs and Orders.java: all three run
/// shared/orders.tsv. Only a whole instruction counts; anything more goes to the server.
public enum Order: Equatable, Sendable {
    case undo, clear, latin, cyrillic
    /// Said for short, and the text that goes in from now on.
    case remember(say: String, write: String)

    private static func set(_ s: String) -> Set<String> { Set(s.split(separator: " ").map(String.init)) }
    private static let it = set("үүнийг энийг одоо нь please this it")
    private static let polite = set("өгөөч өгөөрэй аа уу please")
    private static let undoing = set("буцаа буцаагаач буцаагаарай буцааж буцаачих буцаагаад болиулаач undo")
    private static let deleting = set("устга устгаач устгаарай устгаж устгачих устгаад арилга арилгаач арилгаарай арилгаж арилгачих арилгаад delete clear")
    private static let everything = set("бүгдийг бүх бичвэрийг юмыг everything all")
    private static let making = set("болго болгооч болгоорой болгож болгочих болгоод бич бичээч бичээрэй бичиж бичээд хөрвүүл хөрвүүлээч хөрвүүлээрэй хөрвүүлж хөрвүүлээд")
    private static let toLatin = set("латин латинаар латиноор latin")
    private static let toCyrillic = set("кирилл кирил кириллээр кирилээр крилл криллээр cyrillic")
    private static let keeping = set("сана санаарай санаач тогтоо тогтоогоорой тогтоогооч хадгал хадгалаарай хадгалаач")

    /// Is it about what the user copied? Only then is the clipboard read. Same as orders.rs and Orders.java: shared/copied.tsv.
    public static func copied(_ told: String) -> Bool {
        let w = told.lowercased().split(whereSeparator: { !$0.isLetter && !$0.isNumber }).map(String.init)
        func starts(_ word: String, _ with: String) -> Bool { with.split(separator: " ").contains { word.hasPrefix($0) } }
        if let first = w.first(where: { !["энэ", "миний", "үүнийг", "энийг"].contains($0) }), first.hasPrefix("хуулс") { return true }
        return w.indices.contains { i in
            starts(w[i], "скриншот скрийншот screenshot") || starts(w[i], "зураг зурга зурги") && (i > 0 && w[i - 1] == "энэ" || i + 1 < w.count && starts(w[i + 1], "дээр дах доторх орчуул унш тайлбарла"))
        }
    }
    public static func of(_ told: String) -> Order? {
        var w = told.lowercased().split(whereSeparator: { !$0.isLetter && !$0.isNumber }).map(String.init)
        guard let end = w.last else { return nil }
        if keeping.contains(end) { return remember(told) }
        let last = w.first == "саяныхыг"
        if last { w.removeFirst() }
        while let f = w.first, it.contains(f) { w.removeFirst() }
        while let l = w.last, polite.contains(l) { w.removeLast() }
        if w.count == 1, undoing.contains(w[0]) || last && deleting.contains(w[0]) { return .undo }
        let deletes = w.filter { deleting.contains($0) }.count
        if deletes == 1, w.allSatisfy({ deleting.contains($0) || everything.contains($0) || $0 == "нь" }) { return .clear }
        w.removeAll { $0 == "үсгээр" }
        guard w.count == 2, making.contains(w[1]) else { return nil }
        return toLatin.contains(w[0]) ? .latin : toCyrillic.contains(w[0]) ? .cyrillic : nil
    }
    /// "миний дугаар бол 99112233 гэж сана": the first words are what is said for short.
    private static func remember(_ told: String) -> Order? {
        let w = told.split(whereSeparator: \.isWhitespace).map(String.init), s = w.map { $0.lowercased() }, end = w.count - 2
        guard end > 1, ["гэж", "гэдгийг", "гэж,", "гэдгийг,"].contains(s[end]) else { return nil }
        for i in 1..<end {
            let two = s[i] == "гэдэг" && s[i + 1] == "нь"
            guard two || ["бол", "гэхэд", "гэвэл"].contains(s[i]) else { continue }
            let from = i + (two ? 2 : 1); guard from < end else { return nil }
            let write = w[from..<end].joined(separator: " ")
            let say = s[..<i].joined(separator: " ").trimmingCharacters(in: CharacterSet.alphanumerics.inverted)
            return say.isEmpty || say.count > 60 ? nil : .remember(say: say, write: write)
        }
        return nil
    }
}
