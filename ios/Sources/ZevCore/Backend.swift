import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// 16 kHz mono PCM16 WAVE, the format docs/api-contract.md asks for.
public enum Wav {
    public static func pack(_ samples: [Int16], rate: Int = 16000) -> Data {
        var d = Data()
        func n<T: FixedWidthInteger>(_ v: T) { withUnsafeBytes(of: v.littleEndian) { d.append(contentsOf: $0) } }
        let bytes = samples.count * 2
        d.append(contentsOf: "RIFF".utf8); n(UInt32(36 + bytes)); d.append(contentsOf: "WAVEfmt ".utf8)
        n(UInt32(16)); n(UInt16(1)); n(UInt16(1)); n(UInt32(rate)); n(UInt32(rate * 2)); n(UInt16(2)); n(UInt16(16))
        d.append(contentsOf: "data".utf8); n(UInt32(bytes)); for s in samples { n(s) }
        return d
    }
    /// Cuts silence from both ends, keeps 300 ms around speech. Nil when nobody spoke. Same rule as Wav.java.
    public static func trim(_ s: [Int16], rate: Int = 16000) -> [Int16]? {
        let frame = rate / 50, n = s.count / frame
        if n < 10 { return nil }
        let rms = (0..<n).map { f in (s[f * frame..<(f + 1) * frame].reduce(0.0) { let v = Double($1) / 32768; return $0 + v * v } / Double(frame)).squareRoot() }
        let loudest = rms.max()!
        if loudest < 0.002 { return nil }
        let limit = min(loudest * 0.25, max(0.0015, rms.sorted()[n / 10] * 2))
        let first = max(0, rms.firstIndex { $0 >= limit }! - 15), last = min(n - 1, rms.lastIndex { $0 >= limit }! + 15)
        return Array(s[first * frame..<(last == n - 1 ? s.count : (last + 1) * frame)])
    }
}

public struct BackendError: Error, Equatable {
    public let code: String
    public init(_ code: String) { self.code = code }
    public var message: String {
        switch code {
        case "no_network": return "Сүлжээний холболт алга"
        case "unauthorized": return "Дахин нэвтэрнэ үү"
        case "wrong_code": return "Код буруу эсвэл хугацаа нь дууссан"
        case "rate_limited": return "Хэт олон хүсэлт. Түр хүлээнэ үү"
        case "quota_exceeded": return "Өнөөдрийн хязгаар дууслаа"
        case "empty_result": return "Яриа танигдсангүй"
        case "not_configured": return "Сервер тохируулаагүй байна"
        case "timeout": return "Хугацаа хэтэрлээ. Дахин оролдоно уу"
        default: return "Алдаа гарлаа. Дахин оролдоно уу"
        }
    }
}

public protocol Vault: Sendable { func load() -> Data?; func save(_ d: Data?) }

