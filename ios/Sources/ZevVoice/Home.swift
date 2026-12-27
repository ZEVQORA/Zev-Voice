#if canImport(UIKit)
import AVFoundation
import PhotosUI
import SwiftUI
import UIKit
import ZevCore

// The app's screens. Same order and look as the Android app: one step per screen the first time, then four tabs.

extension Font {
    static func zev(_ size: CGFloat, _ weight: String = "Regular") -> Font { .custom("Onest-" + weight, size: size, relativeTo: .body) }
}
extension Animation {
    /// The site's springy curve.
    static let voice = Animation.timingCurve(0.2, 1.25, 0.35, 1, duration: 0.5)
    static let settle = Animation.timingCurve(0.16, 1, 0.3, 1, duration: 0.6)
}

private struct Art: View {
    let name: String
    var body: some View {
        if let path = Bundle.main.path(forResource: name, ofType: "webp"), let image = UIImage(contentsOfFile: path) { Image(uiImage: image).resizable() } else { Color.clear }
    }
}

/// Morning over the steppe by day, stars at night.
private struct Sky: View {
    @Environment(\.colorScheme) private var scheme
    var body: some View {
        GeometryReader { g in Art(name: scheme == .dark ? "sky_night" : "sky_day").scaledToFill().frame(width: g.size.width, height: g.size.height, alignment: .bottom).clipped() }
            .ignoresSafeArea().accessibilityHidden(true)
    }
}

/// Temuge floats as on the site. Tap for a smile.
struct Temuge: View {
    var pose = "wink"
    @Environment(\.accessibilityReduceMotion) private var still
    @State private var smiling = false
    var body: some View {
        TimelineView(.animation(minimumInterval: nil, paused: still)) { time in
            let t: Double = still ? 0 : time.date.timeIntervalSinceReferenceDate / 7 * 2 * Double.pi
            let side: Double = sin(t), up: Double = cos(t)
            Art(name: "temuge_" + (smiling ? "happy" : pose)).scaledToFit()
                .rotationEffect(.degrees(0.7 * side)).offset(x: CGFloat(2 * side), y: CGFloat(5 * up))
        }
        .scaleEffect(smiling ? 1.05 : 1).animation(still ? nil : .voice, value: smiling)
        .onTapGesture { smiling = true; Task { try? await Task.sleep(for: .seconds(1.6)); smiling = false } }
        .accessibilityHidden(true)
    }
}

private struct Press: ButtonStyle {
    var main = true
    @Environment(\.isEnabled) private var enabled
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.font(.zev(17, "Medium")).foregroundStyle(main ? Color.white : Brand.ink)
            .frame(maxWidth: .infinity, minHeight: main ? 56 : 50)
            .background(main ? Brand.navy : Brand.field, in: RoundedRectangle(cornerRadius: 19, style: .continuous))
            .opacity(enabled ? 1 : 0.5).scaleEffect(configuration.isPressed ? 0.955 : 1).animation(.voice, value: configuration.isPressed)
    }
}

private struct Card<Content: View>: View {
    @ViewBuilder let content: Content
    var body: some View {
        VStack(alignment: .leading, spacing: 12) { content }.padding(20).frame(maxWidth: .infinity, alignment: .leading)
            .background(Brand.card, in: RoundedRectangle(cornerRadius: 28, style: .continuous)).shadow(color: Color(red: 0.01, green: 0.13, blue: 0.35).opacity(0.14), radius: 16, y: 8)
    }
}
private func title(_ s: String, _ size: CGFloat) -> some View { Text(s).font(.zev(size, "Bold")).tracking(-0.035 * size).foregroundStyle(Brand.ink).accessibilityAddTraits(.isHeader) }
private func words(_ s: String, _ size: CGFloat = 16) -> some View { Text(s).font(.zev(size)).foregroundStyle(Brand.soft).fixedSize(horizontal: false, vertical: true) }

private struct TopBar: View {
    var step = 0
    var body: some View {
        HStack(spacing: 10) {
            ZevMark().fill(.white).padding(8).frame(width: 36, height: 36)
                .background(LinearGradient(colors: [Color(red: 0.357, green: 0.725, blue: 0.984), Color(red: 0.039, green: 0.518, blue: 0.941)], startPoint: .top, endPoint: .bottom), in: RoundedRectangle(cornerRadius: 10))
            title("Zev Voice", 20)
            Spacer()
            if step > 0 {
                HStack(spacing: 5) { ForEach(1..<5, id: \.self) { i in Capsule().fill(i <= step ? Brand.ink : Brand.soft.opacity(0.35)).frame(width: 4, height: i == step ? 26 : 10) } }
                    .animation(.voice, value: step).accessibilityElement(children: .ignore).accessibilityLabel("Алхам \(step), нийт 4")
            }
        }.frame(height: 44).padding(.horizontal, 6)
    }
}
private struct Slogan: View {
    let size: CGFloat
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            title("Чөлөөтэй ярь.", size)
            Text("Хялбар бич.").font(.zev(size, "Bold")).tracking(-0.035 * size).foregroundStyle(Brand.link)
        }.minimumScaleFactor(0.6).lineLimit(1)
    }
}

struct Root: View {
    @EnvironmentObject private var m: Model
    @Environment(\.scenePhase) private var scene
    @AppStorage("welcomed") private var welcomed = false
    @AppStorage("theme") private var theme = 0
    var body: some View {
        ZStack { Sky(); if welcomed || m.fromKeyboard { Main() } else { Welcome { withAnimation(.settle) { welcomed = true } } } }
            .onChange(of: scene) { _, now in if now == .background { m.cancel() } }
            .preferredColorScheme(theme == 1 ? .light : theme == 2 ? .dark : nil)
    }
}

