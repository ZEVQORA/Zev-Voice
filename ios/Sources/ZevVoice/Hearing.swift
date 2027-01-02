#if canImport(UIKit)
import SwiftUI
import UIKit
import ZevCore
#if canImport(ZevNear) && !STORE
import ZevNear
#endif

/// Speech without the internet: how it is heard, in which language, and what is on this phone. The same page as on Android and
/// the computer. The words are heard in the app, which holds the microphone for the keyboard (VoiceLink).
enum Hearing {
    static let name = "Яриа таних горим"
    static let ask = "Чамайг илүү зөв ойлгоё"
    static let why = "Zev хоёр загвараар зэрэг сонсож, хэлснийг чинь илүү зөв бичнэ. Интернэтгүй ч ажиллана."
    static let modes: [(name: String, about: String)] = [
        ("Автомат", "Хэл татвал илүү зөв танина, интернэтгүй ч ажиллана."), ("Зөвхөн офлайн", "Таны яриа төхөөрөмжөөс гарахгүй."), ("Үүлэн үйлчилгээ", "Интернэт ашиглан яриаг танина.")]
    #if canImport(ZevNear) && !STORE
    static let can = Voices.on
    #else
    static let can = false
    #endif
}

/// The one download at a time. It goes on when the page is left, and from where it was after a break.
@MainActor final class Getting: ObservableObject {
    @Published var pack: String?
    @Published var done = 0
    @Published var all = 0
    @Published var failed: (pack: String, why: String)?
    private var work: Task<Void, Never>?
    var line: String { "Татаж байна… \(all > 0 ? 100 * done / all : 0)%" }
    func start(_ p: String, _ v: Voices, put: @escaping Voices.Put, then: @escaping () -> Void) {
        guard pack == nil else { return }
        pack = p; failed = nil; done = 0; all = v.size(p)
        // A little longer when the user looks at something else. What came until then stays.
        let hold = UIApplication.shared.beginBackgroundTask { [weak self] in Task { @MainActor in self?.stop() } }
        work = Task { [weak self] in
            var wrong: String?
            do { try await v.fetch(p, put: put) { n, _ in Task { @MainActor [weak self] in if let self, pack == p, n > done { done = n } } } }
            catch is CancellationError {} catch { wrong = (error as? BackendError)?.code ?? "no_network" }
            if let wrong { self?.failed = (p, Voices.why(wrong)) }
            self?.pack = nil; self?.work = nil; then(); UIApplication.shared.endBackgroundTask(hold)
        }
    }
    func stop() { work?.cancel() }
}