/// Email-code sign-in at Supabase and the ZEV API. No secrets live in the app: the publishable key is public by design.
public actor Backend {
    public struct Config: Sendable {
        let api, supabase, key: String
        public init(api: String, supabase: String, key: String) {
            func clean(_ s: String) -> String { var s = s.trimmingCharacters(in: .whitespaces); while s.hasSuffix("/") { s.removeLast() }; return s }
            self.api = clean(api); self.supabase = clean(supabase); self.key = clean(key)
        }
        public var ready: Bool { [api, supabase].allSatisfy { $0.hasPrefix("https://") || $0.hasPrefix("http://127.0.0.1:") } && key.hasPrefix("sb_publishable_") }
    }
    struct Session: Codable { var access: String, refresh: String, expires: Date, email: String }
    private let config: Config, vault: Vault
    private var session: Session?, refreshing: Task<String, Error>?

    public init(_ config: Config, _ vault: Vault) {
        self.config = config; self.vault = vault
        session = vault.load().flatMap { try? JSONDecoder().decode(Session.self, from: $0) }
    }
    public var email: String? { session?.email }
    public func signOut() { session = nil; vault.save(nil) }

    public func sendCode(_ email: String) async throws {
        let (s, _) = try await auth("otp", ["email": email, "create_user": true])
        if s != 200 { throw BackendError(s == 429 ? "rate_limited" : "engine_error") }
    }
    public func verify(_ email: String, code: String) async throws {
        let (s, d) = try await auth("verify", ["type": "email", "email": email, "token": code])
        if s == 401 || s == 403 { throw BackendError("wrong_code") }
        _ = try keep(s, d, email)
    }
    private func keep(_ status: Int, _ d: Data, _ email: String) throws -> String {
        struct R: Decodable { let access_token, refresh_token: String; let expires_in: Double }
        guard status == 200, let r = try? JSONDecoder().decode(R.self, from: d) else { throw BackendError(status == 429 ? "rate_limited" : "engine_error") }
        session = Session(access: r.access_token, refresh: r.refresh_token, expires: Date() + r.expires_in, email: email)
        vault.save(try? JSONEncoder().encode(session))
        return r.access_token
    }
    /// A refresh token works once, so simultaneous callers share one refresh.
    private func token() async throws -> String {
        guard let session else { throw BackendError("unauthorized") }
        if session.expires.timeIntervalSinceNow > 60 { return session.access }
        if let refreshing { return try await refreshing.value }
        let task = Task { () throws -> String in
            let (s, d) = try await auth("token?grant_type=refresh_token", ["refresh_token": session.refresh])
            if s == 400 || s == 401 || s == 403 { signOut(); throw BackendError("unauthorized") }
            return try keep(s, d, session.email)
        }
        refreshing = task; defer { refreshing = nil }
        return try await task.value
    }

    public struct Text: Sendable { public let raw: String; public let final: String? }
    public func transcribe(_ wav: Data) async throws -> Text {
        let edge = "zev" + UUID().uuidString; var body = Data()
        for (k, v) in [("output_language", "mn"), ("style", "raw")] { body.append(Data("--\(edge)\r\nContent-Disposition: form-data; name=\"\(k)\"\r\n\r\n\(v)\r\n".utf8)) }
        body.append(Data("--\(edge)\r\nContent-Disposition: form-data; name=\"audio\"; filename=\"speech.wav\"\r\nContent-Type: audio/wav\r\n\r\n".utf8))
        body.append(wav); body.append(Data("\r\n--\(edge)--\r\n".utf8))
        let t = try await api("transcribe", body, "multipart/form-data; boundary=\(edge)")
        if t.raw.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { throw BackendError("empty_result") }
        return t
    }
    /// task: natural or translate. `final` is nil when the server would have changed the meaning.
    public func rewrite(_ text: String, _ task: String) async throws -> Text {
        try await api("text", JSONSerialization.data(withJSONObject: ["text": text, "task": task]), "application/json")
    }
    private func api(_ path: String, _ body: Data, _ type: String) async throws -> Text {
        guard config.ready else { throw BackendError("not_configured") }
        let access = try await token()
        let (s, d) = try await post(config.api + "/v1/" + path, body, ["Content-Type": type, "Authorization": "Bearer " + access])
        struct Good: Decodable { let raw_text: String?; let final_text: String? }
        struct Bad: Decodable { struct E: Decodable { let code: String }; let error: E }
        if s == 200, let r = try? JSONDecoder().decode(Good.self, from: d) { return Text(raw: r.raw_text ?? "", final: r.final_text) }
        if s == 401 || s == 403 { throw BackendError("unauthorized") }
        throw BackendError((try? JSONDecoder().decode(Bad.self, from: d))?.error.code ?? "engine_error")
    }
    private func auth(_ path: String, _ json: [String: Any]) async throws -> (Int, Data) {
        guard config.ready else { throw BackendError("not_configured") }
        return try await post(config.supabase + "/auth/v1/" + path, JSONSerialization.data(withJSONObject: json), ["Content-Type": "application/json", "apikey": config.key])
    }
    private func post(_ url: String, _ body: Data, _ headers: [String: String]) async throws -> (Int, Data) {
        guard let u = URL(string: url) else { throw BackendError("not_configured") }
        var r = URLRequest(url: u, timeoutInterval: 30); r.httpMethod = "POST"; r.httpBody = body
        for (k, v) in headers { r.setValue(v, forHTTPHeaderField: k) }
        do { let (d, a) = try await URLSession.shared.data(for: r); return ((a as? HTTPURLResponse)?.statusCode ?? 0, d) }
        catch let e as URLError { throw BackendError(e.code == .timedOut ? "timeout" : "no_network") }
    }
}