/// First run. iOS does not tell an app whether its keyboard is on, so that step ends with a button.
private struct Welcome: View {
    @EnvironmentObject private var m: Model
    let done: () -> Void
    @State private var step = 0
    var body: some View {
        if step == 3 {
            AccountPage(skip: next).onChange(of: m.email) { _, now in if now != nil { next() } }
        } else {
        VStack(spacing: 12) {
            TopBar(step: step)
            if step == 0 {
                VStack(alignment: .leading, spacing: 10) { Slogan(size: 44); Text("Ярьж эсвэл бичээд, шалгаад, өөрөө оруулна. Монгол, англи хольж болно.").font(.zev(17)).foregroundStyle(Brand.ink) }
                    .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 6).padding(.top, 14)
            }
            Temuge(pose: ["wink", "think", "listen", "wink", "happy"][step]).frame(maxWidth: .infinity, maxHeight: .infinity)
            if step == 0 { Button("Эхлэх", action: next).buttonStyle(Press()) } else { Card { content }.id(step).transition(.move(edge: .bottom).combined(with: .opacity)) }
        }.padding(.horizontal, 16).padding(.bottom, 10)
        }
    }
    private func next() {
        var n = step + 1
        if n == 2, AVAudioApplication.shared.recordPermission == .granted { n = 3 }
        if n == 3, !m.configured || m.email != nil { n = 4 }
        if n > 4 { done() } else { withAnimation(.settle) { step = n } }
    }
    @ViewBuilder private var content: some View {
        switch step {
        case 1:
            title("Zev гараа асаая", 27); words("Нээгдэх тохиргооноос Keyboards → Zev Voice-ыг асаагаад буцаж ирээрэй. Чатаасаа гаралгүй ярих бол «Allow Full Access»-ыг бас асаана. Гар өөрөө интернэт ашиглахгүй.")
            Button("Тохиргоо нээх") { if let u = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(u) } }.buttonStyle(Press())
            Button("Асаасан, үргэлжлүүлэх", action: next).buttonStyle(Press(main: false))
        case 2:
            title("Микрофоноо асаая", 27); words("Энэ апп дээр «Ярих» дарсан үед л сонсоно. Дуу Zev серверээр дамжин Google Gemini-д бичвэр болгуулахаар очно. Zev дууг хадгалахгүй.")
            Button("Үргэлжлүүлэх") { Task { _ = await AVAudioApplication.requestRecordPermission(); next() } }.buttonStyle(Press())
        default:
            title("Бэлэн боллоо", 27); words("Гарын дээрх цэнхэр микрофон дээр дараад ярь. Чатаасаа гарахгүй.")
            Button("Нээх", action: next).buttonStyle(Press())
        }
    }
}

/// The account screen is shared by onboarding and the voice sheet. It never opens keyboard settings.
private struct AccountPage: View {
    @Environment(\.colorScheme) private var scheme
    var skip: (() -> Void)? = nil
    var body: some View {
        GeometryReader { size in
            let hero = max(160, min(size.size.height * 0.48, size.size.height - 360))
            ScrollView {
                VStack(spacing: 0) {
                    VStack(spacing: 8) {
                        TopBar(step: skip == nil ? 0 : 3).padding(.horizontal, 16).padding(.top, 12)
                        Temuge().frame(maxWidth: 310, maxHeight: .infinity).padding(.bottom, 18)
                    }.frame(height: hero)
                    VStack(spacing: 12) {
                        SignIn()
                        if let skip {
                            Button(action: skip) {
                                Label("Нэвтрэхгүйгээр гар ашиглах", systemImage: "keyboard")
                                    .font(.zev(15, "Medium")).foregroundStyle(Brand.soft).frame(minHeight: 44)
                            }
                        }
                    }
                    .padding(24).frame(maxWidth: .infinity, minHeight: max(0, size.size.height - hero), alignment: .top)
                    .background(Brand.card, in: UnevenRoundedRectangle(topLeadingRadius: 34, topTrailingRadius: 34))
                }.background(alignment: .top) {
                    Art(name: scheme == .dark ? "sky_night" : "steppe").scaledToFill()
                        .frame(width: size.size.width, height: hero + 45).clipped().accessibilityHidden(true)
                }
            }.scrollDismissesKeyboard(.interactively).background(Brand.card)
        }
    }
}

private struct AccountButton: ButtonStyle {
    @Environment(\.isEnabled) private var enabled
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.font(.zev(17, "Bold")).foregroundStyle(.white)
            .padding(.horizontal, 8).frame(maxWidth: .infinity, minHeight: 56)
            .background(LinearGradient(colors: [Color(red: 0.04, green: 0.45, blue: 0.9), Color(red: 0.02, green: 0.34, blue: 0.8)], startPoint: .topLeading, endPoint: .bottomTrailing), in: RoundedRectangle(cornerRadius: 18))
            .shadow(color: Brand.link.opacity(0.16), radius: 7, y: 4)
            .opacity(enabled ? 1 : 0.55).scaleEffect(configuration.isPressed ? 0.97 : 1)
    }
}

