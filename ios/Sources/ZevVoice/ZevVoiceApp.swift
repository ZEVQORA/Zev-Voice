#if canImport(UIKit)
import AVFoundation
import Security
import SwiftUI
import UIKit
import ZevCore

@main struct ZevVoiceApp: App {
    @StateObject private var model = Model()
    var body: some Scene {
        WindowGroup { Home().environmentObject(model).tint(Color(red: 0.31, green: 0.235, blue: 0.85)).onOpenURL { _ in model.fromKeyboard = true } }
    }
}

/// Keeps the session in the Keychain, on this phone only.
struct KeychainVault: Vault {
    private var query: [String: Any] { [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "zev-session"] }
    func load() -> Data? {
        var q = query, out: CFTypeRef?; q[kSecReturnData as String] = true
        return SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess ? out as? Data : nil
    }
    func save(_ d: Data?) {
        SecItemDelete(query as CFDictionary)
        guard let d else { return }
        var q = query; q[kSecValueData as String] = d; q[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
        SecItemAdd(q as CFDictionary, nil)
    }
}

/// Up to 30 seconds of 16 kHz mono speech, in memory only.
final class Recorder {
    private let engine = AVAudioEngine(), lock = NSLock()
    private var samples: [Int16] = []
    func start() throws {
        let s = AVAudioSession.sharedInstance()
        try s.setCategory(.record, mode: .measurement); try s.setActive(true)
        let input = engine.inputNode, from = input.outputFormat(forBus: 0)
        guard from.sampleRate > 0, let to = AVAudioFormat(commonFormat: .pcmFormatInt16, sampleRate: 16000, channels: 1, interleaved: true), let converter = AVAudioConverter(from: from, to: to) else { throw BackendError("microphone") }
        lock.withLock { samples = [] }
        input.installTap(onBus: 0, bufferSize: 4096, format: from) { [weak self] buffer, _ in
            guard let self, let out = AVAudioPCMBuffer(pcmFormat: to, frameCapacity: AVAudioFrameCount(Double(buffer.frameLength) * 16000 / from.sampleRate) + 32) else { return }
            var given = false
            converter.convert(to: out, error: nil) { _, status in
                if given { status.pointee = .noDataNow; return nil }
                given = true; status.pointee = .haveData; return buffer
            }
            guard let p = out.int16ChannelData?[0] else { return }
            let chunk = UnsafeBufferPointer(start: p, count: Int(out.frameLength))
            self.lock.withLock { if self.samples.count < 30 * 16000 { self.samples.append(contentsOf: chunk.prefix(30 * 16000 - self.samples.count)) } }
        }
        engine.prepare()
        do { try engine.start() } catch { stopEngine(); throw error }
    }
    private func stopEngine() { engine.inputNode.removeTap(onBus: 0); engine.stop(); try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation) }
    func stop() -> [Int16] { stopEngine(); return lock.withLock { defer { samples = [] }; return samples } }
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
    let shared = Shared(isExtension: false), configured: Bool
    private let backend: Backend, recorder = Recorder()
    private var clock: Task<Void, Never>?
    init() {
        func info(_ k: String) -> String { Bundle.main.object(forInfoDictionaryKey: k) as? String ?? "" }
        let c = Backend.Config(api: info("ZevAPIBaseURL"), supabase: info("ZevSupabaseURL"), key: info("ZevSupabasePublishableKey"))
        configured = c.ready; backend = Backend(c, KeychainVault())
        Task { email = await backend.email }
    }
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
    func submit(_ value: String) {
        let v = value.trimmingCharacters(in: .whitespaces)
        run { [self] in
            if let pending { try await backend.verify(pending, code: v); email = pending; self.pending = nil } else { try await backend.sendCode(v); pending = v }
        }
    }
    func signOut() { run { [self] in await backend.signOut(); email = nil } }

    /// Recording starts only from the button in this app, never from a link another app could open.
    func record() {
        run { [self] in
            guard await AVAudioApplication.requestRecordPermission() else { problem = "Тохиргооноос микрофоныг зөвшөөрнө үү"; return }
            try recorder.start(); text = ""; ready = false; seconds = 0; phase = .recording
            clock = Task { while !Task.isCancelled { try? await Task.sleep(for: .seconds(1)); if Task.isCancelled { return }; seconds += 1; if seconds >= 30 { finish(); return } } }
        }
    }
    func cancel() { clock?.cancel(); if phase == .recording { _ = recorder.stop(); phase = .idle } }
    func finish() {
        guard phase == .recording else { return }
        clock?.cancel(); let samples = recorder.stop(); phase = .working
        run { [self] in
            guard let speech = Wav.trim(samples) else { throw BackendError("empty_result") }
            let t = try await backend.transcribe(Wav.pack(speech)); text = t.final ?? t.raw; offer()
        }
    }
    func rewrite(_ task: String) {
        phase = .working; let source = text
        run { [self] in
            guard let t = try await backend.rewrite(source, task).final else { problem = "Утга өөрчлөгдөж магадгүй тул хэвээр үлдээлээ"; return }
            if text == source { text = t; offer() }
        }
    }
    func offer() { let t = text.trimmingCharacters(in: .whitespacesAndNewlines); if t.isEmpty { shared.clearDraft(); ready = false } else { shared.offer(t); ready = true } }
}

