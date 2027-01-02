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

/// Things arrive one after another, from a little below. Still when the phone says so.
private struct Arrive: ViewModifier {
    let n: Int
    @Environment(\.accessibilityReduceMotion) private var still
    @State private var here = false
    func body(content: Content) -> some View {
        content.opacity(here || still ? 1 : 0).offset(y: here || still ? 0 : CGFloat(22 + 8 * n))
            .onAppear { withAnimation(.settle.delay(0.05 * Double(n))) { here = true } }
    }
}
private extension View { func arrive(_ n: Int) -> some View { modifier(Arrive(n: n)) } }
extension AnyTransition {
    /// One page gives way to the next, on the side it lies on.
    static func turn(back: Bool) -> AnyTransition {
        .asymmetric(insertion: .offset(x: back ? -34 : 34).combined(with: .opacity), removal: .offset(x: back ? 22 : -22).combined(with: .opacity))
    }
}

private struct Art: View {
    let name: String
    var body: some View {
        if let path = Bundle.main.path(forResource: name, ofType: "webp"), let image = UIImage(contentsOfFile: path) { Image(uiImage: image).resizable().interpolation(.high) } else { Color.clear }
    }
}

/// Morning over the steppe by day, stars at night.
private struct Sky: View {
    @Environment(\.colorScheme) private var scheme
    var body: some View {
        GeometryReader { g in Art(name: scheme == .dark ? "sky_night" : "sky_day").scaledToFill().frame(width: g.size.width, height: g.size.height, alignment: .bottomTrailing).clipped() } // the ger stays in sight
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
                .overlay { if pose == "wink" && !smiling { Palm(beat: 1 + 0.05 * sin(4 * t)) } }
                .rotationEffect(.degrees(0.7 * side)).offset(x: CGFloat(2 * side), y: CGFloat(5 * up))
        }
        .scaleEffect(smiling ? 1.05 : 1).animation(still ? nil : .voice, value: smiling)
        .onTapGesture { smiling = true; Task { try? await Task.sleep(for: .seconds(1.6)); smiling = false } }
        .accessibilityHidden(true)
    }
}

/// The mark above Temuge's open hand, as on the site and on Android.
private struct Palm: View {
    let beat: Double
    var body: some View {
        GeometryReader { g in
            let side: CGFloat = g.size.height * 0.2
            ZevMark().fill(Brand.blue).frame(width: side, height: side)
                .scaleEffect(x: 1, y: CGFloat(beat)).position(x: g.size.width * 0.886, y: g.size.height * 0.445)
        }.allowsHitTesting(false)
    }
}
/// The land behind Temuge on the first page. It melts into the page below; at night its ground has the colour of the page and nothing melts.
private struct Land: View {
    @Environment(\.colorScheme) private var scheme
    var body: some View {
        Color.clear.frame(height: 340).overlay(alignment: scheme == .dark ? .bottomTrailing : .center) { Art(name: scheme == .dark ? "sky_night" : "steppe").scaledToFill().scaleEffect(scheme == .dark ? 1.15 : 1, anchor: .bottomTrailing) }.clipped()
            .mask { LinearGradient(stops: [.init(color: .black, location: 0.55), .init(color: scheme == .dark ? .black : .clear, location: 1)], startPoint: .top, endPoint: .bottom) }
            .padding(.top, -80).allowsHitTesting(false).accessibilityHidden(true)
    }
}

/// Two corners, everywhere: what holds things, and what is pressed or written in. As on Android.
enum Round { static let card: CGFloat = 22, control: CGFloat = 15 }
struct Press: ButtonStyle {
    var main = true
    @Environment(\.isEnabled) private var enabled
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.font(.zev(17, "Medium")).foregroundStyle(main ? Brand.on : Brand.ink)
            .frame(maxWidth: .infinity, minHeight: main ? 56 : 50)
            .background(main ? Brand.navy : Brand.field, in: RoundedRectangle(cornerRadius: Round.control, style: .continuous))
            .opacity(enabled ? 1 : 0.5).scaleEffect(configuration.isPressed ? 0.955 : 1).animation(.voice, value: configuration.isPressed)
    }
}

struct Card<Content: View>: View {
    @ViewBuilder let content: Content
    var body: some View {
        VStack(alignment: .leading, spacing: 12) { content }.padding(20).frame(maxWidth: .infinity, alignment: .leading)
            .modifier(Glass())
    }
}
/// As high as what is in it, and no higher than there is room: with large letters it scrolls, and no button is out of reach.
private struct Fit<Content: View>: View {
    @ViewBuilder let content: Content
    @State private var height: CGFloat = 0
    var body: some View {
        ScrollView {
            content.background { GeometryReader { g in Color.clear.onChange(of: g.size.height, initial: true) { _, now in height = now } } }
        }.scrollBounceBehavior(.basedOnSize).scrollDismissesKeyboard(.interactively).frame(maxHeight: height).layoutPriority(1)
    }
}
/// Clear glass over the land: one even sheet with one thin edge. Text on it keeps the contrast it has on a plain card.
struct Glass: ViewModifier {
    var round: CGFloat = Round.card
    @Environment(\.colorScheme) private var scheme
    @Environment(\.accessibilityReduceTransparency) private var plain
    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: round, style: .continuous), night = scheme == .dark
        return content
            .background { if plain || night { shape.fill(Brand.card) } else { shape.fill(.ultraThinMaterial).overlay { shape.fill(Brand.card.opacity(0.48)) } } }
            .overlay { shape.strokeBorder(LinearGradient(colors: [.white.opacity(night ? 0.6 : 0.95), .white.opacity(night ? 0.14 : 0.35)], startPoint: .top, endPoint: .bottom), lineWidth: 1) } // light falls on the upper edge
    }
}
/// The land behind every page. The pictures are out of focus already, so nothing is blurred while the user scrolls. At night: one even colour.
struct Backdrop: View {
    @Environment(\.colorScheme) private var scheme
    var body: some View {
        GeometryReader { g in if scheme == .dark { Brand.page } else { Art(name: "glass_day").scaledToFill().frame(width: g.size.width, height: g.size.height).clipped() } }
            .ignoresSafeArea().accessibilityHidden(true)
    }
}
/// A page of grouped rows, as in the phone's own settings.
struct Page<Content: View>: View {
    let name: String
    @ViewBuilder let content: Content
    @Environment(\.colorScheme) private var scheme
    @Environment(\.accessibilityReduceTransparency) private var plain
    init(_ name: String, @ViewBuilder content: () -> Content) { self.name = name; self.content = content() }
    var body: some View {
        Form { Group { content }.listRowBackground(Brand.card.opacity(plain ? 1 : scheme == .dark ? 0.6 : 0.61)) }
            .font(.zev(17)).foregroundStyle(Brand.ink).tint(Brand.link)
            .scrollContentBackground(.hidden).scrollDismissesKeyboard(.interactively).background(Backdrop()).navigationTitle(name)
    }
}
/// A row that opens a page: what it is, what is behind it in a few words, and how it is set now. The same words as on Android.
struct Entry: View {
    let symbol: String, name: String, about: String
    var value = ""
    var body: some View {
        HStack(spacing: 13) {
            Image(systemName: symbol).font(.system(size: 16, weight: .medium)).foregroundStyle(Brand.link).frame(width: 36, height: 36)
                .background(Brand.link.opacity(0.1), in: RoundedRectangle(cornerRadius: 11, style: .continuous)).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 1) { Text(name).foregroundStyle(Brand.ink); Text(about).font(.zev(13)).foregroundStyle(Brand.soft) }
            Spacer(minLength: 6)
            if !value.isEmpty { Text(value).foregroundStyle(Brand.soft) }
        }.padding(.vertical, 5).contentShape(Rectangle()).accessibilityElement(children: .combine)
    }
}
/// The arrow a list draws by itself only for a link.
private struct Onward: View { var body: some View { Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(.tertiary) } }
func head(_ s: String) -> some View { Text(s).font(.zev(14, "Medium")).foregroundStyle(Brand.soft).textCase(nil) }
func note(_ s: String) -> some View { Text(s).font(.zev(13)).foregroundStyle(Brand.soft) }
/// A page of the site, opened in the browser.
private func site(_ name: String, _ page: String) -> some View { Link(name, destination: URL(string: "https://zev-voice.xyz/" + page)!) }
private struct MadeBy: View {
    @Environment(\.colorScheme) private var scheme
    var body: some View {
        HStack(spacing: 9) { Art(name: scheme == .dark ? "zevqora_night" : "zevqora_day").scaledToFit().frame(height: 22); Text("бүтээв").font(.zev(14, "Medium")).foregroundStyle(Brand.ink) }
            .accessibilityElement(children: .ignore).accessibilityLabel("ZEVQORA бүтээв").frame(maxWidth: .infinity).padding(.top, 6)
    }
}
private func title(_ s: String, _ size: CGFloat) -> some View { Text(s).font(.zev(size, "Bold")).tracking(-0.035 * size).foregroundStyle(Brand.ink).accessibilityAddTraits(.isHeader) }
func words(_ s: String, _ size: CGFloat = 16) -> some View { Text(s).font(.zev(size)).foregroundStyle(Brand.soft).fixedSize(horizontal: false, vertical: true) }

