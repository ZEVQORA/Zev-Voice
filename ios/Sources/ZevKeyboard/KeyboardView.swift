#if canImport(UIKit)
import UIKit
import ZevCore

/// The keyboard's colours. `apple` has no background of its own, so that the one iOS draws shows through, and keys that are
/// only a lighter shade of it. A theme the user chose brings everything itself.
struct Palette {
    var back: [UIColor] = []
    var key, side, down, text, quiet, line, bubble, voice, accent, onAccent: UIColor
    /// The lower edge of a key, on the systems where Apple's keys have one.
    var shadow: UIColor?

    static func color(_ v: UInt32, _ a: CGFloat = 1) -> UIColor {
        func part(_ shift: UInt32) -> CGFloat { let byte: UInt32 = (v >> shift) & 255; return CGFloat(byte) / 255.0 }
        return UIColor(red: part(16), green: part(8), blue: part(0), alpha: a)
    }
    private static func pair(_ light: UInt32, _ a: CGFloat, _ dark: UInt32, _ b: CGFloat) -> UIColor {
        let day = color(light, a), night = color(dark, b); return UIColor { (t: UITraitCollection) -> UIColor in t.userInterfaceStyle == .dark ? night : day }
    }
    /// From iOS 26 Apple's keys are all of one glass, without an edge, and rounder. Before that the letters are lighter than the other keys and
    /// stand on a thin shadow. The numbers are measured from both.
    nonisolated(unsafe) static var glass: Bool = { if #available(iOS 26, *) { return true }; return false }()
    static var apple: Palette {
        let key = glass ? pair(0xFFFFFF, 0.9, 0xFFFFFF, 0.164) : pair(0xFFFFFF, 1, 0xFFFFFF, 0.3)
        let side = glass ? key : pair(0xABB1BA, 1, 0xFFFFFF, 0.12)
        let down = glass ? pair(0xC3C6CE, 1, 0xFFFFFF, 0.34) : pair(0xFFFFFF, 1, 0xFFFFFF, 0.36)
        let shadow: UIColor? = glass ? nil : pair(0x000000, 0.3, 0x000000, 0.7)
        return Palette(key: key, side: side, down: down, text: pair(0x000000, 1, 0xFFFFFF, 1), quiet: pair(0x3C3C43, 0.6, 0xEBEBF5, 0.6), line: pair(0x3C3C43, 0.2, 0xEBEBF5, 0.18),
                       bubble: pair(0xFFFFFF, 1, 0x6B6B70, 1), voice: color(0x0A7CFF), accent: pair(0x0759C4, 1, 0x0A6FD8, 1), onAccent: color(0xFFFFFF), shadow: shadow)
    }
    /// Keys on the user's own picture.
    static func photo(dark: Bool, solid: Double) -> Palette {
        let base: UInt32 = dark ? 0x000000 : 0xffffff, light: UInt32 = 0xffffff, navy: UInt32 = 0x022259
        let ink = color(dark ? light : navy), paper = color(dark ? navy : light), see = CGFloat(solid), more: CGFloat = min(1, see + 0.16)
        let down: UInt32 = dark ? 0x4a4f5a : 0xb9cde9, bubble: UInt32 = dark ? 0x20242c : 0xffffff
        return Palette(key: color(base, see), side: color(base, more), down: color(down), text: ink, quiet: ink, line: ink.withAlphaComponent(0.25),
                       bubble: color(bubble), voice: color(0x0A7CFF), accent: ink, onAccent: paper)
    }
    /// The plain look of a make, by day or night as the phone is.
    static func plain(_ make: Int) -> Palette {
        guard let d = Theme.plain(make, night: false), let n = Theme.plain(make, night: true) else { return apple }
        let day = of(d), night = of(n)
        func both(_ part: KeyPath<Palette, UIColor>) -> UIColor { let a = day[keyPath: part], b = night[keyPath: part]; return UIColor { (t: UITraitCollection) -> UIColor in t.userInterfaceStyle == .dark ? b : a } }
        let ground: [UIColor] = [both(\.back[0]), both(\.back[1])]
        return Palette(back: ground, key: both(\.key), side: both(\.side), down: both(\.down), text: both(\.text), quiet: both(\.quiet), line: both(\.line),
                       bubble: both(\.bubble), voice: day.voice, accent: both(\.accent), onAccent: both(\.onAccent))
    }
    static func of(_ t: Theme?) -> Palette {
        guard let t else { return apple }
        func mix(_ a: UInt32, _ b: UInt32, _ part: Double) -> UInt32 {
            var out: UInt32 = 0
            for shift: UInt32 in [16, 8, 0] {
                let x = Double((a >> shift) & 255), y = Double((b >> shift) & 255)
                let one: Double = x * part + y * (1 - part)
                out |= UInt32(one) << shift
            }
            return out
        }
        let down = color(mix(t.text, t.key, 0.22)), bubble = color(t.dark ? mix(0xFFFFFF, t.key, 0.14) : t.key), text = color(t.text)
        return Palette(back: [color(t.top), color(t.bottom)], key: color(t.key), side: color(t.side), down: down, text: text, quiet: text,
                       line: color(t.text, 0.2), bubble: bubble, voice: color(t.voice), accent: color(t.accent), onAccent: color(t.on))
    }
}

@MainActor protocol KeyboardViewDelegate: AnyObject {
    func press(_ key: Keys.Key, _ text: String)
    /// The finger slid over the letters of a word.
    func slid(_ way: Glide.Way)
    /// The line over the emoji: looks for one by a word. Then a found one, or the cross.
    func hunt(); func found(_ emoji: String); func hunted()
    func deleteWord()
    func moveCursor(_ steps: Int)
    func pick(_ text: String)
    func toggleConvert()
    func insertDraft()
    func cancelVoice()
    func take(_ offer: Offer)
    func closeLine()
}

/// One button in the strip. Three at most at a time, and each says what it does.
enum Offer: Equatable {
    case remove, putBack, tidy, english, done
    case ask, tidySelection, englishSelection
    case zev, clips
    case paste, answerCopied, pictureInMongolian, answerPicture
    case again, forget
    case mend, gentle, fieldEnglish, fieldMongolian
    var title: String {
        switch self {
        case .remove: return "Устгах"
        case .putBack: return "Буцаах"
        case .tidy, .tidySelection: return "Цэгцлэх"
        case .english, .englishSelection, .fieldEnglish: return "Англиар"
        case .fieldMongolian: return "Монголоор"
        case .mend: return "Алдаа засах"
        case .gentle: return "Эелдэг болгох"
        case .done: return "Болсон"
        case .ask: return "Дуугаар засах"
        case .zev: return "Зэвээс асуух"
        case .clips: return "Хуулсан"
        case .paste: return "Буулгах"
        case .answerCopied: return "Хариулах"
        case .pictureInMongolian: return "Зургийг орчуулах"
        case .answerPicture: return "Зурагт хариулах"
        case .forget: return "✕"
        case .again: return "Дахин илгээх"
        }
    }
    var main: Bool { [.remove, .putBack, .ask, .again, .mend].contains(self) }
    var weight: CGFloat { switch self { case .ask: return 1.4; case .gentle: return 1.25; case .mend: return 1.1; case .again: return 4; default: return 1 } }
}

@MainActor private func fill(_ r: CGRect, _ radius: CGFloat, _ color: UIColor) { color.setFill(); UIBezierPath(roundedRect: r, cornerRadius: radius).fill() }
/// `KeyForm.fonts`, as the user chose it.
@MainActor private var letters = 0
@MainActor private func font(_ size: CGFloat, _ weight: UIFont.Weight) -> UIFont {
    if letters == 1, let f = UIFont(name: weight == .regular ? "Onest-Regular" : "Onest-Medium", size: size) { return f }
    return .systemFont(ofSize: size, weight: letters == 2 ? .bold : weight)
}
@MainActor private func label(_ s: String, _ r: CGRect, _ size: CGFloat, _ color: UIColor, _ weight: UIFont.Weight = .regular) {
    let style = NSMutableParagraphStyle(); style.alignment = .center; style.lineBreakMode = .byTruncatingTail
    var face = font(size, weight)
    let wide = (s as NSString).size(withAttributes: [.font: face]).width
    if wide > r.width { face = font(max(12, size * r.width / wide - 0.3), weight) }
    (s as NSString).draw(in: CGRect(x: r.minX, y: r.midY - face.lineHeight / 2, width: r.width, height: face.lineHeight), withAttributes: [.font: face, .foregroundColor: color, .paragraphStyle: style])
}

/// Draws the keys and turns fingers into key presses. Knows nothing about the text field.
final class KeyboardView: UIView, UIInputViewAudioFeedback {
    private static let strip: CGFloat = 44
    static func height(landscape: Bool, form: KeyForm = KeyForm()) -> CGFloat { strip + 4 * ((landscape ? 38 : 54) * CGFloat(form.tall * form.rise)).rounded() + 2 }
    var enableInputClicksWhenVisible: Bool { true }