extension Model {
    /// Nothing that is said leaves the phone: no account and no yes is needed.
    var alone: Bool { Hearing.can && shared.hear == .phone }
    var mayRead: Bool { alone || shared.maySend }
    /// Mongolian is not here, and the person neither said no nor took it off.
    var wantsHear: Bool { Hearing.can && !shared.hearAsked && shared.hear != .cloud && !voices.ready("mn") }
    /// Mongolian is there from the start: on Wi-Fi it comes without a question, from where it was after a break.
    func settleHear() {
        guard wantsHear, getting.pack == nil else { return }
        _ = Net.shared // looks at the connection from now on
        Task { try? await Task.sleep(for: .seconds(1)); if wantsHear, getting.pack == nil, Net.shared.free { getVoice("mn") } }
    }
    /// Who took Mongolian off does not get it again by itself.
    func left(_ pack: String) { if pack == "mn" { shared.hearAsked = true } }
    /// The phone listens, and the server is not asked.
    var phoneNow: Bool {
        guard Hearing.can else { return false }
        return Voices.phone(shared.hear, ready: !voices.langs.isEmpty, server: configured && email != nil && shared.maySend, online: Net.shared.online, trouble: Date() < trouble)
    }
    #if canImport(ZevNear) && !STORE
    private static var native: Native?
    private var recogniser: Native { if let n = Self.native { return n }; let n = Native(voices.dir); Self.native = n; return n }
    /// Nil when no language is here.
    var near: (@Sendable () -> Near)? {
        guard !voices.langs.isEmpty else { return nil }
        let n = recogniser, lang = voices.langs.contains(shared.hearLang) ? shared.hearLang : "", words = shared.words.names
        return { n.take(lang, words) }
    }
    func getVoice(_ pack: String) { getting.start(pack, voices, put: Native.put) { [weak self] in self?.lookAtVoices() } }
    func dropVoice(_ pack: String) { recogniser.remove(pack); voices.remove(pack); lookAtVoices() }
    func rest() { Self.native?.rest() }
    #else
    var near: (@Sendable () -> Near)? { nil }
    func getVoice(_ pack: String) {}
    func dropVoice(_ pack: String) {}
    func rest() {}
    #endif
    private func lookAtVoices() { shared.hears = !voices.langs.isEmpty; objectWillChange.send() }
    private func spend(_ sound: [Int16]) { shared.heard(Minutes.of(sound)); usage = shared.usage }
    /// One piece of a recording: on this phone, by the server, or here after the server did not do it.
    func hearing() -> Speech.Ask {
        let server = toServer(), near = near, only = alone, spare = shared.hear == .auto
        /// `ours`: nobody has counted it. When the server may have, it is not counted twice.
        let here: @Sendable ([Int16], Bool) async throws -> String = { [weak self] s, ours in
            guard let n = near?() else { throw BackendError("voice_none") }; guard await self?.shared.room == true else { throw BackendError("quota_exceeded") }
            n.hear(s); let text = try await withTaskCancellationHandler { try await n.answer() } onCancel: { n.cancel() }
            if ours { await self?.spend(s) }; return text
        }
        return { sound in
            if only { return try await here(sound, true) }
            do { return try await server(sound) } catch {
                let code = (error as? BackendError)?.code ?? ""
                guard spare, near != nil, code != "quota_exceeded", !Task.isCancelled, !Speech.nobody(code) else { throw error }
                do { return try await here(sound, code == "no_network") } catch let e as BackendError where Speech.nobody(e.code) { throw e } catch _ { throw error }
            }
        }
    }
}

/// On the first page: how far Mongolian is. Where every megabyte is paid for, it waits for Wi-Fi or comes after a tap.
struct HearCard: View {
    @EnvironmentObject private var m: Model
    @ObservedObject var getting: Getting
    @State private var came = false
    /// By then it is known whether it comes by itself, so nothing is offered that starts a moment later.
    @State private var waited = false
    var body: some View {
        let coming = getting.pack == "mn"
        Color.clear.frame(height: 0).task { try? await Task.sleep(for: .seconds(2)); waited = true }
        if coming || came || waited && m.wantsHear {
            Card {
                title(Hearing.ask, 20); words(Hearing.why)
                if coming { words(getting.line, 14).monospacedDigit() }
                else if m.voices.ready("mn") { words("Монгол хэл бэлэн боллоо.", 14) }
                else {
                    words(getting.failed.flatMap { $0.pack == "mn" ? $0.why : nil } ?? "Wi-Fi дээр монгол хэл өөрөө татагдана.", 14)
                    Button("Одоо татах, \(Voices.megabytes(m.voices.size("mn")))") { m.getVoice("mn") }.buttonStyle(Press())
                    Button("Үгүй") { m.left("mn"); came = false; m.objectWillChange.send() }.font(.zev(16, "Medium")).foregroundStyle(Brand.link).frame(maxWidth: .infinity, minHeight: 44)
                }
            }.onChange(of: getting.pack) { was, _ in if was == "mn" { came = m.voices.ready("mn") } }
        }
    }
}

