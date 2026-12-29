import XCTest
#if canImport(AVFoundation)
import AVFoundation
#endif
@testable import ZevCore

/// A recording from a file: the cutting, the sending, and voice messages in Ogg.
final class FileSpeechTests: XCTestCase {
    /// A server that knows a piece by its first sound. It answers what `says` tells it.
    final class Server: @unchecked Sendable {
        let lock = NSLock(); var asked: [[Int16]] = [], running = 0, most = 0, waits = 0, broken: [String: String] = [:]
        func ask(_ s: [Int16], _ name: String, slow: UInt64 = 0) async throws -> String {
            lock.withLock { asked.append(s) }
            try await Task.sleep(nanoseconds: 2_000_000 + slow)
            if let code = lock.withLock({ broken[name] }) { throw BackendError(code) }
            return name
        }
        /// From the moment a piece is taken: on a busy Mac it takes longer to know which one it is than to answer it.
        func counted(_ work: () async throws -> String) async throws -> String {
            lock.withLock { running += 1; most = max(most, running) }
            defer { lock.withLock { running -= 1 } }
            return try await work()
        }
    }
    static func tone(_ seconds: Double, _ loud: Double = 0.3) -> [Int16] { (0..<Int(seconds * 16000)).map { Int16(sin(Double($0) * 0.17) * loud * 32767) } }
    static func name(_ s: [Int16]) -> String { ["a", "b", "c", "d", "e"][min(4, Int((Double(s.map { abs(Int($0)) }.max()!) / 3276.7).rounded()) - 1)] }
    /// Five sentences of 21 seconds, each louder than the one before, with pauses between.
    func five(_ server: Server, slow: String = "") -> FileSpeech {
        let f = FileSpeech(wait: { server.lock.withLock { server.waits += 1 } }) { s in try await server.counted { let n = Self.name(s); return try await server.ask(s, n, slow: n == slow || slow == "all" ? 200_000_000 : 0) } }
        for n in 1...5 { XCTAssertTrue(f.hear(Self.tone(21, Double(n) / 10))); XCTAssertTrue(f.hear(Self.tone(0.7, 0.0001))) }
        f.end(); return f
    }

