import Foundation

/// The text around the cursor, as a keyboard sees it.
public protocol Editor: AnyObject {
    var before: String { get }
    var hasSelection: Bool { get }
    func replace(_ deleteBefore: Int, _ text: String)
}

/// What a key press does to the text. A port of Typist.java. Reads the active field only, in memory; sends nothing.
public final class Typist {
    public struct Suggestion: Equatable { public let text: String; public let primary: Bool }
    public var words: Lexicon?
    public var style = Style()
    public var assist = true, learning = false, english = false, convert = false, autoCapital = true
    public weak var editor: Editor?
    private var undo: (typed: String, made: String)?, picked = false, message = ""
    private var others: [String] = [] // the other words the finger may have slid
    public init() {}

    private static let enders: Set<String> = [".", ",", "?", "!", ":", ";", "\n"]
    private static func isLetter(_ c: Character) -> Bool { c.isLetter || c == "'" || c == "’" }
    private static func lastWord(_ s: String) -> String { String(s.reversed().prefix(while: isLetter).reversed()) }
    private static func bare(_ w: String) -> String { w.filter { $0 != "'" && $0 != "’" } }

    // The words before the current one stay the same while it is typed, and iOS reports every key press once or twice more.
    private var known: [String: Lexicon.Word?] = [:], shown: (key: String, all: [Suggestion])?, basis: (Lexicon?, Style?, Int) = (nil, nil, -1)
    private func current() {
        if basis.0 === words, basis.1 === style, basis.2 == style.version, known.count < 60 { return }
        known = [:]; shown = nil; basis = (words, style, style.version)
    }
    private func read(_ w: String) -> Lexicon.Word? {
        current(); if let r = known[w] { return r }
        let r = words?.read(w, style: style, max: 1).first; known[w] = .some(r); return r
    }

    /// The word before the current one in the same sentence, in Cyrillic when it can be read.
    private func previous(_ before: String) -> String? {
        var head = Substring(before).dropLast(Typist.lastWord(before).count)
        while head.last == " " || head.last == "," { head = head.dropLast() }
        let w = Typist.lastWord(String(head)).lowercased()
        if w.isEmpty { return nil }
        if Translit.hasCyrillic(w) { return w }
        guard let r = read(w), !r.english else { return nil }
        return r.text
    }
    private func englishBefore(_ before: String) -> Bool {
        let head = before.dropLast(Typist.lastWord(before).count).trimmingCharacters(in: .whitespaces), w = Typist.lastWord(head)
        return !w.isEmpty && !Translit.hasCyrillic(w) && read(w)?.english == true
    }

    public var capital: Bool {
        guard autoCapital, assist, !style.writesLowerCase, let b = editor?.before else { return false }
        let t = b.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let last = t.last else { return true }
        guard b.last!.isWhitespace else { return false }
        return b.last == "\n" || ".!?…".contains(last)
    }

    public func type(_ text: String) {
        guard let editor else { return }
        others = []
        if picked && Typist.enders.contains(text) && text != "\n" && editor.before.last == " " { editor.replace(1, text + " "); undo = nil; note(); return } // "үг ." -> "үг. "
        if Typist.enders.contains(text) { finishWord(text) } else { undo = nil; editor.replace(0, text) }
        picked = false; note()
    }
    /// An emoji or a sign goes in as it is: nothing before it is corrected and it is no word.
    public func sign(_ text: String) { undo = nil; others = []; picked = false; editor?.replace(0, text); note() }
    public func space(quick: Bool) {
        guard let editor else { return }
        if undo?.typed == "" { let there = editor.before.last == " "; undo = nil; others = []; picked = false; if there { return } } // a slid word brought its space along
        picked = false
        let b = editor.before.suffix(2)
        if assist, quick, b.count == 2, b.last == " ", let f = b.first, f.isLetter || f.isNumber { undo = nil; editor.replace(1, ". ") } else { finishWord(" ") }
        note()
    }
    private func finishWord(_ tail: String) {
        undo = nil
        let b = editor?.before ?? "", w = Typist.lastWord(b)
        guard assist, english, let words, Translit.latinWord(Typist.bare(w)) else { editor?.replace(0, tail); return }
        let r = words.read(w, previous: previous(b), englishBefore: englishBefore(b), style: style, max: 2)
        guard let first = r.first, !first.english else { editor?.replace(0, tail); return }
        if convert {
            let made = Lexicon.caseLike(w, first.text) + tail
            editor?.replace(w.count, made); undo = (w + tail, made)
        } else {
            editor?.replace(0, tail)
            if learning && first.score > 60 && (r.count < 2 || first.score - r[1].score > 15) { style.observe(w.lowercased(), first.text) }
        }
    }
    /// One backspace undoes a conversion; otherwise false and the caller deletes one character.
    public func delete() -> Bool {
        picked = false; others = []
        defer { undo = nil; message = "" }
        guard let undo, let editor, editor.before.hasSuffix(undo.made) else { return false }
        editor.replace(undo.made.count, undo.typed)
        return true
    }

