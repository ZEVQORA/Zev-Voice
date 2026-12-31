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
    /// Something the plan gives is used up: more of it is the next thing to show.
    public var ranOut: Bool { code == "plan_required" || code == "quota_exceeded" }
    public let code: String
    public init(_ code: String) { self.code = code }
    public var message: String {
        switch code {
        case "no_network": return "Сүлжээний холболт алга"
        case "unauthorized": return "Дахин нэвтэрнэ үү"
        case "bad_email": return "Имэйл хаягаа шалгана уу"
        case "gmail": return "Имэйлийн төгсгөлийг @gmail.com гэж бичээрэй"
        case "weak_password": return "Нууц үг 8-аас доошгүй тэмдэгттэй байна"
        case "wrong_password": return "Имэйл эсвэл нууц үг буруу байна"
        case "exists": return "Энэ имэйл бүртгэлтэй. «Нэвтрэх» дарна уу"
        case "unconfirmed": return "Холбоосыг хараахан нээгээгүй байна. Спам хавтсаа бас шалгаарай"
        case "rate_limited": return "Хэт олон хүсэлт. Түр хүлээнэ үү"
        case "quota_exceeded": return "Өнөөдрийнх дууслаа. Маргааш 1 минут нэмэгдэнэ"
        case "plan_required": return Channel.store ? "Энэ сарын «Зэв ээ» дууслаа" : "Энэ сарын үнэгүй «Зэв ээ» дууслаа"
        case "not_deleted": return "Устгаж чадсангүй. Дахин оролдоно уу"
        case "sign_in_again": return "Аюулгүй байдлын үүднээс гараад, дахин нэвтэрч байж устгана уу"
        case "google": return "Google-ээр нэвтэрч чадсангүй. Имэйлээр оролдоорой"
        case "empty_result": return "Яриа танигдсангүй"
        case "voice_none": return "Офлайн ярихын тулд эхлээд хэлээ татна уу"
        case "voice_file": return "Хэлний файл уншигдсангүй. Апп дотор дахин татна уу"
        case "voice_only": return "Офлайн горимд «Зэв ээ» ажиллахгүй. Дуу чинь утаснаас гараагүй"
        case "not_configured": return "Сервер тохируулаагүй байна"
        case "nothing_copied": return "Хуулсан зүйл алга"
        case "copied_long": return "Хуулсан бичвэр хэт урт. 2000 тэмдэгт хүртэл"
        case "reply_failed": return "Хариулж чадсангүй. Дахин оролдоорой"
        case "no_selection": return "Эхлээд бичвэрээ сонгоорой"
        case "selection_long": return "Хэт урт. 2000 тэмдэгт хүртэл сонгоорой"
        case "selection_changed": return "Өөр талбарт шилжсэн байна. Юу ч өөрчлөөгүй"
        case "edit_failed": return "Болсонгүй. Өөрөөр хэлээд үзээрэй"
        case "busy": return "Сервер завгүй. Түр хүлээнэ үү"
        case "file_unreadable": return "Энэ файлыг уншиж чадсангүй. Өөр файл сонгоно уу."
        case "file_long": return "Бичлэг 10 минутаас урт байна. Богино хэсгийг нь сонгоно уу."
        case "file_silent": return "Яриа олдсонгүй."
        case "timeout": return "Хугацаа хэтэрлээ. Дахин оролдоно уу"
        default: return "Алдаа гарлаа. Дахин оролдоно уу"
        }
    }
}

public protocol Vault: Sendable { func load() -> Data?; func save(_ d: Data?) }