    func testCutting() async throws {
        // Noise that never pauses, then speech with pauses. In lumps that fit nothing, as a decoder gives them.
        var all: [Int16] = [], x: UInt32 = 1
        for n in 0..<150 * 16000 { x = x &* 1664525 &+ 1013904223; all.append(Int16(truncatingIfNeeded: x >> 16) / (n > 90 * 16000 && n / 16000 % 7 == 0 ? 400 : 3)) }
        var cutter = Speech.Cutter(), pieces: [[Int16]] = []
        for i in stride(from: 0, to: all.count, by: 800) { if let p = cutter.hear(Array(all[i..<min(all.count, i + 800)])) { pieces.append(p) } }
        pieces.append(cutter.rest()); XCTAssertEqual(Array(pieces.joined()), all, "no sample is lost, none comes twice")
        XCTAssertLessThanOrEqual(pieces.map(\.count).max()!, 28 * 16000); XCTAssertGreaterThan(pieces.count, 5)
        // The same through the whole thing: a tone without a pause has nothing to trim.
        let tone = Self.tone(75.3), server = Server(), f = FileSpeech { try await server.ask($0, "x") }
        for i in stride(from: 0, to: tone.count, by: 1777) { XCTAssertTrue(f.hear(Array(tone[i..<min(tone.count, i + 1777)]))) }
        f.end(); let heard = try await f.answer(); XCTAssertEqual(heard.text, "x x x"); XCTAssertEqual(f.now.seconds, 75.3, accuracy: 0.001); XCTAssertEqual(f.seconds, 75.3, accuracy: 0.001)
        XCTAssertEqual(server.asked.map(\.count).reduce(0, +), tone.count); XCTAssertEqual(server.asked.map(\.count).max(), 28 * 16000)
    }
    func testOrder() async throws {
        let server = Server(), f = five(server, slow: "b"), heard = try await f.answer()
        XCTAssertEqual(heard, .init(text: "a b c d e", cut: false)); XCTAssertEqual(server.most, 2, "two at a time"); XCTAssertEqual(server.asked.count, 5)
        XCTAssertTrue(server.asked.allSatisfy { $0.count <= 28 * 16000 })
    }
    func testNoHole() async throws {
        let server = Server(); server.broken = ["c": "no_network"]; let f = five(server, slow: "d")
        do { _ = try await f.answer(); XCTFail("a text with a hole in it") } catch { XCTAssertEqual(error as? BackendError, BackendError("no_network")) }
        XCTAssertEqual(f.now.text, "a b"); XCTAssertEqual(f.now.seconds, 43.4, accuracy: 1)
        let before = server.asked.map(Self.name); XCTAssertFalse(before.contains("e"), "nothing new after a failure")
        server.broken = [:]; let heard = try await f.answer(); XCTAssertEqual(heard.text, "a b c d e")
        let after = server.asked.dropFirst(before.count).map(Self.name); XCTAssertFalse(after.contains("a") || after.contains("b"), "only what is missing is sent again"); XCTAssertEqual(server.asked.count, before.count + after.count)
        XCTAssertEqual(Set(after).count, after.count)
    }
    func testTooMany() async throws {
        let server = Server(); server.broken = ["b": "rate_limited"]
        do { _ = try await five(server).answer(); XCTFail() } catch { XCTAssertEqual(error as? BackendError, BackendError("rate_limited")) }
        XCTAssertEqual(server.waits, 6); XCTAssertEqual(server.asked.filter { Self.name($0) == "b" }.count, 7)
        // It passes by itself.
        let soon = Server(); soon.broken = ["b": "rate_limited"]
        let f = FileSpeech(wait: { soon.lock.withLock { soon.waits += 1; if soon.waits == 2 { soon.broken = [:] } } }) { try await soon.ask($0, Self.name($0)) }
        for n in 1...3 { _ = f.hear(Self.tone(21, Double(n) / 10)); _ = f.hear(Self.tone(0.7, 0.0001)) }; f.end()
        let heard = try await f.answer(); XCTAssertEqual(heard.text, "a b c"); XCTAssertEqual(soon.waits, 2)
        // The month is over: no waiting, and the text ends there.
        let over = Server(); over.broken = ["c": "quota_exceeded", "d": "quota_exceeded"]
        let cut = try await five(over).answer(); XCTAssertEqual(cut, .init(text: "a b", cut: true)); XCTAssertEqual(over.waits, 0)
        over.broken = ["a": "quota_exceeded", "b": "quota_exceeded"]
        do { _ = try await five(over).answer(); XCTFail() } catch { XCTAssertEqual(error as? BackendError, BackendError("quota_exceeded")) }
    }
    func testNobodyAndTooLong() async throws {
        let server = Server(), quiet = FileSpeech { try await server.ask($0, "x") }
        XCTAssertTrue(quiet.hear([Int16](repeating: 0, count: 60 * 16000))); quiet.end()
        do { _ = try await quiet.answer(); XCTFail() } catch { XCTAssertEqual((error as? BackendError)?.message, "Яриа олдсонгүй.") }
        XCTAssertEqual(server.asked.count, 0, "silence is not sent"); XCTAssertEqual(quiet.now.seconds, 60, accuracy: 0.01)
        server.broken = ["b": "empty_result"]; let some = try await five(server).answer(); XCTAssertEqual(some.text, "a c d e", "a piece without words is no hole")
        let long = FileSpeech { try await server.ask($0, "x") }, minute = [Int16](repeating: 0, count: 60 * 16000)
        for _ in 0..<10 { XCTAssertTrue(long.hear(minute)) }; XCTAssertTrue(long.hear([Int16](repeating: 0, count: 16000))); XCTAssertFalse(long.hear([0]))
    }
    func testLeaving() async throws {
        let server = Server(), f = five(server, slow: "all"), work = Task { try await f.answer() }
        while server.lock.withLock({ server.asked.isEmpty }) { try await Task.sleep(nanoseconds: 1_000_000) }; work.cancel(); let end = await work.result
        if case .success = end { XCTFail("the page is gone") }; XCTAssertLessThan(server.asked.count, 5)
    }
    func testCopies() {
        let home = URL(fileURLWithPath: "/var/mobile/Data/A1")
        for (file, ours) in [("/var/mobile/Data/A1/Documents/Inbox/voice.ogg", true), ("/var/mobile/Data/A1/tmp/com.zevqora.zevvoice-Inbox/a.m4a", true), ("/var/mobile/Data/A1/Documents/face.jpg", false), ("/var/mobile/Data/A2/Documents/Inbox/a.m4a", false), ("/var/mobile/Data/A1/../A2/Inbox/a.m4a", false)] {
            XCTAssertEqual(FileSpeech.isCopy(URL(fileURLWithPath: file), home: home), ours, file)
        }
    }

    // MARK: Ogg