    var page = Keys.Page.mn, shift = false, capsLock = false, english = false, convert = false, globe = false
    /// What the field is for, and the sign of what Return does there.
    var field = Keys.Field.text, action = "return"
    /// False: automatic correction is off in the app.
    var convertible = true
    /// Nobody types: there is room for the choice between Latin and Cyrillic. While somebody types the words have the whole strip.
    var idle = true
    private var choosing: Bool { english && convertible && (convert || idle) }
    let grid = EmojiGrid()
    /// The group of emoji in sight.
    private var group = 0
    /// The language, on the space bar for a moment after it changed.
    private let tongue = UILabel()
    private var told: Keys.Page?
    var suggestions: [Typist.Suggestion] = [], draft: String?
    /// Temuge, for the button that opens the line to Zev.
    var face: UIImage?
    /// What the user types to Zev, in place of the strip. Nil: closed.
    var line: String? { didSet { if line != oldValue { relayout() } } }
    /// The word an emoji is looked for by, while the keys write into it, and what was found. Nil: nothing is looked for.
    var hunt: String?, found: [String] = []
    /// Over the emoji stands the line that looks for one, when nothing else needs the strip.
    private var hunts: Bool { page == .emoji && voice == nil && line == nil && offers.isEmpty && draft == nil }
    /// How much higher the keyboard is when that needs a second or third row.
    private(set) var lift: CGFloat = 0
    var grew: (() -> Void)?
    private var rows: [String] = []
    /// The cursor in the line. A view of its own, so that nothing is drawn when it blinks.
    let caret = UIView()
    /// While somebody speaks the strip shows the sound instead of words; without `sound` only the note.
    struct Voice: Equatable {
        var sound = false
        var note: String
    }
    var voice: Voice? { didSet { if voice != oldValue { (voice == nil) == (oldValue == nil) && voice?.sound == oldValue?.sound ? setNeedsDisplay(top) : relayout() } } }
    let wave = WaveView()
    /// Called when a finger lands on a key.
    var touched: (() -> Void)?
    var paint = Palette.apple { didSet { drawn = ""; relayout() } }
    var form = KeyForm() { didSet { letters = form.font; if form != oldValue { drawn = ""; relayout() } } }
    /// How much the picture is dimmed.
    var dim = CGFloat(Picture.dim) { didSet { if dim != oldValue { cut = nil; drawn = ""; relayout() } } }
    /// The user's own picture. It is cut to size once, not at every tap.
    var photo: UIImage? { didSet { if photo !== oldValue { cut = nil; drawn = ""; relayout() } } }
    private var cut: UIImage?
    /// White over a light picture, black over a dark one, so that the keys stand out.
    var photoDark = true
    /// What can be done with the text just dictated, selected or copied. Takes the place of the suggested words.
    var offers: [Offer] = []
    /// What can be done with the text in the field: a row over the empty line to Zev.
    var mends: [Offer] = [] { didSet { if mends != oldValue { relayout() } } }
    /// Temuge stands beside the words: nobody types now.
    var beside = false
    private var shelf: CGFloat { line == "" && voice == nil && !mends.isEmpty ? Self.strip : 0 }
    /// The button that opens the app stands next to the voice button. Only when there is something to do in the app.
    var opens = false { didSet { if opens != oldValue { relayout() } } }
    var mic: UIView? { didSet { if let mic { addSubview(mic) } } }
    private weak var delegate: KeyboardViewDelegate?
    private var keys: [Keys.Key] = [], slots: [(rect: CGRect, title: String, primary: Bool, run: () -> Void)] = [], pressedSlot: Int?

    private final class Finger { var key: Keys.Key; let start: CGPoint; var x: CGFloat; var pop: PopView?; var dragging = false, open = false, choice = 0; var timer: Timer?
        /// Where it went, when it began on a letter, and whether it writes a word.
        var way: [CGPoint] = [], slides = false
        /// Shift was held down while a letter was tapped.
        var used = false
        init(_ k: Keys.Key, _ p: CGPoint) { key = k; start = p; x = p.x } }
    private var fingers: [ObjectIdentifier: Finger] = [:]
    /// A finger may slide over the letters of a word.
    var sliding = false
    let trail = TrailView()

