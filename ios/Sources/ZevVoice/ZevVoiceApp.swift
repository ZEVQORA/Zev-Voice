#if canImport(UIKit)
import AVFoundation
import AudioToolbox
import AuthenticationServices
import SwiftUI
import UIKit
import ZevCore

@main struct ZevVoiceApp: App {
    @StateObject private var model = Model()
    var body: some Scene {
        WindowGroup { Root().environmentObject(model).tint(Brand.link).onOpenURL { model.open($0) } }
    }
}

/// By day the colours of the site, by night the blue of the evening with sky blue buttons and the yellow of a lit ger, never black. `navy` fills buttons, `on` is the text on them, the same as on Android and the computer; `link` is for text on the background.
extension Brand {
    static func pair(_ light: UInt32, _ dark: UInt32) -> Color {
        func c(_ v: UInt32) -> UIColor { UIColor(red: CGFloat(v >> 16 & 255) / 255, green: CGFloat(v >> 8 & 255) / 255, blue: CGFloat(v & 255) / 255, alpha: 1) }
        return Color(uiColor: UIColor { $0.userInterfaceStyle == .dark ? c(dark) : c(light) })
    }
    static let navy = pair(0x022259, 0xB5E1FF), on = pair(0xFFFFFF, 0x022259), link = pair(0x0759C4, 0xFFDC8A), ink = pair(0x022259, 0xFFFFFF), soft = pair(0x33507F, 0xCFE1F8)
    static let page = pair(0xD3E2F6, 0x1B4B8A), card = pair(0xFFFFFF, 0x2459A0), blue = pair(0x179BFC, 0x179BFC), face = pair(0xCFE3FB, 0x3B74BD), field = pair(0xE8F1FE, 0x2F68B2)
}

/// Voice cues from shared/sfx. The ring/silent switch mutes them.
@MainActor final class Sfx {
    static let shared = Sfx()
    private var ids: [String: SystemSoundID] = [:]
    var on: Bool { UserDefaults.standard.object(forKey: "sounds") as? Bool ?? true }
    func play(_ name: String) {
        guard on else { return }
        if ids[name] == nil, let url = Bundle.main.url(forResource: name, withExtension: "wav") {
            var id: SystemSoundID = 0
            if AudioServicesCreateSystemSoundID(url as CFURL, &id) == kAudioServicesNoError { ids[name] = id }
        }
        if let id = ids[name] { AudioServicesPlaySystemSound(id) }
    }
}

/// Google's page, in the system's own sign-in window: the app never sees what is typed there.
@MainActor final class Browser: NSObject, ASWebAuthenticationPresentationContextProviding {
    private var session: ASWebAuthenticationSession?
    func open(_ url: URL) async -> URL? {
        await withCheckedContinuation { done in
            let s = ASWebAuthenticationSession(url: url, callbackURLScheme: "zevvoice") { back, _ in done.resume(returning: back) }
            s.presentationContextProvider = self; session = s
            if !s.start() { done.resume(returning: nil) }
        }
    }
    func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        return scenes.flatMap(\.windows).first { $0.isKeyWindow } ?? ASPresentationAnchor()
    }
}