    /// One page. `goes`: its last packet goes on in the next one.
    static func page(_ packets: [[UInt8]], _ n: Int, kind: UInt8 = 0, goes: Bool = false, serial: UInt32 = 7) -> [UInt8] {
        var laces: [UInt8] = []
        for (i, p) in packets.enumerated() { laces += [UInt8](repeating: 255, count: p.count / 255); if !(goes && i == packets.count - 1) { laces.append(UInt8(p.count % 255)) } }
        func bytes(_ v: UInt32) -> [UInt8] { (0..<4).map { UInt8(truncatingIfNeeded: v >> (8 * $0)) } }
        // One after the other: the Mac's compiler gives up on one long sum.
        var p = [UInt8]("OggS".utf8); p += [0, kind]; p += [UInt8](repeating: 0, count: 8); p += bytes(serial); p += bytes(UInt32(n)); p += [0, 0, 0, 0, UInt8(laces.count)]; p += laces; for one in packets { p += one }
        let sum = p.withUnsafeBytes { Ogg.sum($0, 0, $0.count) }; p.replaceSubrange(22..<26, with: bytes(sum)); return p
    }
    static func head(_ channels: UInt8 = 1, skip: Int = 312) -> [UInt8] { let rest: [UInt8] = [1, channels, UInt8(skip & 255), UInt8(skip >> 8), 0x80, 0xBB, 0, 0, 0, 0, 0]; return [UInt8]("OpusHead".utf8) + rest }
    static let tags: [UInt8] = [UInt8]("OpusTags".utf8) + [UInt8](repeating: 0, count: 8)
    /// 20 ms of speech, if the bytes meant something.
    static func packet(_ size: Int, _ fill: UInt8) -> [UInt8] { [9 << 3] + [UInt8](repeating: fill, count: size - 1) }

