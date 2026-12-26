#if canImport(UIKit)
import AVFoundation
import AudioToolbox
import SwiftUI
import UIKit
import ZevCore

/// Only the standalone voice screen uses these choices. Leave commands and keyboard replies alone.
func appWriting(_ text: String, tone: Int, latin: Bool) -> String {
    var value = latin ? Translit.toLatin(text, nil) : text
    if tone == 2 && value.hasSuffix(".") && !value.hasSuffix("..") { value.removeLast() }
    return value
}

@main struct ZevVoiceApp: App {
    @StateObject private var model = Model()
    var body: some Scene {
        WindowGroup { Root().environmentObject(model).tint(Brand.link).onOpenURL { _ in model.fromKeyboard = true; model.askedByKeyboard() } }
    }
}

/// Colours of the Zev Voice site. `navy` fills buttons with white text; `link` is for text on the background.
extension Brand {
    static func pair(_ light: UInt32, _ dark: UInt32) -> Color {
        func c(_ v: UInt32) -> UIColor { UIColor(red: CGFloat(v >> 16 & 255) / 255, green: CGFloat(v >> 8 & 255) / 255, blue: CGFloat(v & 255) / 255, alpha: 1) }
        return Color(uiColor: UIColor { $0.userInterfaceStyle == .dark ? c(dark) : c(light) })
    }
    static let navy = pair(0x022259, 0x0A6FD8), link = pair(0x0759C4, 0x76C8FC), ink = pair(0x022259, 0xF2F7FF), soft = pair(0x33507F, 0xA9C3E8)
    static let page = pair(0xD3E2F6, 0x031636), card = pair(0xFFFFFF, 0x0A2550), blue = pair(0x179BFC, 0x179BFC), field = pair(0xE8F1FE, 0x0F3266)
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
        try s.setActive(true)
        let input = engine.inputNode, from = input.outputFormat(forBus: 0)
        guard from.sampleRate > 0, let to = AVAudioFormat(commonFormat: .pcmFormatInt16, sampleRate: 16000, channels: 1, interleaved: true), let converter = AVAudioConverter(from: from, to: to) else { throw BackendError("microphone") }
        lock.withLock { loud = 0; speech = nil }
        input.installTap(onBus: 0, bufferSize: 1024, format: from) { [weak self] buffer, _ in
            guard let self, let out = AVAudioPCMBuffer(pcmFormat: to, frameCapacity: AVAudioFrameCount(Double(buffer.frameLength) * 16000 / from.sampleRate) + 32) else { return }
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
    /// Speech that did not get through. In memory, until it does or the user goes on. `before`: the text it may be about.
    @Published private(set) var lost: Speech?
    private var before = ""
    /// Newest first; real microphone input only.
    @Published var levels = [Float](repeating: 0, count: 20)
    /// The microphone is open for the keyboard. iOS shows its orange dot all this time.
    @Published var lending = false
    /// The keyboard's question that is being answered now.
    private var take: String?, lent = Date(), tail: [NSObjectProtocol] = []
    let shared = Shared(isExtension: false), configured: Bool
    private let backend: Backend, recorder = Recorder()
    private var clock: Task<Void, Never>?, opening = false
    init() {
        func info(_ k: String) -> String { Bundle.main.object(forInfoDictionaryKey: k) as? String ?? "" }
        let c = Backend.Config(api: info("ZevAPIBaseURL"), key: info("ZevFirebaseWebKey"))
        configured = c.ready; backend = Backend(c, KeychainVault(group: shared.name))
        usage = shared.usage
        Task { await look(); refreshUsage() }
    }
    /// The month's use is on the first screen all the time: what we know at once, then what the server says now.
    func refreshUsage() { guard email != nil else { return }; Task { if let u = await backend.month() { usage = u; shared.usage = u } } }
    private func heard() async { if let u = await backend.usage { usage = u; shared.usage = u } }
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
    private func look() async { email = await backend.email; pending = await backend.waiting }
    func enter(_ how: Entry, _ address: String, _ password: String) {
        let a = address.trimmingCharacters(in: .whitespaces)
        guard a.range(of: "^[^@\\s]+@[^@\\s]+[.][^@\\s]+$", options: .regularExpression) != nil else { problem = BackendError("bad_email").message; return }
        if how == .create && password.count < 8 { problem = BackendError("weak_password").message; return }
        run { [self] in
            do {
                switch how {
                case .signIn: try await backend.signIn(a, password)
                case .create: try await backend.create(a, password)
                case .reset: try await backend.resetPassword(a); problem = "Бүртгэлтэй бол нууц үг солих холбоос имэйлд очно"
                }
            } catch { await look(); throw error }
            await look(); refreshUsage()
        }
    }
    func sendLink() { run { [self] in try await backend.sendLink(); problem = "Дахин илгээлээ" } }
    /// `quietly`: the app came back to the front, perhaps from the email.
    func confirm(quietly: Bool = false) {
        guard pending != nil else { return }
        run { [self] in
            do { try await backend.confirm() } catch { if !quietly { throw error } }
            await look()
        }
    }
    func signOut() { shared.sync = false; shared.common = nil; run { [self] in await backend.signOut(); usage = nil; shared.usage = nil; await look() } }
    /// A newer version on our site.
    @Published private(set) var newer: String?
    func lookForNew() async {
        let mine = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0"
        newer = await Backend.newer(than: mine)
    }
    /// What Zev said back, here in the app. Nothing of it is stored.
    @Published var reply = ""
    private var talk: [Backend.Turn] = [], talked = Date.distantPast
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
    /// How a reply in the user's name is written. The keyboard knows more: it learns while they type.
    private var manner: Manner? { let s = Style(); s.start = shared.age; return s.manner() }

    /// Recording starts only from the button in this app, never from a link another app could open.
    func record() {
        guard phase == .idle, !opening else { return }
        stopLending() // one microphone, one owner
        lost?.cancel(); lost = nil
        opening = true
        run { [self] in
            defer { opening = false }
            guard await AVAudioApplication.requestRecordPermission() else { problem = "Тохиргооноос микрофоныг зөвшөөрнө үү"; return }
            if Sfx.shared.on { Sfx.shared.play("voice_start"); try await Task.sleep(for: .milliseconds(150)) } // the cue ends before the microphone opens
            guard opening else { return } // the app went to the background meanwhile
            let preferences = UserDefaults.standard
            try recorder.start(dictation(english: preferences.bool(forKey: "appEnglish"), tidy: preferences.integer(forKey: "appTone") == 1))
            before = text; text = ""; reply = ""; ready = false; seconds = 0; phase = .recording
            levels = [Float](repeating: 0, count: 20); let began = Date()
            clock = Task {
                while !Task.isCancelled {
                    try? await Task.sleep(for: .milliseconds(60)); if Task.isCancelled { return }
                    levels = [recorder.level] + levels.dropLast()
                    let s = Int(Date().timeIntervalSince(began)); if s != seconds { seconds = s }
                    if s >= Speech.most { finish(); return }
                }
            }
        }
    }
    func cancel() {
        if take != nil { return } // the keyboard is speaking through us; only it, or the user here, stops that
        opening = false; clock?.cancel(); if phase == .recording { (lending ? recorder.take() : recorder.stop())?.cancel(); phase = .idle; text = before }
    }
    private func dictation(english: Bool = false, tidy: Bool = false) -> Speech {
        let names = shared.words.names, backend = backend
        let show: @Sendable (String) -> Void = { [weak self] t in
            Task { @MainActor in if let self, self.phase == .recording, self.take == nil { self.text = t } }
        }
        return Speech(line: { backend.line(words: names, english: english, tidy: tidy, show: $0) }, show: show) { let t = try await backend.transcribe(Wav.pack($0), words: names, english: english, tidy: tidy); return t.final ?? t.raw }
    }
    func finish() {
        if take != nil { answer(); return }
        guard phase == .recording else { return }
        clock?.cancel(); let speech = lending ? recorder.take() : recorder.stop(); phase = .working; Sfx.shared.play("voice_stop")
        guard let speech, speech.end() else { text = before; run { throw BackendError("empty_result") }; return }
        write(speech)
    }
    /// The same speech once more, after the network or the server failed.
    func again() { guard phase == .idle, let speech = lost else { return }; lost = nil; phase = .working; write(speech) }
    private func write(_ speech: Speech) {
        run { [self] in
            do {
                let h = try await speech.answer()
                if !h.cut, let told = Speech.told(h.text), let order = Order.of(told), obey(order) {}
                else if !h.cut, let told = Speech.told(h.text) {
                    if Date().timeIntervalSince(talked) > 300 { talk = [] }
                    let made = try await backend.edit(before, told, manner: manner, talk: talk)
                    if made.answer { reply = made.text; text = before; talk = Array((talk + [Backend.Turn(told, made.text)]).suffix(4)); talked = Date(); await heard(); Sfx.shared.play("voice_ready"); return }
                    text = made.text
                } // "Зэв ээ, ...": about the text that was here
                else {
                    let short = shared.snippets
                    let raw = short.fill(shared.words.apply(short.mark(h.text)))
                    let preferences = UserDefaults.standard
                    let latin = preferences.bool(forKey: "appLatin") && !preferences.bool(forKey: "appEnglish")
                    text = appWriting(raw, tone: preferences.integer(forKey: "appTone"), latin: latin)
                    if h.cut { problem = "Хязгаар дууслаа. Энд хүртэл бичлээ" }
                }
                await heard(); offer(); Sfx.shared.play("voice_ready")
            } catch {
                text = before; if Speech.retryable((error as? BackendError)?.code ?? "engine_error") { lost = speech }
                throw error
            }
        }
    }
    /// What needs no server, here in the app. False: this one does.
    private func obey(_ order: Order) -> Bool {
        switch order {
        case .undo: text = before
        case .clear: text = ""
        case .latin: text = Translit.toLatin(before, nil)
        case .cyrillic: return false
        case .remember(let say, let write):
            var short = shared.snippets
            guard short.add(say, write) else { return false }
            shared.snippets = short; text = before; problem = "Санлаа: \(say)"; lists += 1
            Task { await share() }
        }
        return true
    }
    // MARK: speaking from the keyboard

    /// How long the microphone waits for the next dictation.
    static let patience: TimeInterval = 5 * 60

    /// Only a question that our own keyboard wrote a moment ago opens the microphone. A bare link does not.
    func askedByKeyboard() {
        guard !lending, phase == .idle, let ask = shared.voice.next(), ask.act == .start else { return }
        run { [self] in
            guard configured else { throw BackendError("not_configured") }
            await look(); guard email != nil else { throw BackendError("unauthorized") }
            guard await AVAudioApplication.requestRecordPermission() else { problem = "Тохиргооноос микрофоныг зөвшөөрнө үү"; return }
            try recorder.open(forKeyboard: true); lending = true; listen(to: ask.id)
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
        take = id; recorder.begin(dictation()); problem = ""; seconds = 0; levels = [Float](repeating: 0, count: 20); lent = Date(); phase = .recording
    }
    /// Runs in the background for as long as the microphone is open.
    private func lend() async {
        var last = Date.distantPast
        while lending {
            if let ask = shared.voice.next() {
                switch ask.act {
                case .start: if phase == .idle { listen(to: ask.id) }
                case .finish: answer()
                case .cancel: if phase == .recording { recorder.take()?.cancel(); take = nil; phase = .idle; last = .distantPast }
                case .taken: shared.clearDraft(); ready = false; text = ""
                }
            }
            if phase == .recording, let take {
                levels = [recorder.level] + levels.dropLast(); seconds = Int(Date().timeIntervalSince(lent))
                shared.voice.say(.init(.listening, take: take, seconds: seconds, levels: Array(levels.prefix(16))))
                if seconds >= Speech.most { answer() }
            } else if phase == .idle, Date().timeIntervalSince(last) > 1 {
                last = Date(); shared.voice.say(outcome)
                if Date().timeIntervalSince(lent) > Self.patience { stopLending() }
            }
            try? await Task.sleep(for: .milliseconds(phase == .recording ? 90 : 150))
        }
    }
    private var outcome = VoiceLink.State(.ready)
    private func answer() {
        guard phase == .recording, let id = take else { return }
        let speech = recorder.take(); phase = .working; lent = Date()
        shared.voice.say(.init(.writing, take: id))
        Task {
            // The server may need longer than the keyboard believes in a silent app.
            let pulse = Task { while !Task.isCancelled { shared.voice.say(.init(.writing, take: id)); try? await Task.sleep(for: .seconds(1)) } }
            do {
                guard let speech, speech.end() else { throw BackendError("empty_result") }
                text = try await speech.answer().text; ready = true; await heard()
                outcome = .init(.done, take: id, draft: shared.offer(text.trimmingCharacters(in: .whitespacesAndNewlines)))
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
        recorder.stop()?.cancel(); shared.voice.leave(); tail.forEach(NotificationCenter.default.removeObserver); tail = []
    }

    func rewrite(_ task: String) {
        phase = .working; let source = text
        run { [self] in
            guard let t = try await backend.rewrite(source, task).final else { problem = "Утга өөрчлөгдөж магадгүй тул хэвээр үлдээлээ"; return }
            if text == source { text = t; offer() }
        }
    }
    func offer() { if take != nil { return }; let t = text.trimmingCharacters(in: .whitespacesAndNewlines); if t.isEmpty { shared.clearDraft(); ready = false } else { shared.offer(t); ready = true } }
}
#endif
