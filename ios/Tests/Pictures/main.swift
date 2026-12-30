import SwiftUI
import UIKit
@testable import ZevCore

// Draws the real keyboard in the simulator and saves pictures. Built by .github/workflows/ios.yml; not part of the app.
// The backgrounds stand in for the ones iOS draws behind a keyboard.
@MainActor final class Nobody: KeyboardViewDelegate {
    func press(_ key: Keys.Key, _ text: String) {}
    func slid(_ way: Glide.Way) {}
    func deleteWord() {}
    func moveCursor(_ steps: Int) {}
    func pick(_ text: String) {}
    func toggleConvert() {}
    func insertDraft() {}
    func cancelVoice() {}
    func take(_ offer: Offer) {}
    func closeLine() {}
    func hunt() {}
    func found(_ emoji: String) {}
    func hunted() {}
}

MainActor.assumeIsolated {
    if let u = ["../shared/emoji.tsv"].map({ URL(fileURLWithPath: CommandLine.arguments[1]).deletingLastPathComponent().appendingPathComponent($0) }).first, let t = try? String(contentsOf: u, encoding: .utf8) { Keys.emoji = Keys.pages(t, age: 1) }
    let folder = CommandLine.arguments[1], nobody = Nobody()
    let temuge = CommandLine.arguments.count > 2 ? Face.load(URL(fileURLWithPath: CommandLine.arguments[2]).deletingLastPathComponent().appendingPathComponent("temuge_wink.webp").path) : nil
    func word(_ t: String, _ first: Bool = false) -> Typist.Suggestion { .init(text: t, primary: first) }
    let scenes: [(String, CGFloat, (KeyboardView) -> Void)] = [
        ("mn", 393, { $0.suggestions = [word("маргааш"), word("маргаашийн"), word("маргаан")] }),
        ("small", 320, { $0.suggestions = [word("сайн"), word("сайхан"), word("сайд")]; $0.shift = true }),
        ("en", 393, { $0.page = .en; $0.english = true; $0.suggestions = [word("margaash"), word("margaashiin"), word("market")] }),
        ("numbers", 393, { $0.page = .numbers }), ("emoji", 393, { $0.emoji("") }), ("en-typing", 393, { $0.page = .en; $0.english = true; $0.idle = false; $0.suggestions = [word("margaash"), word("margaashiin"), word("market")] }), ("bold", 393, { $0.form = KeyForm(font: 2) }),
        ("said", 393, { $0.offers = [.remove, .tidy, .english] }),
        ("tools", 393, { $0.offers = [.zev, .clips] }), ("copied", 393, { $0.offers = [.paste, .answerCopied] }), ("picture", 393, { $0.offers = [.pictureInMongolian, .answerPicture] }),
        ("speaking", 393, { $0.voice = .init(sound: true, note: "0:07") }),
        ("ask", 393, { $0.line = "" }), ("ask-small", 320, { $0.line = "Энэ мессежийг богино" }), ("ask-wide", 430, { $0.line = "Энэ мессежийг богино" }),
        ("ask-mend", 393, { $0.mends = [.mend, .gentle, .fieldEnglish]; $0.line = "" }), ("ask-mend-small", 320, { $0.mends = [.mend, .gentle, .fieldMongolian]; $0.line = "" }),
        ("beside", 393, { $0.beside = true; $0.suggestions = [word("маргааш"), word("маргаашийн"), word("маргаан")] }), ("beside-en", 393, { $0.page = .en; $0.english = true; $0.beside = true; $0.suggestions = [word("margaash"), word("margaashiin"), word("market")] }),
        ("ask-long", 375, { $0.line = "Энэ мессежийг илүү эелдэг болгоод, уулзах цагийг маргааш өглөөний арван цаг болгож өөрчлөөд, төгсгөлд нь талархал нэмээд өгөөч" }),
        ("ask-waiting", 393, { $0.line = "Англиар орчуул"; $0.voice = .init(note: "Бодож байна…") }),
        ("need", 393, { $0.opens = true; $0.voice = .init(note: "Аппад нэг удаа нэвтэр") }),
        ("hunt", 393, { $0.hunt = "зүрх"; $0.found = ["❤️", "💔", "💘", "💝", "💖"] }), ("hunt-small", 320, { $0.hunt = ""; $0.found = ["😂", "😭", "🔥", "🙏"] }), ("hunt-none", 393, { $0.hunt = "йййй" }),
    ]
    func save(_ name: String, _ k: KeyboardView, _ style: UIUserInterfaceStyle, _ back: UIColor, pressed: Keys.Key? = nil, long: Bool = false) {
        let format = UIGraphicsImageRendererFormat(); format.scale = 3
        let picture = UIGraphicsImageRenderer(size: k.bounds.size, format: format).pngData { c in
            back.setFill(); c.fill(k.bounds)
            UITraitCollection(userInterfaceStyle: style).performAsCurrent {
                k.draw(k.bounds)
                if !k.wave.isHidden {
                    k.wave.color = k.paint.voice; k.wave.pretend((0..<30).map { (i: Int) -> Double in let t = Double(i), a = sin(t * 0.9), b = cos(t * 0.37); return 0.45 + 0.4 * a * b })
                    c.cgContext.saveGState(); c.cgContext.translateBy(x: k.wave.frame.minX, y: k.wave.frame.minY); k.wave.layer.render(in: c.cgContext); c.cgContext.restoreGState()
                }
                // The voice button is SwiftUI and stands on top of the keyboard.
                let mic = Mic(); mic.paint = k.paint; mic.open = k.opens; mic.face = k.voice?.sound == true ? .listening : .ready
                let button = ImageRenderer(content: MicLink(mic: mic).frame(width: 160, height: 44)); button.scale = 3
                button.uiImage?.draw(in: CGRect(x: k.bounds.width - 160, y: k.lift, width: 160, height: 44))
                if !k.grid.isHidden {
                    k.grid.layoutIfNeeded(); c.cgContext.saveGState(); c.cgContext.translateBy(x: k.grid.frame.minX, y: k.grid.frame.minY); k.grid.layer.render(in: c.cgContext); c.cgContext.restoreGState()
                }
                if !k.trail.isHidden {
                    c.cgContext.saveGState(); c.cgContext.setAlpha(k.trail.alpha); c.cgContext.beginTransparencyLayer(auxiliaryInfo: nil)
                    k.trail.draw(k.trail.bounds); c.cgContext.endTransparencyLayer(); c.cgContext.restoreGState()
                }
                if !k.caret.isHidden { k.paint.voice.setFill(); UIBezierPath(rect: k.caret.frame).fill() }
                if let p = pressed {
                    let above = CGRect(x: 60.0, y: max(0.0, p.y - 50.0), width: 40.0 * Double(p.more.count), height: 50.0)
                    let v = long ? k.pop(p, choices: above) : k.pop(p)
                    c.cgContext.translateBy(x: v.frame.minX, y: v.frame.minY); v.draw(v.bounds)
                }
            }
        }
        try! picture.write(to: URL(fileURLWithPath: "\(folder)/keys-\(name).png"))
    }
    func board(_ width: CGFloat, _ style: UIUserInterfaceStyle, _ set: (KeyboardView) -> Void) -> KeyboardView {
        let k = KeyboardView(delegate: nobody); k.overrideUserInterfaceStyle = style; k.frame = CGRect(x: 0, y: 0, width: width, height: KeyboardView.height(landscape: false)); k.face = temuge; set(k); k.frame.size.height += k.lift; k.relayout(); return k
    }
    func key(_ t: String) -> Keys.Key { Keys.layout(.mn, width: 393, top: 44, row: 52).first { $0.text == t }! }
    for (look, style, back) in [("light", UIUserInterfaceStyle.light, UIColor(red: 0.82, green: 0.83, blue: 0.86, alpha: 1)), ("dark", .dark, UIColor(white: 0.13, alpha: 1))] {
        for (name, width, set) in scenes { save("\(name)-\(look)", board(width, style, set), style, back) }
        save("pressed-\(look)", board(393, style, scenes[0].2), style, back, pressed: key("р"))
        // A finger on its way over «маргааш».
        let slides = board(393, style, { _ in }); var way: [CGPoint] = []
        for t in ["м", "а", "р", "г", "а", "ш"] {
            let one = key(t), to = CGPoint(x: one.x + one.width / 2, y: one.y + one.height / 2)
            if let from = way.last { for i in 1...12 { let part = CGFloat(i) / 12; way.append(CGPoint(x: from.x + (to.x - from.x) * part, y: from.y + (to.y - from.y) * part)) } } else { way.append(to) }
        }
        slides.trail.begin(slides.paint.voice, slides.bounds); slides.trail.follow(way); save("slide-\(look)", slides, style, back)
        let answer = AnswerCard(text: "Монголын хамгийн өндөр уул бол Алтай Таван Богд уулын Хүйтэн оргил. Далайн түвшнээс дээш 4374 метр өндөр.", paint: .apple, put: { _ in }, close: {}, report: {})
        let shown = ImageRenderer(content: answer.frame(width: 393, height: 214).environment(\.colorScheme, style == .dark ? .dark : .light)); shown.scale = 3
        if let png = shown.uiImage?.pngData() { try! png.write(to: URL(fileURLWithPath: "\(folder)/answer-\(look).png")) }
        let fraud = AnswerCard(text: "Залилан байж магадгүй\n\nМөнгө шилжүүлэхээсээ өмнө тэр хүн рүүгээ өөрт чинь байсан дугаараар залгаад асуу.\n\n• Танил хүн яаралтай мөнгө гуйж байна.", paint: .apple, warning: true, put: { _ in }, close: {}, report: {})
        // ImageRenderer leaves out what scrolls, so this one is tall enough to need no scrolling.
        let warned = ImageRenderer(content: fraud.frame(width: 393, height: 340).environment(\.colorScheme, style == .dark ? .dark : .light)); warned.scale = 3
        if let png = warned.uiImage?.pngData() { try! png.write(to: URL(fileURLWithPath: "\(folder)/fraud-\(look).png")) }
        // The height it has on the phone, where it may scroll: a real window, as in the keyboard.
        let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 393, height: 252)); window.overrideUserInterfaceStyle = style
        window.rootViewController = UIHostingController(rootView: fraud); window.isHidden = false; window.layoutIfNeeded()
        RunLoop.main.run(until: Date().addingTimeInterval(1))
        let drawn = UIGraphicsImageRenderer(size: window.bounds.size).pngData { c in window.layer.render(in: c.cgContext) }
        try! drawn.write(to: URL(fileURLWithPath: "\(folder)/fraud-window-\(look).png"))
        let pick = AnswerCard(text: "Хараад хэлье", others: ["Тэгье", "Амжихгүй нь ээ, уучлаарай"], paint: .apple, more: (name: "Өөрөөр хэлэх", go: {}), put: { _ in }, close: {}, report: {})
        let picks = ImageRenderer(content: pick.frame(width: 393, height: 252).environment(\.colorScheme, style == .dark ? .dark : .light)); picks.scale = 3
        if let png = picks.uiImage?.pngData() { try! png.write(to: URL(fileURLWithPath: "\(folder)/choices-\(look).png")) }
        var clips = Clips(pinned: ["Дархан-Уул, 5-р баг, 12-р байр"]); for t in ["The meeting is at 10 am tomorrow", "Монголын хамгийн өндөр уул юу вэ?", "Маргааш уулзах уу?"] { clips.add(t) }
        let list = ImageRenderer(content: ClipList(clips: clips.list(), text: true, picture: false, paint: .apple, copied: { _ in }, act: { _, _ in }, close: {}).frame(width: 393, height: 268).background(Color(uiColor: back)).environment(\.colorScheme, style == .dark ? .dark : .light)); list.scale = 3
        if let png = list.uiImage?.pngData() { try! png.write(to: URL(fileURLWithPath: "\(folder)/clips-\(look).png")) }
        save("top-\(look)", board(393, style, scenes[0].2), style, back, pressed: key("ф"))
    }
    if CommandLine.arguments.count > 2, let photo = UIImage(contentsOfFile: CommandLine.arguments[2]) {
        for dark in [true, false] {
            let solid = max(0.6, Picture.needed(dark: dark)), style: UIUserInterfaceStyle = dark ? .dark : .light
            for (i, name) in [(0, "photo"), (6, "photo-speaking")] { save("\(name)-\(dark ? "dark" : "light")", board(393, style, { $0.photo = photo; $0.photoDark = dark; $0.paint = .photo(dark: dark, solid: solid); scenes[i].2($0) }), style, UIColor(white: dark ? 0.13 : 0.84, alpha: 1)) }
        }
    }
    // The look before iOS 26, or after it, whichever this simulator is not.
    Palette.glass.toggle()
    for (look, style) in [("light", UIUserInterfaceStyle.light), ("dark", .dark)] { save("other-\(look)", board(393, style, { $0.paint = .apple; scenes[2].2($0) }), style, UIColor(white: style == .dark ? 0.17 : 0.84, alpha: 1)) }
    Palette.glass.toggle()
    for (name, form) in [("zev", KeyForm(make: 0)), ("samsung", KeyForm(make: 2)), ("split", KeyForm(place: 1)), ("left", KeyForm(shape: 1, place: 2)), ("flat", KeyForm(shape: 2, flat: true))] {
        for (look, style) in [("light", UIUserInterfaceStyle.light), ("dark", .dark)] {
            save("form-\(name)-\(look)", board(393, style, { $0.form = form; $0.paint = .plain(form.make); $0.frame.size.height = KeyboardView.height(landscape: false, form: form); scenes[0].2($0) }), style, UIColor(white: style == .dark ? 0.13 : 0.84, alpha: 1))
        }
    }
    for (n, t) in Theme.all.enumerated() {
        let style: UIUserInterfaceStyle = t.dark ? .dark : .light
        save("theme\(n + 1)", board(393, style, { $0.paint = .of(t); if n % 2 == 0 { scenes[0].2($0) } else { $0.voice = .init(sound: true, note: "0:07") } }), style, UIColor(white: t.dark ? 0.13 : 0.84, alpha: 1), pressed: n == 0 ? key("р") : nil)
    }
}
