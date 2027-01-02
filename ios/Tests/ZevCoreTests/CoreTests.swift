import XCTest
#if canImport(CryptoKit)
import CryptoKit
#endif
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif
@testable import ZevCore

final class Field: Editor {
    var before = ""; var hasSelection = false
    func replace(_ n: Int, _ t: String) { before = String(before.dropLast(n)) + t }
}
final class CoreTests: XCTestCase {
    static let shared = URL(fileURLWithPath: #filePath).deletingLastPathComponent().appendingPathComponent("../../../shared").standardized
    static let words = Lexicon(words: try! Data(contentsOf: shared.appendingPathComponent("lexicon.tsv")), chat: try! Data(contentsOf: shared.appendingPathComponent("chat.tsv")), english: try! Data(contentsOf: shared.appendingPathComponent("english.tsv")), sounds: try! Data(contentsOf: shared.appendingPathComponent("sounds.tsv")))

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
    /// English words written in Mongolian letters are known by their sound; Mongolian ones stay as they are.
    func testEnglishByItsSound() throws {
        for line in try String(contentsOf: Self.shared.appendingPathComponent("heard.tsv"), encoding: .utf8).split(separator: "\n") where !line.hasPrefix("#") {
            let p = line.split(separator: "\t").map(String.init); _ = Self.words; XCTAssertEqual(Translit.toLatin(p[0], nil), p[1])
        }
    }
    /// Latin stays Latin, also in what is offered: English, or Mongolian as they spell it.
    func testLatinOffers() throws {
        for line in try String(contentsOf: Self.shared.appendingPathComponent("latin.tsv"), encoding: .utf8).split(separator: "\n") where !line.hasPrefix("#") {
            let p = line.split(separator: "\t", omittingEmptySubsequences: false).map(String.init), (t, f) = make(true); f.before = p[0]
            XCTAssertEqual(t.suggestions().map(\.text).joined(separator: " | "), p[1], "offered for \(p[0])")
        }
        let (t, f) = make(true); for (a, b) in [("khaana", "хаана"), ("khool", "хоол"), ("khun", "хүн")] { t.style.observe(a, b) }
        f.before = "ire"; XCTAssertTrue(t.suggestions().contains { $0.text == "irekh" })
    }
    /// A sum: only the answer is offered, and nothing goes into the field before it is tapped.
    func testSums() throws {
        for line in try String(contentsOf: Self.shared.appendingPathComponent("sums.tsv"), encoding: .utf8).split(separator: "\n") where !line.hasPrefix("#") {
            let p = line.split(separator: "\t", omittingEmptySubsequences: false).map(String.init), (t, f) = make(false); f.before = p[0]
            XCTAssertEqual(Sums.of(p[0]) ?? "", p[1], "sum \(p[0])"); guard !p[1].isEmpty else { continue }
            XCTAssertEqual(t.suggestions().map(\.text), [p[1]]); t.pick(p[1]); XCTAssertEqual(f.before, p[0] + p[1] + " ")
        }
    }
    /// A slip of the finger: the word that was meant is offered and nothing changes by itself.
    func testSlips() throws {
        for line in try String(contentsOf: Self.shared.appendingPathComponent("near.tsv"), encoding: .utf8).split(separator: "\n") where !line.hasPrefix("#") {
            let p = line.split(separator: "\t", omittingEmptySubsequences: false).map(String.init), (t, f) = make(!Translit.hasCyrillic(p[0])); f.before = p[0]
            XCTAssertEqual(t.suggestions().map(\.text).joined(separator: " | "), p[1], "meant by \(p[0])"); XCTAssertEqual(f.before, p[0])
        }
    }
    func testTyping() {
        var (t, f) = make(true)
        write(t, "sain bna"); XCTAssertFalse(t.suggestions().contains { Translit.hasCyrillic($0.text) }); write(t, " uu"); XCTAssertEqual(f.before, "sain bna uu")
        (t, f) = make(true); write(t, "zugeer"); t.pick("зүгээр"); t.type("."); XCTAssertEqual(f.before, "зүгээр. ")
        (t, f) = make(true, true); write(t, "bi margaash"); XCTAssertEqual(t.suggestions().first?.text, "маргааш"); write(t, " ochno deploy hiihgui "); XCTAssertEqual(f.before, "би маргааш очно deploy хийхгүй ")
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
        for make in 0..<3 { for globe in [false, true] { for p in [Keys.Page.mn, .en, .numbers, .more, .emoji] { for w in [320.0, 375, 393, 430, 852] {
          for margin in [0, 3.67] {
            let keys = Keys.layout(p, width: w, top: 44, row: 54, globe: globe, form: KeyForm(make: make), margin: margin)
            XCTAssertEqual(keys.map { $0.x + $0.before }.min()!, margin, accuracy: 1, "nothing is drawn at the edge")
            let from: Double = p == .emoji ? 207 : 45, to: Double = 260
            for x in stride(from: 1.0, to: w, by: 7) { for y in stride(from: from, to: to, by: 9) { XCTAssertEqual(keys.filter { $0.contains(x, y) }.count, 1, "\(p) \(w) \(x) \(y)") } }
            guard make == KeyForm.iphone else { continue }
            let drawn = keys.filter { $0.kind == .text && p != .emoji && ($0.y < 44 + 2 * 54 || p == .mn || p == .en) }.map { $0.width - $0.before - $0.after }
            for d in drawn { XCTAssertEqual(d, drawn[0], accuracy: 0.001, "letters are drawn equally wide") }
        } } } } }
    }
    func testAddresses() {
        // Android's Keys.java builds the same.
        for make in 0..<3 { for p in [Keys.Page.mn, .en, .numbers] {
            func row(_ f: Keys.Field) -> [Keys.Key] { let k = Keys.layout(p, width: 400, top: 0, row: 50, form: KeyForm(make: make), field: f); return k.filter { $0.y == k.last!.y } }
            let plain = row(.text), mail = row(.email), web = row(.web)
            guard p != .numbers else { XCTAssertEqual(plain, mail); continue }
            XCTAssertEqual(mail.filter { $0.text == "@" }.count, 1); XCTAssertEqual(web.filter { $0.text == "/" }.count, 1)
            XCTAssertEqual(mail.filter { $0.text == "." }.count, 1); XCTAssertFalse(plain.contains { $0.text == "@" || $0.text == "/" })
            XCTAssertEqual(mail.last!.width, plain.last!.width, accuracy: 0.01, "only the space bar makes room"); XCTAssertEqual(mail[1].width, plain[1].width, accuracy: 0.01)
        } }
        let top = Keys.layout(.mn, width: 400, top: 0, row: 50).prefix(10)
        XCTAssertEqual(top.map { $0.more.last! }.joined(), "1234567890"); XCTAssertEqual(top.first { $0.text == "у" }?.more.first, "ү")
    }
    func testForms() {
        // Android's Keys.java builds the same: names of the choices, a row of digits, two spaces for two thumbs.
        XCTAssertEqual(Set(Keys.layout(.mn, width: 393, top: 0, row: 55, form: KeyForm(make: KeyForm.samsung)).map(\.y)).count, 5)
        XCTAssertEqual(Keys.layout(.mn, width: 393, top: 0, row: 55, form: KeyForm(make: KeyForm.zev)).filter { $0.text == "." }.count, 1)
        for place in 1...3 { for make in 0..<3 { for p in [Keys.Page.mn, .en, .numbers] {
            let plain = Keys.layout(p, width: 393, top: 0, row: 55, form: KeyForm(make: make)), keys = Keys.layout(p, width: 393, top: 0, row: 55, form: KeyForm(make: make, place: place))
            XCTAssertEqual(keys.count, plain.count + (place == 1 ? 1 : 0)); XCTAssertEqual(Set(keys.map(\.text)), Set(plain.map(\.text)))
            for k in keys { XCTAssertTrue(k.x >= 0 && k.x + k.width <= 393.01); XCTAssertEqual(Keys.at(keys, k.x + k.width / 2, k.y + 5), k) }
            if place > 1 { XCTAssertGreaterThan(place == 2 ? 393 - keys.map { $0.x + $0.width }.max()! : keys.map(\.x).min()!, 70) }
        } } }
        let odd = KeyForm(make: 9, shape: -1, place: 7); XCTAssertEqual([odd.make, odd.shape, odd.place], [2, 0, 3])
        XCTAssertNil(Theme.plain(KeyForm.iphone, night: true)); XCTAssertEqual(Theme.plain(KeyForm.zev, night: true)?.dark, true)
    }
    func testEmoji() throws {
        let t = try String(contentsOf: Self.shared.appendingPathComponent("emoji.tsv"), encoding: .utf8)
        for age in 0...4 {
            let all = Keys.pages(t, age: age); XCTAssertEqual(all.count, Keys.icons.count); XCTAssertEqual(all.count, Keys.said.count)
            XCTAssertTrue(all.allSatisfy { !$0.isEmpty }); XCTAssertGreaterThan(all[1].count, 300); XCTAssertEqual(all[8][0], "🇲🇳")
        }
        XCTAssertEqual(Keys.pages(t, age: 1)[0][0], "😭"); XCTAssertEqual(Keys.pages(t, age: 4)[0][0], "🙏"); XCTAssertNotEqual(Keys.pages(t, age: 1)[9], Keys.pages(t, age: 4)[9])
        XCTAssertEqual(Keys.recent(["🎉", "😂", "🎉"], ["😂", "a"]), ["🎉", "😂", "a"], "the last one first, each once")
        let f = Field(); let typist = Typist(); typist.editor = f; f.before = "bna"; typist.sign("(T_T)"); XCTAssertEqual(f.before, "bna(T_T)", "a sign corrects nothing")
    }
    func testFindsAnEmoji() throws {
        let f = Find(try String(contentsOf: Self.shared.appendingPathComponent("emojifind.tsv"), encoding: .utf8))
        for line in try String(contentsOf: Self.shared.appendingPathComponent("find.tsv"), encoding: .utf8).split(separator: "\n") where !line.hasPrefix("#") {
            let p = line.split(separator: "\t", omittingEmptySubsequences: false); XCTAssertEqual(f.find(String(p[0]), 5).joined(separator: " "), String(p[1]), String(p[0]))
        }
        XCTAssertTrue(f.find("  ", 5).isEmpty)
        let at = Date(); for q in ["инээх", "mori", "z", "heart"] { _ = f.find(q, 12) }; print("an emoji by its word, ms:", Int(Date().timeIntervalSince(at) * 250))
    }
    func testHeightIsTheUsersOwn() {
        XCTAssertLessThan(KeyForm(high: 0).rise, 1); XCTAssertEqual(KeyForm().rise, 1); XCTAssertGreaterThan(KeyForm(high: 2).rise, 1); XCTAssertEqual(KeyForm(high: 9).high, 2)
    }
    func testThemes() throws {
        // The same looks on both phones. Android's own test checks that every pair of colours can be read.
        let java = try String(contentsOf: Self.shared.deletingLastPathComponent().appendingPathComponent("android/app/src/main/java/com/zevqora/zevvoice/Skin.java"), encoding: .utf8)
        func hex(_ v: UInt32) -> String { let s = String(v, radix: 16); return "0x" + String(repeating: "0", count: 6 - s.count) + s }
        for t in Theme.all { XCTAssertTrue(java.contains("new Theme(\"\(t.name)\", \(t.dark), " + [t.top, t.bottom, t.key, t.side, t.text, t.accent, t.on, t.voice].map(hex).joined(separator: ", ") + ")"), t.name) }
        XCTAssertEqual(java.components(separatedBy: "new Theme(\"").count - 1, Theme.all.count); XCTAssertNil(Theme.number(0)); XCTAssertNil(Theme.number(99)); XCTAssertEqual(Theme.number(1)?.name, "Тэнгэр")
    }
    func testPicture() {
        // The same numbers as KeyboardServiceTest on Android.
        XCTAssertGreaterThan(Picture.needed(dim: 0, dark: true), 0.5); XCTAssertGreaterThan(Picture.needed(dim: 0, dark: false), 0.5); XCTAssertEqual(Picture.needed(dim: 0.7, dark: true), 0)
        XCTAssertLessThan(Picture.needed(dark: true), 0.6); XCTAssertLessThan(Picture.needed(dark: false), 0.6)
    }
    func testSnippets() throws {
        var s = Snippets()
        for (a, b) in [("миний хаяг", "СБД, 1-р хороо, 5-р байр"), ("Миний хаяг  хот", "Дархан, 7-р баг"), ("данс", "x"), ("гарын үсэг", "Хүндэтгэсэн,\nНэро"), ("данс", " 5001234567 ")] { XCTAssertTrue(s.add(a, b)) }
        XCTAssertFalse(s.add("", "x")); XCTAssertFalse(s.add("...", "x")); XCTAssertFalse(s.add("a", " ")); XCTAssertEqual(s.all.count, 4)
        for line in try String(contentsOf: Self.shared.appendingPathComponent("snippets.tsv"), encoding: .utf8).split(separator: "\n") where !line.hasPrefix("#") {
            let p = line.components(separatedBy: "\t"); XCTAssertEqual(s.fill(s.mark(p[0])), p[1].replacingOccurrences(of: "\\n", with: "\n"), p[0])
        }
        XCTAssertEqual(try JSONDecoder().decode(Snippets.self, from: JSONEncoder().encode(s)), s)
    }
    func testFlow() {
        var f = Flow(), last = [Double](), jump = 0.0
        // Loudness comes twelve times a second, as rough as it gets; the screen asks sixty times.
        for frame in 0..<240 { let now = Double(frame) / 60; f.hear(frame / 5 % 2 == 0 ? 1 : 0, at: now); let b = f.bars(20, at: now); if frame > 0 { for (x, y) in zip(b, last) { jump = max(jump, abs(x - y)) } }; last = b }
        XCTAssertLessThan(jump, 0.4, "no bar leaps from one frame to the next"); XCTAssertGreaterThan(last.max()!, 0.3)
        for frame in 240..<360 { f.hear(0, at: Double(frame) / 60) }; XCTAssertLessThan(f.bars(20, at: 359.0 / 60).max()!, 0.05, "silence is still")
    }
    func testWav() {
        XCTAssertEqual(Wav.pack([1, -1]).count, 48); XCTAssertNil(Wav.trim([Int16](repeating: 0, count: 48000)))
        let s = (0..<48000).map { $0 >= 16000 && $0 < 32000 ? Int16(6000 * sin(Double($0) * 0.2)) : 0 }
        XCTAssertEqual(Double(Wav.trim(s)!.count) / 16000, 1.6, accuracy: 0.1)
    }
    func testLongSpeech() async throws {
        func sound(_ seconds: Double, _ loud: Double) -> [Int16] { (0..<Int(seconds * 16000)).map { Int16(sin(Double($0) * 0.17) * loud * 32767) } }
        final class Server: @unchecked Sendable { let lock = NSLock(); var lengths: [Double] = [], broken = true
            func ask(_ s: [Int16]) throws -> String { try lock.withLock { let n = Double(s.count) / 16000; lengths.append(n); if n > 27, broken { throw BackendError("busy") }; return n > 27 ? "хоёр" : n > 20 ? "нэг" : "гурав" } } }
        let server = Server(), talk = Speech { try server.ask($0) }, all = sound(23, 0.3) + sound(1, 0.001) + sound(40, 0.3)
        for i in stride(from: 0, to: all.count, by: 1024) { talk.hear(Array(all[i..<min(all.count, i + 1024)])) }
        XCTAssertTrue(talk.end())
        do { _ = try await talk.answer(); XCTFail("a text with a hole in it") } catch { XCTAssertEqual(error as? BackendError, BackendError("busy")) }
        for _ in 0..<100 where server.lock.withLock({ server.lengths.count }) < 3 { try await Task.sleep(nanoseconds: 10_000_000) } // the last piece is asked on its own
        server.lock.withLock { XCTAssertEqual(server.lengths.count, 3); XCTAssertTrue(server.lengths.allSatisfy { $0 < 29 }, "\(server.lengths)"); server.broken = false }
        let heard = try await talk.answer(); XCTAssertEqual(heard, .init(text: "нэг хоёр гурав", cut: false)); XCTAssertEqual(server.lock.withLock { server.lengths.count }, 4, "only the lost piece is sent again")
        let nobody = Speech { try server.ask($0) }; nobody.hear(sound(2, 0)); XCTAssertFalse(nobody.end())
        let out = Speech { s in if s.count > 25 * 16000 { throw BackendError("quota_exceeded") }; return "нэг" }
        for part in [sound(23, 0.3), sound(1, 0.001), sound(27, 0.3)] { for i in stride(from: 0, to: part.count, by: 800) { out.hear(Array(part[i..<min(part.count, i + 800)])) } }
        out.end(); let cut = try await out.answer(); XCTAssertEqual(cut, .init(text: "нэг", cut: true))
    }
    func testLiveSpeech() async throws {
        final class Line: LivePiece, @unchecked Sendable { let show: @Sendable (String) -> Void, text: String?; var heard = 0, gone = false
            init(_ text: String?, _ show: @escaping @Sendable (String) -> Void) { self.text = text; self.show = show }
            func hear(_ s: [Int16]) { heard += s.count }; func finish() async -> String? { text }; func cancel() { gone = true } }
        final class Seen: @unchecked Sendable { let lock = NSLock(); var shown: [String] = [], lines: [Line] = [], asked = 0 }
        for (texts, want, asked) in [(["Нэг хоёр.", "Гурав."], "Нэг хоёр. Гурав.", 0), (["Нэг хоёр.", nil], "Нэг хоёр. энгийн", 1)] as [([String?], String, Int)] {
            let seen = Seen()
            let talk = Speech(line: { show in seen.lock.withLock { let l = Line(texts[min(seen.lines.count, 1)], show); seen.lines.append(l); return l } }, show: { t in seen.lock.withLock { seen.shown.append(t) } }) { _ in seen.lock.withLock { seen.asked += 1 }; return "энгийн" }
            let sound = { (n: Int, loud: Double) in (0..<n * 16000).map { Int16(sin(Double($0) * 0.17) * loud * 32767) } }
            for part in [sound(23, 0.3), sound(1, 0.001), sound(3, 0.3)] { for i in stride(from: 0, to: part.count, by: 800) { talk.hear(Array(part[i..<min(part.count, i + 800)])) } }
            for l in seen.lock.withLock({ seen.lines }) { l.show("нэг") } // the words come on another thread, never from inside hear()
            XCTAssertTrue(talk.end()); let h = try await talk.answer(); XCTAssertEqual(h.text, want)
            seen.lock.withLock { XCTAssertEqual(seen.asked, asked, "only what did not get through is sent again"); XCTAssertEqual(seen.lines.count, 2); XCTAssertEqual(seen.lines.map(\.heard).reduce(0, +), 27 * 16000); XCTAssertTrue(seen.shown.contains("нэг нэг"), "both pieces together") }
        }
    }
    /// Against ios/Tests/live_server.py: ZEV_LIVE_TEST=http://127.0.0.1:8123. On a Mac only: Swift on Linux has no WebSocket.
    func testLiveLine() async throws {
        guard let base = ProcessInfo.processInfo.environment["ZEV_LIVE_TEST"] else { throw XCTSkip("no server") }
        final class Seen: @unchecked Sendable { let lock = NSLock(); var all: [String] = [] }
        let seen = Seen(), address = URL(string: base.replacingOccurrences(of: "http", with: "ws") + "/v1/live")!
        let line = LiveLine(words: "Zevqora", request: { var r = URLRequest(url: address); r.setValue("Bearer t", forHTTPHeaderField: "Authorization"); return r },
                            answered: { d in (try? JSONSerialization.jsonObject(with: d) as? [String: Any])?["raw_text"] as? String },
                            show: { t in seen.lock.withLock { seen.all.append(t) } })
        for _ in 0..<50 { line.hear([Int16](repeating: 7, count: 341)); try await Task.sleep(nanoseconds: 5_000_000) }
        let last = await line.finish()
        XCTAssertEqual(last, "\(50 * 341 * 2) Zevqora Bearer t", "all of the sound, the words and the sign-in")
        XCTAssertGreaterThan(seen.lock.withLock { seen.all.count }, 3, "the words so far")
        let none = LiveLine(words: "", request: { nil }, answered: { _ in "x" }, show: { _ in })
        none.hear([1, 2, 3]); let nothing = await none.finish(); XCTAssertNil(nothing, "not signed in: the ordinary way")
    }
    func testNewer() {
        func new(_ v: String, _ mine: String) -> String? { Backend.newer(Data("{\"version\":\"\(v)\"}".utf8), than: mine) }
        XCTAssertEqual(new("0.14", "0.13"), "0.14"); XCTAssertEqual(new("0.14", "0.9"), "0.14"); XCTAssertEqual(new("1.0", "0.14"), "1.0")
        XCTAssertNil(new("0.14", "0.14")); XCTAssertNil(new("0.13", "0.14")); XCTAssertNil(new("evil", "0.1")); XCTAssertNil(Backend.newer(Data(), than: "0.1"))
    }
    /// The keys write into Zev's line and never into the app's field; only Enter asks.
    func testAskLine() {
        let (field, app) = make(false); write(field, "Маргааш"); let line = AskLine(); line.typist.words = Self.words
        XCTAssertNil(line.request); XCTAssertNil({ line.typist.space(quick: false); return line.request }(), "only spaces ask nothing"); line.clear()
        XCTAssertTrue(line.typist.capital); write(line.typist, "англиар орчуул "); XCTAssertEqual(line.request, "англиар орчуул"); XCTAssertEqual(line.text, "англиар орчуул ", "the words stay until it worked")
        XCTAssertEqual(app.before, "Маргааш", "nothing goes into the field")
        line.delete(); line.delete(); XCTAssertEqual(line.text, "англиар орчуу"); line.deleteWord(); XCTAssertEqual(line.text, "англиар "); line.deleteWord(); XCTAssertEqual(line.text, ""); line.delete(); line.deleteWord(); XCTAssertEqual(line.text, "")
        // Latin Mongolian is corrected as in any field, and one backspace takes that back.
        line.typist.english = true; line.typist.convert = true; write(line.typist, "margaash "); XCTAssertEqual(line.text, "маргааш "); line.delete(); XCTAssertEqual(line.text, "margaash ")
        line.clear(); line.typist.sign("❤️"); XCTAssertEqual(line.request, "❤️"); line.delete(); XCTAssertEqual(line.text, "")
        line.replace(0, "Зэв ээ, үүнийг\nзас"); XCTAssertEqual(line.text, "Зэв ээ, үүнийг зас", "one line, never Enter"); XCTAssertEqual(line.request, "үүнийг зас", "called by name as well")
        line.clear(); line.replace(0, String(repeating: "а", count: 600)); XCTAssertEqual(line.text.count, AskLine.most); line.typist.type("б"); XCTAssertEqual(line.text.last, "а"); line.delete(); line.typist.type("👍🏽"); XCTAssertEqual(line.text.last, "а", "half a sign never goes in")
        line.clear(); line.typist.learning = false; XCTAssertEqual(line.typist.style.learnedWords, 0)
    }
    /// However much was learned, it still reads right, keeps 600 words and puts a word that follows another first.
    func testMuchLearned() throws {
        let (t, f) = make(true); t.learning = true; var taught = 0
        for line in try String(contentsOf: Self.shared.appendingPathComponent("lexicon.tsv"), encoding: .utf8).split(separator: "\n") where taught < 900 && line.hasPrefix("m\t") {
            let w = String(line.split(separator: "\t")[1]); if !w.contains(" ") { t.style.observe(Translit.toLatin(w, nil), w); taught += 1 }
        }
        XCTAssertEqual(t.style.learnedWords, 600); write(t, "margaash"); t.convert = true; let once = t.suggestions(); XCTAssertTrue(once.map(\.text).contains("маргааш")); XCTAssertEqual(once, t.suggestions()); t.convert = false
        // What was worked out before is worked out again when something new was learned.
        write(t, " ny"); t.convert = true; let second = t.suggestions()[1].text; for _ in 0..<3 { t.style.observe("ny", second) }; XCTAssertEqual(t.suggestions().first?.text, second); XCTAssertEqual(f.before, "margaash ny")
        let next = Self.words.next("сайн").first!; XCTAssertEqual(Self.words.complete(String(next.prefix(1)), previous: "сайн").first, next)
    }
    func testAskRows() {
        func rows(_ s: String, _ most: Int = 3) -> [String] { AskLine.rows(s, width: 10, most: most) { Double($0.count) } }
        XCTAssertEqual(rows(""), [""]); XCTAssertEqual(rows("нэг хоёр"), ["нэг хоёр"]); XCTAssertEqual(rows("нэг хоёр гурав"), ["нэг хоёр ", "гурав"]); XCTAssertEqual(rows("арван үсэгт"), ["арван ", "үсэгт"])
        XCTAssertEqual(rows("нэг хоёр гурав дөрөв тав зургаа"), ["гурав ", "дөрөв тав ", "зургаа"], "the end is what the user sees"); XCTAssertEqual(rows("нэг хоёр гурав", 1), ["гурав"])
        XCTAssertEqual(rows("https://zevqora.mn"), ["https://ze", "vqora.mn"]); XCTAssertEqual(rows("0123456789 а"), ["0123456789 ", "а"])
        for w in 1...12 { let s = "Монголын хамгийн өндөр  уул аль вэ? 👍🏽"; XCTAssertEqual(AskLine.rows(s, width: Double(w), most: 99) { Double($0.count) }.joined(), s, "no letter is lost") }
    }
    /// Every request to our own server says which app and version asks. Google hears nothing of it.
    func testAppHeader() async throws {
        let vault = Memory(); vault.save(try JSONEncoder().encode(Backend.Session(access: "h.e.s", refresh: "r", expires: .distantFuture, email: "a@b.mn")))
        let b = Backend(.init(api: "https://x.mn", key: "AIzaTest", app: "iphone/0.20"), vault), live = await b.liveRequest(), plain = await b.request("warm", "t")
        XCTAssertEqual(live?.url?.absoluteString, "wss://x.mn/v1/live"); XCTAssertEqual(plain?.url?.absoluteString, "https://x.mn/v1/warm")
        for r in [live, plain] { XCTAssertEqual(r?.value(forHTTPHeaderField: "X-Zev-App"), "iphone/0.20"); XCTAssertNotNil(r?.value(forHTTPHeaderField: "Authorization")) }
        XCTAssertTrue(Backend.Config(api: "", key: "").app.hasPrefix("iphone/"))
    }
    func testLatinMongolian() {
        XCTAssertEqual(Self.words.mongolian("sain uu, margaash uulzy"), "сайн уу, маргааш уулзъя")
        XCTAssertNil(Self.words.mongolian("Can you send me the file before noon")); XCTAssertNil(Self.words.mongolian("Маргааш GitHub дээр"))
    }
    func testOrders() throws {
        for line in try String(contentsOf: Self.shared.appendingPathComponent("orders.tsv"), encoding: .utf8).split(separator: "\n") where !line.hasPrefix("#") {
            let p = line.split(separator: "\t").map(String.init)
            let want: [String: Order] = ["undo": .undo, "clear": .clear, "latin": .latin, "cyrillic": .cyrillic, "remember": p.count > 3 ? .remember(say: p[2], write: p[3]) : .undo]
            XCTAssertEqual(Order.of(p[0]), want[p[1]], p[0])
        }
        XCTAssertNil(Order.of("")); XCTAssertNil(Order.of("сана"))
    }
    func testCopied() throws {
        for line in try String(contentsOf: Self.shared.appendingPathComponent("copied.tsv"), encoding: .utf8).split(separator: "\n") where !line.hasPrefix("#") {
            let p = line.split(separator: "\t").map(String.init); XCTAssertEqual(Order.copied(p[0]), p[1] == "yes", p[0])
        }
        var c = Clips(); c.add("нэг", now: 1000); c.add("хоёр\nмөр", now: 2000); c.add("нэг", now: 3000); c.add("  ", now: 3000)
        XCTAssertEqual(c.list(now: 3100).map(\.text), ["нэг", "хоёр\nмөр"]); XCTAssertTrue(c.pin("хоёр\nмөр", true)); XCTAssertEqual(c.list(now: 3100).map(\.text), ["хоёр\nмөр", "нэг"])
        XCTAssertEqual(c.list(now: 3000 + Clips.life + 1).map(\.text), ["хоёр\nмөр"]); XCTAssertEqual(Clips(pinned: c.pinned).pinned, ["хоёр\nмөр"])
        for i in 0..<50 { c.add("бичвэр \(i)", now: 9000 + Double(i)) }; XCTAssertEqual(c.list(now: 9100).count, 21); c.drop("хоёр\nмөр"); XCTAssertEqual(c.pinned, [])
        for line in try String(contentsOf: Self.shared.appendingPathComponent("risky.tsv"), encoding: .utf8).split(separator: "\n") where !line.hasPrefix("#") {
            let p = line.split(separator: "\t"); XCTAssertEqual(Clips.risky(String(p[0])), p[1] == "yes", String(p[0]))
        }
        for line in try String(contentsOf: Self.shared.appendingPathComponent("mail.tsv"), encoding: .utf8).split(separator: "\n") where !line.hasPrefix("#") {
            let p = line.split(separator: "\t"); XCTAssertEqual(Backend.misspelled(String(p[0])), p[1] == "yes", String(p[0]))
        }
        for t in ["See you at the meeting", "明日の会議は何時ですか"] { XCTAssertTrue(Clips.foreign(t), t) }
        for t in ["https://zev-voice.vercel.app", "99112233", "AB12", "name@mail.com", "Маргааш ok"] { XCTAssertFalse(Clips.foreign(t), t) }
        XCTAssertTrue(Clips.several("чи хэзээ")); for t in ["", "за ?", "10 20", "сайн "] { XCTAssertFalse(Clips.several(t), t) }
    }
    func testManner() throws {
        XCTAssertEqual(Style.forms, Set(try String(contentsOf: Self.shared.appendingPathComponent("forms.txt"), encoding: .utf8).split(whereSeparator: \.isWhitespace).map(String.init)))
        func list(_ s: Substring) -> [String] { s.split(separator: " ").map(String.init) }
        for line in try String(contentsOf: Self.shared.appendingPathComponent("manner.tsv"), encoding: .utf8).split(separator: "\n") where !line.hasPrefix("#") {
            let p = line.split(separator: "\t", omittingEmptySubsequences: false), s = Style()
            for m in p[0].components(separatedBy: " | ") { s.observeMessage(m) }
            XCTAssertEqual(Style.decode(s.encode()).manner(), Manner(small: p[1] == "1", open: p[2] == "1", length: Int(p[3]), forms: list(p[4]), emoji: list(p[5])), String(line))
        }
        let s = Style(); XCTAssertNil(s.manner()); s.start = 1; XCTAssertEqual(s.finish("Маргааш уулзъя."), "маргааш уулзъя"); XCTAssertEqual(s.manner()?.forms.first, "бна")
    }
    func testLists() throws {
        var w = Words(), s = Snippets(); w.add("клауд", "Claude"); s.add("миний хаяг", "Дархан\n5-р баг")
        let l = Lists(w, s); XCTAssertEqual(l.own, w); XCTAssertEqual(l.short, s); XCTAssertEqual(try JSONDecoder().decode(Lists.self, from: JSONEncoder().encode(l)), l)
    }
    func testCalledByName() {
        for t in ["Зэв ээ, үүнийг засаач.", "зэвээ үүнийг засаач.", "Zev ээ: үүнийг засаач.", "Зев э үүнийг засаач."] { XCTAssertEqual(Speech.told(t), "үүнийг засаач.", t) }
        for t in ["Zev Voice дээр уулзъя", "Зэв маргааш ирнэ", "Зэв ээ.", "Зэвсэг ээ", "Сайн уу, Зэв ээ", "Зэв ээж ирлээ"] { XCTAssertNil(Speech.told(t), t) }
    }
    func testOwnWords() {
        var w = Words(); XCTAssertTrue(w.add(" клауд ", "Claude") && w.add("болоогүй", "блоогүй") && w.add("", "Тэнүүн") && !w.add("x", " "))
        XCTAssertEqual(w.apply("Клауд уу? Болоогүй, болоогүйгээ. Тэнүүн"), "Claude уу? блоогүй, болоогүйгээ. Тэнүүн")
        w.add("КЛАУД", "Claude $1"); XCTAssertEqual(w.names, "блоогүй\nТэнүүн\nClaude $1"); XCTAssertEqual(w.apply("клауд"), "Claude $1")
    }
    func testSpeed() {
        let (t, f) = make(true), begin = Date(); for w in ["zugeer", "margaash", "holbogdohgui", "uulzaltad", "medeelliin"] { for n in 1...w.count { f.before = "bi " + w.prefix(n); _ = t.suggestions() } }
        print("ms per key press:", Date().timeIntervalSince(begin) * 1000 / 42)
    }
    func testConfig() {
        XCTAssertFalse(Backend.Config(api: "http://x.mn", key: "AIzaTest").ready)
        XCTAssertFalse(Backend.Config(api: "https://x.mn", key: "sb_secret_a").ready)
        XCTAssertTrue(Backend.Config(api: "https://x.mn/", key: "AIzaTest").ready)
    }

    func testSharedGroup() {
        func profile(_ groups: String) -> Data { Data([0x30, 0x82, 0xff]) + Data("<?xml version=\"1.0\"?><plist version=\"1.0\"><dict><key>Entitlements</key><dict>\(groups)</dict></dict></plist>".utf8) + Data([0xff, 0x00]) }
        XCTAssertEqual(Shared.group(profile: profile("<key>com.apple.security.application-groups</key><array><string>group.other</string><string>group.com.zevqora.zevvoice.AB12</string></array>")), "group.com.zevqora.zevvoice.AB12")
        XCTAssertNil(Shared.group(profile: profile(""))); XCTAssertNil(Shared.group(profile: Data([1, 2, 3])))
        XCTAssertEqual(Shared.group(bundleID: "XTL-A.com.x.ZevKeyboard", isExtension: true), "group.XTL-A.com.x")
    }

    /// The keyboard and the app talk through two files in one folder.
    func testVoiceLink() throws {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true); defer { try? FileManager.default.removeItem(at: folder) }
        final class Clock { var t = 1000.0 }
        let c = Clock(), keyboard = VoiceLink(folder: folder, now: { c.t }), app = VoiceLink(folder: folder, now: { c.t })
        XCTAssertNil(keyboard.state); XCTAssertNil(app.next())
        let id = try XCTUnwrap(keyboard.ask(.start)), a = try XCTUnwrap(app.next())
        XCTAssertEqual(a.id, id); XCTAssertEqual(a.act, .start); XCTAssertNil(app.next(), "each question once")
        app.say(.init(.listening, take: id, seconds: 2, levels: [0.5])); XCTAssertEqual(keyboard.state?.take, id); XCTAssertEqual(keyboard.state?.levels, [0.5])
        c.t += 4; XCTAssertNil(keyboard.state, "the app is gone")
        keyboard.ask(.start); c.t += 9; XCTAssertNil(app.next(), "an old question starts nothing")
        app.say(.init(.done, take: id, draft: "d1")); XCTAssertEqual(keyboard.state?.draft, "d1"); app.leave(); XCTAssertNil(keyboard.state)
        XCTAssertNil(VoiceLink(folder: nil).ask(.start), "no Full Access"); XCTAssertNil(VoiceLink(folder: folder.appendingPathComponent("no")).ask(.start))
    }

