import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif
#if canImport(Network)
import Network

/// Whether there is a connection at all, and whether it is paid by the megabyte.
public final class Net: @unchecked Sendable {
    public static let shared = Net()
    private let watch = NWPathMonitor(), lock = NSLock()
    private var now = (online: true, paid: false, seen: false)
    public var online: Bool { lock.withLock { now.online } }
    public var paid: Bool { lock.withLock { now.paid } }
    /// Known to be there and not paid by the megabyte: something may come by itself.
    public var free: Bool { lock.withLock { now.seen && now.online && !now.paid } }
    private init() {
        watch.pathUpdateHandler = { [weak self] p in self?.lock.withLock { self?.now = (p.status == .satisfied, p.isExpensive || p.isConstrained, true) } }
        watch.start(queue: DispatchQueue(label: "zev.net"))
    }
}
#endif

/// The languages this phone can hear by itself: which are here, how one comes and goes, and when the phone listens instead of
/// the server. The list is shared/voices.tsv; a file is taken only when it is exactly the one named there. Same as Voices.java.
public final class Voices: @unchecked Sendable {
    /// The one switch: false, and the app is as it was before. Not in the App Store: the keyboard there listens in its own
    /// process, which has no room for the recogniser, and opens no app.
    public static let on = !Channel.store
    public enum Mode: Int, CaseIterable, Sendable { case auto, phone, cloud }
    public static func name(_ code: String) -> String { ["mn": "Монгол", "en": "English", "ru": "Русский"][code] ?? code }

    /// Who listens. The phone when the user said so; by itself only when the server cannot: it writes English words inside
    /// Mongolian better, 35 of 37 against 18 (docs/hybrid-benchmark.md).
    public static func phone(_ mode: Mode, ready: Bool, server: Bool, online: Bool, trouble: Bool) -> Bool { mode == .phone || mode == .auto && ready && (!server || !online || trouble) }

    public struct Item: Equatable, Sendable { public let pack: String, langs: [String], name: String, bytes: Int, sha: String, size: Int }
    public let items: [Item], base: String, dir: URL
    public init(dir: URL, list: String) {
        self.dir = dir; var base = "", items: [Item] = []
        for l in list.split(separator: "\n") {
            if l.hasPrefix("# https://") { base = String(l.dropFirst(2)) }
            let c = l.split(separator: "\t").map(String.init)
            if !l.hasPrefix("#"), c.count >= 6, let bytes = Int(c[3]), let size = Int(c[5]) { items.append(Item(pack: c[0], langs: c[1] == "-" ? [] : c[1].split(separator: ",").map(String.init), name: c[2], bytes: bytes, sha: c[4], size: size)) }
        }
        self.base = base; self.items = items
    }
    public var packs: [String] { items.reduce(into: []) { if !$0.contains($1.pack) { $0.append($1.pack) } } }
    private static func length(_ u: URL) -> Int { ((try? FileManager.default.attributesOfItem(atPath: u.path))?[.size] as? NSNumber)?.intValue ?? 0 }
    public func missing(_ pack: String) -> [Item] { items.filter { $0.pack == pack && Self.length(dir.appendingPathComponent($0.name)) != $0.size } }
    public func ready(_ pack: String) -> Bool { packs.contains(pack) && missing(pack).isEmpty }
    /// The codes that can be heard now, Mongolian first.
    public var langs: [String] { items.filter { !$0.langs.isEmpty && ready($0.pack) }.flatMap(\.langs) }
    public func title(_ pack: String) -> String { items.filter { $0.pack == pack }.flatMap(\.langs).map(Self.name).joined(separator: ", ") }
    /// What is still to come, in bytes.
    public func size(_ pack: String) -> Int { missing(pack).reduce(0) { $0 + $1.bytes } }
    public static func megabytes(_ bytes: Int) -> String { "\(max(1, Int((Double(bytes) / 1e6).rounded()))) MB" }