private struct TopBar: View {
    var step = 0
    var body: some View {
        HStack(spacing: 10) {
            ZevMark().fill(LinearGradient(colors: [Color(red: 0.357, green: 0.725, blue: 0.984), Color(red: 0.039, green: 0.518, blue: 0.941)], startPoint: .leading, endPoint: .trailing)).frame(width: 27, height: 31)
            title("Zev Voice", 20)
            Spacer()
            if step > 0 {
                HStack(spacing: 5) { ForEach(1..<7, id: \.self) { i in Capsule().fill(i <= step ? Brand.ink : Brand.soft.opacity(0.35)).frame(width: 4, height: i == step ? 26 : 10) } }
                    .animation(.voice, value: step).accessibilityElement(children: .ignore).accessibilityLabel("Алхам \(step), нийт 6")
            }
        }.frame(height: 44).padding(.horizontal, 6)
    }
}
/// What Zev is for, one line each, the same three on every device.
private func worth(_ first: String, _ rest: String) -> some View {
    HStack(alignment: .firstTextBaseline, spacing: 8) { Text(first).font(.zev(17, "Bold")).foregroundStyle(Brand.ink); Text(rest).font(.zev(17)).foregroundStyle(Brand.soft) }.accessibilityElement(children: .combine)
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
    @AppStorage("welcomed") private var welcomed = false
    @AppStorage("theme") private var theme = 0
    init() {
        let bar = UINavigationBarAppearance(), ink = UIColor(Brand.ink); bar.configureWithDefaultBackground()
        if let big = UIFont(name: "Onest-Bold", size: 34), let small = UIFont(name: "Onest-Medium", size: 17) { bar.largeTitleTextAttributes = [.font: big, .foregroundColor: ink, .kern: -1]; bar.titleTextAttributes = [.font: small, .foregroundColor: ink] }
        let edge = UINavigationBarAppearance(); edge.configureWithTransparentBackground(); edge.largeTitleTextAttributes = bar.largeTitleTextAttributes; edge.titleTextAttributes = bar.titleTextAttributes
        UINavigationBar.appearance().standardAppearance = bar; UINavigationBar.appearance().scrollEdgeAppearance = edge
    }
    var body: some View {
        ZStack { if !(welcomed || m.fromKeyboard) { Sky() }; if welcomed || m.fromKeyboard { Main() } else { Welcome { withAnimation(.settle) { welcomed = true } } } }
            .preferredColorScheme(theme == 1 ? .light : theme == 2 ? .dark : nil)
    }
}

/// First run. iOS does not tell an app whether its keyboard is on, so that step ends with a button.
private struct Welcome: View {
    @EnvironmentObject private var m: Model
    @Environment(\.scenePhase) private var scene
    let done: () -> Void
    @State private var step = UserDefaults.standard.integer(forKey: "openStep")
    @State private var trial = ""
    /// After the age: whether the keyboard may learn how they write. On when they come here, learned is nothing before they go on.
    @State private var aged = false
    @State private var learn = true
    /// And then whether the phone fetches Mongolian, so that two models listen.
    @State private var learned = false
    @State private var fetch = true
    /// Two switches have to be turned on: first the one film, then the other.
    @State private var film = 0
    var body: some View {
        if step == 4 {
            SignInPage(skip: next).onChange(of: m.email) { _, now in if now != nil { next() } }
        } else {
        VStack(spacing: 12) {
            TopBar(step: step)
            if step == 0 {
                VStack(alignment: .leading, spacing: 10) { Slogan(size: 44); VStack(alignment: .leading, spacing: 6) { worth("Ярь.", "Хэлснийг чинь бичнэ"); worth("Шив.", "Интернэтгүй ч ажиллана"); worth("«Зэв ээ».", "Засна, орчуулна, хариулна") } }
                    .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 6).padding(.top, 14)
            }
            // The screen that comes next, before it comes.
            if step == 2 || step > 4 {
                Film(scene: step == 6 ? 3 : step == 5 ? 2 : film).frame(maxWidth: .infinity, maxHeight: .infinity).id(step).transition(.opacity)
                    .task { while !Task.isCancelled, step == 2 { try? await Task.sleep(for: .seconds(5.4)); film = 1 - film } }
            } else { Temuge(pose: ["wink", "wink", "think", "listen", "wink", "happy"][step]).frame(maxWidth: .infinity, maxHeight: .infinity).id(step).transition(.scale(scale: 0.9).combined(with: .opacity)) }
            if step == 0 { Button("Эхлэх", action: next).buttonStyle(Press()) } else { Fit { Card { content } }.id(step).transition(.turn(back: false)) }
        }.padding(.horizontal, 16).padding(.bottom, 10)
            .onChange(of: scene) { _, now in if now == .active, step == 2 && Boards.on == true || step == 6 && Boards.first == true { next() } }
        }
    }
    private func next() {
        var n = step + 1
        if n == 3, m.shared.agreed == 1 { n = 4 }
        if n == 4, !m.configured || m.email != nil { n = 5 }
        if n == 6, Boards.first == true { n = 7 }
        if n > 6 { done() } else { withAnimation(.settle) { step = n } }
    }
    @ViewBuilder private var content: some View {
        switch step {
        case 1 where learned:
            title(Hearing.ask, 27); words(Hearing.why)
            Toggle("Монгол хэлийг татах, \(Voices.megabytes(m.voices.size("mn")))", isOn: $fetch).font(.zev(17)).frame(minHeight: 44)
            words(Net.shared.paid ? "Одоо мобайл дата ашиглаж байна. Дараа Wi-Fi дээр «Яриа таних горим» хэсгээс татаж болно." : "Хүлээх хэрэггүй, ард нь татна. «Яриа таних горим» хэсгээс устгаж болно.", 14)
            Button("Үргэлжлүүлэх") { m.shared.hearAsked = true; if fetch { m.getVoice("mn") }; next() }.buttonStyle(Press())
        case 1 where aged:
            title("Бичдэг маягийг чинь сурах уу?", 27); words(OwnPage.learns)
            Toggle("Хэв маягийг минь сур", isOn: $learn).font(.zev(17)).frame(minHeight: 44)
            words("Зөвхөн энэ утсанд шифрлэгдэж үлдэнэ. Чат хадгалахгүй, бусдын мессеж, нууц үг уншихгүй. Хүссэн үедээ «Хэв маяг» хэсгээс унтраана.", 14)
            Button("Үргэлжлүүлэх") { m.shared.learn = learn; if m.asksHear { fetch = !Net.shared.paid; withAnimation(.settle) { learned = true } } else { next() } }.buttonStyle(Press())
        case 1:
            title("Чи хэдэн настай вэ?", 27); words("Эможи, тэмдэг, Зэвийн бичих өнгө насанд чинь таарна. Зөвхөн энэ утсанд үлдэнэ.")
            Ages(large: true) { withAnimation(.settle) { aged = true } }
            Button("Алгасах") { withAnimation(.settle) { aged = true } }.font(.zev(16, "Medium")).foregroundStyle(Brand.link).frame(maxWidth: .infinity, minHeight: 44)
        case 2:
            title("Zev гараа асаая", 27)
            Steps(["Доорх товчийг дар", "«Keyboards» дээр дар", "«Zev Voice», «Allow Full Access» хоёрыг асаагаад «Allow» дар", "Энд буцаж ир"])
            Button("Тохиргоо нээх") { if let u = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(u) } }.buttonStyle(Press())
            Button("Асаасан, үргэлжлүүлэх", action: next).buttonStyle(Press(main: false))
        case 3:
            Consent { _ in next() }
        case 6:
            title("Бүх аппд Zev гаргая", 27)
            Steps(["Тохиргооны General → Keyboard → Keyboards нээ", "«Edit» дараад «Zev Voice»-ыг хамгийн дээр чир", "«Done» дар"])
            Button("Бэлэн боллоо", action: next).buttonStyle(Press())
        default:
            title("Zev гараа сонгоё", 27)
            Steps(["Доорх талбар дээр дар", "🌐 дээр удаан дараад «Zev Voice»-ыг сонго"])
            TextField("Энд дар…", text: $trial).font(.zev(18)).padding(15).background(Brand.field.opacity(0.85), in: RoundedRectangle(cornerRadius: Round.control, style: .continuous))
            // Asked where it is needed next: the keyboard cannot ask by itself.
            Button("Үргэлжлүүлэх") { Task { if m.shared.maySend { _ = await AVAudioApplication.requestRecordPermission() }; next() } }.buttonStyle(Press())
        }
    }
}

/// The phone's own list of keyboards, as far as it tells an app. Nil: it does not say, and then nothing is claimed.
/// The App Store lets an app read only what it wrote itself (reason CA92.1), so its build never looks.
enum Boards {
    static var on: Bool? {
        #if STORE
        return nil
        #else
        guard let all = UserDefaults.standard.object(forKey: "AppleKeyboards") as? [String], let me = Bundle.main.bundleIdentifier else { return nil }
        return all.contains { $0.hasPrefix(me) }
        #endif
    }
    /// Ours is at the top of that list. iOS has no "main keyboard": it opens the one used last, and this one comes before the others.
    static var first: Bool? {
        #if STORE
        return nil
        #else
        guard on == true, let all = UserDefaults.standard.object(forKey: "AppleKeyboards") as? [String], let me = Bundle.main.bundleIdentifier else { return nil }
        return all.first?.hasPrefix(me)
        #endif
    }
}
/// What to do, one short line for each tap.
private struct Steps: View {
    let all: [String]
    init(_ all: [String]) { self.all = all }
    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            ForEach(Array(all.enumerated()), id: \.offset) { i, what in
                HStack(alignment: .firstTextBaseline, spacing: 12) {
                    Text("\(i + 1)").font(.zev(15, "Bold")).foregroundStyle(Brand.on).frame(width: 28, height: 28).background(Brand.navy, in: Circle())
                    Text(what).font(.zev(17)).foregroundStyle(Brand.ink).fixedSize(horizontal: false, vertical: true)
                }.accessibilityElement(children: .combine)
            }
        }.frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Where speech and text go, by name, and the user's own yes or no before anything goes. The same words as on Android.
