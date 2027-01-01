import Foundation

/// One dictation of up to five minutes. The server takes 30 seconds at a time, so the sound is cut at the pauses and every
/// piece is recognized while the user goes on speaking. A piece that did not get through stays in memory until it does, or
/// until the user goes on: nobody has to say it again. Same as Speech.java and speech.rs.
public final class Speech: @unchecked Sendable {
    /// The longest dictation, in seconds.
    public static let most = 300
    public typealias Ask = @Sendable ([Int16]) async throws -> String
    static let rate = 16000, frame = 800
    private static let soft = 20 * rate, hard = 28 * rate
    private struct Piece { var sound: [Int16]; var text: String?; var work: Task<String, Error>? }
    /// Makes a line for the next piece. It is told the words so far.
    public typealias Line = @Sendable (@escaping @Sendable (String) -> Void) -> LivePiece
    private let ask: Ask, line: Line?, show: @Sendable (String) -> Void, lock = NSLock()
    private var live: LivePiece?, said: [String] = []
    private var cutter = Cutter(), pieces: [Piece] = [], over = false
    /// How long the server has for the rest once the user has stopped, when the phone could do it too.
    static let patience = 8.0
    private let phone: (@Sendable () -> Near)?, only: Bool, rescue: Bool
    private var near: Near?, ear: Near?, whole: [Int16] = [], loud = false, asked = false, gone = false, stopped = Date(), nearby: Bool, spent = 0
    /// Seconds the phone heard that nobody has counted yet. When the server may have counted them, it is not said twice.
    public var cost: Int { lock.withLock { spent } }
    /// The phone hears it, not the server.
    public var here: Bool { lock.withLock { nearby } }
    /// The server was asked and did not answer.
    public var fell: Bool { here && !only }

    /// `show`: all the words so far, for the screen only. Called on any thread.
    /// `phone`: nil when it cannot. Mode `.phone`: the server is not asked at all, not even to get ready. `.auto`: both hear it and
    /// the server joins the two; the phone does it alone when the server did not. `.cloud`: the server only.
    public init(line: Line? = nil, show: @escaping @Sendable (String) -> Void = { _ in }, phone: (@Sendable () -> Near)? = nil, mode: Voices.Mode = .cloud, _ ask: @escaping Ask) {
        only = mode == .phone && phone != nil; rescue = mode == .auto && phone != nil; nearby = only
        self.ask = ask; self.line = only ? nil : line; self.show = show; self.phone = phone
        lock.withLock { if only { near = phone?() } else { next() } }
    }
    private func next() {
        guard let line else { return }
        let n = said.count; said.append("")
        live = line { [weak self] t in self?.say(n, t) }; ear = rescue ? phone?() : nil
    }
    private func say(_ n: Int, _ text: String) { let all = lock.withLock { said[n] = text; return over ? nil : Self.join(said) }; if let all { show(all) } }