    func testOgg() throws {
        let big = Self.packet(700, 5), even = Self.packet(510, 6), small = Self.packet(20, 7)
        // A packet over three pages, one whose length is a multiple of 255, and long tags.
        let tags: [UInt8] = Self.tags + [UInt8](repeating: 1, count: 9000)
        var bytes = Self.page([Self.head(2)], 0, kind: 2); bytes += Self.page([[1, 2, 3]], 0, kind: 2, serial: 9)
        bytes += Self.page([Array(tags[..<5100])], 1, goes: true); bytes += Self.page([[UInt8](repeating: 1, count: 3916)], 2, kind: 1)
        bytes += Self.page([[4, 5]], 1, serial: 9); bytes += Self.page([small, even, Array(big[..<255])], 3, goes: true)
        bytes += Self.page([Array(big[255..<510])], 4, kind: 1, goes: true); bytes += Self.page([Array(big[510...]), small], 5, kind: 5)
        let ogg = try Ogg(Data(bytes)); XCTAssertEqual(ogg.packets, [small, even, big, small]); XCTAssertEqual([ogg.channels, ogg.skip, ogg.samples], [2, 312, 4 * 960]); XCTAssertEqual(ogg.seconds, 0.0735, accuracy: 0.0001)
        XCTAssertEqual(try Ogg(Data(bytes + [0, 0, 0])).packets.count, 4); XCTAssertTrue(Ogg.looks(Data(bytes))); XCTAssertFalse(Ogg.looks(Data("RIFF".utf8)))
        // Packets of every length.
        for (p, n) in [([UInt8(0)], 480), ([3 << 3], 2880), ([12 << 3 | 1], 960), ([31 << 3 | 2], 1920), ([16 << 3 | 3, 5], 600), ([3 << 3 | 3, 2], 5760), ([3 << 3 | 3, 3], nil), ([3], nil), ([], nil)] as [([UInt8], Int?)] { XCTAssertEqual(Ogg.length(p), n, "\(p)") }
        // More than ten minutes is known without decoding.
        var long = Self.page([Self.head()], 0, kind: 2) + Self.page([Self.tags], 1); for n in 0..<101 { long += Self.page([[UInt8]](repeating: [3 << 3 | 3, 2], count: 50), n + 2) }
        XCTAssertThrowsError(try Ogg(Data(long))) { XCTAssertEqual($0 as? BackendError, BackendError("file_long")) }
    }
    func testDamagedOgg() throws {
        let small = Self.packet(20, 7), start = Self.page([Self.head()], 0, kind: 2) + Self.page([Self.tags], 1), a = Self.page([small, small], 2), b = Self.page([small], 3), c = Self.page([small], 4, kind: 4)
        func bad(_ d: [UInt8], _ why: String) { XCTAssertThrowsError(try Ogg(Data(d)), why) { XCTAssertEqual($0 as? BackendError, BackendError("file_unreadable"), why) } }
        bad([], "empty"); bad(start, "no sound"); bad(start + a + c, "a page is lost"); bad(start + a + [1, 2, 3] + b + c, "something between"); bad(start + a + b + c + start, "a second recording")
        bad(start + Self.page([small], 2, kind: 1), "the start of a packet is lost"); bad(start + Self.page([Self.packet(255, 1)], 2, goes: true) + b, "the end of a packet is lost")
        bad(Self.page([Self.head(6)], 0, kind: 2) + Self.page([Self.tags], 1) + a, "six channels"); bad(Self.page([Array("\u{1}vorbis".utf8)], 0, kind: 2) + a, "no Opus")
        var flip = start + a + b + c; flip[start.count + 40] ^= 1; bad(flip, "one wrong bit")
        XCTAssertEqual(try Ogg(Data(start + a + b.dropLast(5))).packets.count, 2, "cut off at the end")
        // Whatever is in it, it never crashes.
        var x: UInt32 = 5; func dice(_ n: Int) -> Int { x = x &* 1664525 &+ 1013904223; return Int(x >> 8) % n }
        let whole = start + a + b + c
        for n in 0..<whole.count { _ = try? Ogg(Data(whole[..<n])) }
        for _ in 0..<3000 { var d = whole; for _ in 0...dice(4) { d[dice(d.count)] = UInt8(dice(256)) }; _ = try? Ogg(Data(d)) }
        // The same with checksums that agree, so that the damage gets further in.
        for _ in 0..<3000 {
            let d = Self.page([Self.head()], 0, kind: 2) + Self.page([Self.tags], 1) + Self.page((0..<dice(5)).map { _ in (0..<dice(600)).map { _ in UInt8(dice(256)) } }, 2, kind: UInt8(dice(8)), goes: dice(2) == 0); _ = try? Ogg(Data(d))
        }
    }
    /// 1.5 seconds of a tone, written by libopus in packets of 60 ms as Telegram's are.
    static let voice = Data(base64Encoded: "T2dnUwACAAAAAAAAAAAAAAAAAAAAAAIotXIBE09wdXNIZWFkAQE4AYC7AAAAAABPZ2dTAAAAAAAAAAAAAAAAAAABAAAASZW+VAEuT3B1c1RhZ3MGAAAAZmZtcGVnAQAAABQAAABlbmNvZGVyPUxhdmMgbGlib3B1c09nZ1MAAEC/AAAAAAAAAAAAAAIAAAAuHtbnET0wMjEyNyo4IyoqKiopKikpGOC4jRFRVibV9NjpqZRk67S1kX1GKZ+TAnYYLFx3m8WNjV/z8baiTBw2ZFnArjvDbGm33oObyXJgsw7P4BjnJAr5vBJ1JiEqn88PcTRtYCIZPSpzer28Y/fsw/eazMEq1u7FzIAlHEjo6yz2DRjnJArXBWynAU25uGEoBWTXI19xZ8sRmtLOx9JnZdt6txLPYAjfl3CG36E9KR5PszeaGOckCvm8EnVa+2jG/2wY76g0ChapteVEUDXN6QvzFCwuIhnIrEIt5lm1gArPOMZdKBjnIyaCIF9gtCxugzuG+lGea97w4xZZfDXhxuwRlK8ONmkxwer/y6dKJ4/mAbl8awagGOcl3jiZayKn62DPTWhIestoAAkJsOOI+e0AzZF/nLRFx+vQUMBUk42xlx6BJLIUa0JerOabshjnJAr5vBJ1JiJsAtEGkBsRMuwPWLPU5Ljpv0/Zbcq3/GY3o8QeZisyeBjnJAr5vBJ1I6maMMQJDRqFICXa2P6BlNF7XFDtgi2XuqYYvC75sNqIbIr3aEYt09aA9+BpuwFgGOesmS0UjfUi13TAgsHUlw1lKSs161vySAOyXbv0oK0zEMcY56oDv7fm51yfgqikZ3puGEeJRJ/Dr8OZqxXlGgt47s175YaBYwP+hNAYDgi9aD57WfLU7NNDTMQlch6LI+sKQq0r+SxxX9DvjL7rm3sgtOyeNygYDgi9aD786OaA7B/dij4ZypamWG5j0ezAGk0AxSx0y4ZvvrpQIrVCATEYDgftqYXLRjAoVZhKs3toicgjIi2/kMYEXIa6hl8vuuM3QjEQwrMjxy0YDgftqYXRmnTRb7UKjCow2dFd7Sg1qEs7s0pOnaHcOPgJze76wVBWeBgOCL1oPvzThfQb4nTCLrfEWB4RcnUFCufkRR9LXqbd2giNdagAwKagkBgOCL1oPnrxFcnm9cJnyH2It4Zqnq2fyKUiA/PE5YKlskzsRFqtLWdFGA4IvWg+/fGOUwnS4Nw3Y/SUUstmIj4PwEgUDF0lmDRY8dQV1TRfxkBPZ2dTAAR4GgEAAAAAAAAAAAADAAAAxx9S3AkqKygqKissLCIYDgftqYXLRjATJzR+TBKMSUzJCT8P9QjDI9YKxWA2CQRoxaPnwj0tS6AYDgftqYXRmoUCc2MEblF5AsQqTkghkgWHfdiHp/HxfZ+uDWNU+7udBBTYGA4IvWg+/NQ7YL/f+uLhfvwhQtTLIEq7Tut9JlUeu9+hqiYb1WDldBgOCL1oPnsIsuYEBzGeOgRXyp4r7fsJG2DZdHcw1RiWkKMse287IvLE1hgOCL1oPv4MWJaPfL7nCSAUxrVg7erX8x/iYWIQhz3LOcZqkE4dIOVpgBgOB+2phctGMChVmEqze2iJyCMiLb+PjSkY81iVyOU4qm8KnNQfrBntbrkYDgftqYXRmpBxkPrzh0axmxH0QXF4DcqOwntzxjzI1Cnb7N09BGTUOe8ycBgOCL1oPvzUEgR7Ijr72/HrLEJ1eGXPAAxiiTSSbSgOZ97eM/xQnrvY63a4GAGJs2AypdbvsY0RXe0q0irHYoZJPtqkm9EC9VTNCDmH1g==")!
    func testRealOgg() throws {
        let ogg = try Ogg(Self.voice); XCTAssertEqual(ogg.channels, 1); XCTAssertEqual(ogg.seconds, 1.5, accuracy: 0.07); XCTAssertEqual(ogg.packets.compactMap(Ogg.length).filter { $0 == 2880 }.count, ogg.packets.count)
    }