private struct Consent: View {
    @EnvironmentObject private var m: Model
    let then: (Bool) -> Void
    var body: some View {
        title("Дуу, бичвэрээ илгээхийг зөвшөөрөх үү?", 27)
        words("Зөвхөн товч дарсан үед чинь: ярьсан дуу, сонгосон бичлэг Google-ийн Gemini хиймэл оюунд, Зэвд өгсөн бичвэр, зураг Gemini эсвэл Anthropic-ийн Claude-д очно. Zev хадгалахгүй, Google үйлчилгээгээ сайжруулахад ашиглаж болно. Нууц зүйл бүү ярь.")
        Button("Зөвшөөрөх") { m.shared.agreed = 1; then(true) }.buttonStyle(Press())
        Button("Одоо биш") { m.shared.agreed = 2; m.stopLending(); then(false) }.font(.zev(16, "Medium")).foregroundStyle(Brand.link).frame(maxWidth: .infinity, minHeight: 44)
    }
}
/// The same page by itself, for whoever comes from the keyboard or the settings.
private struct ConsentPage: View {
    @EnvironmentObject private var m: Model
    var body: some View {
        VStack(spacing: 12) {
            Temuge(pose: "listen").frame(maxWidth: .infinity, maxHeight: .infinity)
            Fit { Card { Consent { yes in Task { if yes { _ = await AVAudioApplication.requestRecordPermission() }; m.asksConsent = false } } } }
        }.padding(18).background(Backdrop()).presentationDragIndicator(.visible)
    }
}

/// The account screen is shared by onboarding and the voice sheet. It never opens keyboard settings.
struct SignInPage: View {
    @Environment(\.colorScheme) private var scheme
    var skip: (() -> Void)? = nil
    var body: some View {
        GeometryReader { size in
            let hero = max(160, min(size.size.height * 0.48, size.size.height - 360))
            ScrollView {
                VStack(spacing: 0) {
                    VStack(spacing: 8) {
                        TopBar(step: skip == nil ? 0 : 4).padding(.horizontal, 16).padding(.top, 12)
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
                        .frame(width: size.size.width, height: hero + 45 + size.safeAreaInsets.top).clipped()
                        .offset(y: -size.safeAreaInsets.top).accessibilityHidden(true) // the sky reaches the top edge
                }
            }.scrollDismissesKeyboard(.interactively).background(Brand.card)
        }
    }
}

/// Google's own sign, drawn from its own outlines, as its rules ask of a button that signs in with it.
private struct GoogleMark: View {
    var body: some View {
        Canvas { c, size in
            let k = min(size.width, size.height) / 48
            func at(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: x * k, y: y * k) }
            func part(_ rgb: UInt32, _ draw: (inout Path) -> Void) {
                var p = Path(); draw(&p); p.closeSubpath()
                c.fill(p, with: .color(Color(red: Double(rgb >> 16 & 255) / 255, green: Double(rgb >> 8 & 255) / 255, blue: Double(rgb & 255) / 255)))
            }
            part(0x4285F4) { p in p.move(to: at(45.1, 24.5)); p.addCurve(to: at(44.7, 20), control1: at(45.1, 22.9), control2: at(45, 21.4)); p.addLine(to: at(24, 20)); p.addLine(to: at(24, 28.5)); p.addLine(to: at(35.8, 28.5)); p.addCurve(to: at(31.4, 35.2), control1: at(35.3, 31.3), control2: at(33.7, 33.6)); p.addLine(to: at(31.4, 40.7)); p.addLine(to: at(38.5, 40.7)); p.addCurve(to: at(45.1, 24.5), control1: at(42.7, 36.9), control2: at(45.1, 31.2)) }
            part(0x34A853) { p in p.move(to: at(24, 46)); p.addCurve(to: at(38.5, 40.7), control1: at(29.9, 46), control2: at(34.9, 44)); p.addLine(to: at(31.4, 35.2)); p.addCurve(to: at(24, 37.3), control1: at(29.4, 36.5), control2: at(26.9, 37.3)); p.addCurve(to: at(11.7, 28.3), control1: at(18.3, 37.3), control2: at(13.5, 33.4)); p.addLine(to: at(4.4, 28.3)); p.addLine(to: at(4.4, 34)); p.addCurve(to: at(24, 46), control1: at(8, 41.1), control2: at(15.4, 46)) }
            part(0xFBBC05) { p in p.move(to: at(11.7, 28.3)); p.addCurve(to: at(11, 24), control1: at(11.3, 27), control2: at(11, 25.5)); p.addCurve(to: at(11.7, 19.7), control1: at(11, 22.5), control2: at(11.3, 21.1)); p.addLine(to: at(11.7, 14)); p.addLine(to: at(4.4, 14)); p.addCurve(to: at(2, 24), control1: at(2.9, 17), control2: at(2, 20.4)); p.addCurve(to: at(4.4, 34), control1: at(2, 27.6), control2: at(2.9, 31)); p.addLine(to: at(11.7, 28.3)) }
            part(0xEA4335) { p in p.move(to: at(24, 10.7)); p.addCurve(to: at(32.4, 14), control1: at(27.2, 10.7), control2: at(30.1, 11.8)); p.addLine(to: at(38.7, 7.7)); p.addCurve(to: at(24, 2), control1: at(34.9, 4.2), control2: at(29.9, 2)); p.addCurve(to: at(4.4, 14), control1: at(15.4, 2), control2: at(8, 6.9)); p.addLine(to: at(11.7, 19.7)); p.addCurve(to: at(24, 10.7), control1: at(13.5, 14.6), control2: at(18.3, 10.7)) }
        }.accessibilityHidden(true)
    }
}
/// Google's own rules for this button: white (its near black is too dark on our evening blue), a thin grey line, its mark untouched.
private struct GooglePress: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        let shape = RoundedRectangle(cornerRadius: Round.control, style: .continuous)
        HStack(spacing: 12) { GoogleMark().frame(width: 20, height: 20); configuration.label }
            .font(.zev(17, "Medium")).foregroundStyle(Color(red: 0.12, green: 0.12, blue: 0.12)).frame(maxWidth: .infinity, minHeight: 56)
            .background(Color.white, in: shape).overlay { shape.strokeBorder(Color(red: 0.455, green: 0.467, blue: 0.459), lineWidth: 1) }
            .scaleEffect(configuration.isPressed ? 0.955 : 1).animation(.voice, value: configuration.isPressed)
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
    @State private var back = false
    @Environment(\.accessibilityReduceMotion) private var still
    private func change(_ to: Page) {
        password = ""; visible = false; m.problem = ""; back = to == .welcome || page == .reset
        withAnimation(still ? nil : .settle) { page = to }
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
                Button("Баталгаажуулсан") { m.confirm() }.buttonStyle(Press())
                TimelineView(.periodic(from: .now, by: 1)) { t in
                    let left = Int(m.again.timeIntervalSince(t.date).rounded(.up))
                    Button(left > 0 ? "Дахин илгээх (\(left))" : "Дахин илгээх", action: m.sendLink).buttonStyle(Press(main: false)).disabled(left > 0).monospacedDigit()
                }
                link("Өөр имэйл ашиглах") { change(.register); m.signOut() }
                Leave().font(.zev(15, "Medium")).frame(minHeight: 44)
            } else if page == .welcome {
                title("Бүртгэл", 26)
                words("Ярьж бичихэд хэрэгтэй.\nГараар бичихэд хэрэггүй.", 15).padding(.bottom, 8)
                note
                if m.google { Button("Google-ээр үргэлжлүүлэх") { m.enterGoogle() }.buttonStyle(GooglePress()) }
                Button("Имэйлээр бүртгүүлэх") { change(.register) }.buttonStyle(Press())
                link("Бүртгэлтэй юу?  Нэвтрэх") { change(.login) }
            } else { form.id(page).transition(.turn(back: back)) }
        }.multilineTextAlignment(.center).frame(maxWidth: .infinity)
        .task { await m.lookForGoogle() }
        .onChange(of: scene) { _, now in if now == .active { m.confirm(quietly: true) } }
    }
    private var form: some View {
        VStack(alignment: .leading, spacing: 10) {
            Button { change(page == .reset ? .login : .welcome) } label: { HStack(spacing: 5) { Image(systemName: "chevron.left").font(.system(size: 14, weight: .semibold)); Text("Буцах") } }.font(.zev(15, "Medium")).foregroundStyle(Brand.link).frame(minHeight: 44)
            title(page == .register ? "Бүртгэл үүсгэх" : page == .login ? "Имэйлээр нэвтрэх" : "Нууц үг сэргээх", 24)
            if page == .reset { words("Нууц үг солих холбоос авах имэйл хаягаа оруулна уу.", 15) }
            words("Имэйл хаяг", 14)
            box(HStack {
                TextField("ner@example.com", text: $address).keyboardType(.emailAddress).textContentType(.username).textInputAutocapitalization(.never).autocorrectionDisabled().accessibilityLabel("Имэйл хаяг")
            })
            if page != .reset {
                words("Нууц үг", 14)
                box(HStack {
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
                Button("Холбоос авах") { go(.reset) }.buttonStyle(Press()).disabled(m.sending)
            } else if page == .register {
                Button("Бүртгүүлэх") { go(.create) }.buttonStyle(Press())
                link("Бүртгэлтэй юу?  Нэвтрэх") { change(.login) }
            } else {
                Button("Нэвтрэх") { go(.signIn) }.buttonStyle(Press()).disabled(password.isEmpty)
                link("Шинээр бүртгүүлэх") { change(.register) }
            }
        }.multilineTextAlignment(.leading)
    }
    private func link(_ label: String, _ action: @escaping () -> Void) -> some View {
        Button(label, action: action).font(.zev(15, "Medium")).foregroundStyle(Brand.link).frame(minHeight: 44)
    }
    @ViewBuilder private var note: some View { if !m.problem.isEmpty { Text(m.problem).font(.zev(14, "Medium")).foregroundStyle(Brand.link) } }
    private func box(_ field: some View) -> some View {
        field.font(.zev(16)).padding(.horizontal, 14).frame(minHeight: 54).background(Brand.field, in: RoundedRectangle(cornerRadius: Round.control, style: .continuous))
    }
}

private enum SectionPage: Int, CaseIterable {
    case home, keyboard, style, settings
    var label: String { ["Нүүр", "Гар", "Хэв маяг", "Тохиргоо"][rawValue] }
    var symbol: String { ["house", "keyboard", "pencil", "gearshape"][rawValue] }
}

private struct Main: View {
    @EnvironmentObject private var m: Model
    @State private var tab = SectionPage(rawValue: UserDefaults.standard.integer(forKey: "openTab")) ?? .home
    @State private var tour: Tour.Start?
    var body: some View {
        TabView(selection: $tab) {
            home.tabItem { Label(SectionPage.home.label, systemImage: SectionPage.home.symbol) }.tag(SectionPage.home)
            NavigationStack { KeyboardTab() }.tabItem { Label(SectionPage.keyboard.label, systemImage: SectionPage.keyboard.symbol) }.tag(SectionPage.keyboard)
            NavigationStack { StyleTab() }.tabItem { Label(SectionPage.style.label, systemImage: SectionPage.style.symbol) }.tag(SectionPage.style)
            NavigationStack { SettingsTab { tour = .init(scene: 0) } }.tabItem { Label(SectionPage.settings.label, systemImage: SectionPage.settings.symbol) }.tag(SectionPage.settings)
        }
        .tint(Brand.link).sensoryFeedback(.selection, trigger: tab)
        .onChange(of: m.showPlans, initial: true) { _, show in if show { tour = nil; tab = .settings } }
        .onChange(of: m.brought, initial: true) { _, n in if n > 0 { tour = nil; tab = .keyboard } }
        .onChange(of: m.lending) { _, active in if active { tour = nil; tab = .home } }
        .sheet(item: $tour) { Tour(at: $0.scene) }
        .sheet(isPresented: $m.asksConsent) { ConsentPage() }
        .onChange(of: m.email, initial: true) { _, _ in m.askConsent() }
    }
    private var home: some View {
        ScrollView {
            VStack(spacing: 14) {
                HStack(spacing: 10) {
                    TopBar()
                    Button { tour = .init(scene: 0) } label: { Image(systemName: "questionmark").font(.system(size: 17, weight: .semibold)).foregroundStyle(Brand.ink).frame(width: 44, height: 44).modifier(Glass(round: 22)) }.accessibilityLabel("Заавар")
                }
                Home(open: { tab = $0 }, tour: { tour = .init(scene: $0) })
                MadeBy()
            }.padding(18).background(alignment: .top) { Land() }
        }.scrollDismissesKeyboard(.interactively).background(Backdrop())
    }
}

/// How it is done, step by step, with a film for each step.
struct Tour: View {
    struct Start: Identifiable { let scene: Int; var id: Int { scene } }
    @State var at: Int
    @State private var back = false
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var still
    private func go(_ by: Int) { back = by < 0; withAnimation(still ? nil : .settle) { at += by } }
    var body: some View {
        let last = at == Film.scenes.count - 1
        VStack(spacing: 14) {
            HStack { title("Заавар", 24); Spacer(); Button("Хаах") { dismiss() }.font(.zev(16, "Medium")).frame(minHeight: 44) }
            Film(scene: at).frame(maxWidth: .infinity, maxHeight: .infinity)
            Fit { Card {
                Text("\(at + 1) / \(Film.scenes.count)").font(.zev(14, "Medium")).foregroundStyle(Brand.link).contentTransition(.numericText())
                VStack(alignment: .leading, spacing: 12) { title(Film.scenes[at].title, 24); words(Film.scenes[at].text) }.id(at).transition(.turn(back: back))
                if at < 2 { Button("Тохиргоо нээх") { if let u = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(u) } }.font(.zev(16, "Medium")).foregroundStyle(Brand.link).frame(minHeight: 40) }
                HStack(spacing: 8) {
                    if at > 0 { Button("Өмнөх") { go(-1) }.buttonStyle(Press(main: false)) }
                    Button(last ? "Ойлголоо" : "Дараах") { if last { dismiss() } else { go(1) } }.buttonStyle(Press())
                }
            } }
        }.padding(18).background(Backdrop()).presentationDragIndicator(.visible)
    }
}