    init(delegate: KeyboardViewDelegate) {
        self.delegate = delegate; super.init(frame: .zero)
        isMultipleTouchEnabled = true; backgroundColor = .clear; isOpaque = false; contentMode = .redraw; clipsToBounds = false
        addSubview(wave); wave.isHidden = true; addSubview(caret); caret.isHidden = true; addSubview(trail); addSubview(grid); grid.isHidden = true; addSubview(tongue); tongue.textAlignment = .center; tongue.isUserInteractionEnabled = false; tongue.isAccessibilityElement = false; tongue.alpha = 0
        grid.picked = { [weak self] s in self?.touched?(); self?.delegate?.press(Keys.sign(s), s) }
        grid.moved = { [weak self] g in guard let self, g != group else { return }; group = g; setNeedsDisplay(CGRect(x: 0, y: grid.frame.maxY, width: bounds.width, height: bounds.height - grid.frame.maxY)) }
        registerForTraitChanges([UITraitUserInterfaceStyle.self]) { (v: KeyboardView, _: UITraitCollection) in v.setNeedsDisplay() }
    }
    required init?(coder: NSCoder) { nil }
    override func layoutSubviews() { super.layoutSubviews(); relayout() }

    private var top: CGRect { CGRect(x: 0, y: 0, width: bounds.width, height: Self.strip + lift) }
    private static let ink = UIFont.systemFont(ofSize: 17), rowHeight: CGFloat = 21
    private func wide(_ s: String) -> CGFloat { NSString(string: s).size(withAttributes: [.font: Self.ink]).width }
    /// Cuts the line into rows, three at most and one when the phone lies on its side, and puts the cursor at the end.
    private func measure() {
        let was = lift; rows = []; lift = 0; caret.isHidden = true
        if let line, voice == nil {
            let room = Double(bounds.width - 134)
            rows = AskLine.rows(line, width: room, most: bounds.width > 500 ? 1 : 3) { (part: String) -> Double in Double(self.wide(part)) }
            lift = CGFloat(rows.count - 1) * Self.rowHeight + shelf
            caret.frame = CGRect(x: 68 + min(CGFloat(room), wide(rows.last ?? "")), y: lift + 11, width: 2, height: Self.rowHeight + 1); caret.backgroundColor = paint.voice; caret.isHidden = false
            caret.layer.removeAllAnimations()
            if !UIAccessibility.isReduceMotionEnabled {
                let blink = CAKeyframeAnimation(keyPath: "opacity"); blink.values = [1, 0]; blink.keyTimes = [0, 0.5, 1]; blink.calculationMode = .discrete; blink.duration = 1.06; blink.repeatCount = .infinity
                caret.layer.add(blink, forKey: "blink")
            }
        }
        if lift != was { grew?() }
    }
    private func drawLine() {
        drawClose(); fill(CGRect(x: 56, y: shelf + 5, width: bounds.width - 114, height: lift - shelf + Self.strip - 10), 17, paint.key)
        for (i, s) in slots.enumerated().dropFirst(2) {
            let r = s.rect.insetBy(dx: 3, dy: 5); fill(r, r.height / 2, i == pressedSlot ? paint.down : s.primary ? paint.accent : paint.key)
            label(s.title, r.insetBy(dx: 8, dy: 0), 15, s.primary && i != pressedSlot ? paint.onAccent : paint.text, .medium)
        }
        for (i, row) in (line == "" ? ["Зэвээс асуу"] : rows).enumerated() {
            let at = CGPoint(x: line == "" ? 73 : 68, y: shelf + 22 + CGFloat(i) * Self.rowHeight - Self.ink.lineHeight / 2)
            NSString(string: row).draw(at: at, withAttributes: [.font: Self.ink, .foregroundColor: line == "" ? paint.quiet : paint.text])
        }
    }
    /// What the keys looked like when they were last drawn. Most changes are only in the strip, and then only it is drawn.
    private var drawn = ""
    func relayout() {
        guard bounds.width > 0 else { return }
        measure()
        let room: CGFloat = (bounds.height - Self.strip - lift - 2) / 4, edge: Double = quietSpace && bounds.width < 500 ? 3.67 : 0
        let now = "\(bounds.size) \(lift) \(page) \(shift) \(capsLock) \(english) \(globe) \(field) \(action)", same = now == drawn; drawn = now
        if !same { keys = Keys.layout(page, width: bounds.width, top: Self.strip + lift, row: room, globe: globe, form: form, margin: edge, field: field) }
        grid.isHidden = page != .emoji
        if !grid.isHidden { grid.fit(CGRect(x: 0, y: Self.strip + lift, width: bounds.width, height: 3 * room), paint) }
        tell()
        slots = []
        var left: CGFloat = 4; let right = bounds.width - (opens ? 166 : 54)
        mic?.frame = CGRect(x: right, y: lift, width: bounds.width - right, height: Self.strip)
        wave.frame = CGRect(x: 58, y: 0, width: max(0, right - 58 - 44), height: Self.strip); wave.color = paint.voice; wave.isHidden = voice?.sound != true
        if voice != nil {
            slots.append((CGRect(x: left, y: 0, width: 50, height: Self.strip), "Болих", false, { [weak self] in self?.delegate?.cancelVoice() }))
        } else if let line {
            slots = [(CGRect(x: 0, y: lift, width: 54, height: Self.strip), "Хаах", false, { [weak self] in self?.delegate?.closeLine() }), (CGRect(x: 54, y: shelf, width: right - 54, height: lift - shelf + Self.strip), line.isEmpty ? "Зэвээс асуу" : line, false, {})]
            if shelf > 0 {
                let one = (bounds.width - 8) / mends.reduce(0) { $0 + $1.weight }
                for o in mends { slots.append((CGRect(x: left, y: 0, width: one * o.weight, height: Self.strip), o.title, o.main, { [weak self] in self?.delegate?.take(o) })); left += one * o.weight }
            }
        } else if hunt != nil {
            slots.append((CGRect(x: 0, y: 0, width: 54, height: Self.strip), "Хайлтыг хаах", false, { [weak self] in self?.delegate?.hunted() }))
            let from = max(168, bounds.width * 0.42), n = min(found.count, Int((right - from) / 38)), w = (right - from) / CGFloat(max(1, n))
            for (i, e) in found.prefix(n).enumerated() { slots.append((CGRect(x: from + CGFloat(i) * w, y: 0, width: w, height: Self.strip), e, false, { [weak self] in self?.delegate?.found(e) })) }
        } else if hunts {
            slots.append((CGRect(x: left, y: 0, width: right - left, height: Self.strip), "Эможи хайх", false, { [weak self] in self?.delegate?.hunt() }))
        } else if offers.isEmpty {
            if beside, draft == nil { slots.append((CGRect(x: left, y: 0, width: 44, height: Self.strip), Offer.zev.title, false, { [weak self] in self?.delegate?.take(.zev) })); left += 44 }
            if choosing { slots.append((CGRect(x: left, y: 0, width: 66, height: Self.strip), convert ? "Кирилл" : "Латин", convert, { [weak self] in self?.delegate?.toggleConvert() })); left += 70 }
        }
        if voice != nil || line != nil || hunt != nil || hunts {
        } else if !offers.isEmpty {
            let one = (right - left) / offers.reduce(0) { $0 + $1.weight }
            for o in offers { let w = o == .zev ? 44 : one * o.weight; slots.append((CGRect(x: left, y: 0, width: w, height: Self.strip), o.title, o.main, { [weak self] in self?.delegate?.take(o) })); left += w }
        } else if let draft {
            slots.append((CGRect(x: left, y: 0, width: right - left, height: Self.strip), "Оруулах: " + draft, true, { [weak self] in self?.delegate?.insertDraft() }))
        } else {
            let w = (right - left) / CGFloat(max(1, suggestions.count))
            for (i, s) in suggestions.enumerated() { slots.append((CGRect(x: left + CGFloat(i) * w, y: 0, width: w, height: Self.strip), s.text, s.primary, { [weak self] in self?.delegate?.pick(s.text) })) }
        }
        var all: [Any] = slots.map { slot in element(slot.title, slot.rect, slot.run) }
        if let mic { all.append(mic) }
        if page == .emoji { all.append(grid) }
        accessibilityElements = all + keyElements(same)
        same ? setNeedsDisplay(top) : setNeedsDisplay()
    }
    /// Keys like Apple's own.
    private var apples: Bool { form.make == KeyForm.iphone }
    private var quietSpace: Bool { apples && Palette.glass }
    /// Apple's space bar is empty; the language stands on it for a moment.
    private func tell() {
        tongue.isHidden = !quietSpace || page != .mn && page != .en
        guard !tongue.isHidden, let k = keys.first(where: { $0.kind == .space }) else { return }
        tongue.frame = seen(k); if told == page { return }; told = page
        tongue.text = page == .mn ? "Монгол" : "English"; tongue.font = font(16, .regular); tongue.textColor = paint.quiet; tongue.layer.removeAllAnimations(); tongue.alpha = 1
        UIView.animate(withDuration: 0.35, delay: 1.2, options: [.allowUserInteraction, .curveEaseOut]) { self.tongue.alpha = 0 }
    }
    /// Opens the emoji, or goes to a group of them.
    func emoji(_ name: String) {
        if page != .emoji { page = .emoji; group = 0; relayout(); grid.start() } else if let g = Keys.groups.firstIndex(of: name) { grid.go(g) }
    }
    private var elements: [Element] = []
    private func keyElements(_ same: Bool) -> [Element] {
        if !same || elements.isEmpty { elements = keys.map { k in element(name(k), rect(k), { [weak self] in self.map { $0.delegate?.press(k, $0.shown(k)) } }) } }
        return elements
    }
    private func rect(_ k: Keys.Key) -> CGRect { CGRect(x: k.x, y: k.y, width: k.width, height: k.height) }
    /// The part of it that people see.
    private func seen(_ k: Keys.Key) -> CGRect {
        let room = form.inset(mongolian: page == .mn), dy: CGFloat = bounds.height > 220 ? CGFloat(room.y) : 3
        return CGRect(x: k.x + k.before, y: k.y, width: k.width - k.before - k.after, height: k.height).insetBy(dx: CGFloat(room.x), dy: dy)
    }
    private var upper: Bool { shift || capsLock }
    private func shown(_ k: Keys.Key) -> String { upper ? k.text.uppercased() : k.text }