    #if canImport(AVFoundation)
    /// Real files through Apple's own decoders. Runs on GitHub's Mac.
    func testDecoding() async throws {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString); try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true); defer { try? FileManager.default.removeItem(at: folder) }
        func read(_ name: String) async throws -> [Int16] {
            let server = Server(), f = FileSpeech { try await server.ask($0, "x") }
            try await SoundFile.read(folder.appendingPathComponent(name), into: f); _ = try await f.answer(); return server.asked.flatMap { $0 }
        }
        func check(_ s: [Int16], _ seconds: Double, _ hertz: Double, _ name: String) {
            XCTAssertEqual(Double(s.count) / 16000, seconds, accuracy: 0.15, name)
            let turns = zip(s, s.dropFirst()).filter { $0 < 0 && $1 >= 0 }.count; XCTAssertEqual(Double(turns) / (Double(s.count) / 16000), hertz, accuracy: hertz * 0.08, name); XCTAssertGreaterThan(s.map { abs(Int($0)) }.max()!, 1000, name)
        }
        try Self.voice.write(to: folder.appendingPathComponent("voice.ogg")); check(try await read("voice.ogg"), 1.5, 440, "ogg")
        try Wav.pack(Self.tone(2)).write(to: folder.appendingPathComponent("a.wav")); check(try await read("a.wav"), 2, 433, "wav")
        // 44 100 a second in stereo, and only the right side speaks.
        do {
            let file = try AVAudioFile(forWriting: folder.appendingPathComponent("a.m4a"), settings: [AVFormatIDKey: kAudioFormatMPEG4AAC, AVSampleRateKey: 44100, AVNumberOfChannelsKey: 2])
            let b = AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: 88200)!; b.frameLength = 88200
            for i in 0..<88200 { b.floatChannelData![0][i] = 0; b.floatChannelData![1][i] = Float(sin(Double(i) * 2 * .pi * 500 / 44100) * 0.4) }
            try file.write(from: b)
        }
        check(try await read("a.m4a"), 2, 500, "m4a")
        for (name, what, code) in [("text.m4a", Data("Энэ дуу биш".utf8), "file_unreadable"), ("empty.ogg", Data(), "file_unreadable"), ("long.wav", Wav.pack([Int16](repeating: 0, count: 602 * 16000)), "file_long")] {
            try what.write(to: folder.appendingPathComponent(name))
            do { _ = try await read(name); XCTFail(name) } catch { XCTAssertEqual(error as? BackendError, BackendError(code), name) }
        }
    }
    #endif
}