struct HearingPage: View {
    @EnvironmentObject private var m: Model
    @ObservedObject var getting: Getting
    @State private var mode = Voices.Mode.auto
    @State private var lang = ""
    @State private var paid: String?
    @State private var drops: String?
    var body: some View {
        let v = m.voices, langs = v.langs
        Page(Hearing.name) {
            Section {
                ForEach(Voices.Mode.allCases, id: \.rawValue) { to in
                    choice(Hearing.modes[to.rawValue].name, Hearing.modes[to.rawValue].about, on: mode == to) { mode = to; m.shared.hear = to; m.objectWillChange.send() }
                }
            } footer: { if mode == .phone, langs.isEmpty { note("Офлайн ярихын тулд доороос хэлээ татна уу.") } }
            if langs.count > 1 {
                Section {
                    ForEach([""] + langs, id: \.self) { code in choice(code.isEmpty ? "Автоматаар таних" : Voices.name(code), nil, on: lang == code) { lang = code; m.shared.hearLang = code } }
                } header: { head("Хэл") }
            }
            Section { ForEach(v.packs, id: \.self) { pack($0, v) } } header: { head("Төхөөрөмж дээрх хэлнүүд") } footer: {
                note("Офлайн яриа ч ярих хугацаанаас хасагдана. Монгол яриан дунд англи үг олон бол онлайн нь илүү зөв бичнэ. Офлайн ярихад апп нээлттэй байх ёстой.")
            }
        }.navigationBarTitleDisplayMode(.inline).onAppear { mode = m.shared.hear; lang = langs.contains(m.shared.hearLang) ? m.shared.hearLang : "" }
        .alert("Мобайл датагаар татах уу?", isPresented: .init(get: { paid != nil }, set: { if !$0 { paid = nil } }), presenting: paid) { p in
            Button("Татах") { m.getVoice(p) }; Button("Болих", role: .cancel) {}
        } message: { Text(Voices.megabytes(v.size($0)) + " татна.") }
        .alert("Энэ хэлийг устгах уу?", isPresented: .init(get: { drops != nil }, set: { if !$0 { drops = nil } }), presenting: drops) { p in
            Button("Устгах", role: .destructive) { m.left(p); m.dropVoice(p) }; Button("Болих", role: .cancel) {}
        } message: { _ in Text("Дараа дахин татаж болно.") }
    }
    private func choice(_ name: String, _ about: String?, on: Bool, _ go: @escaping () -> Void) -> some View {
        Button(action: go) {
            HStack {
                VStack(alignment: .leading, spacing: 1) { Text(name).foregroundStyle(Brand.ink); if let about { Text(about).font(.zev(13)).foregroundStyle(Brand.soft) } }
                Spacer(minLength: 6)
                if on { Image(systemName: "checkmark").font(.system(size: 15, weight: .semibold)).foregroundStyle(Brand.link) }
            }.padding(.vertical, 4).contentShape(Rectangle())
        }.buttonStyle(.plain).accessibilityAddTraits(on ? .isSelected : [])
    }
    private func pack(_ p: String, _ v: Voices) -> some View {
        let ready = v.ready(p), coming = getting.pack == p, wrong = getting.failed.flatMap { $0.pack == p ? $0.why : nil }
        return HStack {
            VStack(alignment: .leading, spacing: 1) {
                Text(v.title(p)).foregroundStyle(Brand.ink)
                Text(coming ? getting.line : ready ? "Бэлэн" : wrong ?? Voices.megabytes(v.size(p))).font(.zev(13)).monospacedDigit().foregroundStyle(Brand.soft)
            }
            Spacer(minLength: 6)
            Button(coming ? "Болих" : ready ? "Устгах" : wrong == nil ? "Татах" : "Дахин оролдох") {
                if coming { m.left(p); getting.stop() } else if ready { drops = p } else if Net.shared.online, Net.shared.paid { paid = p } else { m.getVoice(p) }
            }.buttonStyle(.borderless).foregroundStyle(Brand.link).disabled(!coming && getting.pack != nil)
        }.padding(.vertical, 4)
    }
}
#endif