    // MARK: drawing

    private func symbol(_ name: String, _ r: CGRect, _ size: CGFloat, _ color: UIColor? = nil) {
        guard let i = UIImage(systemName: name, withConfiguration: UIImage.SymbolConfiguration(pointSize: size, weight: .regular))?.withTintColor(color ?? paint.text, renderingMode: .alwaysOriginal) else { return }
        i.draw(at: CGPoint(x: r.midX - i.size.width / 2, y: r.midY - i.size.height / 2))
    }
    private func drawClose() {
        let close = CGRect(x: 7, y: lift + 6, width: 44, height: Self.strip - 12)
        fill(close, 16, pressedSlot == 0 ? paint.down : paint.key); symbol("xmark", close, 15)
    }
    private func drawVoice(_ v: Voice) {
        drawClose()
        let right = bounds.width - (opens ? 166 : 54)
        if photo != nil { fill(CGRect(x: 56, y: 5, width: right - 60, height: Self.strip - 10), 12, paint.side) }
        if v.sound { label(v.note, CGRect(x: right - 44, y: 0, width: 44, height: Self.strip), 14, paint.text, .medium) }
        else { label(v.note, CGRect(x: 58, y: 0, width: right - 62, height: Self.strip), 16, paint.text, .medium) }
    }
    /// A theme's background has round corners: iOS draws its own around the keyboard.
    private func drawBack() {
        if let photo {
            if cut?.size != bounds.size {
                cut = UIGraphicsImageRenderer(size: bounds.size).image { _ in
                    UIBezierPath(roundedRect: bounds, cornerRadius: 20).addClip()
                    let k = max(bounds.width / photo.size.width, bounds.height / photo.size.height), w = photo.size.width * k, h = photo.size.height * k
                    photo.draw(in: CGRect(x: (bounds.width - w) / 2, y: (bounds.height - h) / 2, width: w, height: h))
                    fill(bounds, 0, UIColor(white: photoDark ? 0 : 1, alpha: dim))
                }
            }
            cut?.draw(at: .zero); return
        }
        guard let first = paint.back.first, let last = paint.back.last, let c = UIGraphicsGetCurrentContext(),
              let g = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: [first.cgColor, last.cgColor] as CFArray, locations: [0, 1]) else { return }
        c.saveGState(); UIBezierPath(roundedRect: bounds, cornerRadius: 20).addClip(); c.drawLinearGradient(g, start: .zero, end: CGPoint(x: 0, y: bounds.height), options: []); c.restoreGState()
    }
    override func draw(_ dirty: CGRect) {
        letters = form.font // another keyboard may have been drawn meanwhile
        drawBack()
        if dirty.minY < top.height { drawStrip() }
        drawKeys(dirty)
    }
    private func drawHunt(_ word: String) {
        drawClose(); let end = max(168, bounds.width * 0.42), r = CGRect(x: 56, y: 5, width: end - 60, height: Self.strip - 10); fill(r, 17, paint.key)
        var s = word; while s.count > 1, wide(s) > r.width - 24 { s.removeFirst() } // the end of a long word is what is written now
        NSString(string: word.isEmpty ? "Хайх үг" : s).draw(at: CGPoint(x: r.minX + 13, y: r.midY - Self.ink.lineHeight / 2), withAttributes: [.font: Self.ink, .foregroundColor: word.isEmpty ? paint.quiet : paint.text])
        fill(CGRect(x: r.minX + (word.isEmpty ? 9 : 14 + wide(s)), y: r.midY - 11, width: 2, height: 22), 1, paint.voice)
        for (i, e) in slots.enumerated().dropFirst() { if i == pressedSlot { fill(e.rect.insetBy(dx: 1, dy: 5), 10, paint.down) }; label(e.title, e.rect, 27, paint.text) }
        if slots.count == 1 { label("Олдсонгүй", CGRect(x: end, y: 0, width: (mic?.frame.minX ?? bounds.width) - end, height: Self.strip), 15, paint.quiet) }
    }
    private func drawStrip() {
        if let voice { drawVoice(voice) } else if line != nil { drawLine(); return } else if let hunt { drawHunt(hunt); return }
        if hunts, let s = slots.first {
            let r = s.rect.insetBy(dx: 3, dy: 5); fill(r, r.height / 2, pressedSlot == 0 ? paint.down : paint.key); symbol("magnifyingglass", CGRect(x: r.minX + 8, y: r.minY, width: 24, height: r.height), 15, paint.quiet)
            NSString(string: s.title).draw(at: CGPoint(x: r.minX + 37, y: r.midY - Self.ink.lineHeight / 2), withAttributes: [.font: Self.ink, .foregroundColor: paint.quiet]); return
        }
        let words = voice == nil && offers.isEmpty && draft == nil
        for (i, s) in slots.enumerated() where voice == nil {
            let r = s.rect.insetBy(dx: 3, dy: 5), lead = words && beside ? 1 : 0, toggle = choosing && offers.isEmpty && i == lead
            if offers.isEmpty ? i < lead : offers[i] == .zev, let face, let c = UIGraphicsGetCurrentContext() {
                let round = CGRect(x: r.midX - 15, y: r.midY - 15, width: 30, height: 30)
                c.saveGState(); UIBezierPath(ovalIn: round).addClip(); face.draw(in: round, blendMode: .normal, alpha: i == pressedSlot ? 0.6 : 1); c.restoreGState(); continue
            }
            if toggle || !words {
                fill(r, r.height / 2, s.primary ? paint.accent : i == pressedSlot ? paint.down : paint.key)
                if s.title == Offer.clips.title || s.title == Offer.paste.title { // with a clipboard before the word
                    let wide = NSString(string: s.title).size(withAttributes: [.font: UIFont.systemFont(ofSize: 16, weight: .medium)]).width
                    symbol("doc.on.clipboard", CGRect(x: r.midX - wide / 2 - 22, y: r.minY, width: 20, height: r.height), 15)
                    label(s.title, r.insetBy(dx: 8, dy: 0).offsetBy(dx: 9, dy: 0), 16, paint.text, .medium); continue
                }
                label(s.title, r.insetBy(dx: 8, dy: 0), toggle ? 14 : offers.count > 2 ? 15 : 16, s.primary ? paint.onAccent : paint.text, .medium); continue
            }
            if photo != nil { fill(r, 9, i == pressedSlot ? paint.down : paint.side); label(s.title, r.insetBy(dx: 5, dy: 0), 17, paint.text); continue }
            // As Apple shows them: a hairline between the words, and a key under the one that the space bar will take.
            if s.primary || i == pressedSlot { fill(r, quietSpace ? r.height / 2 : 8, paint.key) }
            else if i > 0, !slots[i - 1].primary, i != lead + (choosing ? 1 : 0) { paint.line.setFill(); UIBezierPath(roundedRect: CGRect(x: s.rect.minX, y: 10, width: 1, height: Self.strip - 20), cornerRadius: 0.5).fill() }
            label(s.title, r.insetBy(dx: 5, dy: 0), 17, paint.text)
        }
    }
    private func drawKeys(_ dirty: CGRect) {
        let blank = fingers.values.contains { $0.dragging }, corner = apples && form.shape == 0 ? (Palette.glass ? 8.2 : 5) : CGFloat(form.radius), like = form.make == KeyForm.samsung
        var big: CGFloat = 21
        if apples { big = page == .en ? 25 : page == .mn ? 23.5 : 22; if upper, page == .en || page == .mn { big -= 2.5 } }
        else if !like { big = upper ? 22 : 24; if bounds.width <= 500 { big -= 1 } }
        for k in keys where rect(k).intersects(dirty) {
            let r = seen(k), down = fingers.values.contains { $0.key == k } && !pops(k), plain = k.kind == .text || k.kind == .space
            if page == .emoji {
                let one = r.insetBy(dx: -1.5, dy: 0), on = k.text == Keys.groups[group] || down
                if on { fill(CGRect(x: one.midX - min(17, one.width / 2), y: one.midY - 17, width: min(34, one.width), height: 34), 10, paint.key) }
                switch k.kind {
                case .page: label(english ? "ABC" : k.text, one, 16, paint.text)
                case .delete: symbol(down ? "delete.left.fill" : "delete.left", one, 18)
                case .globe: symbol("globe", one, 18)
                default:
                    let g = Keys.groups.firstIndex(of: k.text) ?? 0
                    Keys.icons[g].isEmpty ? label("^_^", one, 12, on ? paint.text : paint.quiet, .medium) : symbol(Keys.icons[g], one, 16, on ? paint.text : paint.quiet)
                }
                continue
            }
            if !(form.flat && k.kind == .text && !down) { if let shadow = paint.shadow { fill(r.offsetBy(dx: 0, dy: 1), min(corner, r.height / 2), shadow) }; fill(r, min(corner, r.height / 2), down ? paint.down : plain || k.kind == .shift && upper ? paint.key : paint.side) } // flat: only letters, no boxes
            if blank && k.kind != .space { continue }
            switch k.kind {
            case .text: label(shown(k), r.insetBy(dx: -2, dy: 0), big, paint.text)
            case .space: if !quietSpace || blank { label(blank ? "" : page == .mn ? "Монгол" : page == .en ? "English" : "зай", r, 15, paint.quiet) }
            case .shift: symbol(capsLock ? "capslock.fill" : shift ? "shift.fill" : "shift", r, 18)
            case .delete: symbol(down ? "delete.left.fill" : "delete.left", r, 18)
            case .enter: line == nil ? symbol(action, r, 18) : label("Асуух", r.insetBy(dx: 2, dy: 0), 16, paint.text)
            case .globe: symbol("globe", r, 19)
            case .emoji: symbol("face.smiling", r, 21)
            case .language: label(page == .en || page != .mn && english ? "МН" : "EN", r, 16, paint.text)
            case .page: label(k.text == "АБВ" ? english ? "ABC" : k.text : !like ? k.text : k.text == "#+=" ? "1/2" : page == .more ? "2/2" : "!#1", r, apples ? 17.5 : 16, paint.text)
            }
        }
    }
    private func pops(_ k: Keys.Key) -> Bool { k.kind == .text && page != .emoji }
    private func choices(_ f: Finger) -> CGRect {
        let w = 40 * CGFloat(f.key.more.count), x = min(max(4, f.key.x + f.key.width / 2 - 20), bounds.width - 4 - w)
        return CGRect(x: x, y: max(0, f.key.y - 50), width: w, height: 50)
    }
    /// The pressed letter grows out of its key, as on Apple's keyboard. It has a view of its own: a tap draws only that.
    func pop(_ key: Keys.Key, choices open: CGRect? = nil, choice: Int = 0) -> PopView {
        let k = seen(key)
        if open == nil, quietSpace { // from iOS 26: a letter of its own over the key, not grown out of it
            let high = min(65, k.minY - 3.3), wide: CGFloat = 57
            return PopView(key: nil, head: CGRect(x: min(max(1, k.midX - wide / 2), bounds.width - 1 - wide), y: k.minY - 3.3 - high, width: wide, height: high), letters: [shown(key)], choice: nil, paint: paint)
        }
        let head = open ?? CGRect(x: min(max(1, k.midX - k.width / 2 - 11), bounds.width - 1 - k.width - 22), y: max(0, k.minY - 57), width: k.width + 22, height: min(52, k.minY - 5))
        return PopView(key: open == nil ? k : nil, head: head, letters: open == nil ? [shown(key)] : key.more.map { upper ? $0.uppercased() : $0 }, choice: open == nil ? nil : choice, paint: paint)
    }
    private func show(_ f: Finger) {
        guard pops(f.key) else { setNeedsDisplay(rect(f.key)); return }
        f.pop?.removeFromSuperview(); let p = pop(f.key, choices: f.open ? choices(f) : nil, choice: f.choice); f.pop = p; addSubview(p)
    }

