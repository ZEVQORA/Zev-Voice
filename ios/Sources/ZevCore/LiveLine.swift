import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// One piece of speech on its way to the server while the user is still speaking. Same as live.rs and AsrClient.Live.
public protocol LivePiece: Sendable {
    func hear(_ sound: [Int16])
    /// The microphone is closed: the whole text. Nil: this way did not work, send the sound as usual.
    func finish() async -> String?
    /// `own`: waits for what the phone heard of the same sound. The server joins the two (app/ears.py).
    func finish(own: Own?) async -> String?
    func cancel()
}
public typealias Own = @Sendable () async -> String?
extension LivePiece { public func finish(own: Own?) async -> String? { await finish() } }

/// The sound out and the words back over one WebSocket to our own server.
public final class LiveLine: LivePiece, @unchecked Sendable {
    private enum Step: Sendable { case sound(Data), end(Own?) }
    private let steps: AsyncStream<Step>, push: AsyncStream<Step>.Continuation
    private let lock = NSLock()
    private var rest = Data(), socket: URLSessionWebSocketTask?, work: Task<String?, Never>?, over = false
    /// A tenth of a second at a time: the keyboard's microphone gives five times smaller pieces.
    private static let piece = 3200

    /// `request` brings the address and the sign-in. `answered` gets the last message as it came, `show` the words so far.
    init(words: String, english: Bool = false, tidy: Bool = false, request: @escaping @Sendable () async -> URLRequest?, answered: @escaping @Sendable (Data) async -> String?, show: @escaping @Sendable (String) -> Void) {
        (steps, push) = AsyncStream.makeStream()
        work = Task { [weak self, steps] in
            guard let r = await request(), let self, let first = try? JSONSerialization.data(withJSONObject: ["style": tidy ? "natural" : "raw", "output_language": english ? "en" : "mn", "words": words]) else { return nil }
            let s = URLSession.shared.webSocketTask(with: r); s.maximumMessageSize = 1 << 20
            guard self.open(s) else { return nil }
            defer { s.cancel(with: .normalClosure, reason: nil) }
            let answer = Task { () -> String? in
                while let m = try? await s.receive() {
                    let d: Data; switch m { case .string(let t): d = Data(t.utf8); case .data(let b): d = b; @unknown default: continue }
                    guard let o = try? JSONSerialization.jsonObject(with: d) as? [String: Any] else { continue }
                    if let t = o["partial"] as? String { show(t) } else if o["status"] != nil { return (o["status"] as? NSNumber)?.intValue == 200 ? await answered(d) : nil }
                }
                return nil
            }
            defer { answer.cancel() }
            do {
                try await s.send(.string(String(decoding: first, as: UTF8.self)))
                for await step in steps {
                    switch step {
                    case .sound(let d): try await s.send(.data(d))
                    case .end(nil): try await s.send(.string(#"{"end":true}"#))
                    case .end(let own?):
                        try await s.send(.string(#"{"end":true,"own":true}"#))
                        Task { if let d = try? JSONSerialization.data(withJSONObject: ["own": await own() ?? ""]) { try? await s.send(.string(String(decoding: d, as: UTF8.self))) } }
                    }
                }
            } catch { return nil }
            if Task.isCancelled { return nil }
            let late = Task { try? await Task.sleep(nanoseconds: 12_000_000_000); if !Task.isCancelled { s.cancel(with: .goingAway, reason: nil) } }
            defer { late.cancel() }
            return await answer.value
        }
    }
    private func open(_ s: URLSessionWebSocketTask) -> Bool { lock.withLock { if over { return false }; socket = s; s.resume(); return true } }

    public func hear(_ sound: [Int16]) {
        lock.withLock {
            guard !over else { return }
            sound.withUnsafeBytes { rest.append(contentsOf: $0) } // both phones and the server are little-endian
            if rest.count >= Self.piece { push.yield(.sound(rest)); rest = Data() }
        }
    }
    public func finish() async -> String? { await finish(own: nil) }
    public func finish(own: Own?) async -> String? {
        lock.withLock { if !over { if !rest.isEmpty { push.yield(.sound(rest)) }; push.yield(.end(own)); push.finish(); over = true } }
        return await work?.value
    }
    public func cancel() { let s = lock.withLock { over = true; push.finish(); return socket }; work?.cancel(); s?.cancel(with: .goingAway, reason: nil) }
}
