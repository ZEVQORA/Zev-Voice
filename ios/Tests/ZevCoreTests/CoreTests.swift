import XCTest
@testable import ZevCore

final class Field: Editor {
    var before = ""; var hasSelection = false
    func replace(_ n: Int, _ t: String) { before = String(before.dropLast(n)) + t }
}
final class CoreTests: XCTestCase {
    static let shared = URL(fileURLWithPath: #filePath).deletingLastPathComponent().appendingPathComponent("../../../shared").standardized
    static let words = Lexicon(words: try! Data(contentsOf: shared.appendingPathComponent("lexicon.tsv")), chat: try! Data(contentsOf: shared.appendingPathComponent("chat.tsv")))

    func make(_ english: Bool, _ convert: Bool = false) -> (Typist, Field) {
        let t = Typist(), f = Field(); t.words = Self.words; t.english = english; t.convert = convert; t.editor = f; return (t, f)
    }
    func write(_ t: Typist, _ s: String) { for c in s { c == " " ? t.space(quick: false) : t.type(String(c)) } }

    func testSharedCases() throws {
        for line in try String(contentsOf: Self.shared.appendingPathComponent("translit.tsv"), encoding: .utf8).split(separator: "\n") where !line.hasPrefix("#") {
            let p = line.split(separator: "\t").map(String.init)
            XCTAssertEqual(p[0] == "read" ? Self.words.toCyrillic(p[1]) : Translit.toLatin(p[1], nil), p[2], p[1])
        }
    }
    func testTyping() {
        var (t, f) = make(true)
        write(t, "sain bna"); XCTAssertTrue(t.suggestions().contains { $0.text == "байна" }); write(t, " uu"); XCTAssertEqual(f.before, "sain bna uu")
        (t, f) = make(true); write(t, "zugeer"); t.pick("зүгээр"); t.type("."); XCTAssertEqual(f.before, "зүгээр. ")
        (t, f) = make(true, true); write(t, "bi margaash ochno deploy hiihgui "); XCTAssertEqual(f.before, "би маргааш очно deploy хийхгүй ")
        XCTAssertTrue(t.delete()); XCTAssertEqual(f.before, "би маргааш очно deploy hiihgui "); XCTAssertFalse(t.delete())
        (t, f) = make(false); write(t, "сайн"); t.space(quick: false); t.space(quick: true); XCTAssertEqual(f.before, "сайн. ")
        (t, f) = make(false); write(t, "маргаа"); XCTAssertTrue(t.suggestions().contains { $0.text == "маргааш" })
        XCTAssertFalse(t.capital); f.before = ""; XCTAssertTrue(t.capital); f.before = "Hi. "; XCTAssertTrue(t.capital)
    }
    func testLearning() {
        let (t, f) = make(true); t.learning = true
        for m in ["khaana baigaa we", "bi khool idseen", "khun ikh baina", "bi khurdan ochno", "khairtai shuu", "bna bna bna", "khamag yum"] { write(t, m); t.space(quick: false); f.before = ""; t.fieldChanged() }
        XCTAssertEqual(t.dictated("Би хотод байна."), "bi khotod bna"); XCTAssertEqual(t.dictated("Чи 15:30-д ирэх үү?"), "chi 15:30-d irekh uu?")
        let again = Style.decode(t.style.encode())
        XCTAssertEqual(again.finish(Translit.toLatin("хотод байна.", again)), "khotod bna"); XCTAssertFalse(t.style.encode().contains("khaana baigaa"))
        t.learning = false; let n = t.style.learnedWords; write(t, "ajil ikhtei bsn "); XCTAssertEqual(t.style.learnedWords, n)
        t.assist = false; f.before = ""; write(t, "bna "); XCTAssertEqual(f.before, "bna "); XCTAssertTrue(t.suggestions().isEmpty)
    }
    func testKeys() {
        for globe in [false, true] { for p in [Keys.Page.mn, .en, .numbers, .more, .emoji] { for w in [320.0, 375, 393, 430, 852] {
            let keys = Keys.layout(p, width: w, top: 44, row: 54, globe: globe)
            for x in stride(from: 1.0, to: w, by: 7) { for y in stride(from: 45.0, to: 44 + 4 * 54, by: 9) { XCTAssertEqual(keys.filter { $0.contains(x, y) }.count, 1, "\(p) \(w) \(x) \(y)") } }
        } } }
    }
    func testWav() {
        XCTAssertEqual(Wav.pack([1, -1]).count, 48); XCTAssertNil(Wav.trim([Int16](repeating: 0, count: 48000)))
        let s = (0..<48000).map { $0 >= 16000 && $0 < 32000 ? Int16(6000 * sin(Double($0) * 0.2)) : 0 }
        XCTAssertEqual(Double(Wav.trim(s)!.count) / 16000, 1.6, accuracy: 0.1)
    }
    func testSpeed() {
        let (t, f) = make(true), begin = Date(); for w in ["zugeer", "margaash", "holbogdohgui", "uulzaltad", "medeelliin"] { for n in 1...w.count { f.before = "bi " + w.prefix(n); _ = t.suggestions() } }
        print("ms per key press:", Date().timeIntervalSince(begin) * 1000 / 42)
    }
    func testConfig() {
        XCTAssertFalse(Backend.Config(api: "http://x.mn", supabase: "https://p.supabase.co", key: "sb_publishable_a").ready)
        XCTAssertFalse(Backend.Config(api: "https://x.mn", supabase: "https://p.supabase.co", key: "sb_secret_a").ready)
        XCTAssertTrue(Backend.Config(api: "https://x.mn/", supabase: "https://p.supabase.co", key: "sb_publishable_a").ready)
    }
}
