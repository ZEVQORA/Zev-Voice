import Foundation

/// How the keyboard uses the app's microphone. Apple gives keyboards none, so the app keeps one open for a few minutes
/// and the keyboard only says "start", "finish" or "cancel". Each side writes one small file in the shared container and
/// reads the other's. No sound and no text goes through here: the text waits in `Shared.draft`, as before.
/// The keyboard can write only with "Full Access"; without it `ask` returns nil and the old way stays.
public final class VoiceLink {
    public enum Act: String, Codable, Sendable { case start, finish, cancel, taken }
    public struct Ask: Codable, Equatable, Sendable { public let id: String, act: Act; let at: Double }
    public enum Phase: String, Codable, Sendable { case ready, listening, writing, done, failed }
    public struct State: Codable, Equatable, Sendable {
        public var phase: Phase
        /// The `start` this is about, so that a keyboard never takes the answer to another one's question.
        public var take: String?
        public var seconds = 0, levels: [Float] = []
        /// The draft that holds the finished text, or why there is none.
        public var draft: String?, problem: String?
        /// It is heard on the phone and not by the server.
        public var near: Bool?
        var at = 0.0
        public init(_ phase: Phase, take: String? = nil, seconds: Int = 0, levels: [Float] = [], draft: String? = nil, problem: String? = nil, near: Bool? = nil) {
            self.near = near; self.phase = phase; self.take = take; self.seconds = seconds; self.levels = levels; self.draft = draft; self.problem = problem
        }
    }
    /// The app writes at least once a second. Older than this: it is gone, whatever the file says.
    static let alive = 3.0, fresh = 8.0
    private let asks, says: URL?, now: () -> Double
    private var answered: String?

    public init(folder: URL?, now: @escaping () -> Double = { Date().timeIntervalSince1970 }) {
        asks = folder?.appendingPathComponent("voice-ask.json"); says = folder?.appendingPathComponent("voice-state.json"); self.now = now
    }
    private func write<T: Encodable>(_ v: T, _ to: URL?) -> Bool {
        guard let to, let d = try? JSONEncoder().encode(v) else { return false }
        return (try? d.write(to: to, options: .atomic)) != nil
    }
    private func read<T: Decodable>(_ t: T.Type, _ from: URL?) -> T? { from.flatMap { try? Data(contentsOf: $0) }.flatMap { try? JSONDecoder().decode(t, from: $0) } }

    // MARK: the keyboard

    /// The id of what was asked. Nil: this keyboard may not write.
    @discardableResult public func ask(_ act: Act) -> String? {
        let a = Ask(id: UUID().uuidString, act: act, at: now())
        return write(a, asks) ? a.id : nil
    }
    /// Nil when the app is not there to listen.
    public var state: State? { read(State.self, says).flatMap { abs(now() - $0.at) < Self.alive ? $0 : nil } }

    // MARK: the app

    /// Each question once, and never an old one: a link from another app opens Zev Voice but cannot start the microphone.
    public func next() -> Ask? {
        guard let a = read(Ask.self, asks), a.id != answered, abs(now() - a.at) < Self.fresh else { return nil }
        answered = a.id; return a
    }
    public func say(_ s: State) { var s = s; s.at = now(); _ = write(s, says) }
    public func leave() { if let says { try? FileManager.default.removeItem(at: says) } }
}