/// The picture, or the first letter of the address.
private struct FaceView: View {
    @EnvironmentObject private var m: Model
    let side: CGFloat
    var body: some View {
        ZStack {
            if let f = m.face { Image(uiImage: f).resizable().scaledToFill() } else {
                Brand.face
                if let e = m.email?.first { Text(String(e).uppercased()).font(.zev(side * 0.42, "Bold")).foregroundStyle(Brand.ink) } else { Image(systemName: "person.fill").font(.system(size: side * 0.42)).foregroundStyle(Brand.ink) }
            }
        }.frame(width: side, height: side).clipShape(Circle())
            .accessibilityHidden(true)
    }
}
private struct Person: View {
    @EnvironmentObject private var m: Model
    var large = false
    var body: some View {
        HStack(spacing: 14) {
            FaceView(side: large ? 72 : 54)
            VStack(alignment: .leading, spacing: 2) {
                title(m.email.map { String($0.prefix { $0 != "@" }) } ?? "Нэвтрээгүй байна", 20).lineLimit(1)
                words(m.email ?? "Дуугаар бичихэд бүртгэл хэрэгтэй", 14).lineLimit(m.email == nil ? 2 : 1).truncationMode(.middle)
            }
            Spacer(minLength: 0)
        }.accessibilityElement(children: .combine)
    }
}
/// How much may still be spoken this month. The first thing on the first screen, so that it never ends by surprise.
private struct Left: View {
    @EnvironmentObject private var m: Model
    @Environment(\.scenePhase) private var scene
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                title(m.usage?.amount ?? "–", 32).contentTransition(.numericText()).animation(.settle, value: m.usage); Spacer()
                if !Channel.store, let u = m.usage { Text(u.name).font(.zev(14, "Bold")).foregroundStyle(Brand.on).padding(.horizontal, 14).padding(.vertical, 6).background(Brand.navy, in: Capsule()) }
            }
            Amount(usage: m.usage)
            words(m.usage?.rest ?? "Интернэтэд холбогдоход харагдана.", 14)
            if let u = m.usage {
                if let taste = u.zevLine { words(taste, 14) }
                if let next = u.next, u.zevLine != nil || u.low { Button(next + " үзэх") { m.showPlans = true }.buttonStyle(Press(main: false)).padding(.top, 6) }
            }
        }
        .onAppear { m.refreshUsage(); Task { await m.share() } }.onChange(of: scene) { _, now in if now == .active { m.refreshUsage(); m.settle(tell: false); Task { await m.share() } } }
    }
}

/// Who is signed in, what is left, a field to try the keyboard, and how it is done.
private struct Home: View {
    @EnvironmentObject private var m: Model
    let open: (SectionPage) -> Void, tour: (Int) -> Void
    @State private var trial = ""
    @State private var login = false
    @State private var asksAge = false
    @State private var asksLearn = false
    @State private var asksHear = false
    var body: some View {
        if m.lending { Lending() } else { Temuge(pose: m.email == nil ? "wink" : "happy").frame(height: 150).arrive(0) }
        if m.configured {
            Card {
                if m.email != nil { Button { open(.settings) } label: { Person() }.buttonStyle(.plain); Left() }
                else { Person(); Button("Нэвтрэх") { login = true }.buttonStyle(Press()) }
                if !m.problem.isEmpty { words(m.problem, 14) }
            }.arrive(1).sheet(isPresented: $login) { SignInPage() }.onChange(of: m.email) { _, now in if now != nil { login = false } }
        }
        if m.configured, m.email != nil { MicNeeded() }
        NotFirst { tour(3) }
        #if !STORE
        NewVersion()
        #endif
        Showing(open: tour).arrive(2)
        Card {
            title("Гараа шалгах", 20)
            TextField("Энд дараад бич, эсвэл ярь…", text: $trial, axis: .vertical).font(.zev(18)).lineLimit(2...6).padding(15).background(Brand.field.opacity(0.85), in: RoundedRectangle(cornerRadius: Round.control, style: .continuous))
            Button("Гараа яаж солих вэ?") { tour(Boards.on == false ? 0 : 2) }.font(.zev(16, "Medium")).foregroundStyle(Brand.link).frame(minHeight: 44)
        }.arrive(3)
        Color.clear.frame(height: 0).onAppear { asksAge = m.shared.age == 0; asksLearn = !m.shared.learnAsked; asksHear = m.asksHear }
        if asksLearn {
            Card {
                title("Бичдэг маягийг чинь сурах уу?", 20); words(OwnPage.learns); words("Зөвхөн энэ утсанд үлдэнэ.", 14)
                Button("Тийм, сур") { m.shared.learn = true; withAnimation(.settle) { asksLearn = false } }.buttonStyle(Press())
                Button("Үгүй") { m.shared.learn = false; withAnimation(.settle) { asksLearn = false } }.font(.zev(16, "Medium")).foregroundStyle(Brand.link).frame(maxWidth: .infinity, minHeight: 44)
            }
        }
        if asksHear, !asksLearn {
            Card {
                title(Hearing.ask, 20); words(Hearing.why)
                Button("Монгол хэлийг татах, \(Voices.megabytes(m.voices.size("mn")))") { m.shared.hearAsked = true; m.getVoice("mn"); withAnimation(.settle) { asksHear = false } }.buttonStyle(Press())
                Button("Үгүй") { m.shared.hearAsked = true; withAnimation(.settle) { asksHear = false } }.font(.zev(16, "Medium")).foregroundStyle(Brand.link).frame(maxWidth: .infinity, minHeight: 44)
            }
        }
        if asksAge { Card { title("Чи хэдэн настай вэ?", 20); words("Эможи, тэмдэг насанд чинь таарна. Зөвхөн энэ утсанд үлдэнэ.", 14); Ages {} } }
    }
}
/// How it is used, right on the first page: one film after another, by itself. A tap opens the whole guide there.
private struct Showing: View {
    let open: (Int) -> Void
    @State private var at = 0
    @Environment(\.accessibilityReduceMotion) private var still
    private static let daily = [4, 5, 6, 3]
    var body: some View {
        let scene = Self.daily[at]
        Button { open(scene) } label: {
            Card {
                title("Яаж ашиглах вэ?", 20)
                Film(scene: scene).frame(height: 240)
                VStack(alignment: .leading, spacing: 12) {
                    title(Film.scenes[scene].title, 18)
                    words(Film.scenes[scene].text).frame(maxWidth: .infinity, minHeight: 88, alignment: .topLeading)
                }.id(scene).transition(.turn(back: false))
            }.contentShape(Rectangle())
        }.buttonStyle(.plain).accessibilityElement(children: .combine).accessibilityAddTraits(.isButton)
            .task { while !Task.isCancelled { try? await Task.sleep(for: .seconds(5.4)); if !Task.isCancelled { withAnimation(still ? nil : .settle) { at = (at + 1) % Self.daily.count } } } }
    }
}
/// Another tap takes it back.
private struct Ages: View {
    @EnvironmentObject private var m: Model
    var large = false
    let then: () -> Void
    @State private var now = 0
    private static let names = ["13–17", "18–24", "25–39", "40+"]
    /// In the App Store the app is for people of 18 and more, as Google asks of an app that uses Gemini.
    private static let youngest = Channel.store ? 2 : 1
    var body: some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: large ? 2 : 5 - Self.youngest), spacing: 8) {
            ForEach(Self.youngest..<5, id: \.self) { n in
                let on = now == n
                Button { withAnimation(.settle) { now = on && !large ? 0 : n }; m.shared.age = now; then() } label: {
                    Text(Self.names[n - 1]).font(.zev(large ? 18 : 15, "Medium")).frame(maxWidth: .infinity, minHeight: large ? 58 : 46)
                        .foregroundStyle(on ? Brand.on : Brand.ink).background(on ? Brand.navy : Brand.field, in: RoundedRectangle(cornerRadius: Round.control, style: .continuous))
                }.buttonStyle(.plain).accessibilityAddTraits(on ? .isSelected : [])
            }
        }.onAppear { now = m.shared.age }
    }
}

