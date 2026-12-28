#if canImport(UIKit)
import SwiftUI
import UIKit
import ZevCore

/// Zev's answer to the person, over the keys. It goes into the field only when they say so.
struct AnswerCard: View {
    let text: String
    /// Other replies to the same message: the person picks one with a tap.
    var others: [String] = []
    let paint: Palette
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
                if others.isEmpty { button("Оруулах", Color(uiColor: paint.accent), Color(uiColor: paint.onAccent)) { put(text) } }
                if let more { button(more.name, Color(uiColor: paint.text).opacity(0.1), Color(uiColor: paint.text), more.go) }
                button("Хаах", Color(uiColor: paint.text).opacity(0.1), Color(uiColor: paint.text), close)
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
            ForEach([text] + others, id: \.self) { one in
                Button { put(one) } label: {
                    Text(one).font(.system(size: 17)).lineLimit(3).multilineTextAlignment(.leading).foregroundStyle(Color(uiColor: paint.text))
                        .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading).padding(.horizontal, 14)
                        .background(Color(uiColor: paint.text).opacity(0.07), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                }.buttonStyle(.plain).accessibilityHint("Бичих талбарт оруулна")
            }
        }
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
