#if canImport(UIKit)
import SwiftUI
import UIKit
import ZevCore

/// Shows how it is done, as a small film: a drawn phone, a finger, and what happens. A picture, not a live result.
struct Film: View {
    static let scenes: [(title: String, text: String)] = [
        ("Гараа асаана", "Тохиргоо → Zev Voice → Keyboards хэсэгт «Zev Voice»-ыг асаа. Нэг л удаа хийнэ."),
        ("Full Access зөвшөөрнө", "Тэндээ «Allow Full Access»-ыг асаагаад «Allow» дар. Гар дээрээс ярихад хэрэгтэй. Бичсэнийг чинь хадгалахгүй."),
        ("Zev гараа сонгоно", "Бичих үедээ 🌐 товч дээр удаан дараад «Zev Voice»-ыг сонго."),
        ("Үндсэн гар болгоно", "Тохиргоо → General → Keyboard → Keyboards → Edit. «Zev Voice»-ыг баруун талаас нь барьж хамгийн дээр чирээд Done дар. Хэрэглэдэггүй гараа устгавал Zev илүү амархан гарна."),
        ("Товч дараад ярина", (Channel.store ? "Zev Voice аппад «Ярихыг асаах» дараад бичих апп руугаа буц. " : "") + "Цэнхэр товч дараад ярь: үг чинь талбарт орно. Дуусаад дахин дар. Илгээхийг чи өөрөө дарна."),
        ("Хуулаад хариу авна", "Асуулт, мессеж, screenshot хуулаад «Хариулах» дар. Уншаад «Оруулах» дарж байж талбарт орно."),
        ("Тэмдэг, эможи хэлнэ", "«Шинэ мөр», «асуултын тэмдэг», «зүрхэн эможи» гэхэд тэмдэг нь орно. Зэвээс юм асуух бол гарын зүүн дээд буланд Temuge-г дар."),
    ]
    let scene: Int
    /// A fixed moment, for pictures and for people who want no motion.
    var moment: Double?
    @Environment(\.accessibilityReduceMotion) private var still
    @State private var began = Date()
    var body: some View {
        TimelineView(.animation(minimumInterval: nil, paused: still || moment != nil)) { time in
            let passed: Double = time.date.timeIntervalSince(began)
            let now: Double = moment ?? (still ? 4.4 : passed.truncatingRemainder(dividingBy: 5.4))
            Canvas { c, size in Stage(c: c, size: size, now: now).draw(scene) }
        }
        .onChange(of: scene) { began = Date() }
        .accessibilityHidden(true)
    }
}

/// One frame. The phone is 100 wide and 126 high.
private struct Stage {
    var c: GraphicsContext
    let size: CGSize, now: Double
    private let u: CGFloat, left: CGFloat, top: CGFloat
    private let ink = Color(red: 0.008, green: 0.133, blue: 0.349), dim = Color(red: 0.35, green: 0.44, blue: 0.6), paper = Color(red: 0.949, green: 0.969, blue: 0.988)
    private let blue = Color(red: 0.09, green: 0.608, blue: 0.988)
    init(c: GraphicsContext, size: CGSize, now: Double) {
        self.c = c; self.size = size; self.now = now
        u = min(size.height / 132, size.width / 112); left = (size.width - 100 * u) / 2; top = (size.height - 126 * u) / 2
    }
    private func part(_ from: Double, _ to: Double) -> Double { let a = max(0, min(1, (now - from) / (to - from))); return a * a * (3 - 2 * a) }
    private func rect(_ x: Double, _ y: Double, _ w: Double, _ h: Double) -> CGRect { CGRect(x: left + CGFloat(x) * u, y: top + CGFloat(y) * u, width: CGFloat(w) * u, height: CGFloat(h) * u) }
    private func box(_ x: Double, _ y: Double, _ w: Double, _ h: Double, _ round: Double, _ color: Color) { c.fill(Path(roundedRect: rect(x, y, w, h), cornerRadius: CGFloat(round) * u, style: .continuous), with: .color(color)) }
    private func say(_ s: String, _ x: Double, _ y: Double, _ height: Double, _ color: Color, _ bold: Bool = false) {
        let t = Text(s).font(.custom(bold ? "Onest-Bold" : "Onest-Medium", fixedSize: CGFloat(height) * u)).foregroundStyle(color)
        c.draw(t, at: CGPoint(x: left + CGFloat(x) * u, y: top + CGFloat(y) * u), anchor: .leading)
    }
    private func dot(_ x: Double, _ y: Double, _ r: Double, _ color: Color) { c.fill(Path(ellipseIn: rect(x - r, y - r, 2 * r, 2 * r)), with: .color(color)) }
    private func finger(_ x: Double, _ y: Double, _ press: Bool) {
        if press { dot(x, y, 10, blue.opacity(0.25)) }
        dot(x, y, press ? 4.4 : 5, ink.opacity(press ? 0.45 : 0.3)) // see-through: what it points at stays in sight
    }
    private func toggle(_ x: Double, _ y: Double, _ on: Double) { box(x, y, 13, 7.6, 3.8, on > 0.5 ? Color(red: 0.2, green: 0.78, blue: 0.35) : Color(red: 0.85, green: 0.86, blue: 0.89)); dot(x + 3.8 + 5.4 * on, y + 3.8, 3.1, .white) }