private struct SignIn: View {
    enum Page { case welcome, register, login, reset }
    @EnvironmentObject private var m: Model
    @Environment(\.scenePhase) private var scene
    @State private var page = Page.welcome
    @State private var address = ""
    @State private var password = ""
    @State private var visible = false
    private func change(_ to: Page) {
        password = ""; visible = false; m.problem = ""; page = to
    }
    private func go(_ how: Model.Entry) { m.enter(how, address, password); password = ""; visible = false }
    var body: some View {
        VStack(spacing: 14) {
            if let p = m.pending {
                Image(systemName: "envelope.badge").font(.system(size: 32)).foregroundStyle(Brand.link)
                title("Имэйлээ баталгаажуулъя", 24)
                Text(verbatim: p).font(.zev(16, "Bold")).foregroundStyle(Brand.ink)
                words("Имэйл дэх холбоосыг нээгээд энд буцаж ирээрэй. Захидал ирээгүй бол спам хавтсаа шалгаарай.", 15)
                note
                Button("Баталгаажуулсан") { m.confirm() }.buttonStyle(AccountButton())
                Button("Дахин илгээх", action: m.sendLink).buttonStyle(Press(main: false))
                link("Өөр имэйл ашиглах") { change(.register); m.signOut() }
            } else if page == .welcome {
                title("Тавтай морил!", 30)
                words("Дуугаар бичихийн тулд нэвтэрнэ үү.", 15).padding(.bottom, 8)
                Button { change(.register) } label: { Label("Имэйлээр бүртгүүлэх", systemImage: "envelope") }.buttonStyle(AccountButton())
                HStack { line; words("эсвэл", 13); line }
                Button("Нэвтрэх") { change(.login) }.buttonStyle(Press(main: false))
            } else { form }
        }.multilineTextAlignment(.center).frame(maxWidth: .infinity)
        .onChange(of: scene) { _, now in if now == .active { m.confirm(quietly: true) } }
    }
    private var line: some View { Rectangle().fill(Brand.soft.opacity(0.2)).frame(height: 1) }
    private var form: some View {
        VStack(alignment: .leading, spacing: 10) {
            link("‹   Буцах") { change(page == .reset ? .login : .welcome) }
            title(page == .register ? "Бүртгэл үүсгэх" : page == .login ? "Имэйлээр нэвтрэх" : "Нууц үг сэргээх", 24)
            if page == .reset { words("Нууц үг солих холбоос авах имэйл хаягаа оруулна уу.", 15) }
            words("Имэйл хаяг", 14)
            box(HStack {
                Image(systemName: "envelope").foregroundStyle(Brand.soft)
                TextField("ner@example.com", text: $address).keyboardType(.emailAddress).textContentType(.username).textInputAutocapitalization(.never).autocorrectionDisabled().accessibilityLabel("Имэйл хаяг")
            })
            if page != .reset {
                words("Нууц үг", 14)
                box(HStack {
                    Image(systemName: "lock").foregroundStyle(Brand.soft)
                    Group {
                        if visible { TextField("Нууц үг", text: $password) }
                        else { SecureField("Нууц үг", text: $password) }
                    }.textContentType(page == .register ? .newPassword : .password).textInputAutocapitalization(.never).autocorrectionDisabled()
                    Button { visible.toggle() } label: { Image(systemName: visible ? "eye.slash" : "eye").frame(width: 44, height: 44) }
                        .accessibilityLabel(visible ? "Нууц үг нуух" : "Нууц үг харах").foregroundStyle(Brand.link)
                })
                if page == .register { words("Нууц үг 8-аас доошгүй тэмдэгттэй байна.", 14) }
                else { link("Нууц үгээ мартсан уу?") { change(.reset) } }
            }
            note
            if page == .reset {
                Button("Холбоос авах") { go(.reset) }.buttonStyle(AccountButton())
            } else if page == .register {
                Button("Бүртгүүлэх") { go(.create) }.buttonStyle(AccountButton())
                link("Бүртгэлтэй юу?  Нэвтрэх") { change(.login) }
            } else {
                Button("Нэвтрэх") { go(.signIn) }.buttonStyle(AccountButton()).disabled(password.isEmpty)
                link("Шинээр бүртгүүлэх") { change(.register) }
            }
        }.multilineTextAlignment(.leading)
    }
    private func link(_ label: String, _ action: @escaping () -> Void) -> some View {
        Button(label, action: action).font(.zev(15, "Medium")).foregroundStyle(Brand.link).frame(minHeight: 44)
    }
    @ViewBuilder private var note: some View { if !m.problem.isEmpty { Text(m.problem).font(.zev(14, "Medium")).foregroundStyle(Brand.link) } }
    private func box(_ field: some View) -> some View {
        field.font(.zev(16)).padding(.horizontal, 14).frame(minHeight: 54).background(Brand.field, in: RoundedRectangle(cornerRadius: 16))
    }
}

private enum SectionPage: Int, CaseIterable {
    case speak, keyboard, style, settings
    var label: String { ["Ярих", "Гар", "Хэв маяг", "Тохиргоо"][rawValue] }
    var symbol: String { ["waveform", "keyboard", "wand.and.stars", "gearshape"][rawValue] }
}

private struct Main: View {
    @EnvironmentObject private var m: Model
    @State private var tab = SectionPage.speak
    @State private var help = false
    @Environment(\.accessibilityReduceMotion) private var still
    @Namespace private var pill
    var body: some View {
        VStack(spacing: 0) {
            if tab == .speak {
                Speak(help: $help)
            } else {
                ScrollView {
                    VStack(spacing: 14) {
                        HStack { title(tab.label, 30); Spacer(); helpButton }
                        switch tab {
                        case .keyboard: KeyboardTab()
                        case .style: StyleTab()
                        case .settings: SettingsTab()
                        case .speak: EmptyView()
                        }
                    }.padding(18)
                }.id(tab).scrollDismissesKeyboard(.interactively)
            }
            navigation
        }
        .background(Brand.pair(0xf2f7fc, 0x0a1d35).ignoresSafeArea())
        .onChange(of: m.lending) { _, active in if active { help = false; tab = .speak } }
        .sheet(isPresented: $help) { VoiceHelp() }
    }
    private var helpButton: some View {
        Button { help = true } label: { Image(systemName: "questionmark.circle").font(.title2).frame(width: 44, height: 44).background(Brand.card, in: Circle()) }.accessibilityLabel("Заавар")
    }
    private var navigation: some View {
        HStack(spacing: 0) {
            ForEach(SectionPage.allCases, id: \.rawValue) { item in
                let selected = item == tab
                Button {
                    guard !selected, !m.lending, m.phase == .idle else { return }
                    m.cancel()
                    tab = item
                } label: {
                    VStack(spacing: 4) {
                        Image(systemName: item.symbol).font(.system(size: 21, weight: .medium))
                            .frame(width: 56, height: 34)
                            .background { if selected { Capsule().fill(Brand.field).matchedGeometryEffect(id: "pill", in: pill) } }
                        Text(item.label).font(.zev(14, selected ? "Bold" : "Medium")).lineLimit(1).minimumScaleFactor(0.7)
                    }
                    .foregroundStyle(selected ? Brand.link : Brand.soft)
                    .frame(maxWidth: .infinity, minHeight: 60).contentShape(Rectangle())
                }.buttonStyle(.plain).accessibilityAddTraits(selected ? .isSelected : [])
                    .disabled(!selected && (m.phase != .idle || m.lending))
            }
        }.padding(.horizontal, 6).padding(.vertical, 9)
            .background(Brand.card.ignoresSafeArea(edges: .bottom))
            .overlay(alignment: .top) { Divider() }.animation(still ? nil : .voice, value: tab)
    }
}

private struct VoiceHelp: View {
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                title("Хэрхэн ашиглах вэ?", 25)
                Temuge(pose: "think").frame(height: 120).frame(maxWidth: .infinity)
                words("Цэнхэр микрофон дээр дарж ярина. Дуусаад улаан товчийг дараарай.")
                words("Бичвэрээ шалгаад «Хуулах» дээр дарна. Чат руу автоматаар илгээхгүй.")
                title("«Зэв ээ» гээд гуйгаарай", 20)
                words("«Зэв ээ, илүү зөөлөн болго»\n«Зэв ээ, англиар орчуул»\n«Зэв ээ, энэ юу гэсэн үг вэ?»\n«Зэв ээ, буцаа»")
                Button("Ойлголоо") { dismiss() }.buttonStyle(Press())
            }.padding(24)
        }.presentationDragIndicator(.visible).presentationDetents([.fraction(0.77), .large])
    }
}

