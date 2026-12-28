import Foundation

/// The Opus packets of an Ogg file: a voice message from Telegram or WhatsApp. Apple's own reader does not open these on every
/// iOS 17 and 18, but its decoder takes the packets. RFC 3533 and RFC 7845. A damaged file is refused: a page that is lost in
/// the middle would be a hole in the text. A file that only ends too early is taken as far as it goes.
struct Ogg {
    /// Sound to throw away at the start, 48 000 a second like all numbers here.
    private(set) var channels = 1, skip = 0, packets: [[UInt8]] = [], samples = 0
    var seconds: Double { Double(max(0, samples - skip)) / 48000 }

    static func looks(_ d: Data) -> Bool { d.starts(with: Array("OggS".utf8)) }
    /// Throws `file_unreadable`, and `file_long` before anything is decoded.
    init(_ data: Data) throws { try data.withUnsafeBytes { try read($0) } }

    private mutating func read(_ b: UnsafeRawBufferPointer) throws {
        let damaged = BackendError("file_unreadable")
        func number(_ at: Int, _ bytes: Int) -> Int { (0..<bytes).reduce(0) { $0 | Int(b[at + $1]) << (8 * $1) } }
        var at = 0, stream: Int?, page = 0, open: [UInt8]?, count = 0, over = false
        while at + 27 <= b.count {
            guard b[at] == 79, b[at + 1] == 103, b[at + 2] == 103, b[at + 3] == 83, b[at + 4] == 0 else { if over { break }; throw damaged }
            let kind = b[at + 5], serial = number(at + 14, 4), laces = Int(b[at + 26]), body = at + 27 + laces
            guard body <= b.count else { break }
            let end = body + b[at + 27..<body].reduce(0) { $0 + Int($1) }
            guard end <= b.count else { break }
            guard Self.sum(b, at, end) == UInt32(number(at + 22, 4)) else { throw damaged }
            defer { at = end }
            if kind & 2 != 0 {
                if stream == nil, b[body..<end].starts(with: "OpusHead".utf8) { stream = serial; page = number(at + 18, 4) }
                else if count > 1 { throw damaged } // a second recording behind the first
            }
            guard serial == stream else { continue } // a picture or something else beside the sound
            guard !over, number(at + 18, 4) == page & 0xFFFFFFFF, (kind & 1 != 0) == (open != nil) else { throw damaged }
            page += 1; over = kind & 4 != 0
            var from = body
            for i in at + 27..<body {
                let n = Int(b[i]); if open == nil { open = [] }
                open?.append(contentsOf: b[from..<from + n]); from += n
                if n < 255, let packet = open { open = nil; count += 1; try take(packet, count) }
            }
            // A page that ends with a full lace goes on in the next one, even when nothing is in it yet.
        }
        guard !packets.isEmpty else { throw damaged }
    }
    private mutating func take(_ p: [UInt8], _ n: Int) throws {
        switch n {
        case 1:
            // Version 1, one or two channels: what every voice message is.
            guard p.count >= 19, p[8] & 0xF0 == 0, p[9] == 1 || p[9] == 2, p[18] == 0 else { throw BackendError("file_unreadable") }
            channels = Int(p[9]); skip = Int(p[10]) | Int(p[11]) << 8
        case 2: guard p.starts(with: "OpusTags".utf8) else { throw BackendError("file_unreadable") }
        default:
            if p.isEmpty { return }
            guard let more = Self.length(p) else { throw BackendError("file_unreadable") }
            packets.append(p); samples += more
            if FileSpeech.long(seconds) { throw BackendError("file_long") }
        }
    }
    /// How much sound is in a packet, as its first byte or two say. Nil: this is no Opus.
    static func length(_ p: [UInt8]) -> Int? {
        guard let first = p.first else { return nil }
        let how = Int(first >> 3), one = how < 12 ? [480, 960, 1920, 2880][how & 3] : how < 16 ? [480, 960][how & 1] : [120, 240, 480, 960][how & 3]
        let frames = first & 3 == 0 ? 1 : first & 3 < 3 ? 2 : p.count > 1 ? Int(p[1] & 63) : 0
        return frames > 0 && one * frames <= 5760 ? one * frames : nil
    }
    private static let table: [UInt32] = (0..<256).map { n in (0..<8).reduce(UInt32(n) << 24) { c, _ in c & 0x80000000 != 0 ? c << 1 ^ 0x04C11DB7 : c << 1 } }
    /// The page's checksum, counted as if its own four bytes were empty.
    static func sum(_ b: UnsafeRawBufferPointer, _ from: Int, _ to: Int) -> UInt32 {
        var c: UInt32 = 0
        for i in from..<to { c = c << 8 ^ table[Int(UInt8(c >> 24) ^ (22..<26 ~= i - from ? 0 : b[i]))] }
        return c
    }
}