/// Shown only while the phone does not let us hear. A keyboard cannot ask for the microphone, so it is asked for here, once.
private struct MicNeeded: View {
    @EnvironmentObject private var m: Model
    @Environment(\.scenePhase) private var scene
    @State private var now = AVAudioApplication.shared.recordPermission
    var body: some View {
        Group {
            if now != .granted, m.shared.maySend {
                Card {
                    title("Микрофоныг зөвшөөр", 20)
                    words(now == .denied ? "Микрофон хаалттай байна. Тохиргооноос Microphone-ыг асаа." : "Нэг удаа зөвшөөрвөл дараа нь гараасаа шууд ярина.")
                    Button(now == .denied ? "Тохиргоо нээх" : "Зөвшөөрөх") {
                        if now == .denied { if let u = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(u) } }
                        else { Task { _ = await AVAudioApplication.requestRecordPermission(); look() } }
                    }.buttonStyle(Press())
                }.arrive(2)
            }
        }.onChange(of: scene) { _, _ in look() }.onChange(of: m.asksConsent) { _, _ in look() }
    }
    private func look() { now = AVAudioApplication.shared.recordPermission }
}
/// Another keyboard stands above ours in the phone's list. Shown only when the phone says so.
private struct NotFirst: View {
    @Environment(\.scenePhase) private var scene
    let show: () -> Void
    @State private var first = Boards.first
    var body: some View {
        Group { if first == false { Card { title("Бүх аппд Zev гаргая", 20); words("Одоо жагсаалтын эхэнд өөр гар байна."); Button("Яаж хийхийг үзэх", action: show).buttonStyle(Press(main: false)) }.arrive(2) } }
            .onChange(of: scene) { _, now in if now == .active { first = Boards.first } }
    }
}
#if !STORE
/// A newer version is on our site. Apple lets no app outside the App Store install itself, so this shows the way.
private struct NewVersion: View {
    @EnvironmentObject private var m: Model
    var body: some View {
        if let v = m.newer {
            Card {
                title("Шинэ хувилбар \(v)", 20)
                words("App Store-д ортол iPhone аппыг компьютераас шинэчилнэ. Одоогийнхоо дээр суулгавал тохиргоо чинь үлдэнэ.", 14)
                Link(destination: URL(string: "https://zev-voice.xyz/iphone")!) { Text("Хэрхэн шинэчлэх вэ") }.buttonStyle(Press(main: true))
            }
        } else { Color.clear.frame(height: 0).task { await m.lookForNew() } }
    }
}
#endif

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
            words("Микрофон нээлттэй, дэлгэцийн дээр улбар шар цэг харагдана. Гар дээр дарсан үед л дуу бичнэ. \(Int(Model.patience / 60)) минут ашиглахгүй бол өөрөө унтарна.", 13)
            Button("Микрофоныг унтраах") { m.stopLending() }.buttonStyle(Press(main: false))
        }
    }
}

private struct StyleTab: View {
    @EnvironmentObject private var m: Model
    @State private var tone = 0
    @State private var learn = false
    @State private var known = false
    #if DEBUG
    @State private var sample = UserDefaults.standard.bool(forKey: "openAbout")
    #endif
    private static let tones = ["Ярьсан хэвээр", "Цэгцэлсэн", "Төгсгөлийн цэггүй"]
    private static let samples = ["Маргааш арван цагт уулзъя.", "Маргааш 10 цагт уулзъя.", "Маргааш арван цагт уулзъя"]
    var body: some View {
        Page("Хэв маяг") {
            Section {
                ForEach(0..<3, id: \.self) { n in
                    Button { withAnimation(.voice) { tone = n }; m.shared.tone = n } label: {
                        HStack { Text(Self.tones[n]).foregroundStyle(Brand.ink); Spacer(); if tone == n { Image(systemName: "checkmark").fontWeight(.semibold).transition(.scale(scale: 0.4).combined(with: .opacity)) } }.contentShape(Rectangle())
                    }.accessibilityAddTraits(tone == n ? .isSelected : [])
                }
            } header: { head("Таны яриаг яаж бичих вэ?") } footer: { note("Жишээ: " + Self.samples[tone]) }
            Section {
                NavigationLink { AboutPage() } label: { Entry(symbol: "person", name: "Миний тухай", about: "Zev чамайг таньж бичнэ", value: known ? "✓" : "") }
                NavigationLink { OwnPage() } label: { Entry(symbol: "pencil.line", name: "Бичдэгээс минь сур", about: "Чиний чатын хэв маягаар бичнэ", value: learn ? "Асаалттай" : "") }
                NavigationLink { SnippetsPage() } label: { Entry(symbol: "text.bubble", name: "Товч үг", about: "Цөөн үг хэлэхэд бүтэн бичвэр орно", value: count(m.shared.snippets.all.count)) }
                NavigationLink { WordsPage() } label: { Entry(symbol: "book.closed", name: "Миний үгс", about: "Нэр, нэр томьёог зөв бичнэ", value: count(m.shared.words.pairs.count)) }
            }
        }.onAppear { tone = min(2, max(0, m.shared.tone)); learn = m.shared.learn; known = !m.shared.about.isEmpty }
        #if DEBUG
        .navigationDestination(isPresented: $sample) { AboutPage() } // `-openAbout 1`, for the picture ios.yml takes
        #endif
    }
    private func count(_ n: Int) -> String { n > 0 ? String(n) : "" }
}
/// Who the user is and how they write: typed here, or brought from the assistant that knows them. It goes along only when Zev writes.
private struct AboutPage: View {
    @EnvironmentObject private var m: Model
    @Environment(\.openURL) private var openURL
    @State private var known = ""
    @State private var text = ""
    /// The question was taken to the user's assistant; they come back with the answer.
    @State private var asked = false
    @State private var said = ""
    @Environment(\.scenePhase) private var phase
    /// Their assistant sent this text through the link.
    @State private var came = false
    var body: some View {
        Page("Миний тухай") {
            AboutCard(text: $text, known: known, asked: asked, said: said, came: came, take: take, bring: bring) { now in
                m.shared.about = now; known = m.shared.about; text = known; asked = false; said = known == now ? "" : "Хадгалж чадсангүй"
                if known == now { read() }
            } leave: { text = known; read() }
        }.navigationBarTitleDisplayMode(.inline).onAppear { if text.isEmpty { known = m.shared.about; text = known } }
            .task(id: phase) { // also when they come back from their assistant
                guard phase == .active, !came, let new = await m.came(), !came, text == known else { return }
                came = true; if new == known { read() } else { text = new; said = "" }
            }
    }
    private func read() { if came { came = false; m.cameRead() } }
    private func take(_ address: String) { UIPasteboard.general.string = About.ask; asked = true; said = ""; if let url = URL(string: address) { openURL(url) } }
    private func bring() { if let answer = About.brought(UIPasteboard.general.string) { text = answer; said = "" } else { said = "Эхлээд хариугаа хуулаарай" } }
}
struct AboutCard: View {
    @Binding var text: String
    let known: String, asked: Bool, said: String
    var came = false
    let take: (String) -> Void, bring: () -> Void, keep: (String) -> Void
    var leave: () -> Void = {}
    private var now: String { text.trimmingCharacters(in: .whitespacesAndNewlines) }
    var body: some View {
        Section {
            VStack(alignment: .leading, spacing: 14) {
                words(now.isEmpty ? asked ? About.copied : About.why : came ? About.came : About.why)
                if now.isEmpty {
                    if asked { Button(About.paste, action: bring).buttonStyle(Press()) }
                    else { HStack(spacing: 8) { ForEach(About.who, id: \.0) { who in Button(who.0) { take(who.1) }.buttonStyle(Press(main: false)).lineLimit(1).minimumScaleFactor(0.7) } } }
                }
                TextField(About.hint, text: $text, axis: .vertical).lineLimit(5...14).padding(14).background(Brand.field, in: RoundedRectangle(cornerRadius: Round.control, style: .continuous))
                    .onChange(of: text) { _, new in if new.unicodeScalars.count > About.longest { text = About.cut(new) } }
                if !now.isEmpty, now != known { Button("Хадгалах") { keep(now) }.buttonStyle(Press()); if came { Button("Болих", action: leave).buttonStyle(Press(main: false)) } }
                else if !known.isEmpty { Button("Устгах") { keep("") }.buttonStyle(Press(main: false)) }
                if !said.isEmpty { words(said, 14) }
            }.padding(.vertical, 6)
        } footer: { note(About.place) }
    }
}
private struct OwnPage: View {
    static let learns = "«байна» гэдгийг bna гэж бичдэг бол Zev ч бас тэгж бичдэг болно."
    @EnvironmentObject private var m: Model
    @State private var learn = false
    @State private var forgotten = false
    var body: some View {
        Page("Бичдэгээс минь сур") {
            Section {
                Toggle("Хэв маягийг минь сур", isOn: $learn).onChange(of: learn) { _, on in m.shared.learn = on }
                VStack(alignment: .leading, spacing: 10) { Text("Нас"); Ages {} }.padding(.vertical, 4)
                Button(forgotten ? "Гар дараа нээгдэхэд арилна" : "Сурсныг арилгах") { m.shared.wipes += 1; forgotten = true }.disabled(forgotten)
            } footer: { note("«байна» гэдгийг bna эсвэл baina гэж бичдэгийг тань сурна. Нас: эможи, тэмдэг, Зэвийн бичих хариу тохирно. Бүгд энэ утсанд үлдэнэ. Чат хадгалахгүй, бусдын мессежийг уншихгүй.") }
        }.navigationBarTitleDisplayMode(.inline).onAppear { learn = m.shared.learn }
    }
}