    /// Not in the middle of a word: there is room for something else than suggestions.
    public var between: Bool { assist && editor.map { Typist.lastWord($0.before).isEmpty } ?? false }
    public func suggestions() -> [Suggestion] {
        guard assist, let words, let editor, !editor.hasSelection else { return [] }
        if !others.isEmpty, let undo, editor.before.hasSuffix(undo.made) { return others.prefix(3).map { Suggestion(text: $0, primary: false) } }
        current(); let b = editor.before, key = (english ? "e" : "m") + (convert ? "c" : "-") + b
        if let shown, shown.key == key { return shown.all }
        let all = suggestions(words, b); shown = (key, all); return all
    }
    private func suggestions(_ words: Lexicon, _ b: String) -> [Suggestion] {
        let w = Typist.lastWord(b), prev = previous(b)
        if w.isEmpty {
            if let sum = Sums.of(b) { return [Suggestion(text: sum, primary: false)] }
            guard b.last == " ", let prev else { return [] }
            return words.next(prev).map { Suggestion(text: english && !convert ? Translit.toLatin($0, style) : $0, primary: false) }
        }
        func slips(_ out: [String]) -> [String] { // a slip of the finger
            out.isEmpty || out.count < 3 && Translit.hasCyrillic(w) ? Array((out + words.near(w, previous: prev).filter { !out.contains($0) }).prefix(3)) : out
        }
        guard english, Translit.latinWord(Typist.bare(w)) else { return slips(words.complete(w, previous: prev)).map { Suggestion(text: $0, primary: false) } }
        guard convert else { // Latin letters stay Latin: English words and Mongolian as this person spells it
            var out = words.latin(w, previous: prev, englishBefore: englishBefore(b), style: style)
            if out.count < 3, !words.isEnglish(w), let x = words.read(w, previous: prev, englishBefore: englishBefore(b), style: style, max: 1).first, !x.english, x.score > 60, words.isMongolian(x.text) { // "medku": "medehgui"
                let t = Lexicon.caseOf(w, Translit.toLatin(x.text, style)); if !([w] + out).contains(where: { $0.lowercased() == t.lowercased() }) { out.append(t) }
            }
            return slips(out).map { Suggestion(text: $0, primary: false) }
        }
        var out: [Suggestion] = []
        for x in words.read(w, previous: prev, englishBefore: englishBefore(b), style: style) where !x.english {
            out.append(Suggestion(text: Lexicon.caseLike(w, x.text), primary: out.isEmpty))
        }
        if words.isEnglish(w) || out.isEmpty { out += words.complete(w, max: 2).map { Suggestion(text: $0, primary: false) } }
        if out.isEmpty { out = slips([]).map { Suggestion(text: $0, primary: false) } }
        return Array(out.prefix(3))
    }
    public func pick(_ text: String) {
        guard let editor else { return }
        if !others.isEmpty, let undo, editor.before.hasSuffix(undo.made) { others = []; slid(undo.made.count, text); return }
        let w = Typist.lastWord(editor.before)
        if learning && Translit.latinWord(w) && Translit.hasCyrillic(text) { style.observe(w.lowercased(), text.lowercased()) }
        editor.replace(w.count, text + " "); undo = nil; picked = true; note()
    }

    /// A word written by sliding over its letters. It brings its space along; one backspace takes it back, and the strip offers what else it may have been.
    @discardableResult public func slide(_ way: Glide.Way, first: Bool, all: Bool) -> Bool {
        guard assist, let words, let editor else { return false }
        let b = editor.before, head = Typist.lastWord(b).isEmpty ? b : b + " "
        let found = words.slide(way, english: english, previous: previous(head), englishBefore: englishBefore(head)) { [convert, style] w, meant in convert ? meant ?? w : meant == nil ? Translit.toLatin(w, style) : w }
        guard !found.isEmpty else { return false }
        let made = found.map { all ? $0.uppercased() : first ? $0.prefix(1).uppercased() + $0.dropFirst() : $0 }
        if let last = b.last, !last.isWhitespace, !"([{«“\"/@#-_".contains(last), !editor.hasSelection { editor.replace(0, " ") }
        slid(0, made[0]); others = Array(made.dropFirst()); return true
    }
    private func slid(_ instead: Int, _ word: String) { editor?.replace(instead, word + " "); undo = ("", word + " "); picked = true; note() }

    /// Dictation follows the script already in the field, otherwise the open keyboard.
    public var dictateInLatin: Bool {
        var latin = 0, cyr = 0
        for c in editor?.before ?? "" { if Translit.hasCyrillic(String(c)) { cyr += 1 } else if c.isLetter { latin += 1 } }
        return english && (latin + cyr < 3 ? !convert : cyr < 2) // English words in a Cyrillic sentence are not Latin Mongolian
    }
    public func dictated(_ text: String) -> String { style.finish(dictateInLatin ? Translit.toLatin(text, style) : text) }

    /// A field that empties itself after typing means the message was sent: count its habits, keep none of it.
    public func fieldChanged() {
        guard learning, assist, let editor else { message = ""; return }
        if editor.before.isEmpty && !message.isEmpty { style.observeMessage(message); message = "" }
    }
    private func note() { if learning, assist, let b = editor?.before { message = b.count < 160 ? b : "" } }
}
