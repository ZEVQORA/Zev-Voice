import Foundation

/// The words in the app's own field while they are spoken, as Apple's dictation shows them: provisional text that every newer
/// version replaces. This only decides; the keyboard does it. The field belongs to the user: when the provisional text does
/// not stand before the cursor any more, they moved, wrote or sent something, and nothing is written there again.
public struct LiveWords {
    public enum Do: Equatable { case nothing, write(String), takeOut, leave }
    /// Provisional text with the space before it. Empty: nothing stands in the field.
    public private(set) var text = ""
    /// What stood before the cursor when the first words came.
    public private(set) var start = ""
    /// False: this field or this speech keeps the words out of the field until the end.
    public private(set) var on = true
    private var taken = false, missed = false, wrote = -1.0
    public init() {}

    /// `heard`: the words so far; `shown`: as they are written. About ten times a second at most. `before`: what the field says
    /// stands before the cursor.
    public mutating func next(_ heard: String, shown: String, before: String, chosen: Bool, now: Double) -> Do {
        guard on else { return .nothing }
        if !text.isEmpty {
            guard now - wrote >= 0.1 else { return .nothing }
            if stands(before, chosen) { taken = true; missed = false }
            else if !taken { drop(); return .takeOut } // this field does not take provisional text, or does not show it
            else if !missed { missed = true; return .nothing } // an app may be a moment late
            else { drop(); return .leave }
        }
        let words = shown.split(whereSeparator: \.isWhitespace).joined(separator: " ")
        if words.isEmpty || Self.mayCall(heard) && text.isEmpty { return .nothing }
        if Speech.told(heard + " а") != nil { let stood = !text.isEmpty; drop(); return stood ? .takeOut : .nothing } // it is for Zev
        if text.isEmpty { guard !chosen else { return .nothing }; start = before }
        let new = gap + words; guard new != text else { return .nothing }
        text = new; wrote = now; return .write(new)
    }
    /// The speech is over: with the final text, or without one. `takeOut`: the provisional text goes away and the final one goes
    /// in as always. `write`: it takes the provisional one's place. `leave`: the user did something else meanwhile.
    public mutating func end(_ final: String?, before: String, chosen: Bool) -> Do {
        guard on, !text.isEmpty else { on = false; return .nothing }
        let here = stands(before, chosen), took = taken, gap = gap; drop()
        guard here else { return took ? .leave : .takeOut }
        return final.map { .write(gap + $0) } ?? .takeOut
    }
    public var gap: String { start.last.map { $0.isWhitespace ? "" : " " } ?? "" }
    private mutating func drop() { on = false; text = "" }
    /// Only while it is right before the cursor. iOS may show just the last part of a long text, and a web page may change spaces.
    private func stands(_ before: String, _ chosen: Bool) -> Bool {
        func plain(_ s: String) -> String { s.split(whereSeparator: \.isWhitespace).joined(separator: " ") }
        let b = plain(before), t = plain(text)
        return !chosen && !b.isEmpty && (b.hasSuffix(t) || b.count >= 20 && t.hasSuffix(b))
    }
    /// "Зэв" may become "Зэв ээ": it waits for the next word.
    private static func mayCall(_ s: String) -> Bool { ["зэв", "зев", "zev", "зэв э", "зев э", "zev e"].contains(s.lowercased().trimmingCharacters(in: .punctuationCharacters.union(.whitespaces))) }
}
