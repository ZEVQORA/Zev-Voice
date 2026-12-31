#if canImport(UIKit)
import SwiftUI
import UIKit
import UniformTypeIdentifiers
import ZevCore

/// A voice message or a recording from a file becomes text. The sound is made small on the phone; the file, the sound and the
/// text are in memory only and gone when the page is left.
@MainActor final class Recording: ObservableObject {
    enum Step { case empty, working, done, failed }
    @Published private(set) var step = Step.empty
    /// Up to the first piece that is missing.
    @Published private(set) var text = ""
    @Published private(set) var problem = ""
    @Published private(set) var at = 0.0
    /// The whole length in seconds. 0 while the file is still being read.
    @Published private(set) var whole = 0.0
    /// Only pieces are missing: another try sends just those.
    @Published private(set) var again = false
    /// The same in a few lines, once asked for, and which of the two is on the page.
    @Published private(set) var brief = false
    @Published private(set) var making = false
    private var gist = ""
    var shown: String { brief ? gist : text }
    /// Enough to be worth it: about a minute of speech.
    var isLong: Bool { step == .done && (400...16_000).contains(text.unicodeScalars.count) }
    func shorten(_ ask: @escaping (String) async throws -> String?) {
        guard !making else { return }; problem = ""
        if brief || !gist.isEmpty { brief.toggle(); return }
        let all = text; making = true
        Task { [weak self] in
            var out: String?, failed: BackendError?
            do { out = try await ask(all) } catch { failed = error as? BackendError }
            guard let self, step == .done, text == all else { return }
            making = false
            if let out { gist = out; brief = true } else { problem = failed?.message ?? "Товчилж чадсангүй. Дахин оролдоорой" }
        }
    }
    private var speech: FileSpeech?, work: Task<Void, Never>?, write: (String) -> String = { $0 }, ended: (BackendError?) async -> Void = { _ in }

    /// `write`: the text the user's own way. `ended`: after every try, with what went wrong.
    func start(_ file: URL, _ ask: @escaping Speech.Ask, write: @escaping (String) -> String, ended: @escaping (BackendError?) async -> Void) {
        stop(); self.write = write; self.ended = ended
        let speech = FileSpeech(show: { [weak self] in Task { @MainActor [weak self] in self?.look() } }, ask)
        self.speech = speech
        run {
            defer { Recording.forget(file) }
            let open = file.startAccessingSecurityScopedResource(); defer { if open { file.stopAccessingSecurityScopedResource() } }
            try await SoundFile.read(file, into: speech)
        }
    }
    func retry() { if again { run {} } }
    private func run(_ first: @escaping () async throws -> Void) {
        guard let speech else { return }
        step = .working; problem = ""; again = false; UIApplication.shared.isIdleTimerDisabled = true // a phone that falls asleep would cut the connection
        work = Task { [weak self] in
            var failed: BackendError?, cut = false
            do {
                try await first()
                try Task.checkCancellation(); self?.whole = speech.seconds
                cut = try await speech.answer().cut
            } catch { failed = error as? BackendError ?? BackendError("engine_error") }
            guard let self, !Task.isCancelled else { return }
            look(); UIApplication.shared.isIdleTimerDisabled = false
            again = failed.map { !$0.code.hasPrefix("file_") && $0.code != "quota_exceeded" } ?? false
            problem = failed?.message ?? (cut ? BackendError("quota_exceeded").message : ""); step = failed == nil ? .done : .failed
            if !again { self.speech = nil } // the sound is not needed any more
            await ended(failed)
        }
    }
    private func look() { guard let now = speech?.now else { return }; text = write(now.text); at = now.seconds }
    /// Nothing stays.
    func stop() {
        if step == .working { UIApplication.shared.isIdleTimerDisabled = false }
        work?.cancel(); work = nil; speech = nil; step = .empty; text = ""; gist = ""; brief = false; making = false; problem = ""; at = 0; whole = 0; again = false
    }
    /// The copy iOS made for us when another app shared the file. The user's own file is never touched.
    nonisolated static func forget(_ file: URL) {
        if FileSpeech.isCopy(file, home: URL(fileURLWithPath: NSHomeDirectory())) { try? FileManager.default.removeItem(at: file) }
    }
    #if DEBUG
    /// For the pictures ios.yml takes, `-openRecording 1` to `4`: nothing chosen, working, done, failed.
    static let sample = UserDefaults.standard.integer(forKey: "openRecording")
    init() {
        guard Self.sample > 1 else { return }
        step = [.working, .done, .failed][min(Self.sample, 4) - 2]; whole = 185; at = step == .done ? 185 : 40; again = step == .failed
        text = "Сайн байна уу? Маргааш 10 цагт уулзахаар болсон. Та ирэхдээ гэрээгээ аваад ирээрэй."
        if step == .done { text = Array(repeating: text, count: 6).joined(separator: " ") } // long enough for «Гол санааг нь харах»
        if again { problem = BackendError("no_network").message }
    }
    #else
    static let sample = 0
    #endif
}