    // MARK: fingers

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
        for t in touches {
            let p = t.location(in: self)
            if p.y < top.height { pressedSlot = slots.firstIndex { $0.rect.contains(p) }; continue }
            // Fast typing: the second finger lands before the first lifts. Finish the first key now, in order.
            for (id, f) in fingers where f.key.kind != .shift && !f.dragging { finish(id) }
            guard let k = Keys.at(keys, p.x, p.y) else { continue }
            if k.kind == .text, let held = fingers.values.first(where: { $0.key.kind == .shift }) { held.used = true; if !capsLock { shift = true; setNeedsDisplay() } }
            let f = Finger(k, p); if sliding, letter(k) { f.way = [p] }; fingers[ObjectIdentifier(t)] = f; show(f); touched?()
            switch k.kind {
            case .delete: delegate?.press(k, ""); repeatDelete(f, 0)
            case .space: wait(f, 0.32) { [weak self] in f.dragging = true; self?.setNeedsDisplay() }
            case .text: hold(f)
            default: break
            }
        }
        if pressedSlot != nil { setNeedsDisplay(top) }
    }
    private func wait(_ f: Finger, _ s: TimeInterval, _ run: @escaping @MainActor () -> Void) {
        f.timer?.invalidate(); f.timer = Timer.scheduledTimer(withTimeInterval: s, repeats: false) { _ in
            MainActor.assumeIsolated { run() } // the timer fires on the main run loop
        }
    }
    private func hold(_ f: Finger) { f.timer?.invalidate(); if !f.key.more.isEmpty { wait(f, 0.33) { [weak self] in f.open = true; self?.show(f) } } }
    private func repeatDelete(_ f: Finger, _ n: Int) {
        wait(f, n == 0 ? 0.38 : n > 18 ? 0.18 : 0.055) { [weak self] in
            self?.touched?(); n > 18 ? self?.delegate?.deleteWord() : self?.delegate?.press(f.key, ""); self?.repeatDelete(f, n + 1)
        }
    }
    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {
        for t in touches {
            guard let f = fingers[ObjectIdentifier(t)] else { continue }
            let p = t.location(in: self)
            if f.open { let c = min(max(0, Int(((p.x - choices(f).minX) / 40).rounded(.down))), f.key.more.count - 1); if c != f.choice { f.choice = c; show(f) } }
            else if f.key.kind == .space {
                if !f.dragging && abs(p.x - f.start.x) > 24 { f.dragging = true; f.timer?.invalidate(); f.x = p.x; setNeedsDisplay() }
                else if f.dragging { let n = Int((p.x - f.x) / 9); if n != 0 { f.x += CGFloat(n) * 9; delegate?.moveCursor(n) } }
            } else if f.key.kind == .delete { // to the left: word after word
                while f.x - p.x >= 28 { f.x -= 28; f.timer?.invalidate(); touched?(); delegate?.deleteWord() }
            } else if !f.way.isEmpty, slides(f, t, event) { continue }
            else if f.key.kind == .text, !rect(f.key).insetBy(dx: -6, dy: -6).contains(p), let k = Keys.at(keys, p.x, p.y), k.kind == .text { let was = f.key; f.key = k; setNeedsDisplay(rect(was)); show(f); hold(f) }
        }
    }
    private func letter(_ k: Keys.Key) -> Bool { k.kind == .text && (page == .mn || page == .en) && k.text.first?.isLetter == true }
    /// Farther than a slip to the next key: the finger writes a word.
    private func slides(_ f: Finger, _ t: UITouch, _ event: UIEvent?) -> Bool {
        f.way += (event?.coalescedTouches(for: t) ?? [t]).map { $0.location(in: self) }; let p = t.location(in: self)
        if !f.slides, hypot(p.x - f.start.x, p.y - f.start.y) > max(40, seen(f.key).width * 1.3) { f.slides = true; f.timer?.invalidate(); f.pop?.removeFromSuperview(); f.pop = nil; setNeedsDisplay(rect(f.key)); trail.begin(paint.voice, bounds) }
        if f.slides { trail.follow(f.way) }; return f.slides
    }
    /// The way with the letters under it. A finger misses by the same on a narrow key as on a wide one: a tenth of the row is the measure.
    private func way(_ f: Finger) -> Glide.Way {
        var letters: [Character] = [], middle: [CGPoint] = [], from = Double(bounds.width), to = 0.0
        for k in keys where letter(k) {
            let a: Double = k.x + k.before, b: Double = k.x + k.width - k.after
            letters.append(k.text.first!); middle.append(CGPoint(x: (a + b) / 2, y: k.y + k.height / 2)); from = min(from, a); to = max(to, b)
        }
        return Glide.Way(points: f.way, letters: letters, middle: middle, unit: min((to - from) / 10, 48))
    }
    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {
        for t in touches {
            let id = ObjectIdentifier(t)
            if let f = fingers[id] { if !f.way.isEmpty { f.way.append(t.location(in: self)) }; finish(id); continue }
            if let s = pressedSlot, slots.indices.contains(s), slots[s].rect.contains(t.location(in: self)) { pressedSlot = nil; slots[s].run() }
        }
        if pressedSlot != nil { pressedSlot = nil; setNeedsDisplay(top) }
    }
    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) { stop() }
    func stop() { for f in fingers.values { f.timer?.invalidate(); f.pop?.removeFromSuperview() }; trail.end(); fingers = [:]; pressedSlot = nil; setNeedsDisplay() }
    private func finish(_ id: ObjectIdentifier) {
        guard let f = fingers.removeValue(forKey: id) else { return }
        f.timer?.invalidate(); f.pop?.removeFromSuperview()
        f.dragging ? setNeedsDisplay() : setNeedsDisplay(rect(f.key))
        if f.slides { trail.end(); delegate?.slid(way(f)); return }
        if f.dragging || f.used || f.key.kind == .delete { return }
        let s = f.open ? f.key.more[f.choice] : f.key.text
        delegate?.press(f.key, upper || fingers.values.contains { $0.key.kind == .shift } ? s.uppercased() : s)
    }

    // MARK: VoiceOver

    private final class Element: UIAccessibilityElement { var run: () -> Void = {}; override func accessibilityActivate() -> Bool { run(); return true } }
    private func element(_ label: String, _ r: CGRect, _ run: @escaping () -> Void) -> Element {
        let e = Element(accessibilityContainer: self); e.accessibilityLabel = label; e.accessibilityFrameInContainerSpace = r; e.accessibilityTraits = .keyboardKey; e.run = run; return e
    }
    private func name(_ k: Keys.Key) -> String {
        switch k.kind {
        case .shift: return capsLock ? "Том үсэг түгжээтэй" : shift ? "Том үсэг идэвхтэй" : "Том үсэг"
        case .delete: return "Арилгах"
        case .space: return "Зай"
        case .enter: return line != nil ? "Асуух" : ["magnifyingglass": "Хайх", "checkmark": "Дуусгах", "arrow.right": "Үргэлжлүүлэх"][action] ?? "Шинэ мөр"
        case .page: return k.text == "АБВ" ? "Үсэг" : "Тоо, тэмдэг"
        case .language: return "Хэл солих"
        case .globe: return "Дараагийн гар"
        case .emoji: return Keys.groups.firstIndex(of: k.text).map { Keys.said[$0] } ?? "Эможи"
        case .text: return shown(k)
        }
    }
}