    final class Memory: Vault, @unchecked Sendable { var d: Data?; func load() -> Data? { d }; func save(_ d: Data?) { self.d = d } }
    /// Against Google's own Auth emulator: firebase emulators:start --only auth --project demo-zev-voice
    func testFirebaseSignIn() async throws {
        guard let host = ProcessInfo.processInfo.environment["FIREBASE_AUTH_EMULATOR_HOST"] else { throw XCTSkip("needs the Firebase Auth emulator") }
        let base = "http://" + host, me = "s\(Int(Date().timeIntervalSince1970 * 1000))@example.com", vault = Memory()
        let c = Backend.Config(api: "http://127.0.0.1:1", key: "AIzaTest", users: base + "/identitytoolkit.googleapis.com", tokens: base + "/securetoken.googleapis.com")
        func code(_ work: () async throws -> Void) async -> String? { do { try await work(); return nil } catch { return (error as? BackendError)?.code ?? "?" } }
        let b = Backend(c, vault), other = Backend(c, Memory())
        try await b.create(me, "password1")
        var waiting = await b.waiting, email = await b.email; XCTAssertEqual(waiting, me); XCTAssertNil(email)
        XCTAssertFalse(String(decoding: vault.d ?? Data(), as: UTF8.self).contains("password1"))
        var e = await code { try await b.confirm() }; XCTAssertEqual(e, "unconfirmed")
        e = await code { try await other.create(me, "password1") }; XCTAssertEqual(e, "exists")
        e = await code { try await other.signIn(me, "password2") }; XCTAssertEqual(e, "wrong_password")
        struct Codes: Decodable { struct C: Decodable { let email, oobLink: String }; let oobCodes: [C] }
        let (d, _) = try await URLSession.shared.data(from: URL(string: base + "/emulator/v1/projects/demo-zev-voice/oobCodes")!)
        let link = try XCTUnwrap(JSONDecoder().decode(Codes.self, from: d).oobCodes.last { $0.email == me }?.oobLink)
        _ = try await URLSession.shared.data(from: URL(string: link)!)
        try await b.confirm(); waiting = await b.waiting; email = await Backend(c, vault).email; XCTAssertNil(waiting); XCTAssertEqual(email, me)
        try await b.resetPassword("nobody@example.com")
        await b.signOut(); XCTAssertNil(vault.d)
    }
    func testPlans() throws {
        XCTAssertNil(Plans.button(0, mine: 0)); XCTAssertEqual(Plans.button(1, mine: 0), "Plus авах"); XCTAssertEqual(Plans.button(1, mine: 1), "30 хоног сунгах"); XCTAssertNil(Plans.button(1, mine: 2))
        XCTAssertEqual(Plans.money(14900), "14,900₮"); XCTAssertEqual(Plans.money(3900), "3,900₮"); XCTAssertEqual(Plans.money(0), "Үнэгүй"); XCTAssertEqual(Plans.until(1_800_000_000), "1 сарын 15 хүртэл")
        let now = Date(timeIntervalSince1970: 1000), kept = Plans.begun(77, now)
        XCTAssertEqual(Plans.waiting(kept, now + 5), 77); XCTAssertNil(Plans.waiting(kept, now + 172_800)); XCTAssertNil(Plans.waiting(nil, now)); XCTAssertNil(Plans.waiting("", now))
    }
    /// Against `ios/Tests/plans_server.py`, a stand-in for our server. No payment is made.
    func testBuying() async throws {
        guard let port = ProcessInfo.processInfo.environment["ZEV_PLANS_PORT"] else { throw XCTSkip("needs plans_server.py") }
        let base = "http://127.0.0.1:" + port, vault = Memory()
        vault.save(try JSONEncoder().encode(Backend.Session(access: "h.\(Data("{\"email_verified\":true}".utf8).base64EncodedString()).s", refresh: "r", expires: .distantFuture, email: "a@b.mn")))
        let b = Backend(.init(api: base, key: "AIzaTest", users: base, tokens: base), vault)
        let prices = await b.prices(); XCTAssertEqual(prices, [0, 4900, 14900])
        let page = try await b.checkout("plus"); XCTAssertEqual(page.number, 77); XCTAssertEqual(page.page.host, "zev-voice.vercel.app")
        do { _ = try await b.checkout("pro"); XCTFail("another address") } catch { }
        let first = try await b.paid(77), then = try await b.paid(77); XCTAssertNil(first); XCTAssertEqual(then, "plus")
        await b.warm(); let u = await b.month(), end = await b.until; XCTAssertEqual(u?.plan, "plus"); XCTAssertEqual(end, 1_800_000_000) // only the new token has the plan
    }
    /// Against `ios/Tests/plans_server.py` too: our own email first, Firebase's when ours cannot go out. No email is sent.
    func testNewPassword() async throws {
        guard let port = ProcessInfo.processInfo.environment["ZEV_PLANS_PORT"] else { throw XCTSkip("needs plans_server.py") }
        let base = "http://127.0.0.1:" + port
        func letters() async throws -> [[Any]] {
            let (d, _) = try await URLSession.shared.data(from: URL(string: base + "/letters")!)
            return try XCTUnwrap(JSONSerialization.jsonObject(with: d) as? [[Any]])
        }
        func reset(_ api: String, _ address: String) async throws -> [String] {
            let before = try await letters().count
            try await Backend(.init(api: api, key: "AIzaTest", users: base, tokens: base), Memory()).resetPassword(address)
            return try await letters().dropFirst(before).map { l in
                XCTAssertEqual((l[1] as? [String: Any])?["email"] as? String, address.trimmingCharacters(in: .whitespaces)); XCTAssertTrue(l[2] is NSNull, "nobody is signed in")
                return l[0] as? String ?? ""
            }
        }
        let ours = try await reset(base, " me@x.mn "), late = try await reset(base, "late@x.mn"), away = try await reset("http://127.0.0.1:1", "me@x.mn")
        XCTAssertEqual(ours, ["/v1/reset-password"]); XCTAssertEqual(late, ["/v1/reset-password", "/v1/accounts:sendOobCode"]); XCTAssertEqual(away, ["/v1/accounts:sendOobCode"])
    }
    func testMonthInWords() throws {
        func usage(_ share: Double, _ left: Int, _ today: Int) throws -> Usage {
            try JSONDecoder().decode(Usage.self, from: Data("{\"plan\":\"plus\",\"share\":\(share),\"left_seconds\":\(left),\"today_seconds\":\(today),\"resets\":\"2027-01-01\"}".utf8))
        }
        let u = try usage(0.425, 4140, 60)
        XCTAssertEqual(u.percent, 42); XCTAssertEqual(u.name, "Plus"); XCTAssertFalse(u.low)
        XCTAssertEqual(u.line, "1 цаг 9 минут үлдсэн. 1 сарын 1-нд шинэчлэгдэнэ.")
        XCTAssertNil(u.zevLine); XCTAssertEqual(u.next, "Pro"); XCTAssertTrue(BackendError("plan_required").ranOut); XCTAssertFalse(BackendError("busy").ranOut)
        func free(_ zev: Int, _ plan: String = "free") throws -> Usage { try JSONDecoder().decode(Usage.self, from: Data("{\"plan\":\"\(plan)\",\"share\":0,\"left_seconds\":900,\"today_seconds\":60,\"zev_left\":\(zev),\"resets\":\"2027-01-01\"}".utf8)) }
        XCTAssertEqual(try free(3).zevLine, "«Зэв ээ» үнэгүй 3 удаа үлдсэн."); XCTAssertEqual(try free(0).zevLine, "Үнэгүй «Зэв ээ» дууссан. Plus-д хүссэнээрээ дуудна.")
        XCTAssertEqual(try free(3).next, "Plus"); XCTAssertNil(try free(3, "pro").next)
        XCTAssertEqual(try usage(0.9996, 3, 60).percent, 99)
        XCTAssertEqual(try usage(1, 0, 45).line, "Сарынх дууссан ч өнөөдөр 45 секунд ярьж болно.")
        XCTAssertEqual(try usage(1, 0, 0).line, "Өнөөдрийнх дууссан. Маргааш 1 минут нэмэгдэнэ.")
        XCTAssertEqual(try usage(0.9, 700, 60).brief, "11 мин үлдсэн")
        // 2026-12-31 15:59 UTC is still December in Ulaanbaatar, a minute later it is January.
        XCTAssertTrue(u.stands(Date(timeIntervalSince1970: 1_798_732_740))); XCTAssertFalse(u.stands(Date(timeIntervalSince1970: 1_798_732_800)))
    }
    /// Whoever said no stays no; the App Store build asks everybody and never points at a bigger plan.
    func testAgreeing() {
        let s = Shared(isExtension: false), before = s.agreed; defer { s.agreed = before }
        s.agreed = 0; XCTAssertEqual(s.maySend, !Channel.store); s.agreed = 2; XCTAssertFalse(s.maySend); s.agreed = 1; XCTAssertTrue(s.maySend)
        let u = Usage(plan: "free", share: 1, left: 0, today: 0, resets: "2099-01-01", zev: 0); XCTAssertEqual(u.next, Channel.store ? nil : "Plus"); XCTAssertEqual(u.zevLine?.contains("Plus"), !Channel.store)
    }
    /// What is the user's own lies locked, and a key that is out of reach never costs them their words.
    func testOwnThingsLieLocked() throws {
        let words = Data("клауд → Claude".utf8), none = Safe(seal: { _ in nil }, open: { _ in nil })
        #if canImport(CryptoKit)
        let key = SymmetricKey(size: .bits256)
        let safe = Safe(seal: { try? AES.GCM.seal($0, using: key).combined }, open: { d in (try? AES.GCM.SealedBox(combined: d)).flatMap { try? AES.GCM.open($0, using: key) } })
        #else
        let turn: (Data) -> Data? = { Data($0.map { $0 ^ 0x5a }) } // no CryptoKit here: only the way around it is tested
        let safe = Safe(seal: turn, open: turn)
        #endif
        let locked = try XCTUnwrap(safe.lock(words, over: nil))
        XCTAssertTrue(Safe.locked(locked)); XCTAssertNil(locked.range(of: Data("Claude".utf8))); XCTAssertEqual(safe.open(locked), words)
        XCTAssertEqual(safe.open(words), words, "from an older version"); XCTAssertNil(safe.open(nil))
        XCTAssertEqual(none.lock(words, over: nil), words, "no key on this phone: as before"); XCTAssertNil(none.open(locked)); XCTAssertNil(none.lock(words, over: locked))
        let name = "zev-test-\(UUID().uuidString)", d = UserDefaults(suiteName: name); defer { d?.removePersistentDomain(forName: name) }
        safe.write(words, "words", d); none.write(Data("[]".utf8), "words", d); XCTAssertEqual(safe.read("words", d), words)
        safe.write(nil, "words", d); XCTAssertNil(d?.data(forKey: "words"))
    }
    func testADraftWaitsTenMinutes() {
        let d = Shared.Draft("сайн уу", now: 1000); XCTAssertTrue(d.stands(1599)); XCTAssertFalse(d.stands(1601)); XCTAssertFalse(d.stands(300))
    }

    // MARK: sliding over the letters

    /// The way of a finger on our own keys, 360 wide and 50 a row, as in TypingTest.java.
    func way(_ points: [CGPoint], _ english: Bool) -> Glide.Way {
        let keys = Keys.layout(english ? .en : .mn, width: 360, top: 0, row: 50).filter { $0.kind == .text && $0.text.first!.isLetter }
        return .init(points: points, letters: keys.map { $0.text.first! }, middle: keys.map { k in let a: Double = k.x + k.before, b: Double = k.x + k.width - k.after; return CGPoint(x: (a + b) / 2, y: k.y + k.height / 2) }, unit: 36)
    }
    func slid(_ word: String, _ english: Bool = false) -> Glide.Way {
        let k = way([], english); return way(word.utf16.map { k.middle[k.letters.firstIndex(of: $0)!] }, english)
    }
    func testSliding() throws {
        let words = Self.words, none = make(false); XCTAssertFalse(none.0.slide(slid("сайн"), first: false, all: false), "not before the ways are made")
        let begun = Date(); words.slides = words.makeSlides(); print("slides made in", Date().timeIntervalSince(begun)); defer { words.slides = nil }
        for line in try String(contentsOf: Self.shared.appendingPathComponent("glide.tsv"), encoding: .utf8).split(separator: "\n") where !line.hasPrefix("#") {
            let p = line.split(separator: "\t").map(String.init), en = p[0] == "en"
            let points = p[3].split(separator: " ").map { let n = $0.split(separator: ",").map { Double($0)! }; return CGPoint(x: n[0], y: n[1]) }
            XCTAssertEqual(words.slide(way(points, en), english: en, previous: p[1] == "-" ? nil : p[1], max: 3) { $1 ?? $0 }.joined(separator: " | "), p[2], "after \(p[1])")
        }
        var (t, f) = make(false); let hi = slid("сайн"), are = slid("байна")
        t.slide(hi, first: true, all: false); t.slide(are, first: false, all: false); XCTAssertEqual(f.before, "Сайн байна ")
        let more = t.suggestions().map(\.text); XCTAssertEqual(more.count, 3); XCTAssertFalse(more.contains("байна"))
        t.pick(more[1]); XCTAssertEqual(f.before, "Сайн \(more[1]) "); XCTAssertTrue(t.delete()); XCTAssertEqual(f.before, "Сайн ")
        t.slide(are, first: false, all: false); t.space(quick: false); XCTAssertEqual(f.before, "Сайн байна ", "a space by habit is not doubled"); t.space(quick: false); XCTAssertEqual(f.before, "Сайн байна  ")
        (t, f) = make(false); t.slide(are, first: false, all: false); t.type("."); XCTAssertEqual(f.before, "байна. "); write(t, "за"); t.slide(are, first: false, all: true); XCTAssertEqual(f.before, "байна. за БАЙНА ")
        (t, f) = make(true, true); t.slide(slid("sain", true), first: false, all: false); XCTAssertEqual(f.before, "сайн "); t.convert = false; t.slide(slid("bna", true), first: false, all: false); XCTAssertEqual(f.before, "сайн bna ")
        (t, f) = make(false); t.assist = false; XCTAssertFalse(t.slide(are, first: false, all: false)); XCTAssertEqual(f.before, "", "never in a password field")
    }

    /// What an assistant told about the user comes back short, and the question itself is no answer.
    func testAbout() {
        XCTAssertNil(About.brought(nil)); XCTAssertNil(About.brought(" \n")); XCTAssertNil(About.brought(About.ask.replacingOccurrences(of: "\n", with: "\r\n")))
        XCTAssertEqual(About.brought(" Би сурагч\n"), "Би сурагч")
        let long = About.brought(String(repeating: "Нэг өгүүлбэр байна. ", count: 200))!
        XCTAssertTrue(long.unicodeScalars.count <= About.longest && long.hasSuffix("байна."))
        XCTAssertEqual(About.cut(String(repeating: "ө", count: 2000)).unicodeScalars.count, About.longest)
    }
}
