import Foundation
import XCTest
@testable import ZevCore

/// What the phone heard by itself comes off the user's time. shared/minutes.tsv, the same on Android and the computer.
final class MinutesTests: XCTestCase {
    func testTheSameAsOnTheOthers() throws {
        let file = URL(fileURLWithPath: #filePath).deletingLastPathComponent().appendingPathComponent("../../../shared/minutes.tsv")
        var n = 0
        for line in try String(contentsOf: file, encoding: .utf8).split(separator: "\n") where !line.hasPrefix("#") {
            let c = line.split(separator: "\t", omittingEmptySubsequences: false).map(String.init), now = c[0]; var m = Minutes(), u: Usage?
            if c[1] != "-" {
                let s = c[1].split(separator: ",").map(String.init), end = ISO8601DateFormatter().date(from: s[5] + "T04:00:00Z").map { Int($0.timeIntervalSince1970) }
                u = try JSONDecoder().decode(Usage.self, from: Data(#"{"plan":"\#(s[0])","share":0.5,"left_seconds":\#(s[1]),"today_seconds":\#(s[2]),"resets":"\#(s[4])"}"#.utf8)); u?.day = s[3]; u?.until = end
            }
            for e in c[2].split(separator: " ") {
                let at = String(e.prefix(10)), s = Int(e.dropFirst(11))!
                if e.dropFirst(10).first == "+" { m.heard(at, s) } else { m.told(at, s) }
                m = try JSONDecoder().decode(Minutes.self, from: JSONEncoder().encode(m))
            }
            XCTAssertEqual([m.left(now, u), m.today(now, u), m.owed(now)], c[3...5].map { Int($0)! }, String(line)); XCTAssertEqual(m.room(now, u), c[3] != "0" || c[4] != "0"); n += 1
        }
        XCTAssertGreaterThan(n, 15)
    }
    func testShown() throws {
        let now = "2026-12-10"; var m = Minutes(), u = try JSONDecoder().decode(Usage.self, from: Data(#"{"plan":"plus","share":0.5,"left_seconds":3600,"today_seconds":60,"resets":"2027-01-01"}"#.utf8)); u.day = now
        XCTAssertEqual(m.shown(now, u), u); m.heard(now, 1800); XCTAssertEqual(m.shown(now, u).percent, 75); XCTAssertEqual(m.shown(now, u).left, 1800)
        m.heard(now, 1795); XCTAssertEqual(m.shown(now, u).percent, 99); m.heard(now, 60); XCTAssertEqual(m.shown(now, u).percent, 100); XCTAssertFalse(m.room(now, u))
        XCTAssertEqual(Minutes.day(Date(timeIntervalSince1970: 1_798_732_800)), "2027-01-01") // 2026-12-31 16:00 in London is midnight here
        XCTAssertEqual(Minutes.of([Int16](repeating: 0, count: 48_000)), 0); XCTAssertEqual(Minutes.of((0..<80_000).map { $0 % 2 == 0 ? 9000 : -9000 }), 5)
    }
    /// The phone's own sentence is counted; one the server may have counted is not counted twice; and a month that is gone is gone here too.
    func testWhatADictationCosts() async throws {
        final class Fake: Near, @unchecked Sendable { func hear(_ s: [Int16]) {}; func answer() async throws -> String { "үг" }; func cancel() {} }
        let sound: [Int16] = (0..<80_000).map { $0 % 2 == 0 ? 9000 : -9000 }
        for (mode, code, cost) in [(Voices.Mode.phone, "", 5), (.auto, "no_network", 5), (.auto, "busy", 0)] {
            let s = Speech(phone: { Fake() }, mode: mode) { _ in throw BackendError(code) }; s.hear(sound); s.end()
            let text = try await s.answer().text; XCTAssertEqual(text, "үг"); XCTAssertEqual(s.cost, cost, code)
        }
        let gone = Speech(phone: { Fake() }, mode: .auto) { _ in throw BackendError("quota_exceeded") }; gone.hear(sound); gone.end()
        do { _ = try await gone.answer(); XCTFail("heard for free") } catch { XCTAssertEqual((error as? BackendError)?.code, "quota_exceeded") }
        XCTAssertEqual(gone.cost, 0)
    }
}