/// All emoji, as Apple shows them: four rows that scroll to the side, group after group.
final class EmojiGrid: UICollectionView, UICollectionViewDataSource, UICollectionViewDelegateFlowLayout {
    private final class Face: UICollectionViewCell {
        let sign = UILabel(), under = UIView()
        override init(frame: CGRect) {
            super.init(frame: frame); under.layer.cornerRadius = 9; under.layer.cornerCurve = .continuous; selectedBackgroundView = under
            sign.textAlignment = .center; sign.adjustsFontSizeToFitWidth = true; sign.minimumScaleFactor = 0.5; sign.frame = contentView.bounds; sign.autoresizingMask = [.flexibleWidth, .flexibleHeight]; contentView.addSubview(sign)
            isAccessibilityElement = true; accessibilityTraits = .keyboardKey
        }
        required init?(coder: NSCoder) { nil }
    }
    var picked: ((String) -> Void)?, moved: ((Int) -> Void)?
    private var groups: [[String]] = [], paint = Palette.apple
    init() {
        let l = UICollectionViewFlowLayout(); l.scrollDirection = .horizontal; l.minimumLineSpacing = 0; l.minimumInteritemSpacing = 0
        super.init(frame: .zero, collectionViewLayout: l)
        backgroundColor = .clear; showsHorizontalScrollIndicator = false; alwaysBounceHorizontal = true; contentInsetAdjustmentBehavior = .never
        dataSource = self; delegate = self; register(Face.self, forCellWithReuseIdentifier: "face")
    }
    required init?(coder: NSCoder) { nil }
    func fit(_ r: CGRect, _ p: Palette) {
        paint = p; guard frame != r || groups != Keys.emoji else { return }
        frame = r; groups = Keys.emoji; collectionViewLayout.invalidateLayout(); reloadData()
    }
    func start() { contentOffset = .zero; moved?(0) }
    func go(_ g: Int) { if groups.indices.contains(g), !groups[g].isEmpty { scrollToItem(at: IndexPath(item: 0, section: g), at: .left, animated: !UIAccessibility.isReduceMotionEnabled) } }
    func numberOfSections(in _: UICollectionView) -> Int { groups.count }
    func collectionView(_: UICollectionView, numberOfItemsInSection s: Int) -> Int { groups[s].count }
    func collectionView(_: UICollectionView, cellForItemAt i: IndexPath) -> UICollectionViewCell {
        let c = dequeueReusableCell(withReuseIdentifier: "face", for: i); guard let f = c as? Face else { return c }
        let s = groups[i.section][i.item]; f.sign.text = s; f.accessibilityLabel = s; f.sign.font = .systemFont(ofSize: Keys.groups[i.section] == "signs" ? 17 : 32); f.sign.textColor = paint.text; f.under.backgroundColor = paint.key; return f
    }
    func collectionView(_: UICollectionView, layout _: UICollectionViewLayout, sizeForItemAt i: IndexPath) -> CGSize {
        CGSize(width: Keys.groups[i.section] == "signs" ? 92 : 46, height: (bounds.height / 4).rounded(.down) - 0.5)
    }
    func collectionView(_: UICollectionView, layout _: UICollectionViewLayout, insetForSectionAt s: Int) -> UIEdgeInsets { groups[s].isEmpty ? .zero : UIEdgeInsets(top: 0, left: 5, bottom: 0, right: 11) }
    func collectionView(_: UICollectionView, didSelectItemAt i: IndexPath) { deselectItem(at: i, animated: true); picked?(groups[i.section][i.item]) }
    func scrollViewDidScroll(_: UIScrollView) { if let g = indexPathForItem(at: CGPoint(x: contentOffset.x + 40, y: 6))?.section { moved?(g) } }
}

