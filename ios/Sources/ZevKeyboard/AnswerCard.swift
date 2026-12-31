#if canImport(UIKit)
import SwiftUI
import UIKit
import ZevCore

/// Zev's answer to the person, over the keys. It goes into the field only when they say so.
/// Pressed, a thing gives way a little and springs back.
struct Springy: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.scaleEffect(configuration.isPressed ? 0.95 : 1).animation(.timingCurve(0.2, 1.25, 0.35, 1, duration: 0.4), value: configuration.isPressed)
    }
}
/// Replies come up one after another.
private struct Arrive: ViewModifier {
    let n: Int
    @Environment(\.accessibilityReduceMotion) private var still
    @State private var here = false
    func body(content: Content) -> some View {
        content.opacity(here || still ? 1 : 0).offset(y: here || still ? 0 : 14)
            .onAppear { withAnimation(.timingCurve(0.16, 1, 0.3, 1, duration: 0.45).delay(0.06 * Double(n))) { here = true } }
    }
}

struct AnswerCard: View {
    let text: String
    /// Other replies to the same message: the person picks one with a tap.
    var others: [String] = []
    let paint: Palette
    /// About a message that may be a fraud: to be read, not for the field.
    var warning = false
    /// One thing more that fits this answer.
    var more: (name: String, go: () -> Void)?
    let put: (String) -> Void
    let close: () -> Void
    /// Tells us that the answer is wrong or offensive.
    var report: (() -> Void)?
    @State private var flagging = false
    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if others.isEmpty || flagging {
                ViewThatFits(in: .vertical) {
                    words
                    ScrollView { words }
                }.frame(maxHeight: .infinity, alignment: .top)
            } else {
                ViewThatFits(in: .vertical) {
                    choices
                    ScrollView { choices }
                }.frame(maxHeight: .infinity, alignment: .top)
            }
            HStack(spacing: 8) {
                if flagging, let report {
                    button("Илгээх", Color(uiColor: paint.accent), Color(uiColor: paint.onAccent), report)
                    button("Болих", Color(uiColor: paint.text).opacity(0.1), Color(uiColor: paint.text)) { flagging = false }
                } else {
                if others.isEmpty, !warning { button("Оруулах", Color(uiColor: paint.accent), Color(uiColor: paint.onAccent)) { put(text) } }
                if let more { button(more.name, Color(uiColor: paint.text).opacity(0.1), Color(uiColor: paint.text), more.go) }
                button("Хаах", warning ? Color(uiColor: paint.accent) : Color(uiColor: paint.text).opacity(0.1), Color(uiColor: warning ? paint.onAccent : paint.text), close)
                if !others.isEmpty, report != nil { flag }
                }
            }
        }
        .padding(14)
        .overlay(alignment: .topTrailing) {
            if report != nil, !flagging, others.isEmpty { flag }
        }
        .background(Color(uiColor: paint.bubble), in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .padding(.horizontal, 6).padding(.bottom, 6)
    }
    private var flag: some View {
        Button { flagging = true } label: { Image(systemName: "flag").font(.system(size: 15)).foregroundStyle(Color(uiColor: paint.text).opacity(0.7)).frame(width: 44, height: 44).contentShape(Rectangle()) }
            .buttonStyle(.plain).accessibilityLabel("Буруу хариу мэдэгдэх")
    }
    private var choices: some View {
        VStack(spacing: 8) {
            ForEach(Array(([text] + others).enumerated()), id: \.element) { n, one in
                Button { put(one) } label: {
                    Text(one).font(.system(size: 17)).lineLimit(3).multilineTextAlignment(.leading).foregroundStyle(Color(uiColor: paint.text))
                        .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading).padding(.horizontal, 14)
                        .background(Color(uiColor: paint.text).opacity(0.07), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                }.buttonStyle(Springy()).accessibilityHint("Бичих талбарт оруулна").modifier(Arrive(n: n))
            }
        }
    }
    /// What was found stands first and bold: it must be understood at a glance.
    private var verdict: AttributedString {
        guard let end = text.firstIndex(of: "\n") else { return AttributedString(text) }
        var first = AttributedString(String(text[..<end])); first.font = .system(size: 20, weight: .semibold)
        return first + AttributedString(String(text[end...]))
    }
    private var words: some View {
        Text(flagging ? AttributedString("Энэ хариуг буруу, доромж гэж Zev-ийн багт илгээх үү? Зөвхөн энэ хариулт очно, хүн уншина.") : warning ? verdict : AttributedString(text)).font(.system(size: 17)).lineSpacing(3).foregroundStyle(Color(uiColor: paint.text)).frame(maxWidth: .infinity, alignment: .leading).padding(.trailing, report == nil || flagging ? 0 : 30)
    }
    private func button(_ name: String, _ back: Color, _ ink: Color, _ go: @escaping () -> Void) -> some View {
        Button(action: go) {
            Text(name).font(.system(size: 16, weight: .medium)).lineLimit(1).minimumScaleFactor(0.8).foregroundStyle(ink)
                .frame(maxWidth: .infinity, minHeight: 44)
                .background(back, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        }.buttonStyle(Springy())
    }
}
#endif
