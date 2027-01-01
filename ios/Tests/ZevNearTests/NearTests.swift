import XCTest
import ZevCore
import ZevNear

/// The real recogniser through the same Swift the app uses. ZEV_ASR_LIB: the folder of libzev_asr.so or .a, ZEV_MODELS: scripts/voices.py.
final class NearTests: XCTestCase {
    private var models: URL { URL(fileURLWithPath: ProcessInfo.processInfo.environment["ZEV_MODELS"] ?? "/nowhere") }
    private func sentence() throws -> [Int16] {
        let d = try Data(contentsOf: URL(fileURLWithPath: #filePath).deletingLastPathComponent().appendingPathComponent("../../../native/zev-asr/tests/mn.wav"))
        return d.dropFirst(44).withUnsafeBytes { Array($0.bindMemory(to: Int16.self)) }
    }
    private func give(_ s: Speech, _ sound: [Int16]) { for at in stride(from: 0, to: sound.count, by: 1600) { s.hear(Array(sound[at..<min(at + 1600, sound.count)])) } }

    func testASentenceWithoutTheServer() async throws {
        let n = Native(models), sound = try sentence(); n.warm("")
        for lang in ["", "mn"] {
            let s = Speech(phone: { n.take(lang, "Гизагийн пирамид") }, mode: .phone) { _ in XCTFail("the server was asked"); return "" }
            give(s, sound); XCTAssertTrue(s.end()); let from = Date(), text = try await s.answer().text
            XCTAssertTrue(text.hasPrefix("Пирамид") && text.contains("дүрслэлийг харуулах"), text); print("near: \(Int(Date().timeIntervalSince(from) * 1000)) ms after the last sound: \(text)")
        }
        n.rest()
    }
    func testServerFailsAndThePhoneHearsTheSameSound() async throws {
        let n = Native(models), s = Speech(phone: { n.take("", "") }, mode: .auto) { _ in throw BackendError("no_network") }
        give(s, try sentence()); s.end(); let text = try await s.answer().text; XCTAssertTrue(text.contains("харуулах"), text); XCTAssertTrue(s.fell)
    }
    func testCancelAndNoFiles() async throws {
        let n = Native(models), gone = n.take("mn", ""), sound = try sentence(); gone.hear(sound); gone.cancel()
        do { _ = try await gone.answer(); XCTFail("it was cancelled") } catch { XCTAssertTrue(error is CancellationError) }
        let none = Native(URL(fileURLWithPath: "/nowhere")).take("mn", ""); none.hear(sound)
        do { _ = try await none.answer(); XCTFail("no files") } catch { XCTAssertEqual((error as? BackendError)?.code, "voice_file") }
        let after = n.take("mn", ""); after.hear(sound); let text = try await after.answer(); XCTAssertTrue(text.contains("харуулах"), text)
    }
    func testInstallRefusesAWrongFile() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("zev-near-\(UUID().uuidString)"), got = dir.appendingPathComponent("mn.tzf.part"); defer { try? FileManager.default.removeItem(at: dir) }
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true); try Data(count: 100).write(to: got)
        XCTAssertEqual(Native.put(dir.path, "mn.tzf", got.path), "wrong file"); XCTAssertFalse(FileManager.default.fileExists(atPath: dir.appendingPathComponent("mn.tzf").path))
    }
}