/// 16 kHz mono sound for one dictation at a time, in memory only. It can stay open without keeping anything: between two
/// dictations from the keyboard every sound is thrown away as it comes.
final class Recorder {
    private var speech: Speech?
    private let engine = AVAudioEngine(), lock = NSLock()
    private var loud: Float = 0
    /// How loud the last moment was, 0 to 1. Drives the wave; never stored.
    var level: Float { lock.withLock { loud } }
    func start(_ s: Speech) throws { try open(); begin(s) }
    /// `forKeyboard`: stays open in the background and leaves the user's music playing.
    func open(forKeyboard: Bool = false) throws {
        let s = AVAudioSession.sharedInstance()
        if forKeyboard { try s.setCategory(.playAndRecord, mode: .default, options: [.mixWithOthers, .defaultToSpeaker]) } else { try s.setCategory(.record, mode: .measurement) }
        try? s.setAllowHapticsAndSystemSoundsDuringRecording(true)
        try s.setActive(true)
        let input = engine.inputNode, from = input.outputFormat(forBus: 0)
        guard from.sampleRate > 0, let to = AVAudioFormat(commonFormat: .pcmFormatInt16, sampleRate: 16000, channels: 1, interleaved: true), let converter = AVAudioConverter(from: from, to: to) else { throw BackendError("microphone") }
        lock.withLock { loud = 0; speech = nil }
        // No format of ours: a headset that was just taken off would make the system stop the whole app.
        input.installTap(onBus: 0, bufferSize: 1024, format: nil) { [weak self] buffer, _ in
            guard let self, buffer.format.sampleRate == from.sampleRate, buffer.format.channelCount == from.channelCount, let out = AVAudioPCMBuffer(pcmFormat: to, frameCapacity: AVAudioFrameCount(Double(buffer.frameLength) * 16000 / from.sampleRate) + 32) else { return }
            var given = false
            converter.convert(to: out, error: nil) { _, status in
                if given { status.pointee = .noDataNow; return nil }
                given = true; status.pointee = .haveData; return buffer
            }
            guard let p = out.int16ChannelData?[0] else { return }
            let chunk = UnsafeBufferPointer(start: p, count: Int(out.frameLength))
            var sum: Float = 0; for v in chunk { let f = Float(v) / 32768; sum += f * f }
            let now = min(1, (sum / Float(max(1, chunk.count))).squareRoot() * 6)
            let to: Speech? = self.lock.withLock { if self.speech != nil { self.loud = now }; return self.speech }
            to?.hear(Array(chunk))
        }
        engine.prepare()
        do { try engine.start() } catch { stopEngine(); throw error }
    }
    private func stopEngine() { engine.inputNode.removeTap(onBus: 0); engine.stop(); try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation) }
    var open: Bool { engine.isRunning }
    func begin(_ s: Speech) { lock.withLock { loud = 0; speech = s } }
    /// What was said since `begin`. The microphone stays open.
    func take() -> Speech? { lock.withLock { defer { speech = nil }; return speech } }
    func stop() -> Speech? { stopEngine(); return take() }
}

@MainActor final class Model: ObservableObject {
    enum Phase { case idle, recording, working }
    @Published var phase = Phase.idle
    @Published var text = ""
    @Published var problem = ""
    @Published var email: String?
    @Published var pending: String?
    @Published var fromKeyboard = false
    @Published var ready = false
    @Published var seconds = 0
    @Published var usage: Usage?
    private var telling = false
    /// A file that waits for the account or for the yes, and the page that writes recordings down (Recording.swift). Whoever leaves the page takes it all along.
    @Published var file: URL?
    @Published var brought = 0
    @Published var showsRecording = Recording.sample > 0 { didSet { if !showsRecording { leaveRecording() } } }
    let recording = Recording()
    /// When a paid plan ends. `prices` is nil while nothing is sold, and `asked` says that the server was asked.
    @Published var until: Int?
    @Published var prices: [Int]?
    @Published var asked = false
    @Published var showPlans = !Channel.store && UserDefaults.standard.integer(forKey: "openTab") == 4
    @Published var paying = false
    @Published var paidFor: String?
    /// Newest first; real microphone input only.
    @Published var levels = [Float](repeating: 0, count: 20)
    /// The microphone is open for the keyboard. iOS shows its orange dot all this time.
    @Published var lending = false
    /// The keyboard's question that is being answered now.
    private var take: String?, lent = Date(), tail: [NSObjectProtocol] = []
    let shared = Shared(isExtension: false), configured: Bool
    let backend: Backend
    private let recorder = Recorder()
    init() {
        func info(_ k: String) -> String { Bundle.main.object(forInfoDictionaryKey: k) as? String ?? "" }
        let c = Backend.Config(api: info("ZevAPIBaseURL"), key: info("ZevFirebaseWebKey"))
        configured = c.ready; backend = Backend(c, KeychainVault(group: shared.name))
        usage = shared.usage; shared.tidy(); if !voices.langs.isEmpty != shared.hears { shared.hears.toggle() }
        Task { await look(); refreshUsage() }
    }
    /// The month's use is on the first screen all the time: what we know at once, then what the server says now.
    func refreshUsage() { guard email != nil else { return }; Task { await tell(); if let u = await backend.month() { shared.usage = u; until = await backend.until }; usage = shared.usage } }
    /// Tells the server what it does not know yet: how many seconds this phone heard by itself, nothing else.
    func tell() async {
        guard !telling else { return }; telling = true; defer { telling = false }
        while case let n = shared.owed, n > 0, await backend.told(n) { shared.told(n); if let u = await backend.usage { shared.usage = u } }
    }