    /// The next sound from the microphone.
    public func hear(_ new: [Int16]) {
        lock.withLock {
            guard !over, !new.isEmpty else { return }
            if only || rescue { whole.append(contentsOf: new) }
            if only { loud = loud || Self.rms(new[...]) >= 0.002; near?.hear(new); return }
            live?.hear(new); ear?.hear(new)
            if let all = cutter.hear(new) { close(all); next() }
        }
    }
    /// Collects sound until there is a good place to cut it. Nothing is lost: all the pieces and `rest` are all that was heard.
    struct Cutter {
        private var sound: [Int16] = [], loud: [Double] = []
        /// A piece, when it ends here.
        mutating func hear(_ new: [Int16]) -> [Int16]? {
            sound.append(contentsOf: new)
            while (loud.count + 1) * frame <= sound.count { loud.append(rms(sound[loud.count * frame..<(loud.count + 1) * frame])) }
            return pause(loud, sound.count) ? rest() : nil
        }
        mutating func rest() -> [Int16] { defer { sound = []; loud = [] }; return sound }
    }
    private static func rms(_ s: ArraySlice<Int16>) -> Double { (s.reduce(0.0) { let v = Double($1) / 32768; return $0 + v * v } / Double(max(1, s.count))).squareRoot() }
    /// A good place to cut: quiet for a moment compared with the speech before. The longer it lasts, the shorter a pause will do.
    static func pause(_ loud: [Double], _ samples: Int) -> Bool {
        if samples < soft || loud.isEmpty { return false }
        if samples >= hard { return true }
        let quiet = samples < soft + 4 * rate ? 7 : 3
        return loud.suffix(quiet).max()! < loud.sorted()[loud.count * 9 / 10] * 0.15
    }
    private func close(_ all: [Int16]) {
        let live = live, ear = ear; self.live = nil; self.ear = nil
        guard let speech = Wav.trim(all) else { live?.cancel(); ear?.cancel(); return } // nobody spoke: the server does not hear about it
        let ask = ask; pieces.append(Piece(sound: speech, text: nil, work: Task { let own: Own? = ear.map { e in { try? await e.answer() } }, t = await live?.finish(own: own); ear?.cancel(); if let t { return t }; return try await ask(speech) }))
    }
    /// The microphone is closed. False when nobody spoke.
    @discardableResult public func end() -> Bool {
        lock.withLock {
            if !over { over = true; stopped = Date(); if only { if !loud { near?.cancel() } } else { close(cutter.rest()) } }
            return only ? loud : !pieces.isEmpty
        }
    }
    public func cancel() { lock.withLock { over = true; gone = true; near?.cancel(); whole = []; live?.cancel(); live = nil; ear?.cancel(); ear = nil; pieces.forEach { $0.work?.cancel() }; pieces = []; cutter = Cutter() } }

    public struct Heard: Equatable, Sendable {
        public let text: String
        /// The month ran out in the middle: the text ends there.
        public let cut: Bool
    }
    /// Waits for the text. What failed before is sent again. Never a text with a hole in it.
    public func answer() async throws -> Heard {
        if here { let r = try await local(); lock.withLock { if only { spent = Minutes.of(whole) } }; return r }
        guard rescue else { return try await server() }
        let failed: Error, code: String
        do { return try await server() } catch {
            code = (error as? BackendError)?.code ?? ""; failed = error
            if Self.nobody(code) || code == "quota_exceeded" || lock.withLock({ gone }) { throw error } // a month that is gone is gone here as well
        }
        lock.withLock { nearby = true; live?.cancel(); live = nil; pieces.forEach { $0.work?.cancel() } } // the server's answer is not wanted any more
        do {
            let r = try await local(); if code == "no_network" { lock.withLock { spent = pieces.filter { $0.text == nil }.reduce(0) { $0 + Minutes.of($1.sound) } } }
            return r
        } catch { if lock.withLock({ gone }) { throw error }; throw failed }
    }
    /// The whole of it on this phone, once more from the beginning when it was tried already.
    private func local() async throws -> Heard {
        let n = try lock.withLock { () throws -> Near in
            guard !gone, let phone else { throw CancellationError() }
            if near == nil || asked && !only { let new = phone(); new.hear(whole); near = new }
            asked = true; return near!
        }
        return Heard(text: try await n.answer(), cut: false)
    }
    /// The answer of a piece, or a timeout when the phone could have done it by now.
    private func waited(_ work: Task<String, Error>) async throws -> String {
        guard rescue else { return try await work.value }
        let left = max(0.001, Self.patience - Date().timeIntervalSince(lock.withLock { stopped })), once = Once<String>()
        return try await withCheckedThrowingContinuation { c in
            once.set(c)
            Task { once.give(await work.result) }
            Task { try? await Task.sleep(nanoseconds: UInt64(left * 1e9)); once.give(.failure(BackendError("timeout"))) }
        }
    }
    private func server() async throws -> Heard {
        let count = lock.withLock { pieces.count }; var texts: [String] = []
        for i in 0..<count {
            let (sound, had, work) = lock.withLock { i < pieces.count ? (pieces[i].sound, pieces[i].text, pieces[i].work) : ([], nil, nil) }
            if let had { texts.append(had); continue }
            do {
                let text: String; if let work { text = try await waited(work) } else { text = try await ask(sound) }
                lock.withLock { if i < pieces.count { pieces[i] = Piece(sound: [], text: text, work: nil) } }; texts.append(text)
            } catch {
                let e = error as? BackendError ?? BackendError("engine_error")
                if Self.nobody(e.code) { lock.withLock { if i < pieces.count { pieces[i].text = ""; pieces[i].work = nil } }; continue }
                lock.withLock { if i < pieces.count { pieces[i].work = nil } }
                let before = Self.join(texts); if e.code == "quota_exceeded", !before.isEmpty { return Heard(text: before, cut: true) }
                throw e
            }
        }
        let all = Self.join(texts); if all.isEmpty { throw BackendError("empty_result") }
        return Heard(text: all, cut: false)
    }
    /// The server heard no words in it.
    public static func nobody(_ code: String) -> Bool { ["empty_result", "no_speech_recognized", "audio_empty"].contains(code) }
    static func join(_ t: [String]) -> String { t.map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty }.joined(separator: " ") }

    /// Worth another try with the same sound.
    public static func retryable(_ code: String) -> Bool { ["no_network", "timeout", "busy", "engine_not_ready", "engine_error", "rate_limited", "not_ready"].contains(code) }

    /// What the user asks of Zev: "Зэв ээ, үүнийг англиар болго" is "үүнийг англиар болго". Only when called by name with "ээ".
    public static func told(_ text: String) -> String? {
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let r = t.range(of: "^(?:(?:зэв|зев|zev)[ -](?:э{1,3}|ee)|зэвээ|зевээ|зэвэ|zevээ|zevee)(?!\\p{L})[^\\p{L}\\p{N}]*", options: [.regularExpression, .caseInsensitive]) else { return nil }
        let rest = String(t[r.upperBound...]); return rest.isEmpty ? nil : rest
    }
}