struct Home: View {
    @EnvironmentObject private var m: Model
    @Environment(\.scenePhase) private var scene
    @State private var entry = ""
    @State private var learn = false
    var body: some View {
        NavigationStack {
            Form {
                if m.email != nil { speak } else { account }
                if !m.problem.isEmpty { Text(m.problem).foregroundStyle(.red) }
                Section("Гараа тохируулах") {
                    Text("Тохиргоо → Гар → Гарууд → ZEV Voice-ийг асаана. «Full Access» шаардахгүй.")
                    Button("Тохиргоо нээх") { if let u = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(u) } }
                }
                Section {
                    Toggle("Хэв маягийг минь сур", isOn: $learn).onChange(of: learn) { _, on in m.shared.learn = on }
                    Button("Сурсныг арилгах", role: .destructive) { m.shared.wipes += 1 }
                } header: { Text("Миний бичдэг хэв маяг") } footer: {
                    Text("Энэ гараар бичсэн үгийн хэлбэр, тоо л утсанд үлдэнэ. Чатын бичвэр хадгалахгүй, бусдын мессежийг уншихгүй. Арилгах үйлдэл гар дараа нээгдэхэд хэрэгжинэ.")
                }
                if m.email != nil { Section { LabeledContent("Бүртгэл", value: m.email ?? ""); Button("Гарах", role: .destructive) { m.signOut() } } }
                Section { } footer: { Text("Дуу зөвхөн товч дарсан үед бичигдэж, ZEV серверээр дамжин Google Gemini-д бичвэр болгуулахаар очно. Апп, ZEV сервер дуу, бичвэр хадгалахгүй. Чат руу автоматаар илгээхгүй.\n\nҮгийн жагсаалт: FineWeb, FineWeb-2 (Hugging Face), ODC-BY 1.0.") }
            }
            .navigationTitle("ZEV Voice").onAppear { learn = m.shared.learn }
            .onChange(of: scene) { _, now in if now == .background { m.cancel() } }
        }
    }
    @ViewBuilder private var account: some View {
        Section {
            if m.configured {
                TextField(m.pending == nil ? "Имэйл хаяг" : "Имэйлээр ирсэн код", text: $entry).keyboardType(m.pending == nil ? .emailAddress : .numberPad)
                    .textContentType(m.pending == nil ? .emailAddress : .oneTimeCode).textInputAutocapitalization(.never).autocorrectionDisabled()
                Button(m.pending == nil ? "Код авах" : "Нэвтрэх") { m.submit(entry); entry = "" }.disabled(entry.count < 6)
                if m.pending != nil { Button("Өөр имэйл") { m.pending = nil; entry = "" } }
            } else { Text("Энэ хувилбарт сервер тохируулаагүй. Гар өөрөө бүрэн ажиллана.") }
        } header: { Text("Дуугаар бичихэд нэвтэрнэ") }
    }
    @ViewBuilder private var speak: some View {
        Section {
            switch m.phase {
            case .idle: Button { m.record() } label: { Label("Ярих", systemImage: "mic.fill").frame(maxWidth: .infinity, minHeight: 52) }.buttonStyle(.borderedProminent)
            case .recording:
                Button { m.finish() } label: { Label("Дуусгах · \(m.seconds) / 30", systemImage: "stop.fill").frame(maxWidth: .infinity, minHeight: 52) }.buttonStyle(.borderedProminent)
                Button("Цуцлах") { m.cancel() }
            case .working: HStack { ProgressView(); Text("Бичвэр болгож байна…") }
            }
            if !m.text.isEmpty && m.phase == .idle {
                TextField("", text: $m.text, axis: .vertical).lineLimit(2...8).onChange(of: m.text) { m.offer() }
                HStack { Button("Цэгцлэх") { m.rewrite("natural") }; Spacer(); Button("Англи руу") { m.rewrite("translate") } }.buttonStyle(.bordered)
            }
        } footer: {
            if m.ready { Text("Бэлэн. Чат руугаа буцаад гарын дээрх «Оруулах»-ыг дарна уу.") } else if m.fromKeyboard { Text("«Ярих» дээр дарж эхэлнэ.") }
        }
    }
}
#endif
