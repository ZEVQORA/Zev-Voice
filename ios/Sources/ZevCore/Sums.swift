import Foundation

/// "3*4500=" in the field: the answer is offered beside the keys. On the phone, exact, and only offered. A port of Sums.java.
public enum Sums {
    private static let number = #"(?:\d{1,3}(?:'\d{3})+|\d{1,12})(?:\.\d{1,6})?%?"#, sign = "[-+*/−–×÷xXхХ]"
    private static let row = try! NSRegularExpression(pattern: "(?:^|[\\s(])(\(number)(?: ?\(sign) ?\(number)){1,9}) ?= ?$")
    private static let part = try! NSRegularExpression(pattern: "\(number)|\(sign)")

    /// What the text before the cursor comes to, or nil.
    public static func of(_ before: String) -> String? {
        guard before.hasSuffix("=") || before.hasSuffix("= ") else { return nil } // every key asks
        let text = String(before.suffix(160)), all = NSRange(text.startIndex..., in: text)
        guard let m = row.firstMatch(in: text, range: all), let r = Range(m.range(at: 1), in: text) else { return nil }
        let row = String(text[r]); var values: [Decimal] = [], signs: [Character] = [], share = false
        for p in part.matches(in: row, range: NSRange(row.startIndex..., in: row)) {
            let s = String(row[Range(p.range, in: row)!]), c = s.first!
            if !c.isNumber { signs.append(c == "+" ? "+" : "-−–".contains(c) ? "-" : "/÷".contains(c) ? "/" : "*"); continue }
            let percent = s.hasSuffix("%")
            guard var v = Decimal(string: s.filter { $0 != "'" && $0 != "%" }, locale: Locale(identifier: "en_US_POSIX")) else { return nil }
            if percent { v /= 100 }
            if percent, values.isEmpty || "+-".contains(signs.last!) { share = true } // "150000-20%": twenty per cent of what stands before it
            values.append(v)
        }
        if share {
            guard values.count == 2, row.firstIndex(of: "%") == row.index(before: row.endIndex), "+-".contains(signs[0]) else { return nil }
            values[1] = values[0] * values[1]
        }
        for now in ["*/", "+-"] {
            var i = 0
            while i < signs.count {
                let s = signs[i]; if !now.contains(s) { i += 1; continue }
                let a = values[i], b = values.remove(at: i + 1); signs.remove(at: i)
                if s == "/" && b == 0 { return nil }
                values[i] = s == "*" ? a * b : s == "/" ? a / b : s == "+" ? a + b : a - b
            }
        }
        var v = values[0], near = Decimal(); NSDecimalRound(&near, &v, 4, .bankers)
        if near.isNaN || abs(near) >= Decimal(string: "1000000000000000")! { return nil }
        let out = NSDecimalNumber(decimal: near).description(withLocale: Locale(identifier: "en_US_POSIX"))
        return row.contains("'") ? group(out) : out
    }
    /// 31800: "31'800", when that is how they wrote the others.
    private static func group(_ n: String) -> String {
        let minus = n.hasPrefix("-"), parts = n.drop { $0 == "-" }.split(separator: ".", maxSplits: 1); var whole = ""
        for (i, c) in parts[0].reversed().enumerated() { if i > 0 && i % 3 == 0 { whole.append("'") }; whole.append(c) }
        return (minus ? "-" : "") + String(whole.reversed()) + (parts.count > 1 ? "." + parts[1] : "")
    }
}
