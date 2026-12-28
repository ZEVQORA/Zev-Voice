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
            #if !STORE // a keyboard in the App Store opens no app
            if mic.open {
                Link(destination: URL(string: "zevvoice://speak")!) { Text("Апп нээх").font(.system(size: 15, weight: .medium)).foregroundStyle(Color(uiColor: mic.paint.onAccent)).frame(width: 100, height: 34).background(Color(uiColor: mic.paint.accent), in: Capsule()) }
                    .simultaneousGesture(TapGesture().onEnded { mic.opening() })
            }
            if !mic.open, let more = mic.more {
                Link(destination: URL(string: "zevvoice://plans")!) { Text(more + " үзэх").font(.system(size: 15, weight: .medium)).foregroundStyle(Color(uiColor: mic.paint.onAccent)).padding(.horizontal, 14).frame(height: 34).background(Color(uiColor: mic.paint.accent), in: Capsule()) }
            }
            #endif
            Button { mic.tap() } label: { face }.buttonStyle(Springy()).disabled(mic.face == .writing)
                .accessibilityLabel(mic.face == .listening ? "Дуусгаад оруулах" : mic.face == .writing ? "Бичиж байна" : "Ярих")
        }.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .trailing).padding(.trailing, 7).animation(.timingCurve(0.2, 1.25, 0.35, 1, duration: 0.36), value: mic.face).animation(.timingCurve(0.16, 1, 0.3, 1, duration: 0.3), value: mic.open).animation(.timingCurve(0.16, 1, 0.3, 1, duration: 0.3), value: mic.more)
    }
    private var face: some View {
        ZStack {
            switch mic.face {
            case .listening: Image(systemName: "checkmark").font(.system(size: 17, weight: .semibold)).foregroundStyle(.white).transition(.scale(scale: 0.4).combined(with: .opacity))
            case .writing: ProgressView().tint(.white).transition(.opacity)
            case .ready: ZevMark().fill(Color.white).frame(width: 19, height: 22).transition(.scale(scale: 0.4).combined(with: .opacity))
            }
        }
        .frame(width: 38, height: 38).background(Color(uiColor: mic.paint.voice), in: Circle()).contentShape(Rectangle())
    }
}
#endif