/// The first of two answers.
private final class Once<T: Sendable>: @unchecked Sendable {
    private let lock = NSLock(); private var c: CheckedContinuation<T, Error>?
    func set(_ c: CheckedContinuation<T, Error>) { lock.withLock { self.c = c } }
    func give(_ r: Result<T, Error>) { lock.withLock { defer { c = nil }; return c }?.resume(with: r) }
}

/// The user's own names and terms: what is heard, and how this user writes it. Same as Words.java and style.rs.
public struct Words: Codable, Equatable, Sendable {
    public struct Pair: Codable, Equatable, Hashable, Sendable { public let heard: String, write: String }
    public private(set) var pairs: [Pair] = []
    public init() {}
    /// The same word again replaces what it said before.
    @discardableResult public mutating func add(_ heard: String, _ write: String) -> Bool {
        func clean(_ s: String) -> String { s.split(whereSeparator: \.isWhitespace).joined(separator: " ") }
        let b = clean(write), a = clean(heard).isEmpty ? b : clean(heard)
        guard !b.isEmpty, a.count <= 100, b.count <= 200 else { return false }
        pairs.removeAll { $0.heard.lowercased() == a.lowercased() }; guard pairs.count < 200 else { return false }
        pairs.append(Pair(heard: a, write: b)); return true
    }
    public mutating func remove(_ p: Pair) { pairs.removeAll { $0 == p } }
    /// Whole words only, whatever the capitals.
    public func apply(_ text: String) -> String {
        pairs.filter { $0.heard != $0.write }.reduce(text) { t, p in
            t.replacingOccurrences(of: "(?<![\\p{L}\\p{N}])" + NSRegularExpression.escapedPattern(for: p.heard) + "(?![\\p{L}\\p{N}])", with: NSRegularExpression.escapedTemplate(for: p.write), options: [.regularExpression, .caseInsensitive])
        }
    }
    /// A hint for the recognizer, one a line. Long replacements are no words.
    public var names: String {
        var seen = Set<String>(); return pairs.map(\.write).filter { $0.count <= 60 && seen.insert($0).inserted }.prefix(100).joined(separator: "\n")
    }
}
