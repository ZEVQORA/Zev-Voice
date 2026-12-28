import Foundation

/// A recording from a file, at most ten minutes. It is cut like a dictation (`Speech.Cutter`), but all of it is here at once:
/// two pieces are on their way at a time, and what did not get through is sent again when the user asks. A voice in a file
/// never gives orders: this is text only.
public final class FileSpeech: @unchecked Sendable {
    /// The longest recording in seconds, and the largest file in bytes.
    public static let most = 600, largest = 200 << 20
    private struct Piece { var sound: [Int16]; let end: Int; var text: String?; var sent = false }
    private let ask: Speech.Ask, wait: @Sendable () async throws -> Void, show: @Sendable () -> Void, lock = NSLock()
    private var cutter = Speech.Cutter(), odd: [Int16] = [], heard = 0, pieces: [Piece] = []
    /// The first piece that did not get through, and why. Nothing new is sent after it.
    private var failed: (at: Int, why: BackendError)?

    /// `wait`: before a piece is tried again because there were too many requests. `show`: `now` has changed; called on any thread.
    public init(wait: @escaping @Sendable () async throws -> Void = { try await Task.sleep(nanoseconds: 5_000_000_000) }, show: @escaping @Sendable () -> Void = {}, _ ask: @escaping Speech.Ask) {
        self.ask = ask; self.wait = wait; self.show = show
    }

    /// iOS puts what other apps share into a folder of our own called Inbox. Anything else is the user's own file.
    public static func isCopy(_ file: URL, home: URL) -> Bool {
        let folder = file.resolvingSymlinksInPath().deletingLastPathComponent()
        return folder.path.hasPrefix(home.resolvingSymlinksInPath().path + "/") && (folder.lastPathComponent == "Inbox" || folder.lastPathComponent.hasSuffix("-Inbox"))
    }
    /// The next sound of the file, 16 kHz mono, as much at a time as there is. False: the recording is too long.
    func hear(_ new: [Int16]) -> Bool {
        lock.withLock {
            heard += new.count; if Self.long(Double(heard) / Double(Speech.rate)) { return false }
            // Frame by frame, so that no piece is longer than the server takes.
            odd.append(contentsOf: new); var at = 0
            while at + Speech.frame <= odd.count { if let all = cutter.hear(Array(odd[at..<at + Speech.frame])) { close(all, heard - odd.count + at + Speech.frame) }; at += Speech.frame }
            odd.removeFirst(at); return true
        }
    }
    /// A second more is still ten minutes to whoever looks at the clock.
    static func long(_ seconds: Double) -> Bool { seconds > Double(most + 1) }
    private func close(_ all: [Int16], _ end: Int) { let speech = Wav.trim(all); pieces.append(Piece(sound: speech ?? [], end: end, text: speech == nil ? "" : nil)) }
    /// The file is read to its end.
    func end() { lock.withLock { _ = cutter.hear(odd).map { close($0, heard) }; odd = []; let last = cutter.rest(); if !last.isEmpty { close(last, heard) } } }

    public struct Now: Equatable, Sendable {
        /// The words up to the first piece that is missing, and where that is, in seconds.
        public let text: String, seconds: Double
    }
    public var now: Now {
        lock.withLock {
            let done = pieces.prefix { $0.text != nil }
            return Now(text: Speech.join(done.compactMap(\.text)), seconds: Double(done.last?.end ?? 0) / Double(Speech.rate))
        }
    }
    /// The whole length in seconds.
    public var seconds: Double { lock.withLock { Double(heard) / Double(Speech.rate) } }

    /// Sends what is missing and waits for the text. When it fails, `now` still has the words before the first missing piece.
    public func answer() async throws -> Speech.Heard {
        lock.withLock { failed = nil; for i in pieces.indices { pieces[i].sent = false } }
        await withTaskGroup(of: Void.self) { both in for _ in 0..<2 { both.addTask { while let (n, sound) = self.next() { await self.send(n, sound) } } } }
        try Task.checkCancellation()
        let text = now.text
        if let why = lock.withLock({ failed?.why }) {
            if why.code == "quota_exceeded", !text.isEmpty { return .init(text: text, cut: true) }
            throw why
        }
        if text.isEmpty { throw BackendError("file_silent") }
        return .init(text: text, cut: false)
    }
    private func next() -> (Int, [Int16])? {
        lock.withLock {
            guard !Task.isCancelled, failed == nil, let n = pieces.firstIndex(where: { $0.text == nil && !$0.sent }) else { return nil }
            pieces[n].sent = true; return (n, pieces[n].sound)
        }
    }
    private func send(_ n: Int, _ sound: [Int16]) async {
        for again in 0... {
            do {
                let text = try await ask(sound); got(n, text); return
            } catch {
                if Task.isCancelled { return }
                let e = error as? BackendError ?? BackendError("engine_error")
                if Speech.nobody(e.code) { got(n, ""); return }
                if e.code == "rate_limited", again < 6, needed(n), (try? await wait()) != nil, needed(n) { continue }
                lock.withLock { if n < failed?.at ?? .max { failed = (n, e) } }; return
            }
        }
    }
    /// Not when a piece before it is missing: the text ends there anyway.
    private func needed(_ n: Int) -> Bool { lock.withLock { n < failed?.at ?? .max } }
    private func got(_ n: Int, _ text: String) { lock.withLock { pieces[n].text = text; pieces[n].sound = [] }; show() }
}