private struct VoiceBars: View {
    let levels: [Float]
    let active: Bool
    let reverse: Bool
    private let heights: [CGFloat] = [5,9,16,10,26,14,32,52,22,41,69,30,18,42,20,10]
    var body: some View {
        Canvas { context, size in
            let stride = size.width / CGFloat(heights.count)
            for i in heights.indices {
                let n = reverse ? heights.count - i - 1 : i
                let amplitude = CGFloat(levels[heights.count - 1 - n])
                let h = active ? min(84, 5 + amplitude * 95) : heights[n]
                let rect = CGRect(x: CGFloat(i) * stride, y: (size.height - h) / 2, width: min(3.5, stride * 0.62), height: h)
                let tint = Brand.blue.opacity(0.12 + 0.69 * Double(n) / 16)
                context.fill(Path(roundedRect: rect, cornerRadius: 2), with: .color(tint))
            }
        }.frame(height: 90).accessibilityHidden(true)
    }
}

private struct Speak: View {
    @EnvironmentObject private var m: Model
    @Environment(\.colorScheme) private var scheme
    @Binding var help: Bool
    @State private var login = false
    @State private var copied = false
    @AppStorage("appEnglish") private var english = false
    private var listening: Bool { m.phase == .recording }
    private var working: Bool { m.phase == .working }
    private var hasText: Bool { m.phase == .idle && !m.text.isEmpty }
    private var pose: String { listening ? "listen" : working ? "think" : hasText ? "happy" : "wink" }

    var body: some View {
        GeometryReader { g in
            ScrollView {
                VStack(spacing: 0) {
                    if m.lending {
                        Lending().padding(16)
                    } else {
                        let height = max(165, min(g.size.height * 0.46, g.size.height - 316))
                        hero.frame(height: height)
                        controls.frame(minHeight: m.reply.isEmpty ? max(316, g.size.height - height) : 0)
                            .background(Brand.card, in: UnevenRoundedRectangle(topLeadingRadius: 36, topTrailingRadius: 36))
                    }
                    if m.lending && !m.problem.isEmpty { words(m.problem).padding() }
                    NewVersion().padding(.horizontal, 16)
                    if m.email != nil { Month().padding(16) }
                }
                .background(alignment: .top) {
                    GeometryReader { area in
                        let h = max(165, min(g.size.height * 0.46, g.size.height - 316)) + 42
                        Art(name: scheme == .dark ? "sky_night" : "steppe")
                            .scaledToFill().frame(width: area.size.width, height: h, alignment: .trailing)
                            .clipped().accessibilityHidden(true)
                    }
                }
            }.scrollDismissesKeyboard(.interactively)
        }
        .background(alignment: .top) { Brand.pair(0x84c6fc, 0x09254b).frame(height: 60).ignoresSafeArea(edges: .top) }
        .sheet(isPresented: $login) {
            if m.configured { AccountPage().presentationDragIndicator(.visible) }
            else { words("Энэ хувилбарт сервер тохируулаагүй. Гар дээр бичих боломжтой.").padding(24) }
        }
        .onChange(of: m.email) { _, email in if email != nil { login = false } }
    }
    private var hero: some View {
        VStack(spacing: 0) {
            HStack {
                TopBar()
                Button { help = true } label: {
                    Image(systemName: "questionmark.circle").font(.system(size: 21))
                        .frame(width: 42, height: 42).background(Brand.card.opacity(0.75), in: Circle())
                }.foregroundStyle(Brand.ink).accessibilityLabel("Заавар").disabled(m.phase != .idle)
            }.padding(.horizontal, 16).padding(.top, 8)
            Temuge(pose: pose).padding(.vertical, 12).padding(.horizontal, 44)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .overlay(alignment: .topLeading) { Image(systemName: "sparkles").font(.title2).foregroundStyle(.white).padding(40).accessibilityHidden(true) }
        }
    }
    private var controls: some View {
        VStack(spacing: 12) {
            if !m.reply.isEmpty && m.phase == .idle {
                title("Зэв", 22)
                words(m.reply, 17)
                Button("Хаах") { m.reply = "" }.buttonStyle(Press(main: false))
            } else if hasText {
                result
            } else {
                Spacer(minLength: 0)
                title(listening ? "Сонсож байна…" : working ? "Бичвэр болгож байна…" : "Ярихад бэлэн", 27)
                if listening {
                    words(String(format: "%d:%02d", m.seconds / 60, m.seconds % 60)).monospacedDigit()
                    if !m.text.isEmpty { Text(m.text).font(.zev(16)).lineLimit(3).foregroundStyle(Brand.ink) }
                } else if !working { words("Микрофон дээр дараад яриарай") }
                if working {
                    ProgressView().controlSize(.large).tint(Brand.link).frame(height: 114)
                } else {
                    player
                    if listening { Button("Цуцлах") { m.cancel() }.frame(minHeight: 44) }
                    else { language }
                }
                Spacer(minLength: 0)
            }
            if m.lost != nil && m.phase == .idle {
                Button("Дахин илгээх") { m.again() }.buttonStyle(Press())
            }
            if !m.problem.isEmpty { words(m.problem, 15) }
        }.multilineTextAlignment(.center).padding(.vertical, 16).padding(.horizontal, 20)
            .frame(maxWidth: .infinity)
    }
    private var player: some View {
        HStack(spacing: 14) {
            VoiceBars(levels: m.levels, active: listening, reverse: false)
            Button {
                if listening { m.finish() }
                else if m.email == nil { login = true }
                else { m.record() }
            } label: {
                let top = listening ? Color(red: 1, green: 0.49, blue: 0.39) : Color(red: 0.22, green: 0.73, blue: 1)
                let bottom = listening ? Color(red: 0.91, green: 0.12, blue: 0.28) : Color(red: 0, green: 0.38, blue: 0.97)
                Image(systemName: listening ? "stop.fill" : "mic.fill").font(.system(size: 42))
                    .foregroundStyle(.white).frame(width: 102, height: 102)
                    .background(LinearGradient(colors: [top, bottom], startPoint: .top, endPoint: .bottom), in: Circle())
                    .shadow(color: bottom.opacity(0.34), radius: 9, y: 6)
                    .background { Circle().fill(top.opacity(0.15)).padding(-10) }
                    .background { Circle().fill(top.opacity(0.07)).padding(-18) }
            }.buttonStyle(.plain).accessibilityLabel(listening ? "Дуусгах" : "Ярих")
            VoiceBars(levels: m.levels, active: listening, reverse: true)
        }.padding(.vertical, 20)
    }
    private var language: some View {
        Menu {
            Picker("Бичвэрийн хэл", selection: $english) {
                Text("🇲🇳 Монгол хэл").tag(false)
                Text("🇬🇧 Англи хэл").tag(true)
            }
        } label: {
            HStack(spacing: 10) {
                Text(english ? "🇬🇧  Англи хэл" : "🇲🇳  Монгол хэл").font(.zev(16, "Medium"))
                Image(systemName: "chevron.down").font(.caption.bold())
            }.foregroundStyle(Brand.ink).padding(.horizontal, 19).frame(minHeight: 46)
                .background(Brand.card, in: Capsule()).overlay { Capsule().stroke(Brand.soft.opacity(0.17)) }
        }.accessibilityHint("Бичвэрийн хэл сонгох")
    }
    private var result: some View {
        VStack(spacing: 12) {
            HStack {
                title("Бичвэр бэлэн", 23); Spacer()
                Button { m.text = ""; m.offer() } label: {
                    Image(systemName: "xmark").frame(width: 40, height: 40).background(Brand.field, in: Circle())
                }.accessibilityLabel("Бичвэр арилгах")
            }
            TextField("Бичвэр", text: $m.text, axis: .vertical).font(.zev(18, "Medium")).multilineTextAlignment(.leading)
                .lineLimit(3...8).padding(16).background(Brand.field, in: RoundedRectangle(cornerRadius: 18))
                .onChange(of: m.text) { copied = false; m.offer() }
            HStack {
                Button("Дахин ярих") { copied = false; m.record() }.buttonStyle(Press(main: false))
                Button(copied ? "Хууллаа" : "Хуулах") { UIPasteboard.general.string = m.text; copied = true }.buttonStyle(Press())
            }
            Menu("Бичвэр засах") {
                Button("Цэгцлэх") { m.rewrite("natural") }
                Button("Англиар") { m.rewrite("translate") }
            }.font(.zev(16, "Medium")).frame(minHeight: 40)
            if m.ready { words("Чат руугаа буцаад гарын дээрх «Оруулах»-ыг дар.", 15) }
        }
    }
}