/// One pressed letter, or the letters behind a long press.
final class PopView: UIView {
    private let key: CGRect?, head: CGRect, letters: [String], choice: Int?, paint: Palette
    init(key: CGRect?, head: CGRect, letters: [String], choice: Int?, paint: Palette) {
        let all = (key.map(head.union) ?? head).insetBy(dx: -10, dy: -10)
        self.key = key?.offsetBy(dx: -all.minX, dy: -all.minY); self.head = head.offsetBy(dx: -all.minX, dy: -all.minY); self.letters = letters; self.choice = choice; self.paint = paint
        super.init(frame: all); isOpaque = false; backgroundColor = .clear; isUserInteractionEnabled = false; isAccessibilityElement = false
    }
    required init?(coder: NSCoder) { nil }
    override func draw(_ dirty: CGRect) {
        guard let c = UIGraphicsGetCurrentContext() else { return }
        let shape = UIBezierPath(roundedRect: head, cornerRadius: Palette.glass && key == nil && choice == nil ? 15 : 11)
        if let k = key {
            let neck = UIBezierPath(), r = head, top = r.maxY - 12
            neck.move(to: CGPoint(x: r.minX, y: top)); neck.addLine(to: CGPoint(x: r.maxX, y: top))
            neck.addCurve(to: CGPoint(x: k.maxX, y: k.minY + 8), controlPoint1: CGPoint(x: r.maxX, y: top + 14), controlPoint2: CGPoint(x: k.maxX, y: k.minY - 6))
            neck.addLine(to: CGPoint(x: k.minX, y: k.minY + 8))
            neck.addCurve(to: CGPoint(x: r.minX, y: top), controlPoint1: CGPoint(x: k.minX, y: k.minY - 6), controlPoint2: CGPoint(x: r.minX, y: top + 14))
            neck.close(); shape.append(neck); shape.append(UIBezierPath(roundedRect: k, cornerRadius: 8.5))
        }
        c.saveGState(); c.setShadow(offset: CGSize(width: 0, height: 1), blur: 6, color: UIColor.black.withAlphaComponent(0.28).cgColor)
        c.beginTransparencyLayer(auxiliaryInfo: nil); paint.bubble.setFill(); shape.fill(); c.endTransparencyLayer(); c.restoreGState()
        guard let choice else { label(letters[0], head, min(34, head.height * 0.68), paint.text); return }
        for (i, s) in letters.enumerated() {
            let one = CGRect(x: head.minX + CGFloat(i) * 40, y: head.minY, width: 40, height: head.height), on = i == choice
            if on { fill(one.insetBy(dx: 3, dy: 4), 8, paint.accent) }
            label(s, one, 23, on ? paint.onAccent : paint.text)
        }
    }
}

