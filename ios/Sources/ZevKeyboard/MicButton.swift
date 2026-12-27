#if canImport(UIKit)
import SwiftUI
import UIKit
import ZevCore

@MainActor final class Mic: ObservableObject {
    enum Face { case ready, listening, writing }
    @Published var face = Face.ready
    /// Something has to be done in the app: its button stands next to the voice button.
    @Published var open = false
    /// The plan that has more of what just ran out: its button stands there for a moment.
    @Published var more: String?
    @Published var paint = Palette.apple
    var tap: () -> Void = {}, opening: () -> Void = {}
}

/// The voice button. It never opens the app. When the app is needed, a button that says so stands beside it.
struct MicLink: View {
    @ObservedObject var mic: Mic
    var body: some View {
        HStack(spacing: 6) {
            if mic.open {
                Link(destination: URL(string: "zevvoice://speak")!) { Text("Апп нээх").font(.system(size: 15, weight: .medium)).foregroundStyle(Color(uiColor: mic.paint.onAccent)).frame(width: 100, height: 34).background(Color(uiColor: mic.paint.accent), in: Capsule()) }
                    .simultaneousGesture(TapGesture().onEnded { mic.opening() })
            }
            if !mic.open, let more = mic.more {
                Link(destination: URL(string: "zevvoice://plans")!) { Text(more + " үзэх").font(.system(size: 15, weight: .medium)).foregroundStyle(Color(uiColor: mic.paint.onAccent)).padding(.horizontal, 14).frame(height: 34).background(Color(uiColor: mic.paint.accent), in: Capsule()) }
            }
            Button { mic.tap() } label: { face }.buttonStyle(.plain).disabled(mic.face == .writing)
                .accessibilityLabel(mic.face == .listening ? "Дуусгаад оруулах" : mic.face == .writing ? "Бичиж байна" : "Ярих")
        }.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .trailing).padding(.trailing, 7).animation(.easeOut(duration: 0.18), value: mic.face)
    }
    private var face: some View {
        ZStack {
            switch mic.face {
            case .listening: Image(systemName: "checkmark").font(.system(size: 17, weight: .semibold)).foregroundStyle(.white)
            case .writing: ProgressView().tint(.white)
            case .ready: ZevMark().fill(Color.white).frame(width: 19, height: 22)
            }
        }
        .frame(width: 38, height: 38).background(Color(uiColor: mic.paint.voice), in: Circle()).contentShape(Rectangle())
    }
}
#endif