/// A newer version is on our site. Apple lets no app outside the App Store install itself, so this shows the way.
private struct NewVersion: View {
    @EnvironmentObject private var m: Model
    var body: some View {
        if let v = m.newer {
            Card {
                title("Шинэ хувилбар \(v)", 20)
                words("App Store-д ортол iPhone аппыг компьютераас шинэчилнэ. Одоогийнхоо дээр суулгавал тохиргоо чинь үлдэнэ.", 14)
                Link(destination: URL(string: "https://zev-voice.vercel.app/iphone")!) { Text("Хэрхэн шинэчлэх вэ") }.buttonStyle(Press(main: true))
            }
        } else { Color.clear.frame(height: 0).task { await m.lookForNew() } }
    }
}

/// How full the month is. Always on the first screen, so that it never ends by surprise.
private struct Month: View {
    @EnvironmentObject private var m: Model
    @Environment(\.scenePhase) private var scene
    var body: some View {
        Card {
            HStack {
                title("Энэ сарын хэрэглээ", 20); Spacer()
                if let u = m.usage { Text(u.name).font(.zev(13, "Medium")).foregroundStyle(.white).padding(.horizontal, 12).padding(.vertical, 5).background(Brand.navy, in: Capsule()) }
            }
            title(m.usage.map { "\($0.percent)%" } ?? "–", 34)
            Capsule().fill(Brand.field).frame(height: 10).overlay(alignment: .leading) {
                GeometryReader { g in if let u = m.usage { Capsule().fill(u.low ? Color(red: 0.93, green: 0.75, blue: 0.36) : Brand.blue).frame(width: max(10, g.size.width * CGFloat(u.percent) / 100)) } }
            }.accessibilityHidden(true).animation(.voice, value: m.usage)
            words(m.usage?.line ?? "Интернэтэд холбогдоход харагдана.", 14)
        }
        .onAppear { m.refreshUsage(); Task { await m.share() } }.onChange(of: scene) { _, now in if now == .active { m.refreshUsage(); Task { await m.share() } } }
    }
}

/// The microphone is open for the keyboard: say so plainly, show the way back, and let the user close it.
private struct Lending: View {
    @EnvironmentObject private var m: Model
    @Environment(\.accessibilityReduceMotion) private var still
    @State private var gone = false
    var body: some View {
        Card {
            Temuge(pose: "listen").frame(height: 140).frame(maxWidth: .infinity)
            title("Чат руугаа буцаад ярь", 25)
            words("Дэлгэцийн доод ирмэгийг баруун тийш гүйлгэ. Дараа нь гар дээрээ л дарж ярина, апп дахин нээгдэхгүй.")
            Capsule().fill(Brand.field).frame(height: 10).overlay(alignment: .leading) {
                GeometryReader { g in Capsule().fill(Brand.blue).frame(width: 92).offset(x: gone && !still ? g.size.width - 92 : 0) }
            }.accessibilityHidden(true).onAppear { if !still { withAnimation(.easeInOut(duration: 1.3).repeatForever(autoreverses: false)) { gone = true } } }
            words("Микрофон нээлттэй, дэлгэцийн дээр улбар шар цэг харагдана. Гар дээр дарсан үед л дуу бичнэ. 5 минут ашиглахгүй бол өөрөө унтарна.", 13)
            Button("Микрофоныг унтраах") { m.stopLending() }.buttonStyle(Press(main: false))
        }
    }
}

private struct WritingOptions: View {
    @AppStorage("appTone") private var tone = 0
    @AppStorage("appLatin") private var latin = false
    private let names = ["Өдөр тутмын", "Албан", "Дотно"]
    private let notes = ["Ярьсан хэвээр нь бичнэ", "Өгүүлбэрийг цэгцэлнэ", "Төгсгөлийн цэгийг хасна"]
    var body: some View {
        Card {
            title("Таны яриаг яаж бичих вэ?", 20)
            ForEach(0..<3, id: \.self) { n in
                Button { tone = n } label: {
                    HStack {
                        VStack(alignment: .leading, spacing: 3) {
                            Text(names[n]).font(.zev(17, "Medium")).foregroundStyle(Brand.ink)
                            words(notes[n], 14)
                        }
                        Spacer()
                        Image(systemName: tone == n ? "checkmark.circle.fill" : "circle").font(.title2)
                            .foregroundStyle(tone == n ? Brand.link : Brand.soft.opacity(0.5))
                    }.frame(minHeight: 48).contentShape(Rectangle())
                }.buttonStyle(.plain).accessibilityAddTraits(tone == n ? .isSelected : [])
                Divider()
            }
            let example = tone == 1 ? "Маргааш 10 цагт уулзъя." : "Маргааш арван цагт уулзъя."
            VStack(alignment: .leading, spacing: 6) {
                Text("Жишээ").font(.zev(14, "Medium")).foregroundStyle(Brand.link)
                Text(appWriting(example, tone: tone, latin: latin)).font(.zev(17)).foregroundStyle(Brand.ink)
            }.padding(16).frame(maxWidth: .infinity, alignment: .leading).background(Brand.field, in: RoundedRectangle(cornerRadius: 16))
            Picker("Монгол үсэг", selection: $latin) {
                Text("Кирилл").tag(false)
                Text("Латин").tag(true)
            }.pickerStyle(.segmented)
            words("Энэ сонголт аппын «Ярих» хэсэгт үйлчилнэ.", 13)
        }
    }
}

