import UIKit
@testable import ZevCore

// Draws the real keyboard in the simulator and saves pictures. Built by .github/workflows/ios.yml; not part of the app.
// The backgrounds stand in for the ones iOS draws behind a keyboard.
@MainActor final class Nobody: KeyboardViewDelegate {
    func press(_ key: Keys.Key, _ text: String) {}
    func deleteWord() {}
    func moveCursor(_ steps: Int) {}
    func pick(_ text: String) {}
    func toggleConvert() {}
    func insertDraft() {}
    func cancelVoice() {}
    func take(_ offer: Offer) {}
}

MainActor.assumeIsolated {
    let folder = CommandLine.arguments[1], nobody = Nobody()
    func word(_ t: String, _ first: Bool = false) -> Typist.Suggestion { .init(text: t, primary: first) }
    let scenes: [(String, CGFloat, (KeyboardView) -> Void)] = [
        ("mn", 393, { $0.suggestions = [word("маргааш"), word("маргаашийн"), word("маргаан")] }),
        ("small", 320, { $0.suggestions = [word("сайн"), word("сайхан"), word("сайд")]; $0.shift = true }),
        ("en", 393, { $0.page = .en; $0.english = true; $0.suggestions = [word("байна", true), word("баян")] }),
        ("numbers", 393, { $0.page = .numbers }), ("emoji", 393, { $0.page = .emoji }),
        ("said", 393, { $0.offers = [.remove, .tidy, .english] }),
        ("speaking", 393, { $0.voice = .init(levels: [0.7, 0.9, 0.5, 0.8, 0.3, 0.6, 0.4, 0.2, 0.3, 0.1], note: "0:07") }),
        ("need", 393, { $0.opens = true; $0.voice = .init(levels: [], note: "Аппад нэг удаа нэвтэр") }),
    ]
    for (look, style, back) in [("light", UIUserInterfaceStyle.light, UIColor(red: 0.82, green: 0.83, blue: 0.86, alpha: 1)), ("dark", .dark, UIColor(white: 0.13, alpha: 1))] {
        for (name, width, set) in scenes {
            let size = CGSize(width: width, height: KeyboardView.height(landscape: false)), k = KeyboardView(delegate: nobody)
            k.overrideUserInterfaceStyle = style; set(k); k.frame = CGRect(origin: .zero, size: size); k.relayout()
            let format = UIGraphicsImageRendererFormat(); format.scale = 3
            let picture = UIGraphicsImageRenderer(size: size, format: format).pngData { c in
                back.setFill(); c.fill(CGRect(origin: .zero, size: size))
                UITraitCollection(userInterfaceStyle: style).performAsCurrent { k.draw(k.bounds) }
            }
            try! picture.write(to: URL(fileURLWithPath: "\(folder)/keys-\(name)-\(look).png"))
        }
    }
}
