import Foundation

/// The line in the keyboard where the user types to Zev. A keyboard cannot put the cursor into a field of its own, so the
/// keys write here instead of the app's field. In memory only; the cursor is always at the end. Knows nothing about the screen.
public final class AskLine: Editor {
    /// What the server takes as one request.
    public static let most = 500
    /// Corrects as in any field, but learns nothing: a request is not a message.
    public let typist = Typist()
    public private(set) var text = ""
    public init() { typist.editor = self }

    // MARK: Editor
    public var before: String { String(text.suffix(160)) }
    public var hasSelection: Bool { false }
    public func replace(_ n: Int, _ new: String) {
        text = String(text.dropLast(n)); var room = Self.most - text.unicodeScalars.count
        for c in new { room -= c.unicodeScalars.count; if room < 0 { break }; text.append(c.isNewline ? " " : c) }
    }

    // MARK: keys
    public func delete() { if !typist.delete(), !text.isEmpty { text.removeLast() } }
    public func deleteWord() {
        _ = typist.delete()
        while let c = text.popLast(), !(text.last?.isWhitespace ?? true) || c.isWhitespace {}
    }
    public func clear() { text = ""; _ = typist.delete() }

    /// What goes to Zev when the user presses Enter («Асуух»). Nil: nothing was typed. The words stay until `clear`.
    public var request: String? {
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        return t.isEmpty ? nil : Speech.told(t) ?? t
    }
    /// The text cut into rows of `width`, at most the last `most` of them: the end is where the user types.
    public static func rows(_ text: String, width: Double, most: Int = 3, _ measure: (String) -> Double) -> [String] {
        var rows = [""], used = 0.0
        func add(_ part: String) {
            let wide = measure(part)
            if used + wide <= width || rows[rows.count - 1].isEmpty && part.count == 1 { rows[rows.count - 1] += part; used += wide }
            else if part.first?.isWhitespace == true { rows[rows.count - 1] += part; used = width } // a space never begins a row
            else if wide <= width { rows.append(part); used = wide }
            else { for c in part { add(String(c)) } } // longer than a row, a link for example
        }
        var word = ""
        for c in text { if c.isWhitespace { if !word.isEmpty { add(word); word = "" }; add(String(c)) } else { word.append(c) } }
        if !word.isEmpty { add(word) }
        return Array(rows.suffix(most))
    }
}