private struct StyleTab: View {
    @EnvironmentObject private var m: Model
    @State private var learn = false
    @State private var begin = 0
    var body: some View {
        WritingOptions()
        Card {
            title("Таны бичдэгээр", 20); words("Жишээ нь, «байна» гэдгийг bna эсвэл baina гэж бичдэгийг тань сурна.")
            Toggle("Хэв маягийг минь сур", isOn: $learn).font(.zev(16, "Medium")).tint(Brand.blue).onChange(of: learn) { _, on in m.shared.learn = on }
            words("Үгийн хэлбэр, тоо л утсанд үлдэнэ. Чатын бичвэр хадгалахгүй, бусдын мессежийг уншихгүй.", 13)
            title("Чатын хэв маяг", 20); words("Чиний өмнөөс хариу бичихдээ наснаас чинь эхэлнэ. «Минь сур» асаалттай бол явуулсан 5 мессежийн дараа чиний өөрийн хэв маяг орлоно.", 13)
            HStack(spacing: 6) { ForEach(1..<5) { n in age(n) } }
            Button("Сурсныг арилгах") { m.shared.wipes += 1 }.buttonStyle(Press(main: false)); words("Гар дараа нээгдэхэд арилна.", 13)
        }.onAppear { learn = m.shared.learn; begin = m.shared.age }
        SnippetsCard()
        MyWords()
        if m.email != nil { SyncCard() }
    }
    private static let ages = ["", "13–17", "18–24", "25–39", "40+"]
    /// Another tap takes it back.
    private func age(_ n: Int) -> some View {
        let on = begin == n
        return Button { begin = on ? 0 : n; m.shared.age = begin } label: {
            Text(Self.ages[n]).font(.zev(15, "Medium")).frame(maxWidth: .infinity, minHeight: 46)
                .foregroundStyle(on ? Color.white : Brand.ink)
                .background(on ? Brand.navy : Brand.field, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        }.buttonStyle(.plain).accessibilityAddTraits(on ? .isSelected : [])
    }
}

/// Own words and short phrases on the user's other devices. Off until they say so.
private struct SyncCard: View {
    @EnvironmentObject private var m: Model
    @State private var on = false
    @State private var note = ""
    @State private var busy = false
    var body: some View {
        Card {
            title("Бүх төхөөрөмж дээрээ", 25)
            Toggle("Миний үгс, товч үгийг ижил байлгах", isOn: Binding(get: { on }, set: { turn($0) })).font(.zev(16, "Medium")).tint(Brand.blue).disabled(busy)
            words("Асаавал энэ хоёр жагсаалт таны бүртгэлд хадгалагдаж, зөвхөн таны төхөөрөмжүүдэд очно. Унтраавал серверээс арчина. Чат, ярьсан зүйл орохгүй.", 13)
            if !note.isEmpty { words(note, 14) }
        }.onAppear { on = m.shared.sync }
    }
    private func turn(_ to: Bool) {
        on = to; busy = true; note = ""
        Task {
            let done = await m.sync(to)
            on = m.shared.sync; busy = false
            note = !done ? "Одоо болсонгүй. Дараа дахин оролдоно уу." : to ? "Ижил боллоо." : "Серверээс арчлаа."
        }
    }
}

/// Names and terms: the recognizer gets them as a hint, and what it still hears wrong is written the user's way.
private struct MyWords: View {
    @EnvironmentObject private var m: Model
    @State private var all = Words()
    @State private var write = ""
    @State private var heard = ""
    private func field(_ hint: String, _ text: Binding<String>) -> some View {
        TextField(hint, text: text).font(.zev(17)).autocorrectionDisabled().textInputAutocapitalization(.never).padding(15).background(Brand.field, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
    }
    var body: some View {
        Card {
            title("Миний үгс", 25); words("Нэр, нэр томьёогоо нэг удаа зааж өг. Ярихад чинь таних систем эдгээрийг анхаарна.")
            field("Зөв бичлэг: Claude", $write); field("Буруу сонсдог бол: клауд", $heard)
            Button("Нэмэх") { if all.add(heard, write) { m.shared.words = all; write = ""; heard = "" } }.buttonStyle(Press(main: true)).disabled(write.isEmpty)
            ForEach(all.pairs, id: \.self) { p in
                Button { all.remove(p); m.shared.words = all } label: { HStack { Text(p.heard == p.write ? p.write : "\(p.heard) → \(p.write)"); Spacer(); Image(systemName: "xmark") } }
                    .font(.zev(16, "Medium")).foregroundStyle(Brand.ink).padding(.vertical, 8).accessibilityHint("Арилгах")
            }
        }.onAppear { all = m.shared.words }.onChange(of: m.lists) { all = m.shared.words }.onChange(of: all) { _, now in if now != m.shared.common?.own { Task { await m.share() } } }
    }
}

/// Said for short, written in full.
private struct SnippetsCard: View {
    @EnvironmentObject private var m: Model
    @State private var all = Snippets()
    @State private var say = ""
    @State private var full = ""
    var body: some View {
        Card {
            title("Товч үг", 25); words("Богинохон хэлэхэд бүтэн бичвэр орно: «миний хаяг» гэхэд хаяг чинь. Таних системд явуулахгүй.")
            TextField("Ингэж хэлнэ: миний хаяг", text: $say).font(.zev(17)).autocorrectionDisabled().textInputAutocapitalization(.never).padding(15).background(Brand.field, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            TextField("Энэ орно: Сүхбаатар дүүрэг, 1-р хороо…", text: $full, axis: .vertical).lineLimit(1...5).font(.zev(17)).padding(15).background(Brand.field, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            Button("Нэмэх") { if all.add(say, full) { m.shared.snippets = all; say = ""; full = "" } }.buttonStyle(Press(main: true)).disabled(say.isEmpty || full.isEmpty)
            ForEach(all.all, id: \.self) { one in
                Button { all.remove(one); m.shared.snippets = all } label: { HStack { Text("\(one.say) → \(one.write)").lineLimit(1); Spacer(); Image(systemName: "xmark") } }
                    .font(.zev(16, "Medium")).foregroundStyle(Brand.ink).padding(.vertical, 8).accessibilityHint("Арилгах")
            }
        }.onAppear { all = m.shared.snippets }.onChange(of: m.lists) { all = m.shared.snippets }.onChange(of: all) { _, now in if now != m.shared.common?.short { Task { await m.share() } } }
    }
}

private struct KeyboardTab: View {
    @State private var trial = ""
    @EnvironmentObject private var m: Model
    @AppStorage("sounds") private var sounds = true
    @State private var correct = true
    @State private var look = 0
    @State private var photo: UIImage?
    @State private var picked: PhotosPickerItem?
    @State private var solid = 0.6
    @State private var photoNote = ""
    @State private var suggest = true
    @State private var capitals = true
    @State private var copied = true
    @State private var haptics = true
    private func forgetPhoto() { m.shared.photo = 0; photo = nil; photoNote = ""; if let f = m.shared.photoFile { try? FileManager.default.removeItem(at: f) } }
    /// Copies the chosen picture, cut to the keyboard's shape, and looks whether it is dark.
    private func keep(_ item: PhotosPickerItem) async {
        guard let data = try? await item.loadTransferable(type: Data.self), let from = UIImage(data: data), let file = m.shared.photoFile else { photoNote = "Энэ зургийг нээж чадсангүй. Өөр зураг сонгоно уу."; return }
        func draw(_ size: CGSize) -> UIImage {
            let f = UIGraphicsImageRendererFormat(); f.scale = 1; f.opaque = true
            return UIGraphicsImageRenderer(size: size, format: f).image { _ in
                let k = max(size.width / from.size.width, size.height / from.size.height), w = from.size.width * k, h = from.size.height * k
                from.draw(in: CGRect(x: (size.width - w) / 2, y: (size.height - h) / 2, width: w, height: h))
            }
        }
        let out = draw(CGSize(width: Picture.width, height: Picture.height))
        guard let jpeg = out.jpegData(compressionQuality: 0.88), (try? jpeg.write(to: file, options: .atomic)) != nil else { photoNote = "Зургийг хадгалж чадсангүй."; return }
        var dots = [UInt8](repeating: 0, count: 27 * 21 * 4)
        if let small = draw(CGSize(width: 27, height: 21)).cgImage {
            dots.withUnsafeMutableBytes { room in
                let c = CGContext(data: room.baseAddress, width: 27, height: 21, bitsPerComponent: 8, bytesPerRow: 27 * 4, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)
                c?.draw(small, in: CGRect(x: 0, y: 0, width: 27, height: 21))
            }
        }
        var sum = 0
        for i in stride(from: 0, to: dots.count, by: 4) { sum += Int(dots[i]); sum += Int(dots[i + 1]); sum += Int(dots[i + 2]) }
        m.shared.photoDark = sum < 165 * 3 * 27 * 21; m.shared.photo += 1; solid = m.shared.solid; photo = out; photoNote = ""
    }
    private func option(_ name: String, _ on: Binding<Bool>) -> some View { Toggle(name, isOn: on).font(.zev(16, "Medium")).tint(Brand.blue) }
    var body: some View {
        Card {
            words("Доорх талбарт дарж бичиж үзээрэй.")
            TextField("Энд бичээрэй…", text: $trial, axis: .vertical)
                .font(.zev(18)).lineLimit(3...6).padding(14).background(Brand.field, in: RoundedRectangle(cornerRadius: 18))
            words("Глобус дээр удаан дарж Zev Voice гарыг сонгоно.", 14)
            Button("Гарын тохиргоо нээх") { if let u = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(u) } }.buttonStyle(Press(main: false))
        }
        Card {
            title("Гарын загвар", 20)
            LookPreview(theme: Theme.number(look), photo: photo, dark: m.shared.photoDark, solid: solid)
                .onChange(of: picked) { _, item in if let item { picked = nil; Task { await keep(item) } } }
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(alignment: .top, spacing: 14) {
                    PhotosPicker(selection: $picked, matching: .images) { LookFace(name: "Зураг", on: photo != nil) { PhotoFace(photo: photo) } }.buttonStyle(.plain)
                    ForEach(0...Theme.all.count, id: \.self) { n in LookButton(theme: Theme.number(n), on: photo == nil && n == look) { forgetPhoto(); look = n; m.shared.look = n } }
                }.padding(.vertical, 4)
            }
            if photo != nil {
                words("Товчны тод байдал", 14)
                Slider(value: $solid, in: Picture.needed(dark: m.shared.photoDark)...1).tint(Brand.blue).onChange(of: solid) { _, now in m.shared.solid = now }.accessibilityLabel("Товчны тод байдал")
                words("Зураг зөвхөн энэ утсанд хадгалагдана.", 13)
            }
            if !photoNote.isEmpty { words(photoNote, 13) }
            if look == 0 && photo == nil { words("Утасны чинь өөрийн гартай ижил. Өдөр, шөнөөрөө солигдоно.", 13) }
        }
        Card {
            title("Гар", 20)
            option("Автомат засвар", $correct).onChange(of: correct) { _, on in m.shared.correct = on }
            words("EN гар дээр «Кирилл» сонгосон үед зай дарахад sain → сайн болгоно. Унтраавал бичсэн үгэнд чинь огт хүрэхгүй.", 13)
            option("Үг санал болгох", $suggest).onChange(of: suggest) { _, on in m.shared.suggest = on }
            option("Том үсгээр эхлүүлэх", $capitals).onChange(of: capitals) { _, on in m.shared.capitals = on }
            option("Хуулсан мессежид хариу бичих", $copied).onChange(of: copied) { _, on in m.shared.copied = on }
            words("Мессеж хуулаад гараа нээхэд товч гарна. Түүнийг дарсны дараа л уншина.", 13)
            option("Товч дарахад чичрэх", $haptics).onChange(of: haptics) { _, on in m.shared.haptics = on }
            option("Ярианы дуу", $sounds)
        }
        .onAppear { look = m.shared.look; solid = m.shared.solid; photo = m.shared.photo > 0 ? m.shared.photoFile.flatMap { UIImage(contentsOfFile: $0.path) } : nil; correct = m.shared.correct; suggest = m.shared.suggest; capitals = m.shared.capitals; haptics = m.shared.haptics; copied = m.shared.copied }
    }
}

private struct SettingsTab: View {
    @EnvironmentObject private var m: Model
    @AppStorage("theme") private var theme = 0
    var body: some View {
        if let email = m.email { Card { title("Бүртгэл", 20); words(email); Button("Гарах") { m.signOut() }.buttonStyle(Press(main: false)) } }
        else if m.configured { Card { title("Бүртгэл", 20); SignIn() } }
        Card {
            title("Аппын харагдац", 20)
            Picker("Харагдац", selection: $theme) { Text("Утастай ижил").tag(0); Text("Өдөр").tag(1); Text("Шөнө").tag(2) }.pickerStyle(.segmented)
                .onChange(of: theme) { _, now in m.shared.theme = now }
        }
        Card {
            title("Нууцлал", 20)
            words("Дуу зөвхөн «Ярих» дарсан үед бичигдэж, Zev серверээр дамжин Google Gemini-д бичвэр болгуулахаар очно. «Цэгцлэх», «Англиар» дарах, Зэвээс засуулах, хариу бичүүлэхэд зөвхөн таны сонгосон бичвэр мөн адил очно. Апп, Zev сервер дуу, бичвэр хадгалахгүй. Чат руу өөрөө илгээхгүй.", 15)
            words("Үгийн жагсаалт: FineWeb, FineWeb-2 (Hugging Face), ODC-BY 1.0. Фонт: Onest, SIL OFL 1.1.", 12)
        }
    }
}

/// The colours of one look, as `Palette` in the keyboard has them.
private struct LookColors {
    let back: [Color], key: Color, side: Color, text: Color, voice: Color
    init(photoDark dark: Bool, solid: Double) {
        let base: Color = dark ? .black : .white
        back = [base, base]; key = base.opacity(solid); side = base.opacity(min(1, solid + 0.16)); text = dark ? .white : Color(red: 0.008, green: 0.133, blue: 0.349); voice = Color(red: 0.039, green: 0.486, blue: 1)
    }
    init(_ t: Theme?, night: Bool) {
        func c(_ v: UInt32) -> Color {
            func part(_ shift: UInt32) -> Double { let byte: UInt32 = (v >> shift) & 255; return Double(byte) / 255.0 }
            return Color(red: part(16), green: part(8), blue: part(0))
        }
        if let t { back = [c(t.top), c(t.bottom)]; key = c(t.key); side = c(t.side); text = c(t.text); voice = c(t.voice) }
        else { back = night ? [c(0x212121), c(0x212121)] : [c(0xD1D4DB), c(0xD1D4DB)]; key = .white.opacity(night ? 0.22 : 1); side = .white.opacity(night ? 0.11 : 0.55); text = night ? .white : .black; voice = c(0x0A7CFF) }
    }
}
/// The real key positions, small.
private struct LookPreview: View {
    let theme: Theme?, photo: UIImage?, dark: Bool, solid: Double
    @Environment(\.colorScheme) private var scheme
    var body: some View {
        let l = photo == nil ? LookColors(theme, night: scheme == .dark) : LookColors(photoDark: dark, solid: solid)
        Canvas { c, size in
            c.fill(Path(CGRect(origin: .zero, size: size)), with: .linearGradient(Gradient(colors: l.back), startPoint: .zero, endPoint: CGPoint(x: 0, y: size.height)))
            if let photo {
                let k = max(size.width / photo.size.width, size.height / photo.size.height), w = photo.size.width * k, h = photo.size.height * k
                c.draw(Image(uiImage: photo), in: CGRect(x: (size.width - w) / 2, y: (size.height - h) / 2, width: w, height: h))
                c.fill(Path(CGRect(origin: .zero, size: size)), with: .color((dark ? Color.black : Color.white).opacity(Picture.dim)))
            }
            c.fill(Path(ellipseIn: CGRect(x: size.width - 39, y: 5, width: 32, height: 32)), with: .color(l.voice))
            c.draw(Text(Image(systemName: "mic.fill")).font(.system(size: 14)).foregroundStyle(.white), at: CGPoint(x: size.width - 23, y: 21))
            let wide = Double(size.width), row: Double = (Double(size.height) - 44.0) / 4.0
            for k in Keys.layout(.mn, width: wide, top: 40.0, row: row) {
                let r = CGRect(x: k.x, y: k.y, width: k.width, height: k.height).insetBy(dx: 2.5, dy: 4)
                c.fill(Path(roundedRect: r, cornerRadius: 7), with: .color(k.kind == .text || k.kind == .space ? l.key : l.side))
                let name: String? = switch k.kind { case .shift: "shift"; case .delete: "delete.left"; case .enter: "return"; case .emoji: "face.smiling"; default: nil }
                if let name { c.draw(Text(Image(systemName: name)).font(.system(size: 14)).foregroundStyle(l.text), at: CGPoint(x: r.midX, y: r.midY)) }
                else { c.draw(Text(k.kind == .space ? "Монгол" : k.kind == .language ? "EN" : k.text).font(.system(size: k.kind == .text ? 19 : 13)).foregroundStyle(l.text), at: CGPoint(x: r.midX, y: r.midY)) }
            }
        }
        .frame(height: 212).clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous)).accessibilityHidden(true).animation(.easeOut(duration: 0.2), value: theme)
    }
}
private struct LookButton: View {
    let theme: Theme?, on: Bool, pick: () -> Void
    @Environment(\.colorScheme) private var scheme
    var body: some View {
        let l = LookColors(theme, night: scheme == .dark)
        Button(action: pick) {
            LookFace(name: theme?.name ?? Theme.plain, on: on) {
                LinearGradient(colors: l.back, startPoint: .top, endPoint: .bottom)
                    .overlay { RoundedRectangle(cornerRadius: 7, style: .continuous).fill(l.key).frame(width: 30, height: 34).overlay { Text("З").font(.system(size: 19)).foregroundStyle(l.text) } }
            }
        }.buttonStyle(.plain)
    }
}
private struct PhotoFace: View {
    let photo: UIImage?
    var body: some View {
        if let photo { Image(uiImage: photo).resizable().scaledToFill() } else { Brand.blue.opacity(0.14).overlay { Image(systemName: "photo").font(.system(size: 22)).foregroundStyle(Brand.link) } }
    }
}
private struct LookFace<Face: View>: View {
    let name: String, on: Bool
    @ViewBuilder let face: Face
    var body: some View {
        VStack(spacing: 7) {
            face.frame(width: 60, height: 60).clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                .padding(4).overlay { RoundedRectangle(cornerRadius: 18, style: .continuous).stroke(on ? Brand.blue : .clear, lineWidth: 2.5) }
            Text(name).font(.zev(12, "Medium")).lineLimit(1)
        }.frame(width: 80).accessibilityElement(children: .combine).accessibilityAddTraits(on ? .isSelected : [])
    }
}
#endif