/// Names and terms: the recognizer gets them as a hint, and what it still hears wrong is written the user's way.
private struct WordsPage: View {
    @EnvironmentObject private var m: Model
    @State private var all = Words()
    @State private var write = ""
    @State private var heard = ""
    var body: some View {
        Page("Миний үгс") {
            Section {
                TextField("Зөв бичлэг: Claude", text: $write).autocorrectionDisabled().textInputAutocapitalization(.never)
                TextField("Буруу сонсдог бол: клауд", text: $heard).autocorrectionDisabled().textInputAutocapitalization(.never)
                Button("Нэмэх") { if all.add(heard, write) { m.shared.words = all; write = ""; heard = "" } }.disabled(write.isEmpty)
            } footer: { note("Нэр, нэр томьёогоо нэг удаа зааж өг. Ярихад чинь таних систем эдгээрийг анхаарна.") }
            if !all.pairs.isEmpty {
                Section {
                    ForEach(all.pairs, id: \.self) { p in
                        HStack { Text(p.heard == p.write ? p.write : "\(p.heard) → \(p.write)"); Spacer(); Button { all.remove(p); m.shared.words = all } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(Brand.soft.opacity(0.6)) }.buttonStyle(.borderless).accessibilityLabel("\(p.write), арилгах") }
                    }
                }
            }
        }.navigationBarTitleDisplayMode(.inline).onAppear { all = m.shared.words }.onChange(of: m.lists) { all = m.shared.words }.onChange(of: all) { _, now in if now != m.shared.common?.own { Task { await m.share() } } }
    }
}

/// Said for short, written in full.
private struct SnippetsPage: View {
    @EnvironmentObject private var m: Model
    @State private var all = Snippets()
    @State private var say = ""
    @State private var full = ""
    var body: some View {
        Page("Товч үг") {
            Section {
                TextField("Ингэж хэлнэ: миний хаяг", text: $say).autocorrectionDisabled().textInputAutocapitalization(.never)
                TextField("Энэ орно: Сүхбаатар дүүрэг, 1-р хороо…", text: $full, axis: .vertical).lineLimit(1...5)
                Button("Нэмэх") { if all.add(say, full) { m.shared.snippets = all; say = ""; full = "" } }.disabled(say.isEmpty || full.isEmpty)
            } footer: { note("Богинохон хэлэхэд бүтэн бичвэр орно: «миний хаяг» гэхэд хаяг чинь. Таних системд явуулахгүй.") }
            if !all.all.isEmpty {
                Section {
                    ForEach(all.all, id: \.self) { one in
                        HStack { Text("\(one.say) → \(one.write)").lineLimit(1); Spacer(); Button { all.remove(one); m.shared.snippets = all } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(Brand.soft.opacity(0.6)) }.buttonStyle(.borderless).accessibilityLabel("\(one.say), арилгах") }
                    }
                }
            }
        }.navigationBarTitleDisplayMode(.inline).onAppear { all = m.shared.snippets }.onChange(of: m.lists) { all = m.shared.snippets }.onChange(of: all) { _, now in if now != m.shared.common?.short { Task { await m.share() } } }
    }
}

/// A short menu. One subject is behind each row.
private struct KeyboardTab: View {
    @EnvironmentObject private var m: Model
    @State private var look = 0
    @State private var solid = 0.6
    @State private var dim = Picture.dim
    @State private var form = KeyForm()
    @State private var photo: UIImage?
    @State private var sample = UserDefaults.standard.bool(forKey: "openHearing")
    var body: some View {
        Page("Гар") {
            Section {
                LookPreview(theme: Theme.number(look), photo: photo, dark: m.shared.photoDark, solid: solid, dim: dim, form: form)
                    .listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
            }
            Section {
                NavigationLink { LookPage() } label: { Entry(symbol: "drop", name: "Загвар", about: "Өнгө, өөрийн зураг", value: photo != nil ? "Зураг" : Theme.number(look)?.name ?? KeyForm.makes[form.make]) }
                NavigationLink { KeysPage() } label: { Entry(symbol: "keyboard", name: "Товч ба байрлал", about: "Хэлбэр, өндөр, байрлал") }
            }
            Section {
                NavigationLink { TypingPage() } label: { Entry(symbol: "character.cursor.ibeam", name: "Бичих", about: "Автомат засвар, үгийн санал") }
                NavigationLink { SpeakingPage() } label: { Entry(symbol: "mic", name: "Ярих", about: "Шууд оруулах, микрофон") }
                if Hearing.can { NavigationLink { HearingPage(getting: m.getting) } label: { Entry(symbol: "ear", name: Hearing.name, about: "Интернэттэй, интернэтгүй", value: Hearing.modes[m.shared.hear.rawValue].name) } }
                if m.configured { Button { m.showsRecording = true } label: { HStack { Entry(symbol: "waveform", name: RecordingPage.name, about: "Дуут мессеж, бичлэгийн файл"); Onward() } } }
                NavigationLink { FeelPage() } label: { Entry(symbol: "speaker.wave.2", name: "Дуу, чичиргээ", about: "Товч дарах, ярих үед") }
            }
        }.onAppear { look = m.shared.look; solid = m.shared.solid; dim = m.shared.dim; form = m.shared.form; photo = m.shared.photo > 0 ? m.shared.photoFile.flatMap { UIImage(contentsOfFile: $0.path) } : nil }
        .navigationDestination(isPresented: $sample) { HearingPage(getting: m.getting) } // `-openHearing 1`, for the picture ios.yml takes
        .navigationDestination(isPresented: $m.showsRecording) { RecordingPage(recording: m.recording) }
    }
}
private struct TypingPage: View {
    @EnvironmentObject private var m: Model
    @State private var correct = true
    @State private var suggest = true
    @State private var capitals = true
    @State private var slide = true
    @State private var copied = true
    var body: some View {
        Page("Бичих") {
            Section {
                Toggle("Автомат засвар", isOn: $correct).onChange(of: correct) { _, on in m.shared.correct = on }
                Toggle("Үг санал болгох", isOn: $suggest).onChange(of: suggest) { _, on in m.shared.suggest = on }
                Toggle("Том үсгээр эхлүүлэх", isOn: $capitals).onChange(of: capitals) { _, on in m.shared.capitals = on }
            } footer: { note("Автомат засвар: EN гар дээр «Кирилл» сонгосон үед зай дарахад sain → сайн болно.") }
            Section { Toggle("Гулсуулж бичих", isOn: $slide).onChange(of: slide) { _, on in m.shared.slide = on } } footer: { note("Хуруугаа авалгүй үсгүүдээр нь гулсуулахад үг гарна.") }
            Section { Toggle("Хуулсныг санах", isOn: $copied).onChange(of: copied) { _, on in m.shared.copied = on } } footer: { note("Хуулсны дараа гар дээр «Буулгах», «Хариулах» товч гарна. Товч дартал уншихгүй. iPhone асуувал «Allow Paste» дар. Тохиргоо → Zev Voice → Paste from Other Apps → Allow гэвэл дахин асуухгүй.") }
        }.navigationBarTitleDisplayMode(.inline).onAppear { copied = m.shared.copied; correct = m.shared.correct; suggest = m.shared.suggest; capitals = m.shared.capitals; slide = m.shared.slide }
    }
}
private struct SpeakingPage: View {
    @EnvironmentObject private var m: Model
    @State private var direct = true
    var body: some View {
        Page("Ярих") {
            Section { Toggle("Шууд оруулах", isOn: $direct).onChange(of: direct) { _, on in m.shared.direct = on } } footer: { note("Унтраавал бичвэрийг эхлээд үзүүлнэ. «Оруулах» дарахад орно.") }
            Section { Button("Утасны тохиргоо нээх") { if let u = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(u) } } } footer: { note("Гар асаах, «Allow Full Access», микрофон эндээс.") }
        }.navigationBarTitleDisplayMode(.inline).onAppear { direct = m.shared.direct }
    }
}
private struct FeelPage: View {
    @EnvironmentObject private var m: Model
    @AppStorage("sounds") private var sounds = true
    @State private var haptics = true
    var body: some View {
        Page("Дуу, чичиргээ") {
            Section {
                Toggle("Товч дарахад чичрэх", isOn: $haptics).onChange(of: haptics) { _, on in m.shared.haptics = on }
                Toggle("Ярианы дуу", isOn: $sounds)
            }
        }.navigationBarTitleDisplayMode(.inline).onAppear { haptics = m.shared.haptics }
    }
}
/// The keyboard's own look, with the keyboard drawn above the choices.
private struct LookPage: View {
    @EnvironmentObject private var m: Model
    @State private var look = 0
    @State private var photo: UIImage?
    @State private var picked: PhotosPickerItem?
    @State private var solid = 0.6
    @State private var dim = Picture.dim
    @State private var form = KeyForm()
    @State private var photoNote = ""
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
    var body: some View {
        Page("Загвар") {
            Section {
                LookPreview(theme: Theme.number(look), photo: photo, dark: m.shared.photoDark, solid: solid, dim: dim, form: form)
                    .onChange(of: picked) { _, item in if let item { picked = nil; Task { await keep(item) } } }
                    .listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
            }
            Section {
                VStack(alignment: .leading, spacing: 10) {
                    let ask = Channel.store ? "Ямар гар байх вэ?" : "Аль гар шиг байх вэ?"
                    Text(ask)
                    Picker(ask, selection: $form.make) { ForEach(0..<3, id: \.self) { n in Text(KeyForm.makes[n]).tag(n) } }.pickerStyle(.segmented).labelsHidden()
                }.padding(.vertical, 4)
                VStack(alignment: .leading, spacing: 10) {
                    Text("Үсгийн фонт")
                    Picker("Үсгийн фонт", selection: $form.font) { ForEach(0..<3, id: \.self) { n in Text(KeyForm.fonts[n]).tag(n) } }.pickerStyle(.segmented).labelsHidden()
                }.padding(.vertical, 4)
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(alignment: .top, spacing: 14) {
                        PhotosPicker(selection: $picked, matching: .images) { LookFace(name: "Зураг", on: photo != nil) { PhotoFace(photo: photo) } }.buttonStyle(.plain)
                        ForEach(0...Theme.all.count, id: \.self) { n in LookButton(theme: Theme.number(n), make: form.make, on: photo == nil && n == look) { forgetPhoto(); look = n; m.shared.look = n } }
                    }.padding(.vertical, 6)
                }
                if photo != nil {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("Зургийг бүдгэрүүлэх")
                        Slider(value: $dim, in: 0.2...0.7).onChange(of: dim) { _, now in m.shared.dim = now; solid = m.shared.solid }.accessibilityLabel("Зургийг бүдгэрүүлэх")
                        Text("Товчны тод байдал")
                        Slider(value: $solid, in: Picture.needed(dim: dim, dark: m.shared.photoDark)...1).onChange(of: solid) { _, now in m.shared.solid = now }.accessibilityLabel("Товчны тод байдал")
                    }
                }
            } footer: { note(!photoNote.isEmpty ? photoNote : photo != nil ? "Зураг зөвхөн энэ утсанд хадгалагдана." : look == 0 && form.make == KeyForm.iphone ? "Утасны чинь өөрийн гартай ижил. Өдөр, шөнөөрөө солигдоно." : "") }
        }.navigationBarTitleDisplayMode(.inline)
        .onChange(of: form) { _, now in m.shared.form = now }
        .onAppear { look = m.shared.look; solid = m.shared.solid; dim = m.shared.dim; form = m.shared.form; photo = m.shared.photo > 0 ? m.shared.photoFile.flatMap { UIImage(contentsOfFile: $0.path) } : nil }
    }
}