    /// Puts a fetched file in its place after looking whether it is the right one. Nil when it is, otherwise why not.
    public typealias Put = @Sendable (_ dir: String, _ name: String, _ got: String) -> String?
    /// One part of a file: its address and the bytes wanted. For the tests.
    public typealias Get = @Sendable (URLRequest) async throws -> (Data, Int)
    static let part = 2 << 20
    public static let net: Get = { r in
        let (d, a) = try await URLSession.shared.data(for: r); return (d, (a as? HTTPURLResponse)?.statusCode ?? 0)
    }
    /// Fetches a pack in parts of 2 MB. What came stays, so the next try goes on from there. Throws why it did not come.
    public func fetch(_ pack: String, get: Get = Voices.net, put: Put, shown: @escaping @Sendable (Int, Int) -> Void) async throws {
        let need = missing(pack), all = need.reduce(0) { $0 + $1.bytes }, most = need.reduce(0) { $0 + $1.bytes + $1.size }
        guard (try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)) != nil,
              let free = (try? FileManager.default.attributesOfFileSystem(forPath: dir.path))?[.systemFreeSize] as? NSNumber, free.intValue > most + 20 << 20 else { throw BackendError("no_space") }
        #if canImport(Darwin)
        var u = dir, v = URLResourceValues(); v.isExcludedFromBackup = true; try? u.setResourceValues(v) // it can be fetched again
        #endif
        var before = 0
        for i in need {
            let to = dir.appendingPathComponent(i.name + ".part"), start = before
            if Self.length(to) > i.bytes { try? FileManager.default.removeItem(at: to) }
            if !FileManager.default.fileExists(atPath: to.path) { FileManager.default.createFile(atPath: to.path, contents: nil) }
            var again = 0
            while Self.length(to) < i.bytes {
                try Task.checkCancellation()
                do { try await more(i, to, get); again = 0; shown(start + Self.length(to), all) } catch {
                    if Task.isCancelled { throw CancellationError() }
                    let e = error as? BackendError ?? BackendError("no_network"); again += 1
                    if again == 3 || e.code == "no_space" || e.code == "wrong_file" { throw e }
                    try await Task.sleep(nanoseconds: 1_000_000_000 << UInt64(again - 1))
                }
            }
            if let wrong = put(dir.path, i.name, to.path) { throw BackendError(wrong == "no space" ? "no_space" : "wrong_file") }
            before += i.bytes; shown(before, all)
        }
    }
    private func more(_ i: Item, _ to: URL, _ get: Get) async throws {
        let have = Self.length(to), end = min(have + Self.part, i.bytes)
        guard let address = URL(string: base + i.name + ".gz") else { throw BackendError("wrong_file") }
        var r = URLRequest(url: address, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 60) // no name, no account: only the file is asked for
        r.setValue("bytes=\(have)-\(end - 1)", forHTTPHeaderField: "Range"); r.setValue("identity", forHTTPHeaderField: "Accept-Encoding")
        let (d, status) = try await get(r)
        if status >= 500 || status == 429 { throw BackendError("busy") }
        guard status == 206, d.count == end - have else { throw BackendError(status == 206 ? "no_network" : "wrong_file") }
        do { let f = try FileHandle(forWritingTo: to); defer { try? f.close() }; try f.seekToEnd(); try f.write(contentsOf: d) } catch { throw BackendError("no_space") }
    }
    /// Takes a pack off the phone, but not what another pack still needs.
    public func remove(_ pack: String) {
        let kept = Set(items.filter { $0.pack != pack && ready($0.pack) }.map(\.name))
        for i in items where i.pack == pack && !kept.contains(i.name) { for end in ["", ".part"] { try? FileManager.default.removeItem(at: dir.appendingPathComponent(i.name + end)) } }
    }
    public static func why(_ code: String) -> String {
        switch code {
        case "no_space": return "Утасны зай хүрэлцэхгүй байна"
        case "wrong_file": return "Файл бүтэн ирсэнгүй. Дахин оролдоно уу"
        case "busy": return "Одоо татаж чадсангүй. Дараа дахин оролдоно уу"
        default: return "Интернэт тасарлаа. Үлдсэнээс нь үргэлжлүүлнэ"
        }
    }
}

/// One dictation that is heard on this phone.
public protocol Near: AnyObject, Sendable {
    func hear(_ sound: [Int16])
    func answer() async throws -> String
    func cancel()
}
