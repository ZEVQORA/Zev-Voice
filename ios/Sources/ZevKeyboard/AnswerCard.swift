#if canImport(UIKit)
import SwiftUI
import UIKit
import ZevCore

/// Zev's answer to the person, over the keys. It goes into the field only when they say so.
struct AnswerCard: View {
    let text: String
    let paint: Palette
    /// One thing more that fits this answer.
    var more: (name: String, go: () -> Void)?
    let put: () -> Void
    let close: () -> Void
    /// Tells us that the answer is wrong or offensive.
    var report: (() -> Void)?
    @State private var flagging = false
    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            ViewThatFits(in: .vertical) {
                words
                ScrollView { words }
            }.frame(maxHeight: .infinity, alignment: .top)
            HStack(spacing: 8) {
                if flagging, let report {
                    button("Илгээх", Color(uiColor: paint.accent), Color(uiColor: paint.onAccent), report)
                    button("Болих", Color(uiColor: paint.text).opacity(0.1), Color(uiColor: paint.text)) { flagging = false }
                } else {
                button("Оруулах", Color(uiColor: paint.accent), Color(uiColor: paint.onAccent), put)
                if let more { button(more.name, Color(uiColor: paint.text).opacity(0.1), Color(uiColor: paint.text), more.go) }
                button("Хаах", Color(uiColor: paint.text).opacity(0.1), Color(uiColor: paint.text), close)
                }
            }
        }
        .padding(14)
        .overlay(alignment: .topTrailing) {
            if report != nil, !flagging {
                Button { flagging = true } label: { Image(systemName: "flag").font(.system(size: 15)).foregroundStyle(Color(uiColor: paint.text).opacity(0.7)).frame(width: 44, height: 44).contentShape(Rectangle()) }
                    .buttonStyle(.plain).accessibilityLabel("Буруу хариу мэдэгдэх")
            }
        }
        .background(Color(uiColor: paint.bubble), in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .padding(.horizontal, 6).padding(.bottom, 6)
    }
    private var words: some View {
        Text(flagging ? "Энэ хариуг буруу, доромж гэж Zev-ийн багт илгээх үү? Зөвхөн энэ хариулт очно, хүн уншина." : text).font(.system(size: 17)).lineSpacing(3).foregroundStyle(Color(uiColor: paint.text)).frame(maxWidth: .infinity, alignment: .leading).padding(.trailing, report == nil || flagging ? 0 : 30)
    }
    private func button(_ name: String, _ back: Color, _ ink: Color, _ go: @escaping () -> Void) -> some View {
        Button(action: go) {
            Text(name).font(.system(size: 16, weight: .medium)).lineLimit(1).minimumScaleFactor(0.8).foregroundStyle(ink)
                .frame(maxWidth: .infinity, minHeight: 44)
                .background(back, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        }.buttonStyle(.plain)
    }
}
#endif