    /// From the keyboard: the microphone or the plans. From our page after paying: it says nothing, the server is asked.
    func open(_ url: URL) {
        if url.isFileURL { bring(url); return } // a recording another app shared; its name is no command
        switch url.host() {
        case "plans": fromKeyboard = true; showPlans = !Channel.store
        case "paid": if !Channel.store { showPlans = true; settle(tell: false) }
        default: fromKeyboard = true; if !shared.maySend, !phoneNow { asksConsent = true }; askedByKeyboard()
        }
    }
    var waiting: Int? { Plans.waiting(UserDefaults.standard.string(forKey: "paying")) }
    #if !STORE
    func askPrices() { Task { prices = await backend.prices(); asked = true } }
    /// The payment page opens in the browser. Nothing about cards or banks passes through this app.
    func buy(_ plan: String) {
        guard !paying else { return }
        paying = true; paidFor = nil
        Task {
            if let (number, page) = try? await backend.checkout(plan), await UIApplication.shared.open(page) {
                UserDefaults.standard.set(Plans.begun(number), forKey: "paying")
            } else { paidFor = Plans.failed }
            paying = false
        }
    }
    #endif
    /// Back from the payment page: the server asks the payment service.
    func settle(tell: Bool) {
        #if !STORE
        guard email != nil, let number = waiting else { return }
        Task {
            do {
                guard let plan = try await backend.paid(number) else { if tell { paidFor = Plans.unpaid }; return }
                UserDefaults.standard.removeObject(forKey: "paying"); refreshUsage()
                paidFor = Plans.names[Plans.at(plan)] + " нээгдлээ. Баярлалаа!"
            } catch { if tell { paidFor = BackendError("no_network").message } }
        }
        #endif
    }
    func heard() async { if let u = await backend.usage { shared.usage = u }; usage = shared.usage }
    private func run(_ work: @escaping () async throws -> Void) {
        problem = ""
        Task {
            do { try await work() } catch {
                problem = (error as? BackendError)?.message ?? "Алдаа гарлаа. Дахин оролдоно уу"
                if (error as? BackendError)?.code == "unauthorized" { email = nil }
            }
            if phase == .working { phase = .idle }
        }
    }
    enum Entry { case signIn, create, reset }
    /// The page that says where speech and text go is open over the others.
    @Published var asksConsent = false
    /// The email for a new password is on its way: our server takes a few seconds.
    @Published private(set) var sending = false
    /// Once after signing in. Whoever said no is asked again only when they come from the keyboard for it.
    func askConsent() { if email != nil, shared.agreed == 0, Channel.store { asksConsent = true } }
    private func look() async { email = await backend.email; pending = await backend.waiting; viaGoogle = await backend.google; readRecording() }
    func enter(_ how: Entry, _ address: String, _ password: String) {
        let a = address.trimmingCharacters(in: .whitespaces)
        guard a.range(of: "^[^@\\s]+@[^@\\s]+[.][^@\\s]+$", options: .regularExpression) != nil else { problem = BackendError("bad_email").message; return }
        if how == .create && password.count < 8 { problem = BackendError("weak_password").message; return }
        if how == .reset { if sending { return }; sending = true }
        run { [self] in
            do {
                switch how {
                case .signIn: try await backend.signIn(a, password)
                case .create: again = .now + 30; try await backend.create(a, password)
                case .reset:
                    defer { sending = false }
                    problem = "Түр хүлээнэ үү…"; try await backend.resetPassword(a); problem = "Бүртгэлтэй бол нууц үг солих холбоос имэйлд очно"
                }
            } catch { await look(); throw error }
            await look(); refreshUsage()
        }
    }
    /// A letter has just gone: a second one makes no sense before this.
    @Published var again = Date.distantPast
    func sendLink() { run { [self] in try await backend.sendLink(); again = .now + 30; problem = "Дахин илгээлээ" } }
    func came() async -> String? { await backend.came() }
    func cameRead() { Task { await backend.cameRead() } }
    /// `quietly`: the app came back to the front, perhaps from the email.
    func confirm(quietly: Bool = false) {
        guard pending != nil else { return }
        run { [self] in
            do { try await backend.confirm() } catch { if !quietly { throw error } }
            await look()
        }
    }
    /// `clean`: nothing of what is this person's own stays on the phone.
    func signOut(clean: Bool = false) { forget(); if clean { shared.clearOwn(); lists += 1 }; run { [self] in await backend.signOut(); await look() } }
    /// A newer version on our site.
    @Published private(set) var newer: String?
    func lookForNew() async {
        #if !STORE
        let mine = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0"
        newer = await Backend.newer(than: mine)
        #endif
    }
    /// Grows when another device changed the lists, so that the page shows them.
    @Published private(set) var lists = 0
    /// Takes over what the other devices changed, and gives them what changed here. False: it did not work.
    @discardableResult func share() async -> Bool {
        guard shared.sync, email != nil else { return false }
        let mine = Lists(shared.words, shared.snippets)
        guard let all = try? await backend.sync(mine, before: shared.common) else { return false }
        if mine != Lists(shared.words, shared.snippets) { return true } // changed here meanwhile: the next time takes it along
        shared.words = all.own; shared.snippets = all.short; shared.common = Lists(all.own, all.short)
        lists += 1
        return true
    }
    func sync(_ on: Bool) async -> Bool {
        shared.sync = on
        let done: Bool
        if on { done = await share() } else { done = (try? await backend.forgetLists()) != nil }
        if !on || !done { shared.sync = false; shared.common = nil }
        return done
    }
    private func dictation() -> Speech {
        let phone = shared.room ? near : nil, mode: Voices.Mode = phoneNow ? .phone : shared.hear
        let names = shared.words.names, tidy = shared.tone == 1, backend = backend
        let show: @Sendable (String) -> Void = { _ in }
        return Speech(line: { backend.line(words: names, tidy: tidy, show: $0) }, show: show, phone: phone, mode: mode, toServer())
    }
    /// What the app hears by itself, and where that lies. The keyboard has no room for it.
    let voices = Voices(dir: URL.applicationSupportDirectory.appendingPathComponent("voices"), list: Bundle.main.url(forResource: "voices", withExtension: "tsv").flatMap { try? String(contentsOf: $0, encoding: .utf8) } ?? "")
    let getting = Getting()
    /// Until when the server is taken to be out of reach.
    var trouble = Date.distantPast
    /// One piece of sound to the server, with the user's own words as a hint.
    func toServer() -> Speech.Ask {
        let names = shared.words.names, tidy = shared.tone == 1, backend = backend
        return { let t = try await backend.transcribe(Wav.pack($0), words: names, tidy: tidy); return t.final ?? t.raw }
    }