private struct KeysPage: View {
    @EnvironmentObject private var m: Model
    @State private var form = KeyForm()
    var body: some View {
        Page("Товч ба байрлал") {
            Section {
                LookPreview(theme: Theme.number(m.shared.look), photo: nil, dark: m.shared.photoDark, solid: 1, dim: 0, form: form).listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
            }
            Section {
                choice("Хэлбэр", KeyForm.shapes, $form.shape)
                choice("Байрлал", KeyForm.places, $form.place)
                choice("Өндөр", KeyForm.heights, $form.high)
                Toggle("Хүрээгүй товч", isOn: $form.flat)
            }
        }.navigationBarTitleDisplayMode(.inline).onAppear { form = m.shared.form }.onChange(of: form) { _, now in m.shared.form = now }
    }
    private func choice(_ name: String, _ all: [String], _ to: Binding<Int>) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(name)
            Picker(name, selection: to) { ForEach(all.indices, id: \.self) { n in Text(all[n]).tag(n) } }.pickerStyle(.segmented).labelsHidden()
        }.padding(.vertical, 4)
    }
}

private struct SettingsTab: View {
    @EnvironmentObject private var m: Model
    let help: () -> Void
    @AppStorage("theme") private var theme = 0
    var body: some View {
        Page("Тохиргоо") {
            if m.email != nil {
                Section { NavigationLink { AccountPage() } label: { Person().padding(.vertical, 6) }; Left().padding(.vertical, 8) }
            } else if m.configured { Section { SignIn().buttonStyle(.borderless).padding(.vertical, 8) } }
            if m.configured, !Channel.store {
                Section {
                    Button { m.showPlans = true } label: { HStack { Entry(symbol: "creditcard", name: "Багц", about: "Ярих хугацаа, үнэ", value: m.email == nil ? "" : m.usage?.name ?? ""); Onward() } }
                }
            }
            Section {
                Picker("Харагдац", selection: $theme) { Text("Утастай ижил").tag(0); Text("Өдөр").tag(1); Text("Шөнө").tag(2) }.pickerStyle(.segmented)
                    .onChange(of: theme) { _, now in m.shared.theme = now }
            } header: { head("Харагдац") }
            Section {
                Button(action: help) { HStack { Entry(symbol: "questionmark.circle", name: "Яаж ашиглах вэ?", about: "Алхам алхмаар, хөдөлгөөнтэй"); Onward() } }
                NavigationLink { PrivacyPage() } label: { Entry(symbol: "checkmark.shield", name: "Нууцлал", about: "Юу хадгалдаг, юу хадгалдаггүй") }
            }
            Section { MadeBy().listRowBackground(Color.clear) }
        }
        #if !STORE
        .navigationDestination(isPresented: $m.showPlans) { PlansPage() }
        #endif
    }
}
#if !STORE
/// Free, Plus, Pro: what each gives and costs, and the way to have it.
private struct PlansPage: View {
    @EnvironmentObject private var m: Model
    private var mine: Int { m.email == nil ? -1 : m.usage.map { Plans.at($0.plan) } ?? -1 }
    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                if let said = m.paidFor { Card { title(said, 17) } }
                ForEach(0..<3) { card($0) }
                if m.email == nil { Button("Нэвтрэх") { m.showPlans = false }.buttonStyle(Press()) }
                if m.waiting != nil { Button(Plans.check) { m.settle(tell: true) }.font(.zev(16, "Medium")).foregroundStyle(Brand.link).frame(minHeight: 44) }
                if m.asked { words(m.prices == nil ? Plans.shut : Plans.open, 14).frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 20) }
                site("Цуцлалт, буцаалт", "refund").font(.zev(14)).foregroundStyle(Brand.link).frame(maxWidth: .infinity, minHeight: 44, alignment: .leading).padding(.horizontal, 20)
            }.padding(18)
        }.background(Backdrop()).navigationTitle("Багц").navigationBarTitleDisplayMode(.inline)
            .onAppear { m.askPrices(); m.refreshUsage() }.onDisappear { m.paidFor = nil }
    }
    private func ticked(_ s: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 9) { Image(systemName: "checkmark").font(.system(size: 13, weight: .semibold)).foregroundStyle(Brand.link).accessibilityHidden(true); words(s) }
    }
    private func card(_ i: Int) -> some View {
        let price = (m.prices ?? Plans.usual)[i]
        return Card {
            HStack {
                title(Plans.names[i], 24); Spacer()
                if i == mine { Text("Одоогийн багц").font(.zev(13, "Bold")).foregroundStyle(Brand.on).padding(.horizontal, 12).padding(.vertical, 6).background(Brand.navy, in: Capsule()) }
            }
            HStack(alignment: .firstTextBaseline, spacing: 5) { title(Plans.money(price), 20); if price > 0 { words("/ 30 хоног", 14) } }
            ticked(Plans.time[i]); ticked(Plans.zev[i])
            if i == mine, i > 0, let end = m.until { words(Plans.until(end), 14) }
            if m.prices != nil, m.email != nil, let caption = Plans.button(i, mine: max(0, mine)) {
                Button(m.paying ? "Нээж байна…" : caption) { m.buy(Plans.ids[i]) }.buttonStyle(Press(main: i == max(1, mine))).disabled(m.paying).padding(.top, 4)
            }
        }
    }
}
#endif
private struct AccountPage: View {
    @EnvironmentObject private var m: Model
    @Environment(\.dismiss) private var dismiss
    @State private var picked: PhotosPickerItem?
    @State private var sync = false
    @State private var busy = false
    @State private var said = ""
    @State private var leaving = false
    var body: some View {
        Page("Бүртгэл") {
            Section { Person(large: true).padding(.vertical, 8) }
            Section {
                PhotosPicker(selection: $picked, matching: .images) { Text(m.face == nil ? "Профайл зураг тавих" : "Профайл зураг солих") }
                Toggle("Үгсээ бүх төхөөрөмж дээрээ", isOn: Binding(get: { sync }, set: { turn($0) })).disabled(busy)
            } footer: { note(said.isEmpty ? "Зураг зөвхөн энэ утсанд үлдэнэ. Үгсээ бүх төхөөрөмж дээрээ гэж асаавал «Миний үгс», «Товч үг» бүртгэлд чинь хадгалагдаж, зөвхөн таны төхөөрөмжүүдэд очно. Унтраавал серверээс арчина." : said) }
            Section {
                Button("Гарах") { leaving = true }
                    .alert("Гарах уу?", isPresented: $leaving) {
                        Button("Гарах") { m.signOut() }
                        Button("Арилгаад гарах") { m.signOut(clean: true) }
                        Button("Болих", role: .cancel) {}
                    } message: { Text("Миний тухай, миний үгс, товч үг, сурсан хэв маяг, тогтоосон бичвэр энэ утсанд үлдэнэ. Утсаа өөр хүнд өгөх бол арилгаарай.") }
                Leave()
            } footer: { note(m.problem) }
        }
        .navigationBarTitleDisplayMode(.inline).onAppear { sync = m.shared.sync }
        .onChange(of: m.email) { _, now in if now == nil { dismiss() } }
        .onChange(of: picked) { _, item in if let item { picked = nil; Task { if let d = try? await item.loadTransferable(type: Data.self), let i = UIImage(data: d) { m.keepFace(i) } } } }
    }
    private func turn(_ to: Bool) {
        sync = to; busy = true; said = ""
        Task {
            let done = await m.sync(to)
            sync = m.shared.sync; busy = false
            said = !done ? "Одоо болсонгүй. Дараа дахин оролдоно уу." : to ? "Ижил боллоо." : "Серверээс арчлаа."
        }
    }
}
/// Deletes the account for good, after the password. Also for somebody whose address was never confirmed.
private struct Leave: View {
    @EnvironmentObject private var m: Model
    @State private var leaving = false
    @State private var password = ""
    var body: some View {
        Button("Бүртгэлээ устгах", role: .destructive) { password = ""; leaving = true }.foregroundStyle(.red)
            .alert("Бүртгэлээ устгах уу?", isPresented: $leaving) {
                if !m.viaGoogle { SecureField("Нууц үг", text: $password) }
                Button("Устгах", role: .destructive) { m.deleteAccount(password); password = "" }
                Button("Болих", role: .cancel) { password = "" }
            } message: { Text(Channel.store ? "Бүртгэл, серверт болон энэ утсанд хадгалсан миний тухай, үгс, товч үг, хэв маяг бүрмөсөн устана. Үлдсэн хугацаа сэргэхгүй." : "Бүртгэл, серверт болон энэ утсанд хадгалсан миний тухай, үгс, товч үг, хэв маяг бүрмөсөн устана. Үлдсэн хугацаа, багц сэргэхгүй.") }
    }
}
private struct PrivacyPage: View {
    @EnvironmentObject private var m: Model
    @State private var may = false
    var body: some View {
        Page("Нууцлал") {
            Section {
                if Hearing.can { Text("«Зөвхөн офлайн» горимд дуу чинь утаснаас гарахгүй.") }
                Text("Дуу зөвхөн гар дээрх цэнхэр товчийг дарсан үед бичигдэж, Zev серверээр дамжин Google Gemini-д бичвэр болгуулахаар очно. Сонгосон бичлэг ч мөн адил. «Цэгцлэх», «Англиар» дарах, Зэвээс асуухад зөвхөн тухайн бичвэр, зураг, асуулт Gemini эсвэл Anthropic-ийн Claude-д очно. Google үйлчилгээгээ сайжруулахад ашиглаж болох тул нууц зүйл бүү ярь. Чат руу өөрөө илгээхгүй.")
                Text("Zev сервер имэйл, багц, төхөөрөмжийн төрөл, аппын хувилбар, функц бүрийг хэдэн удаа ашигласныг хадгална. Хэлсэн, бичсэнийг чинь хадгалахгүй. Зэвийн буруу хариуг өөрөө мэдэгдвэл зөвхөн тэр хариултыг хүн уншаад устгана. «Үгсээ бүх төхөөрөмж дээрээ» асаавал зөвхөн тэр үгс хадгалагдана.")
                Text("«Миний тухай» энэ утсанд түгжээтэй хадгалагдаж, зөвхөн Зэвээр бичүүлэх, асуухад хамт очно. Нас, профайл зураг, сурсан хэв маяг чинь зөвхөн энэ утсанд үлдэнэ.")
            } footer: { note("Үгийн жагсаалт: FineWeb, FineWeb-2 (Hugging Face), ODC-BY 1.0. Фонт: Onest, SIL OFL 1.1.") }
            Section {
                site("Нууцлалын бодлого", Channel.store ? "legal/privacy" : "privacy")
                site("Үйлчилгээний нөхцөл", Channel.store ? "legal/terms" : "terms")
                if !Channel.store { site("Цуцлалт, буцаалт", "refund") }
            }
            Section {
                Button { if may { m.shared.agreed = 2; m.stopLending(); may = false } else { m.asksConsent = true } } label: { HStack { Text("Дуу, бичвэр илгээх").foregroundStyle(Brand.ink); Spacer(); Text(may ? "Зөвшөөрсөн" : "Зөвшөөрөөгүй").foregroundStyle(Brand.soft) }.contentShape(Rectangle()) }
            } footer: { note(may ? "Дарвал болино. Гараар бичих хэвээр ажиллана." : "Ярих, Зэвээс асуухад зөвшөөрөл хэрэгтэй.") }
        }.onAppear { may = m.shared.maySend }.onChange(of: m.asksConsent) { _, _ in may = m.shared.maySend }.navigationBarTitleDisplayMode(.inline)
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
        else { back = night ? [c(0x212121), c(0x212121)] : [c(0xD1D4DB), c(0xD1D4DB)]; var glass = false; if #available(iOS 26, *) { glass = true } // as Palette.glass
            let lit: Color = .white.opacity(night ? (glass ? 0.164 : 0.3) : 1), low: Color = night ? .white.opacity(0.12) : c(0xABB1BA)
            key = lit; side = glass ? lit : low; text = night ? .white : .black; voice = c(0x0A7CFF) }
    }
}
/// The real key positions, small.
private struct LookPreview: View {
    let theme: Theme?, photo: UIImage?, dark: Bool, solid: Double, dim: Double, form: KeyForm
    @Environment(\.colorScheme) private var scheme
    var body: some View {
        let l = photo == nil ? LookColors(theme ?? Theme.plain(form.make, night: scheme == .dark), night: scheme == .dark) : LookColors(photoDark: dark, solid: solid)
        Canvas { c, size in
            c.fill(Path(CGRect(origin: .zero, size: size)), with: .linearGradient(Gradient(colors: l.back), startPoint: .zero, endPoint: CGPoint(x: 0, y: size.height)))
            if let photo {
                let k = max(size.width / photo.size.width, size.height / photo.size.height), w = photo.size.width * k, h = photo.size.height * k
                c.draw(Image(uiImage: photo), in: CGRect(x: (size.width - w) / 2, y: (size.height - h) / 2, width: w, height: h))
                c.fill(Path(CGRect(origin: .zero, size: size)), with: .color((dark ? Color.black : Color.white).opacity(dim)))
            }
            c.fill(Path(ellipseIn: CGRect(x: size.width - 39, y: 5, width: 32, height: 32)), with: .color(l.voice))
            c.fill(ZevMark().path(in: CGRect(x: size.width - 32, y: 12, width: 18, height: 18)), with: .color(.white))
            let wide = Double(size.width), row: Double = (Double(size.height) - 44.0) / 4.0
            for k in Keys.layout(.mn, width: wide, top: 40.0, row: row, form: form) {
                let r = CGRect(x: k.x, y: k.y, width: k.width, height: k.height).insetBy(dx: 2.5, dy: form.make == KeyForm.samsung ? 3 : 4)
                if !(form.flat && k.kind == .text) { c.fill(Path(roundedRect: r, cornerRadius: min(CGFloat(form.radius) * 0.85, r.height / 2)), with: .color(k.kind == .text || k.kind == .space ? l.key : l.side)) }
                let name: String? = switch k.kind { case .shift: "shift"; case .delete: "delete.left"; case .enter: "return"; case .emoji: "face.smiling"; default: nil }
                if let name { c.draw(Text(Image(systemName: name)).font(.system(size: 14)).foregroundStyle(l.text), at: CGPoint(x: r.midX, y: r.midY)) }
                else {
                    let word: String = k.kind == .space ? "Монгол" : k.kind == .language ? "EN" : k.text, letter = k.kind == .text, size: CGFloat = letter ? 19 : 13
                    let face: Font = form.font == 1 ? .custom(letter ? "Onest-Regular" : "Onest-Medium", fixedSize: size) : .system(size: size, weight: form.font == 2 ? .bold : .regular)
                    c.draw(Text(word).font(face).foregroundStyle(l.text), at: CGPoint(x: r.midX, y: r.midY))
                }
            }
        }
        .frame(height: 212).clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous)).accessibilityHidden(true).animation(.easeOut(duration: 0.2), value: theme).animation(.easeOut(duration: 0.2), value: form)
    }
}
private struct LookButton: View {
    let theme: Theme?, make: Int, on: Bool, pick: () -> Void
    @Environment(\.colorScheme) private var scheme
    var body: some View {
        let night = scheme == .dark, l = LookColors(theme ?? Theme.plain(make, night: night), night: night)
        Button(action: pick) {
            LookFace(name: theme?.name ?? (Channel.store ? KeyForm.makes : ["Zev", "iPhone", "Samsung"])[make], on: on) {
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
                .padding(4).overlay { RoundedRectangle(cornerRadius: 18, style: .continuous).stroke(Brand.blue, lineWidth: 2.5).opacity(on ? 1 : 0).scaleEffect(on ? 1 : 0.9) }.animation(.voice, value: on)
            Text(name).font(.zev(12, "Medium")).lineLimit(1)
        }.frame(width: 80).accessibilityElement(children: .combine).accessibilityAddTraits(on ? .isSelected : [])
    }
}
#endif
