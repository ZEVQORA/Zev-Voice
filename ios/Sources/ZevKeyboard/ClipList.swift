#if canImport(UIKit)
import ImageIO
import SwiftUI
import UIKit
import ZevCore

/// The list in place of the keys. A tap puts a text into the field; "⋯" shows what else can be done with it.
struct ClipList: View {
    enum Act { case put, answer, mongolian, scam, pin, drop }
    let clips: [Clips.Clip]
    /// Something was copied that Zev has not read: iOS asks the user first.
    let text: Bool, picture: Bool
    let paint: Palette
    let copied: (Act) -> Void
    let act: (Act, Clips.Clip) -> Void
    let close: () -> Void
    @State private var open: String?
    var body: some View {
        VStack(spacing: 6) {
            HStack {
                Text("Хуулсан").font(.system(size: 17, weight: .semibold)).foregroundStyle(ink).padding(.leading, 10).accessibilityAddTraits(.isHeader)
                Spacer()
                button("Буцах", true, close).frame(width: 104)
            }
            ScrollView {
                VStack(spacing: 6) {
                    if text || picture {
                        card {
                            Text(picture ? "Саяхан хуулсан зураг" : "Саяхан хуулсан бичвэр").font(.system(size: 16)).foregroundStyle(ink).frame(maxWidth: .infinity, minHeight: 40, alignment: .leading).padding(.horizontal, 8)
                            HStack(spacing: 6) { button(picture ? "Монголоор" : "Оруулах", false) { copied(picture ? .mongolian : .put) }; button("Хариулах", true) { copied(.answer) }; button("Залилан шалгах", false) { copied(.scam) } }
                        }
                    }
                    ForEach(clips) { c in
                        card {
                            HStack(spacing: 0) {
                                Button { act(.put, c) } label: {
                                    Text(c.text.trimmingCharacters(in: .whitespacesAndNewlines)).font(.system(size: 16)).foregroundStyle(ink).lineLimit(open == c.id ? 5 : 2).multilineTextAlignment(.leading).frame(maxWidth: .infinity, minHeight: 40, alignment: .leading).padding(.leading, 8).contentShape(Rectangle())
                                }.buttonStyle(.plain).accessibilityLabel("Оруулах: " + c.text)
                                Button { open = open == c.id ? nil : c.id } label: {
                                    Image(systemName: open == c.id ? "xmark" : c.pinned ? "pin.fill" : "ellipsis").font(.system(size: 16, weight: .medium)).foregroundStyle(ink).frame(width: 46, height: 42).contentShape(Rectangle())
                                }.buttonStyle(.plain).accessibilityLabel(open == c.id ? "Хаах" : "Өөр үйлдэл")
                            }
                            if open == c.id {
                                HStack(spacing: 6) {
                                    button("Хариулах", true) { act(.answer, c) }
                                    if Clips.foreign(c.text) { button("Монголоор", false) { act(.mongolian, c) } } else if Clips.risky(c.text) { button("Залилан шалгах", false) { act(.scam, c) } } else { button("Устгах", false) { act(.drop, c) } }
                                    if Clips.foreign(c.text), Clips.risky(c.text) { button("Залилан шалгах", false) { act(.scam, c) } } else { button(c.pinned ? "Болих" : "Тогтоох", false) { open = nil; act(.pin, c) } }
                                }
                            }
                        }
                    }
                    if clips.isEmpty {
                        Text(text || picture ? "Zev-ээр оруулсан, хариулуулсан бичвэр энд 1 цаг үлдэнэ. Зөвхөн энэ утсанд." : "Бичвэр хуулах, эсвэл screenshot аваад «Copy and Delete» дарахад энд гарна.").font(.system(size: 15)).foregroundStyle(Color(uiColor: paint.quiet)).multilineTextAlignment(.center).padding(.horizontal, 26).padding(.top, 14)
                    }
                }.padding(.bottom, 6)
            }.scrollIndicators(.hidden)
        }.padding(.horizontal, 6).padding(.top, 5)
    }
    private var ink: Color { Color(uiColor: paint.text) }
    private func card(@ViewBuilder _ inside: () -> some View) -> some View {
        VStack(spacing: 6, content: inside).padding(6).background(Color(uiColor: paint.bubble), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
    private func button(_ name: String, _ main: Bool, _ go: @escaping () -> Void) -> some View {
        Button(action: go) {
            Text(name).font(.system(size: 15, weight: .medium)).lineLimit(1).minimumScaleFactor(0.8).foregroundStyle(main ? Color(uiColor: paint.onAccent) : ink)
                .frame(maxWidth: .infinity, minHeight: 40).background(main ? Color(uiColor: paint.accent) : ink.opacity(0.1), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        }.buttonStyle(Springy())
    }
}

/// The picture on the clipboard, small enough to send and large enough to read. It is never opened in full: a keyboard has little memory.
@MainActor enum Paper {
    static func picture() -> String? {
        let board = UIPasteboard.general
        guard let data = ["public.png", "public.jpeg", "public.heic"].lazy.compactMap({ board.data(forPasteboardType: $0) }).first ?? board.image?.jpegData(compressionQuality: 0.9) else { return nil }
        return small(data)
    }
    static func small(_ data: Data) -> String? {
        let how: [CFString: Any] = [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true, kCGImageSourceThumbnailMaxPixelSize: 1600]
        guard let source = CGImageSourceCreateWithData(data as CFData, nil), let cut = CGImageSourceCreateThumbnailAtIndex(source, 0, how as CFDictionary) else { return nil }
        let image = UIImage(cgImage: cut)
        for quality in [0.86, 0.7, 0.5] { if let out = image.jpegData(compressionQuality: quality), out.count <= 1_450_000 { return out.base64EncodedString() } }
        return nil
    }
}
#endif
