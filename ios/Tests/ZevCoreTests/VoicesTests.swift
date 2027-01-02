import XCTest
@testable import ZevCore
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

private final class Box<T>: @unchecked Sendable { private let lock = NSLock(); private var v: T; init(_ v: T) { self.v = v }; func with<R>(_ f: (inout T) -> R) -> R { lock.withLock { f(&v) } }; var now: T { with { $0 } } }
/// Stands in for the recogniser and remembers what it was given. The real one: ZevNearTests.
private final class Pretend: Near, @unchecked Sendable {
    let heard = Box(0), canceled = Box(false), says: Result<String, Error>
    init(_ says: Result<String, Error>) { self.says = says }
    func hear(_ s: [Int16]) { heard.with { $0 += s.count } }
    func answer() async throws -> String { if canceled.now { throw CancellationError() }; return try says.get() }
    func cancel() { canceled.with { $0 = true } }
}

final class VoicesTests: XCTestCase {
    private let talk = (0..<32_000).map { Int16(8000 * sin(Double($0) * 0.1)) }
    private func list() throws -> String { try String(contentsOf: URL(fileURLWithPath: #filePath).deletingLastPathComponent().appendingPathComponent("../../../shared/voices.tsv"), encoding: .utf8) }
    private func folder() -> URL { FileManager.default.temporaryDirectory.appendingPathComponent("zev-voices-\(UUID().uuidString)") }

    func testWhoListens() {
        func who(_ m: Voices.Mode, _ ready: Bool = true, server: Bool = true, online: Bool = true, trouble: Bool = false) -> Bool { Voices.phone(m, ready: ready, server: server, online: online, trouble: trouble) }
        XCTAssertFalse(who(.auto)); XCTAssertTrue(who(.auto, online: false)); XCTAssertTrue(who(.auto, server: false)); XCTAssertTrue(who(.auto, trouble: true))
        XCTAssertFalse(who(.auto, false, online: false), "nothing to hear it with")
        XCTAssertTrue(who(.phone)); XCTAssertTrue(who(.phone, false), "never the server, even with nothing here")
        XCTAssertFalse(who(.cloud, server: false, online: false, trouble: true))
    }
    func testListIsTheSameAsOnTheOthers() throws {
        let v = Voices(dir: folder(), list: try list())
        XCTAssertEqual(v.packs, ["mn", "en"]); XCTAssertEqual(v.title("mn"), "Монгол"); XCTAssertEqual(v.title("en"), "English, Русский")
        XCTAssertTrue(v.base.hasPrefix("https://huggingface.co/") && v.base.hasSuffix("/")); XCTAssertEqual(v.items.count, 5); XCTAssertTrue(v.items.allSatisfy { $0.sha.count == 64 })
        XCTAssertEqual(v.langs, []); XCTAssertEqual(Voices.megabytes(v.size("mn")), "39 MB")
    }
    func testFetchGoesOnWhereItStopped() async throws {
        let all = Data((0..<5_000_000).map { UInt8(truncatingIfNeeded: $0 &* 31) }), asked = Box<[String]>([]), dir = folder(); defer { try? FileManager.default.removeItem(at: dir) }
        let v = Voices(dir: dir, list: "# https://x.invalid/m/\na\tmn\ta.bin\t5000000\t\(String(repeating: "0", count: 64))\t5000000\tx\n")
        let shown = Box<[Int]>([]), down = Box(true)
        let get: Voices.Get = { r in
            let range = r.value(forHTTPHeaderField: "Range")!; asked.with { $0.append(range) }
            XCTAssertNil(r.value(forHTTPHeaderField: "Authorization")); XCTAssertEqual(r.url?.absoluteString, "https://x.invalid/m/a.bin.gz")
            let ends = range.dropFirst(6).split(separator: "-").map { Int($0)! }
            if ends[0] >= 2 << 20, down.now { throw URLError(.networkConnectionLost) }
            return (all[ends[0]...ends[1]], 206)
        }
        let put: Voices.Put = { d, n, got in (try? FileManager.default.moveItem(atPath: got, toPath: d + "/" + n)) == nil ? "wrong file" : nil }
        do { try await v.fetch("a", get: get, put: put) { n, _ in shown.with { $0.append(n) } }; XCTFail("the net was down") } catch { XCTAssertEqual((error as? BackendError)?.code, "no_network") }
        XCTAssertEqual(asked.now.count, 4, "the first part, then three tries"); XCTAssertFalse(v.ready("a"))
        down.with { $0 = false }; asked.with { $0 = [] }
        try await v.fetch("a", get: get, put: put) { n, _ in shown.with { $0.append(n) } }
        XCTAssertEqual(asked.now.first, "bytes=2097152-4194303", "not from the beginning"); XCTAssertEqual(try Data(contentsOf: dir.appendingPathComponent("a.bin")), all)
        XCTAssertTrue(v.ready("a")); XCTAssertEqual(v.langs, ["mn"]); XCTAssertEqual(shown.now.last, 5_000_000); XCTAssertEqual(shown.now, shown.now.sorted())
        v.remove("a"); XCTAssertFalse(v.ready("a")); XCTAssertEqual(try FileManager.default.contentsOfDirectory(atPath: dir.path), [])
    }
    func testWrongFileIsRefused() async throws {
        let dir = folder(); defer { try? FileManager.default.removeItem(at: dir) }
        let v = Voices(dir: dir, list: "# https://x.invalid/\na\tmn\ta.bin\t10\t0\t10\tx\n")
        do { try await v.fetch("a", get: { _ in (Data(count: 10), 206) }, put: { _, _, _ in "wrong file" }) { _, _ in }; XCTFail() } catch { XCTAssertEqual((error as? BackendError)?.code, "wrong_file") }
        do { try await v.fetch("a", get: { _ in (Data(count: 10), 200) }, put: { _, _, _ in nil }) { _, _ in }; } catch { XCTAssertEqual((error as? BackendError)?.code, "wrong_file") }
        XCTAssertFalse(v.ready("a"))
    }

    // MARK: who hears a dictation

    func testOnlyThePhone() async throws {
        let near = Pretend(.success("Сайн уу.")), server = Box(0)
        let s = Speech(line: { _ in server.with { $0 += 1 }; fatalError("a line to the server") }, phone: { near }, mode: .phone) { _ in server.with { $0 += 1 }; return "үүл" }
        s.hear(talk); XCTAssertTrue(s.here); XCTAssertTrue(s.end()); let said = try await s.answer()
        XCTAssertEqual(said, .init(text: "Сайн уу.", cut: false)); XCTAssertEqual(server.now, 0); XCTAssertEqual(near.heard.now, talk.count); XCTAssertFalse(s.fell)
    }
    func testOnlyThePhoneNeverFallsBack() async throws {
        let server = Box(0), s = Speech(phone: { Pretend(.failure(BackendError("voice_file"))) }, mode: .phone) { _ in server.with { $0 += 1 }; return "үүл" }
        s.hear(talk); s.end(); do { _ = try await s.answer(); XCTFail() } catch { XCTAssertEqual((error as? BackendError)?.code, "voice_file") }
        XCTAssertEqual(server.now, 0)
        let quiet = Speech(phone: { Pretend(.success("юу ч биш")) }, mode: .phone) { _ in "" }; quiet.hear([Int16](repeating: 3, count: 16_000)); XCTAssertFalse(quiet.end())
    }
    func testAutoAsksTheServerFirst() async throws {
        let made = Box(0), good = Speech(phone: { made.with { $0 += 1 }; return Pretend(.success("утас")) }, mode: .auto) { _ in "үүл" }
        good.hear(talk); good.end(); let a = try await good.answer(); XCTAssertEqual(a.text, "үүл"); XCTAssertEqual(made.now, 0, "not both"); XCTAssertFalse(good.here)
        let near = Pretend(.success("утас")), bad = Speech(phone: { near }, mode: .auto) { _ in throw BackendError("no_network") }
        bad.hear(talk); bad.end(); let b = try await bad.answer(); XCTAssertEqual(b.text, "утас"); XCTAssertTrue(bad.fell); XCTAssertEqual(near.heard.now, talk.count, "the same sound, all of it")
        let cloud = Speech(phone: { near }, mode: .cloud) { _ in throw BackendError("no_network") }
        cloud.hear(talk); cloud.end(); do { _ = try await cloud.answer(); XCTFail() } catch { XCTAssertEqual((error as? BackendError)?.code, "no_network") }
        let both = Speech(phone: { Pretend(.failure(BackendError("voice_file"))) }, mode: .auto) { _ in throw BackendError("busy") }
        both.hear(talk); both.end(); do { _ = try await both.answer(); XCTFail() } catch { XCTAssertEqual((error as? BackendError)?.code, "busy", "what the server said") }
    }
    /// Both hear it: the line gets what the phone heard, and the phone hears each piece once.
    func testBothHearIt() async throws {
        final class Line: LivePiece, @unchecked Sendable { let got = Box<[String]>([]); func hear(_ s: [Int16]) {}; func finish() async -> String? { "ганцаараа" }; func cancel() {}
            func finish(own: Own?) async -> String? { let t = await own?() ?? "-"; got.with { $0.append(t) }; return "хоёулаа" } }
        let line = Line(), near = Pretend(.success("утас")), s = Speech(line: { _ in line }, phone: { near }, mode: .auto) { _ in "үүл" }
        s.hear(talk); s.end(); let a = try await s.answer(); XCTAssertEqual(a.text, "хоёулаа"); XCTAssertEqual(line.got.now, ["утас"]); XCTAssertEqual(near.heard.now, talk.count); XCTAssertFalse(s.here)
        let broken = Speech(line: { _ in line }, phone: { Pretend(.failure(BackendError("voice_file"))) }, mode: .auto) { _ in "үүл" }
        broken.hear(talk); broken.end(); let b = try await broken.answer(); XCTAssertEqual(b.text, "хоёулаа", "the phone could not: the server alone"); XCTAssertEqual(line.got.now, ["утас", "-"])
        let cloud = Speech(line: { _ in line }, phone: { near }, mode: .cloud) { _ in "үүл" }; cloud.hear(talk); cloud.end(); _ = try await cloud.answer(); XCTAssertEqual(line.got.now.count, 3); XCTAssertEqual(near.heard.now, talk.count, "the server only")
    }
    func testSlowServer() async throws {
        let s = Speech(phone: { Pretend(.success("утас")) }, mode: .auto) { _ in try await Task.sleep(nanoseconds: 60_000_000_000); return "хожуу" }
        s.hear(talk); s.end(); let from = Date(), a = try await s.answer(); XCTAssertEqual(a.text, "утас")
        XCTAssertEqual(Date().timeIntervalSince(from), Speech.patience, accuracy: 1.5)
    }
    func testCancelled() async throws {
        let near = Pretend(.success("утас")), s = Speech(phone: { near }, mode: .phone) { _ in "үүл" }
        s.hear(talk); s.cancel(); XCTAssertTrue(near.canceled.now); do { _ = try await s.answer(); XCTFail("nothing comes after a cancel") } catch {}
    }
}