extension Model {
    /// From another app, or chosen here. Nothing is read before the user said yes and is signed in.
    func bring(_ url: URL) {
        leaveRecording(); fromKeyboard = true; file = url; brought += 1; showsRecording = true
        if mayRead { readRecording() } else { asksConsent = true }
    }
    func readRecording() {
        guard let file, email != nil || alone, mayRead else { return }
        self.file = nil
        let own = shared.words, plain = shared.tone == 2
        recording.start(file, hearing(), write: { own.apply(plain && $0.hasSuffix(".") && !$0.hasSuffix("..") ? String($0.dropLast()) : $0) }) { [weak self] failed in
            if failed?.code == "unauthorized" { self?.email = nil }
            await self?.heard()
        }
    }
    func shorten() { recording.shorten { [backend] in try await backend.rewrite($0, "gist").final } }
    func leaveRecording() { recording.stop(); if let file { Recording.forget(file) }; file = nil }
}

struct RecordingPage: View {
    static let name = "Бичлэгийг бичвэр болгох"
    @EnvironmentObject private var m: Model
    @ObservedObject var recording: Recording
    @State private var picks = false
    @State private var login = false
    @State private var copied = false
    /// Voice messages in Ogg too, by whatever name this iOS knows them.
    private static let kinds: [UTType] = [.audio, .movie] + ["ogg", "oga", "opus"].compactMap { UTType(filenameExtension: $0) }
    var body: some View {
        VStack(spacing: 12) {
            ScrollView { Card { content } }.scrollBounceBehavior(.basedOnSize)
            buttons
        }.padding(18).background(Backdrop()).navigationTitle(Self.name).navigationBarTitleDisplayMode(.inline)
            .fileImporter(isPresented: $picks, allowedContentTypes: Self.kinds) { if case .success(let url) = $0 { m.bring(url) } }
            .sheet(isPresented: $login) { SignInPage() }
            .onChange(of: m.email) { _, now in if now != nil { login = false } }
            .onChange(of: m.asksConsent) { _, asks in if !asks { if m.mayRead { m.readRecording() } else if m.file != nil { m.leaveRecording() } } }
    }
    @ViewBuilder private var content: some View {
        if recording.step == .empty { words("Дуут мессеж эсвэл бичлэгээ сонгоно уу. 10 минут хүртэл.") }
        if recording.step == .working {
            Text(recording.whole > 0 ? "Сонсож байна… \(clock(recording.at)) / \(clock(recording.whole))" : "Сонсож байна…").font(.zev(17, "Medium")).monospacedDigit().foregroundStyle(Brand.ink)
            ProgressView(value: min(recording.at, recording.whole), total: max(recording.whole, 1)).tint(Brand.blue).accessibilityHidden(true)
        }
        if !recording.text.isEmpty { Text(recording.shown).font(.zev(17)).foregroundStyle(Brand.ink).textSelection(.enabled).fixedSize(horizontal: false, vertical: true) }
        if !recording.problem.isEmpty { words(recording.problem) }
    }
    @ViewBuilder private var buttons: some View {
        let out = m.email == nil && !m.alone && Recording.sample == 0
        switch recording.step {
        case .empty:
            if out { words("Дуугаар бичихэд бүртгэл хэрэгтэй", 14); enter } else { choose("Файл сонгох", main: true) }
        case .working: Button("Болих") { m.leaveRecording() }.buttonStyle(Press(main: false))
        case .done:
            copy(main: true)
            if recording.isLong, !m.alone { Button(recording.making ? "Товчилж байна…" : recording.brief ? "Бүтнээр нь харах" : "Гол санааг нь харах") { m.shorten() }.buttonStyle(Press(main: false)).disabled(recording.making) }
            choose("Өөр файл", main: false)
        case .failed:
            if out { enter } else if recording.again { Button("Дахин оролдох") { recording.retry() }.buttonStyle(Press()) }
            if !recording.text.isEmpty { copy(main: false) }
            if out || recording.again { choose("Өөр файл", main: false) } else { choose("Файл сонгох", main: true) }
        }
    }
    private var enter: some View { Button("Нэвтрэх") { login = true }.buttonStyle(Press()) }
    private func choose(_ name: String, main: Bool) -> some View {
        Button(name) { if m.mayRead { picks = true } else { m.asksConsent = true } }.buttonStyle(Press(main: main))
    }
    private func copy(main: Bool) -> some View {
        Button(copied ? "Хуулсан" : "Хуулах") {
            UIPasteboard.general.string = recording.shown; copied = true
            Task { try? await Task.sleep(for: .seconds(2)); copied = false }
        }.buttonStyle(Press(main: main))
    }
    private func clock(_ seconds: Double) -> String { let s = Int(seconds); return String(format: "%d:%02d", s / 60, s % 60) }
}
#endif