/// Firebase email and password sign-in and the ZEV API. The Firebase web key is public by design; the password is never stored.
public actor Backend {
    public struct Config: Sendable {
        let api, key, users, tokens: String
        /// The kind of device and this app's version. All that our own server is told about the phone.
        let app: String
        /// `users`, `tokens` and `app` change only in tests.
        public init(api: String, key: String, users: String = "https://identitytoolkit.googleapis.com", tokens: String = "https://securetoken.googleapis.com", app: String? = nil) {
            func clean(_ s: String) -> String { var s = s.trimmingCharacters(in: .whitespaces); while s.hasSuffix("/") { s.removeLast() }; return s }
            self.api = clean(api); self.key = clean(key); self.users = users; self.tokens = tokens
            self.app = app ?? "iphone/" + (Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0")
        }
        public var ready: Bool { (api.hasPrefix("https://") || api.hasPrefix("http://127.0.0.1:")) && key.hasPrefix("AIza") }
    }
    struct Session: Codable { var access: String, refresh: String, expires: Date, email: String }
    private let config: Config, vault: Vault
    private var session: Session?, refreshing: Task<String, Error>?
    /// What the last answer said about the month.
    public private(set) var usage: Usage? { didSet { if usage?.day == nil { usage?.day = Minutes.day() } } }
    /// When a paid plan ends, unix seconds. Nil: Free, or not asked yet.
    public private(set) var until: Int?

    public init(_ config: Config, _ vault: Vault) {
        self.config = config; self.vault = vault
        session = vault.load().flatMap { try? JSONDecoder().decode(Session.self, from: $0) }
    }
    /// Nil until the email is confirmed: the server refuses such accounts.
    public var email: String? { confirmed ? session?.email : nil }
    public var waiting: String? { confirmed ? nil : session?.email }
    /// For the screen only. The server checks the signature.
    private var confirmed: Bool {
        struct C: Decodable { let email_verified: Bool? }
        return claims(C.self)?.email_verified == true
    }
    private func claims<T: Decodable>(_ kind: T.Type) -> T? {
        guard let part = session?.access.split(separator: ".").dropFirst().first else { return nil }
        var b = part.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/"); while b.count % 4 != 0 { b += "=" }
        return Data(base64Encoded: b).flatMap { try? JSONDecoder().decode(kind, from: $0) }
    }
    /// Reads the session again: the app may have signed in or out since. For the keyboard.
    public func reload() { session = vault.load().flatMap { try? JSONDecoder().decode(Session.self, from: $0) } }
    public func signOut() { session = nil; usage = nil; until = nil; vault.save(nil) }

    public func signIn(_ email: String, _ password: String) async throws { try await enter("signInWithPassword", email, password) }
    public func create(_ email: String, _ password: String) async throws {
        if Self.misspelled(email) { throw BackendError("gmail") }
        try await enter("signUp", email, password)
    }
    /// Gmail misspelled so that no letter can reach it. shared/mail.tsv
    public static func misspelled(_ address: String) -> Bool {
        let host = address.split(separator: "@").last.map(String.init) ?? ""
        return noMail.contains(host.trimmingCharacters(in: .whitespacesAndNewlines).lowercased())
    }
    private static let noMail: Set<String> = ["gmail.co", "gmail.cm", "gmail.om", "gmail.con", "gmail.cim", "gmail.comm", "gmail.vom", "gmail.xom", "gmail.mn", "gmai.com", "gmial.com", "gmal.com", "gmaill.com"]
    private func enter(_ how: String, _ email: String, _ password: String) async throws {
        let (s, d) = try await auth(config.users + "/v1/accounts:" + how, ["email": email, "password": password, "returnSecureToken": true])
        _ = try keep(s, d, email)
        if !confirmed { try await sendLink() }
    }
    /// Our own email if the server can send it, otherwise Firebase's plain one.
    public func sendLink() async throws {
        let token = try await token()
        if let (s, _) = try? await post(config.api + "/v1/confirm-email", Data(), ["Authorization": "Bearer " + token, "X-Zev-App": config.app]), s == 200 { return }
        let (s, d) = try await auth(config.users + "/v1/accounts:sendOobCode", ["requestType": "VERIFY_EMAIL", "idToken": token])
        if s != 200 { throw Self.refusal(s, d) }
    }
    /// Our own email if the server can send it, otherwise Firebase's. The answer is the same for an unknown address, so nobody
    /// can find out who has an account.
    public func resetPassword(_ address: String) async throws {
        let email = address.trimmingCharacters(in: .whitespacesAndNewlines)
        if let (s, _) = try? await post(config.api + "/v1/reset-password", JSONSerialization.data(withJSONObject: ["email": email]), ["Content-Type": "application/json", "X-Zev-App": config.app]), s == 200 { return }
        let (s, d) = try await auth(config.users + "/v1/accounts:sendOobCode", ["requestType": "PASSWORD_RESET", "email": email])
        if s != 200 { let e = Self.refusal(s, d); if e.code != "wrong_password" { throw e } }
    }
    /// For good. Asks for the password again, so that nobody else holding the phone can do it. The own words on our server go
    /// first; when that fails nothing else is deleted, so that nothing stays behind.
    public func delete(_ password: String) async throws {
        guard let address = session?.email else { throw BackendError("unauthorized") }
        if !google {
            let (s, d) = try await auth(config.users + "/v1/accounts:signInWithPassword", ["email": address, "password": password, "returnSecureToken": true])
            _ = try keep(s, d, address)
        }
        do { try await forgetLists() } catch { throw BackendError((error as? BackendError)?.code == "no_network" ? "no_network" : "not_deleted") }
        let (s, d) = try await auth(config.users + "/v1/accounts:delete", ["idToken": try await token()])
        if s != 200 { throw BackendError(Self.says(d, "CREDENTIAL_TOO_OLD_LOGIN_AGAIN") ? "sign_in_again" : "not_deleted") }
        signOut()
    }
    /// Signed in with Google: there is no password to ask for.
    public var google: Bool {
        struct C: Decodable { struct F: Decodable { let sign_in_provider: String? }; let firebase: F? }
        return claims(C.self)?.firebase?.sign_in_provider == "google.com"
    }
    /// Google's page opens in the browser; it comes back through our site (site/app/auth/google). The session never leaves
    /// the phone and Firebase wants it back, so a stolen answer is worth nothing.
    public func askGoogle(_ page: String) async throws -> (address: URL, session: String) {
        let ask: [String: Any] = ["providerId": "google.com", "continueUri": page, "oauthScope": "email", "customParameter": ["prompt": "select_account"]]
        let (s, d) = try await auth(config.users + "/v1/accounts:createAuthUri", ask)
        struct R: Decodable { let authUri: String; let sessionId: String }
        guard s == 200, let r = try? JSONDecoder().decode(R.self, from: d), r.authUri.hasPrefix("https://accounts.google.com/"), let u = URL(string: r.authUri) else { throw BackendError("google") }
        return (u, r.sessionId)
    }
    public func enterGoogle(_ page: String, query: String, session kept: String) async throws {
        let (s, d) = try await auth(config.users + "/v1/accounts:signInWithIdp", ["requestUri": page + "?" + query, "sessionId": kept, "returnSecureToken": true])
        struct R: Decodable { let email: String }
        guard s == 200, let r = try? JSONDecoder().decode(R.self, from: d) else { throw BackendError("google") }
        _ = try keep(s, d, r.email)
    }
    /// What the server offers now. Asked without an account.
    private struct Offer: Decodable { struct P: Decodable { let plus, pro: Int }; let google: Bool?, prices: P? }
    private func offer() async -> Offer? {
        guard config.ready, let r = request("config", nil), let (d, a) = try? await URLSession.shared.data(for: r), (a as? HTTPURLResponse)?.statusCode == 200 else { return nil }
        return try? JSONDecoder().decode(Offer.self, from: d)
    }
    /// Whether the server says that signing in with Google works.
    public func hasGoogle() async -> Bool { await offer()?.google == true }
    #if !STORE
    /// Prices for the plans page. Nil while nothing is sold.
    public func prices() async -> [Int]? { await offer()?.prices.map { [0, $0.plus, $0.pro] } }
    /// A payment page for a plan. Only our own payment page and Byl's are ever opened.
    public func checkout(_ plan: String) async throws -> (number: Int, page: URL) {
        struct R: Decodable { let id: Int, url: String }
        let r = try JSONDecoder().decode(R.self, from: await send("POST", "checkout", JSONEncoder().encode(["plan": plan])))
        guard ["https://zev-voice.xyz/pay/", "https://zev-voice.vercel.app/pay/", "https://byl.mn/"].contains(where: r.url.hasPrefix), let u = URL(string: r.url) else { throw BackendError("engine_error") }
        return (r.id, u)
    }
    /// The plan that was paid for, nil while it is not paid. A new sign-in token then brings the plan.
    public func paid(_ number: Int) async throws -> String? {
        struct R: Decodable { let plan: String? }
        guard let plan = try JSONDecoder().decode(R.self, from: await send("POST", "checkout/\(number)", Data("{}".utf8))).plan else { return nil }
        session?.expires = .distantPast; _ = try await token()
        return plan
    }
    #endif
    /// After the link was opened: only a new token says so.
    public func confirm() async throws {
        session?.expires = .distantPast; _ = try await token()
        if !confirmed { throw BackendError("unconfirmed") }
    }
    private static func says(_ d: Data, _ codes: String...) -> Bool {
        struct R: Decodable { struct E: Decodable { let message: String }; let error: E }
        guard let m = (try? JSONDecoder().decode(R.self, from: d))?.error.message else { return false }
        return codes.contains { m == $0 || m.hasPrefix($0 + " ") }
    }
    private static func refusal(_ status: Int, _ d: Data) -> BackendError {
        if says(d, "INVALID_LOGIN_CREDENTIALS", "INVALID_PASSWORD", "EMAIL_NOT_FOUND") { return BackendError("wrong_password") }
        if says(d, "EMAIL_EXISTS") { return BackendError("exists") }
        if says(d, "WEAK_PASSWORD", "PASSWORD_DOES_NOT_MEET_REQUIREMENTS") { return BackendError("weak_password") }
        if says(d, "INVALID_EMAIL") { return BackendError("bad_email") }
        return BackendError(status == 429 || says(d, "TOO_MANY_ATTEMPTS_TRY_LATER", "RESET_PASSWORD_EXCEED_LIMIT", "QUOTA_EXCEEDED") ? "rate_limited" : "engine_error")
    }
    private func keep(_ status: Int, _ d: Data, _ email: String) throws -> String {
        struct R: Decodable { let idToken, refreshToken, expiresIn, id_token, refresh_token, expires_in: String? }
        guard status == 200, let r = try? JSONDecoder().decode(R.self, from: d), let access = r.idToken ?? r.id_token,
              let refresh = r.refreshToken ?? r.refresh_token, let life = Double(r.expiresIn ?? r.expires_in ?? "") else { throw Self.refusal(status, d) }
        session = Session(access: access, refresh: refresh, expires: Date() + life, email: email)
        vault.save(try? JSONEncoder().encode(session))
        return access
    }
    /// Simultaneous callers share one refresh.
    private func token() async throws -> String {
        guard let session else { throw BackendError("unauthorized") }
        if session.expires.timeIntervalSinceNow > 60 { return session.access }
        if let refreshing { return try await refreshing.value }
        let task = Task { () throws -> String in
            let (s, d) = try await auth(config.tokens + "/v1/token", ["grant_type": "refresh_token", "refresh_token": session.refresh])
            if Self.says(d, "TOKEN_EXPIRED", "USER_DISABLED", "USER_NOT_FOUND", "INVALID_REFRESH_TOKEN") { signOut(); throw BackendError("unauthorized") }
            return try keep(s, d, session.email)
        }
        refreshing = task; defer { refreshing = nil }
        return try await task.value
    }

    public struct Text: Sendable { public let raw: String; public let final: String?; var warnings: [String] = [], new = false, answer = false, others: [String] = [] }
    /// `words`: the user's own names, one a line. A hint for this one request.
    public func transcribe(_ wav: Data, words: String = "", english: Bool = false, tidy: Bool = false) async throws -> Text {
        do { return try await transcribe(wav, hint: words, english: english, tidy: tidy) }
        catch let e as BackendError where e.code == "invalid_request" && !words.isEmpty { return try await transcribe(wav, hint: "", english: english, tidy: tidy) } // a server that does not take them
    }
    private func transcribe(_ wav: Data, hint: String, english: Bool, tidy: Bool) async throws -> Text {
        let edge = "zev" + UUID().uuidString; var body = Data()
        for (k, v) in [("output_language", english ? "en" : "mn"), ("style", tidy ? "natural" : "raw"), ("words", hint)] where !v.isEmpty { body.append(Data("--\(edge)\r\nContent-Disposition: form-data; name=\"\(k)\"\r\n\r\n\(v)\r\n".utf8)) }
        body.append(Data("--\(edge)\r\nContent-Disposition: form-data; name=\"audio\"; filename=\"speech.wav\"\r\nContent-Type: audio/wav\r\n\r\n".utf8))
        body.append(wav); body.append(Data("\r\n--\(edge)--\r\n".utf8))
        let t = try await api("transcribe", body, "multipart/form-data; boundary=\(edge)")
        if t.raw.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { throw BackendError("empty_result") }
        return t
    }
    /// Speech recognized while it is spoken. An older server, a slow network or a refusal: it gives nil, and the sound goes
    /// the ordinary way, which says why.
    public nonisolated func line(words: String, english: Bool = false, tidy: Bool = false, show: @escaping @Sendable (String) -> Void) -> LivePiece {
        LiveLine(words: words, english: english, tidy: tidy, request: { [weak self] in await self?.liveRequest() }, answered: { [weak self] in await self?.liveAnswer($0) }, show: show)
    }
    func liveRequest() async -> URLRequest? {
        guard config.ready, let access = try? await token(), var r = request("live", access, 30), let u = r.url.flatMap({ URL(string: $0.absoluteString.replacingOccurrences(of: "http", with: "ws", options: .anchored)) }) else { return nil }
        r.url = u; return r
    }
    /// A request to our own server. It says which app and which version asks, and nothing else about the phone.
    func request(_ path: String, _ access: String?, _ timeout: Double = 15) -> URLRequest? {
        guard let u = URL(string: config.api + "/v1/" + path) else { return nil }
        var r = URLRequest(url: u, timeoutInterval: timeout); r.setValue(config.app, forHTTPHeaderField: "X-Zev-App")
        if let access { r.setValue("Bearer " + access, forHTTPHeaderField: "Authorization") }
        return r
    }
    /// The server gets ready while the user is still typing, so that the first answer is quick. Once a minute is enough.
    public func warm() async {
        guard config.ready, session != nil, Date().timeIntervalSince(warmed) > 60 else { return }
        warmed = Date(); guard let access = try? await token(), let r = request("warm", access) else { return }
        _ = try? await URLSession.shared.data(for: r)
    }
    private var warmed = Date.distantPast
    private func liveAnswer(_ d: Data) -> String? {
        struct Good: Decodable { let mode: String?, raw_text: String?, final_text: String?; let usage: Usage? }
        guard let r = try? JSONDecoder().decode(Good.self, from: d), r.mode == "asr" else { return nil }
        usage = r.usage ?? usage; let t = r.final_text ?? r.raw_text ?? ""; return t.isEmpty ? nil : t
    }
    /// task: natural or translate. `final` is nil when the server would have changed the meaning.
    public func rewrite(_ text: String, _ task: String) async throws -> Text {
        try await api("text", JSONSerialization.data(withJSONObject: ["text": text, "task": task]), "application/json")
    }
    /// Is somebody trying to cheat the user with this message? The signs and what to do, in words.
    public func scam(_ text: String?, _ picture: String?) async throws -> String {
        var ask = ["task": "scam", "text": text ?? ""]; if let picture { ask["image"] = picture }
        guard let out = try await api("text", JSONSerialization.data(withJSONObject: ask), "application/json").final else { throw BackendError("reply_failed") }
        return out
    }
    public struct Edited: Sendable {
        public let text: String
        public let look: Bool
        public let new: Bool
        /// Zev's own answer to the person: shown, never put into the field by itself.
        public let answer: Bool
        /// Only for a reply to a message: other replies the person can pick instead.
        public let others: [String]
        public init(text: String, look: Bool, new: Bool, answer: Bool = false, others: [String] = []) { self.text = text; self.look = look; self.new = new; self.answer = answer; self.others = others }
    }
    /// What the person and Zev said to each other before.
    public struct Turn: Codable, Equatable, Sendable {
        public let asked: String
        public let answered: String
        public init(_ asked: String, _ answered: String) { self.asked = String(asked.prefix(500)); self.answered = answered }
    }
    /// Does what the user said with a text they chose: changes, translates or answers it, or writes a new one when it is empty.
    /// `look`: a number or a "not" changed, the user should read it again. `new`: not a change of the text but a new one.
    /// `about`: what they told Zev about themselves. `picture`: what they copied, JPEG in base64. Without `told`: answers the text or the picture.
    public func edit(_ text: String, _ told: String?, picture: String? = nil, manner: Manner? = nil, about: String? = nil, talk: [Turn]? = nil) async throws -> Edited {
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines); if t.unicodeScalars.count > 2000 { throw BackendError("selection_long") }
        struct Ask: Encodable { let text, task: String; let instruction, image, about: String?; let manner: Manner?; let talk: [Turn]? }
        let r = try await api("text", JSONEncoder().encode(Ask(text: t, task: told == nil ? "reply" : "edit", instruction: told, image: picture, about: about?.isEmpty == false ? about : nil, manner: manner, talk: talk)), "application/json")
        guard let out = r.final, !out.isEmpty else { throw BackendError(r.warnings.contains("no_selection") ? "no_selection" : told == nil ? "reply_failed" : "edit_failed") }
        return Edited(text: out, look: r.warnings.contains("check_meaning"), new: r.new, answer: r.answer, others: r.others)
    }
    private func api(_ path: String, _ body: Data, _ type: String) async throws -> Text {
        guard config.ready else { throw BackendError("not_configured") }
        let access = try await token()
        let (s, d) = try await post(config.api + "/v1/" + path, body, ["Content-Type": type, "Authorization": "Bearer " + access, "X-Zev-App": config.app])
        struct Good: Decodable { let raw_text: String?; let final_text: String?; let usage: Usage?; struct W: Decodable { let code: String }; let warnings: [W]?; let new_text: Bool?; let answer: Bool?; let others: [String]? }
        struct Bad: Decodable { struct E: Decodable { let code: String }; let error: E }
        if s == 200, let r = try? JSONDecoder().decode(Good.self, from: d) { usage = r.usage ?? usage; return Text(raw: r.raw_text ?? "", final: r.final_text, warnings: r.warnings?.map(\.code) ?? [], new: r.new_text ?? false, answer: r.answer ?? false, others: Array((r.others ?? []).prefix(2))) }
        if s == 401 || s == 403 { throw BackendError("unauthorized") }
        throw BackendError((try? JSONDecoder().decode(Bad.self, from: d))?.error.code ?? "engine_error")
    }
    /// The user's lists with what their other devices changed.
    public func sync(_ mine: Lists, before: Lists?) async throws -> Lists {
        struct Ask: Encodable { let words, snippets: [[String]]; let before: Lists? }
        let body = try JSONEncoder().encode(Ask(words: mine.words, snippets: mine.snippets, before: before))
        return try JSONDecoder().decode(Lists.self, from: try await send("POST", "words", body))
    }
    /// Deletes them from the server. They stay on this phone.
    public func forgetLists() async throws { _ = try await send("DELETE", "words", nil) }
    /// What the user's own assistant wrote about them through their link. Nil: nothing is waiting.
    public func came() async -> String? {
        struct Good: Decodable { let text: String? }
        guard session != nil, confirmed, let d = try? await send("GET", "about", nil) else { return nil }
        return About.brought((try? JSONDecoder().decode(Good.self, from: d))?.text)
    }
    /// They read it and kept it or not: it goes from the server.
    public func cameRead() async { _ = try? await send("DELETE", "about", nil) }
    /// One answer of Zev, to the people who make it, after the user said so.
    public func report(_ text: String) async throws { _ = try await send("POST", "report", JSONEncoder().encode(["text": String(text.prefix(4000))])) }
    private func send(_ method: String, _ path: String, _ body: Data?) async throws -> Data {
        guard config.ready else { throw BackendError("not_configured") }
        let access = try await token()
        guard var r = request(path, access) else { throw BackendError("not_configured") }
        r.httpMethod = method; r.httpBody = body; r.setValue("application/json", forHTTPHeaderField: "Content-Type")
        guard let (d, a) = try? await URLSession.shared.data(for: r) else { throw BackendError("no_network") }
        guard (a as? HTTPURLResponse)?.statusCode == 200 else { throw BackendError("engine_error") }
        return d
    }
    #if !STORE
    /// A version on our site that is newer than `mine`. Nothing is said about who asks. Apple lets no app outside the App
    /// Store install itself, so the user is only told and shown how.
    public nonisolated static func newer(than mine: String) async -> String? {
        guard let u = URL(string: "https://zev-voice.vercel.app/updates/iphone.json"),
              let (d, a) = try? await URLSession.shared.data(for: URLRequest(url: u, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 10)), (a as? HTTPURLResponse)?.statusCode == 200 else { return nil }
        return newer(d, than: mine)
    }
    nonisolated static func newer(_ json: Data, than mine: String) -> String? {
        struct New: Decodable { let version: String }
        guard let v = try? JSONDecoder().decode(New.self, from: json).version, v.count < 12, v.allSatisfy({ $0.isNumber || $0 == "." }) else { return nil }
        return v.compare(mine, options: .numeric) == .orderedDescending ? v : nil
    }
    #endif
    /// Asks how full the month is. Nil when it cannot be known now.
    public func month() async -> Usage? {
        guard config.ready, session != nil, let access = try? await token(), let r = request("account", access) else { return nil }
        struct R: Decodable { let usage: Usage?, until: Int? }
        guard let (d, a) = try? await URLSession.shared.data(for: r), (a as? HTTPURLResponse)?.statusCode == 200, let r = try? JSONDecoder().decode(R.self, from: d) else { return nil }
        take(r.usage, r.until)
        return usage
    }
    private func take(_ new: Usage?, _ end: Int?) { until = end; if var u = new { u.until = end ?? 0; usage = u } }
    /// This phone heard so many seconds by itself. A number, neither sound nor text. False: the server does not know it yet.
    public func told(_ seconds: Int) async -> Bool {
        struct R: Decodable { let usage: Usage?, until: Int? }
        guard config.ready, session != nil, let d = try? await send("POST", "heard", Data(#"{"seconds":\#(seconds)}"#.utf8)) else { return false }
        if let r = try? JSONDecoder().decode(R.self, from: d) { take(r.usage, r.until) }
        return true
    }
    private func auth(_ url: String, _ json: [String: Any]) async throws -> (Int, Data) {
        guard config.ready else { throw BackendError("not_configured") }
        return try await post(url, JSONSerialization.data(withJSONObject: json), ["Content-Type": "application/json", "X-Goog-Api-Key": config.key])
    }
    private func post(_ url: String, _ body: Data, _ headers: [String: String]) async throws -> (Int, Data) {
        guard let u = URL(string: url) else { throw BackendError("not_configured") }
        var r = URLRequest(url: u, timeoutInterval: 30); r.httpMethod = "POST"; r.httpBody = body
        for (k, v) in headers { r.setValue(v, forHTTPHeaderField: k) }
        do { let (d, a) = try await URLSession.shared.data(for: r); return ((a as? HTTPURLResponse)?.statusCode ?? 0, d) }
        catch let e as URLError { throw BackendError(e.code == .timedOut ? "timeout" : "no_network") }
    }
}