/// The way of a finger that slides over a word: its last part, thinner towards the end, and gone a moment after.
final class TrailView: UIView {
    private var way: [CGPoint] = [], color = UIColor.systemBlue
    override init(frame: CGRect) { super.init(frame: frame); isOpaque = false; backgroundColor = .clear; isUserInteractionEnabled = false; isAccessibilityElement = false; isHidden = true; contentMode = .redraw }
    required init?(coder: NSCoder) { nil }
    func begin(_ c: UIColor, _ all: CGRect) { layer.removeAllAnimations(); color = c; frame = all; way = []; alpha = 0.66; isHidden = false; superview?.bringSubviewToFront(self) }
    func follow(_ w: [CGPoint]) { way = w; setNeedsDisplay() }
    func end() {
        guard !isHidden else { return }
        UIView.animate(withDuration: 0.24, delay: 0, options: .curveEaseOut) { self.alpha = 0 } completion: { done in if done { self.isHidden = true; self.way = [] } }
    }
    override func draw(_ dirty: CGRect) {
        guard way.count > 1 else { return }
        var all: CGFloat = 0, from = way.count - 1; while from > 0, all < 190 { all += hypot(way[from].x - way[from - 1].x, way[from].y - way[from - 1].y); from -= 1 }
        var gone: CGFloat = 0; color.setStroke()
        for i in stride(from: way.count - 1, to: from, by: -1) {
            let l = UIBezierPath(); l.lineCapStyle = .round; l.lineWidth = 6 * max(0.12, 1 - gone / max(all, 1)); l.move(to: way[i]); l.addLine(to: way[i - 1]); l.stroke()
            gone += hypot(way[i].x - way[i - 1].x, way[i].y - way[i - 1].y)
        }
    }
}

/// The sound while somebody speaks, moving with the screen itself. Nothing else is drawn for it.
final class WaveView: UIView {
    /// How loud it is now, 0 to 1. Asked for every frame.
    var loud: () -> Float = { 0 }
    var color = UIColor.systemBlue { didSet { for b in bars { b.backgroundColor = color.cgColor } } }
    private var bars: [CALayer] = [], flow = Flow(), link: CADisplayLink?
    private static let each: CGFloat = 6.5, wide: CGFloat = 3.5
    override var isHidden: Bool { didSet { if isHidden != oldValue { run() } } }
    override func didMoveToWindow() { super.didMoveToWindow(); run() }
    override func layoutSubviews() {
        super.layoutSubviews()
        let n = max(1, Int(bounds.width / Self.each) | 1); guard n != bars.count else { return }
        bars.forEach { $0.removeFromSuperlayer() }
        bars = (0..<n).map { _ in let b = CALayer(); b.backgroundColor = color.cgColor; b.cornerRadius = Self.wide / 2; layer.addSublayer(b); return b }
        place(CACurrentMediaTime())
    }
    private func run() {
        link?.invalidate(); link = nil; isUserInteractionEnabled = false; isAccessibilityElement = false
        guard !isHidden, window != nil else { return }
        flow = Flow(); let l = CADisplayLink(target: Beat(self), selector: #selector(Beat.tick)); l.add(to: .main, forMode: .common); link = l
    }
    fileprivate func tick(_ now: Double) { flow.hear(Double(loud()), at: now); place(now) }
    /// The newest sound is in the middle and travels outwards. With "Reduce Motion" the bars only grow and shrink.
    func place(_ now: Double) {
        let half = bars.count / 2, still = UIAccessibility.isReduceMotionEnabled, v = flow.bars(half + 1, at: now), middle = bounds.midX
        CATransaction.begin(); CATransaction.setDisableActions(true)
        for (i, b) in bars.enumerated() {
            let n = abs(i - half), loud = CGFloat(v[still ? 0 : n]), room: CGFloat = bounds.height - 12
            let fade: CGFloat = 1 - 0.75 * CGFloat(n) / CGFloat(half + 1)
            let h: CGFloat = max(Self.wide, loud * fade * room), x: CGFloat = middle + CGFloat(i - half) * Self.each - Self.wide / 2
            b.frame = CGRect(x: x, y: (bounds.height - h) / 2, width: Self.wide, height: h)
        }
        CATransaction.commit()
    }
    /// For pictures: as if this had been heard.
    func pretend(_ sound: [Double]) { layoutIfNeeded(); flow = Flow(); for (i, s) in sound.enumerated() { flow.hear(s, at: Double(i) * 0.05) }; place(Double(sound.count - 1) * 0.05) }

    /// A display link keeps its target; this one does not keep the view.
    private final class Beat: NSObject {
        private weak var wave: WaveView?
        init(_ w: WaveView) { wave = w }
        @MainActor @objc func tick(_ l: CADisplayLink) { if let wave { wave.tick(l.timestamp) } else { l.invalidate() } }
    }
}
#endif