    func draw(_ scene: Int) {
        box(-1.6, -1.6, 103.2, 129.2, 13.6, Color(red: 0.04, green: 0.1, blue: 0.2)); box(0, 0, 100, 126, 12, paper)
        var inside = self; inside.c.clip(to: Path(roundedRect: rect(0, 0, 100, 126), cornerRadius: 12 * u, style: .continuous))
        switch scene {
        case 0, 1: inside.settings(access: scene == 1)
        case 2: inside.choose()
        case 3: inside.first()
        default: inside.speak(scene - 1)
        }
    }
    private func settings(access: Bool) {
        say("Keyboards", 50 - 17, 14, 6.4, ink, true)
        let first = access ? 1 : part(1.7, 2), second = access ? part(1.5, 1.8) : 0
        box(6, 26, 88, 42, 5, .white); say("Zev Voice", 12, 36.5, 6, ink); toggle(76, 32.7, first)
        box(12, 47, 82, 0.35, 0, dim.opacity(0.3)); say("Allow Full Access", 12, 57.5, 6, ink); toggle(76, 53.7, second)
        if access {
            let show = part(1.9, 2.2), done = now > 3.5
            if show > 0 && !done {
                box(0, 0, 100, 126, 0, .black.opacity(0.28 * show)); box(16, 44, 68, 42, 7, .white)
                say("Allow Full Access?", 25, 54, 5.4, ink, true); say("Zev Voice", 38, 62.5, 4.8, dim)
                box(16, 70, 68, 0.35, 0, dim.opacity(0.35)); say("Allow", 27, 78, 5.6, blue, true); say("Don’t Allow", 50, 78, 5, blue)
            }
            if now < 2.2 { finger(50 + 32 * part(0.4, 1.4), 104 - 46.5 * part(0.4, 1.4), now > 1.5) } else { finger(82 - 47 * part(2.3, 3.1), 57.5 + 20.5 * part(2.3, 3.1), now > 3.2 && now < 3.7) }
            if done { badge("✓  Зөвшөөрлөө") }
        } else {
            let go = part(0.5, 1.5); finger(50 + 32 * go, 104 - 67.5 * go, now > 1.6 && now < 2.2)
            if now > 2.5 { badge("✓  Асаалаа") }
        }
    }
    private func badge(_ s: String) { box(20, 98, 60, 15, 7.5, ink); say(s, 29, 105.5, 5.8, .white, true) }
    private func choose() {
        box(8, 12, 60, 14, 6, .white); say("Сайн уу?", 13, 19, 6, ink); keys(70, hearing: false)
        dot(9, 118, 4.4, .white); c.stroke(Path(ellipseIn: rect(6, 115, 6, 6)), with: .color(ink), lineWidth: 0.8 * u); c.stroke(Path(ellipseIn: rect(7.7, 115, 2.6, 6)), with: .color(ink), lineWidth: 0.8 * u)
        let up = part(1.4, 1.8)
        if up > 0 {
            box(6, 74, 62, 36 * up, 6, .white.opacity(up))
            if up > 0.9 { box(8, 91, 58, 16, 4, blue.opacity(now > 2.6 ? 0.22 : 0)); say("Монгол", 13, 83, 5.6, ink); say("Zev Voice", 13, 99, 5.8, ink, true); if now > 2.9 { say("✓", 58, 99, 6, blue, true) } }
        }
        let a = part(0.4, 1), b = part(1.9, 2.6); finger(40 - 31 * a + 21 * b, 100 + 18 * a - 19 * b, now > 1 && now < 1.9 || now > 2.7 && now < 3.1)
    }
    /// Our row goes to the top of the list.
    private func first() {
        say("Keyboards", 50 - 17, 14, 6.4, ink, true); say(now > 4 ? "Done" : "Edit", 80, 14, 5.4, blue, true)
        let up = part(1.6, 2.9), row = 18.0
        for (i, name) in ["English (US)", "Emoji"].enumerated() { let y = 28 + (Double(i) + up) * row; box(6, y, 88, 16, 4, .white); say(name, 12, y + 8, 5.6, ink); grip(y + 8) }
        let y = 28 + 2 * row * (1 - up); if now > 1.3 && now < 3.1 { box(5, y - 1, 90, 18, 5, blue.opacity(0.25)) }
        box(6, y, 88, 16, 4, .white); say("Zev Voice", 12, y + 8, 5.8, ink, true); grip(y + 8)
        let go = part(0.4, 1.2), back = part(3.2, 3.9)
        finger(50 + 36 * go, 108 - 36 * go - 36 * up - 22 * back, now > 1.3 && now < 3.1 || now > 3.9 && now < 4.3)
        if now > 4.3 { badge("✓  Үндсэн гар") }
    }
    private func grip(_ y: Double) { for i in -1...1 { box(82, y + Double(i) * 2.4 - 0.4, 8, 0.8, 0.4, dim.opacity(0.6)) } }
    private func speak(_ scene: Int) {
        let copied = scene == 4, hearing = !copied && now > 1.2 && now < 3.1
        let after = ["Маргааш 10 цагт уулзъя.", "Хүйтэн оргил, 4374 м", "Чи ирэх үү? ❤️"][scene - 3]
        let said = ["«Маргааш арван цагт уулзъя»", "Хамгийн өндөр уул аль вэ?", "«…асуултын тэмдэг, зүрхэн эможи»"][scene - 3]
        let shown = now > 3.4 ? String(after.prefix(Int((Double(after.count) * part(3.4, 4)).rounded()))) : ""
        box(6, 10, 88, 26, 6, .white); say(shown.isEmpty ? "Мессеж бичих" : shown, 11, 23, 6.2, shown.isEmpty ? dim : ink)
        if now > 0.9 && now < 3.4 {
            let t = c.resolve(Text(said).font(.custom("Onest-Medium", fixedSize: 5 * u)).foregroundStyle(.white)), w = Double(t.measure(in: size).width / u) + 10, y = 48 - 4 * part(0.9, 1.2)
            box(50 - w / 2, y, w, 13, 6.5, ink); c.draw(t, at: CGPoint(x: left + 50 * u, y: top + CGFloat(y + 6.5) * u))
        }
        keys(70, hearing: hearing); let go = part(0.3, 1), pressed = now > 1 && now < 1.4
        if copied { pill(6, "Буулгах", false); pill(43, "Хариулах", pressed) }
        let to: Double = copied ? 60 : 88
        finger(60 + (to - 60) * go, 100 - 23.5 * go, pressed || !copied && now > 3 && now < 3.4)
    }
    private func pill(_ x: Double, _ s: String, _ down: Bool) {
        box(x, 72.8, 35, 7.4, 3.7, down ? Color(red: 0.71, green: 0.73, blue: 0.76) : .white)
        let t = c.resolve(Text(s).font(.custom("Onest-Medium", fixedSize: 4.2 * u)).foregroundStyle(ink)); c.draw(t, at: CGPoint(x: left + CGFloat(x + 17.5) * u, y: top + 76.5 * u))
    }
    /// Our keyboard, simplified. While it hears, the letters give way to a wave.
    private func keys(_ y: Double, hearing: Bool) {
        box(0, y, 100, 60, 0, Color(red: 0.82, green: 0.83, blue: 0.86)); box(3, y + 2, 94, 9, 4.5, hearing ? .white : .clear)
        dot(88, y + 6.5, 5.2, blue); for i in -1...1 { let h = i == 0 ? 3 : 1.7; box(87.4 + Double(i) * 2.3, y + 6.5 - h, 1.2, 2 * h, 0.6, .white) }
        if hearing {
            say("Сонсож байна", 9, y + 6.5, 4.6, ink)
            for i in 0..<26 { let k = Double(i), a = sin(now * 7 + k * 0.9), b = sin(k * 0.35 + now * 2), h = 2 + 13 * abs(a * b); box(10 + k * 3.1, y + 34 - h, 1.7, 2 * h, 0.8, blue) }
            return
        }
        for row in 0..<4 { for i in 0..<(row == 3 ? 3 : 10) {
            let wide = row == 3 ? (i == 1 ? 50.0 : 20.0) : 8.4, x = row == 3 ? [3.0, 25, 77][i] : 3 + Double(i) * 9.5
            box(x, y + 14 + Double(row) * 10.4, wide, 8.4, 1.8, .white)
        } }
    }
}

