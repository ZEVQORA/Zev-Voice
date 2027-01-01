import Foundation
import ZevASR
import ZevCore

/// The recogniser on this phone (native/zev-asr). One line of work for all of it, away from the screen: a second dictation
/// waits for the first, and the memory is let go when nobody speaks for a while.
public final class Native: @unchecked Sendable {
    private let dir: String, line = DispatchQueue(label: "zev.near", qos: .userInitiated)
    /// Two, the number of fast cores every iPhone since the XS has. Four would wait for the slow ones. Not measured on a phone yet.
    private static let threads: Int32 = 2
    private var used = 0
    public init(_ dir: URL) { self.dir = dir.path }

    /// Ready before the first word.
    public func warm(_ lang: String) { line.async { [self] in _ = zev_warm(dir, lang, Self.threads); later() } }
    public func rest() { line.async { zev_rest() } }
    private func later() { used += 1; let mine = used; line.asyncAfter(deadline: .now() + 60) { [self] in if mine == used { zev_rest() } } }
    public static let put: Voices.Put = { dir, name, got in
        guard let e = zev_install(dir, name, got) else { return nil }
        defer { zev_free(e) }; return String(cString: e)
    }
    public func remove(_ pack: String) { line.sync { zev_remove(dir, pack) } }
    public func take(_ lang: String, _ words: String) -> Near { Take(self, lang, words) }

    private final class Take: Near, @unchecked Sendable {
        private let n: Native, lock = NSLock()
        private var id: Int64 = 0, over = false // `id` is touched on the line of work only, but for `cancel`
        init(_ n: Native, _ lang: String, _ words: String) {
            self.n = n; n.line.async { [self] in
                n.used += 1; let new = gone ? 0 : zev_start(n.dir, lang, words, Native.threads)
                let late = lock.withLock { id = new; return over }; if late, new > 0 { zev_cancel(new) }
            }
        }
        private var gone: Bool { lock.withLock { over } }
        func hear(_ sound: [Int16]) { n.line.async { [self] in if !gone, id > 0 { sound.withUnsafeBufferPointer { zev_push(id, $0.baseAddress, $0.count) } } } }
        func answer() async throws -> String {
            try await withCheckedThrowingContinuation { done in
                n.line.async { [self] in
                    defer { n.later() }
                    if gone { done.resume(throwing: CancellationError()); return }
                    guard id > 0, let p = zev_finish(id) else { done.resume(throwing: BackendError("voice_file")); return }
                    let said = String(cString: p); zev_free(p)
                    if gone || said == "-cancelled" { done.resume(throwing: CancellationError()); return }
                    guard said.hasPrefix("+") else { done.resume(throwing: BackendError("voice_file")); return }
                    let text = said.dropFirst().trimmingCharacters(in: .whitespacesAndNewlines)
                    if text.isEmpty { done.resume(throwing: BackendError("empty_result")) } else { done.resume(returning: text) }
                }
            }
        }
        /// At once, even while it is being heard.
        func cancel() { let now = lock.withLock { over = true; return id }; if now > 0 { zev_cancel(now) } }
    }
}