    // MARK: Google, and leaving for good

    /// The server says so once Google is switched on; until then there is no button.
    @Published private(set) var google = UserDefaults.standard.bool(forKey: "google")
    private static let page = "https://zev-voice.xyz/auth/google"
    private let browser = Browser()
    /// Not in the App Store: next to Google it asks for a sign-in like Apple's too, and that needs our Apple account first.
    func lookForGoogle() async { if Channel.store { google = false } else if !google, await backend.hasGoogle() { google = true; UserDefaults.standard.set(true, forKey: "google") } }
    func enterGoogle() {
        run { [self] in
            let ask = try await backend.askGoogle(Self.page)
            guard let back = await browser.open(ask.address) else { return } // closed by the user
            guard let query = URLComponents(url: back, resolvingAgainstBaseURL: false)?.percentEncodedQuery else { throw BackendError("google") }
            try await backend.enterGoogle(Self.page, query: query, session: ask.session)
            await look(); refreshUsage()
        }
    }
    /// Whether the account can be deleted without a password. Known after `look`.
    @Published private(set) var viaGoogle = false
    func deleteAccount(_ password: String) {
        run { [self] in
            try await backend.delete(password)
            forget(); shared.clearOwn(); lists += 1; await look(); problem = "Бүртгэл устлаа"
        }
    }
    private func forget() { stopLending(); shared.sync = false; shared.common = nil; usage = nil; shared.usage = nil; keepFace(nil) }

    // MARK: the user's picture, on this phone only

    @Published private(set) var face = UIImage(contentsOfFile: Model.faceFile.path)
    private static var faceFile: URL { URL.documentsDirectory.appendingPathComponent("face.jpg") }
    /// Cut to a square, small, and without what the camera wrote into it.
    func keepFace(_ from: UIImage?) {
        guard let from else { face = nil; try? FileManager.default.removeItem(at: Self.faceFile); return }
        let side: CGFloat = 384, f = UIGraphicsImageRendererFormat(); f.scale = 1; f.opaque = true
        let out = UIGraphicsImageRenderer(size: CGSize(width: side, height: side), format: f).image { _ in
            let k = side / min(from.size.width, from.size.height), w = from.size.width * k, h = from.size.height * k
            from.draw(in: CGRect(x: (side - w) / 2, y: (side - h) / 2, width: w, height: h))
        }
        if let d = out.jpegData(compressionQuality: 0.88), (try? d.write(to: Self.faceFile, options: [.atomic, .completeFileProtection])) != nil { face = out }
    }

    // MARK: speaking from the keyboard

    /// How long the microphone waits for the next dictation.
    static let patience: TimeInterval = 5 * 60