/// What is left of the month, as a voice wave: the blue bars are still to be spoken.
struct Amount: View {
    let usage: Usage?
    @Environment(\.colorScheme) private var scheme
    @Environment(\.accessibilityReduceMotion) private var still
    @State private var shown = 0.0
    private var left: Double { usage.map { Double(100 - $0.percent) / 100 } ?? 0 }
    var body: some View {
        HStack(alignment: .center, spacing: 0) {
            ForEach(0..<34, id: \.self) { i in
                let k = Double(i), swing = abs(sin(k * 0.52) * sin(k * 0.19 + 0.7)), on = k < shown * 34
                let tall: Double = on ? 9 + 47 * swing : max(5, 21 * swing), tint: Color = usage?.low == true ? Color(red: 0.93, green: 0.75, blue: 0.36) : Color(red: 0.09, green: 0.61, blue: 0.99)
                Capsule().fill(on ? tint : Color.primary.opacity(scheme == .dark ? 0.16 : 0.12)).frame(width: 5, height: CGFloat(tall)).frame(maxWidth: .infinity)
            }
        }
        .frame(height: 60).accessibilityHidden(true)
        .onAppear { grow() }.onChange(of: usage) { grow() }
    }
    private func grow() { withAnimation(still ? nil : .timingCurve(0.16, 1, 0.3, 1, duration: 0.9)) { shown = left } }
}
#endif