    /// Only a question that our own keyboard wrote a moment ago opens the microphone. A bare link does not.
    /// In the App Store the keyboard only listens by itself, and the app never works in the background.
    func askedByKeyboard() {
        guard !Channel.store, !lending, phase == .idle, let ask = shared.voice.next(), ask.act == .start else { return }
        lend(to: ask.id)
    }
    private func lend(to id: String) {
        run { [self] in
            guard configured || phoneNow else { throw BackendError("not_configured") }
            await look()
            if phoneNow { guard near != nil else { throw BackendError("voice_none") }; guard shared.room else { throw BackendError("quota_exceeded") } } else {
                guard email != nil else { throw BackendError("unauthorized") }
                guard shared.maySend else { asksConsent = true; return }
            }
            guard await AVAudioApplication.requestRecordPermission() else { problem = "Тохиргооноос микрофоныг зөвшөөрнө үү"; return }
            guard !lending else { return } // tapped twice
            try recorder.open(forKeyboard: true); lending = true; lent = Date(); outcome = .init(.ready); listen(to: id)
            let center = NotificationCenter.default
            for name in [AVAudioSession.interruptionNotification, AVAudioSession.mediaServicesWereResetNotification, .AVAudioEngineConfigurationChange] {
                // A phone call or new headphones: let go. The next tap on the keyboard opens the app again.
                tail.append(center.addObserver(forName: name, object: nil, queue: .main) { [weak self] _ in MainActor.assumeIsolated { self?.interrupted() } })
            }
            Task { await lend() }
        }
    }
    private func interrupted() { if lending && !recorder.open { stopLending() } }
    private func listen(to id: String) {
        let speech = dictation(); hearsHere = speech.here
        take = id; recorder.begin(speech); problem = ""; seconds = 0; levels = [Float](repeating: 0, count: 20); lent = Date(); phase = .recording
    }
    /// Runs in the background for as long as the microphone is open.
    private func lend() async {
        var last = Date.distantPast
        while lending {
            if let ask = shared.voice.next() {
                switch ask.act {
                case .start where phase == .idle && phoneNow && !shared.room: outcome = .init(.failed, take: ask.id, problem: BackendError("quota_exceeded").message); last = .distantPast
                case .start: if phase == .idle, phoneNow ? near != nil : shared.maySend { listen(to: ask.id) }
                case .finish: answer()
                case .cancel: if phase == .recording { recorder.take()?.cancel(); take = nil; phase = .idle; last = .distantPast }
                case .taken: shared.clearDraft(); ready = false; text = ""
                }
            }
            if phase == .recording, let take {
                levels = [recorder.level] + levels.dropLast(); seconds = Int(Date().timeIntervalSince(lent))
                shared.voice.say(.init(.listening, take: take, seconds: seconds, levels: Array(levels.prefix(16)), near: hearsHere))
                if seconds >= Speech.most { answer() }
            } else if phase == .idle, Date().timeIntervalSince(last) > 1 {
                last = Date(); shared.voice.say(outcome)
                if Date().timeIntervalSince(lent) > Self.patience { stopLending() }
            }
            try? await Task.sleep(for: .milliseconds(phase == .recording ? 90 : 150))
        }
    }
    private var outcome = VoiceLink.State(.ready), hearsHere = false
    private func answer() {
        guard phase == .recording, let id = take else { return }
        let speech = recorder.take(); phase = .working; lent = Date(); Sfx.shared.play("voice_stop")
        let here = hearsHere; shared.voice.say(.init(.writing, take: id, near: here))
        Task {
            // The server may need longer than the keyboard believes in a silent app.
            let pulse = Task { while !Task.isCancelled { shared.voice.say(.init(.writing, take: id, near: here)); try? await Task.sleep(for: .seconds(1)) } }
            do {
                guard let speech, speech.end() else { throw BackendError("empty_result") }
                text = try await speech.answer().text; ready = true; if speech.fell { trouble = Date() + 120 }; shared.heard(speech.cost); await heard(); if !speech.here { Task { await tell(); usage = shared.usage } }
                outcome = .init(.done, take: id, draft: shared.offer(text.trimmingCharacters(in: .whitespacesAndNewlines)))
                Task { try? await Task.sleep(for: .seconds(601)); shared.tidy() } // nobody came for it
            } catch {
                let e = (error as? BackendError) ?? BackendError("engine_error"); problem = e.message
                outcome = .init(.failed, take: id, problem: e.message); if e.code == "unauthorized" { email = nil }
            }
            pulse.cancel(); take = nil; lent = Date(); phase = .idle; shared.voice.say(outcome)
        }
    }
    func stopLending() {
        guard lending else { return }
        lending = false; take = nil; outcome = .init(.ready); if phase == .recording { phase = .idle }
        recorder.stop()?.cancel(); rest(); shared.voice.leave(); tail.forEach(NotificationCenter.default.removeObserver); tail = []
    }
}
#endif
