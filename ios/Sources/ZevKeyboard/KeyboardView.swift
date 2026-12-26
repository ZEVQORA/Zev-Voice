#if canImport(UIKit)
import UIKit
import ZevCore

enum Palette {
    static func pair(_ light: UInt32, _ dark: UInt32) -> UIColor {
        func c(_ v: UInt32) -> UIColor { UIColor(red: CGFloat(v >> 16 & 255) / 255, green: CGFloat(v >> 8 & 255) / 255, blue: CGFloat(v & 255) / 255, alpha: 1) }
        return UIColor { $0.userInterfaceStyle == .dark ? c(dark) : c(light) }
    }
    /// Colours of the Zev Voice site: navy, sky, ice. The same values as ZevUi.java.
    static let accent = pair(0x022259, 0x76C8FC), onAccent = pair(0xFFFFFF, 0x022259), voice = pair(0x179BFC, 0x179BFC), listening = pair(0x022259, 0x0A6FD8)
    static let key = pair(0xFFFFFF, 0x17386B), side = pair(0xB9CDE9, 0x0D2A59), text = pair(0x022259, 0xF2F7FF), edge = pair(0x9DB4D6, 0x010B1F), back = pair(0xD3E2F6, 0x031636)
}

@MainActor protocol KeyboardViewDelegate: AnyObject {
    func press(_ key: Keys.Key, _ text: String)
    func deleteWord()
    func moveCursor(_ steps: Int)
    func pick(_ text: String)
    func toggleConvert()
    func insertDraft()
    func cancelVoice()
    func take(_ offer: Offer)
}

/// One button in the strip. Three at most at a time, and each says what it does.
enum Offer: Equatable {
    case remove, putBack, tidy, english, done
    case ask, tidySelection, englishSelection
    case answerCopied, hideCopied
    case again, forget
    var title: String {
        switch self {
        case .remove: return "Устгах"
        case .putBack: return "Буцаах"
        case .tidy, .tidySelection: return "Цэгцлэх"
        case .english, .englishSelection: return "Англиар"
        case .done: return "Болсон"
        case .ask: return "Дуугаар засах"
        case .answerCopied: return "Хуулсан мессежид хариу бичих"
        case .hideCopied, .forget: return "✕"
        case .again: return "Дахин илгээх"
        }
    }
    var main: Bool { [.remove, .putBack, .ask, .answerCopied, .again].contains(self) }
    var weight: CGFloat { switch self { case .ask: return 1.4; case .answerCopied, .again: return 4; default: return 1 } }
}

/// Draws the keys and turns fingers into key presses. Knows nothing about the text field.
final class KeyboardView: UIView, UIInputViewAudioFeedback {
    private static let strip: CGFloat = 44
    static func height(landscape: Bool) -> CGFloat { strip + 4 * (landscape ? 38 : 54) + 4 }
    var enableInputClicksWhenVisible: Bool { true }

    var page = Keys.Page.mn, emojiSet = 0, shift = false, capsLock = false, english = false, convert = false, globe = false
    /// False: automatic correction is off in the app.
    var convertible = true
    var suggestions: [Typist.Suggestion] = [], draft: String?
    /// While the app listens for this keyboard the strip shows the sound instead of words.
    struct Voice: Equatable { var levels: [Float], note: String }
    var voice: Voice?
    /// What can be done with the text just dictated, selected or copied. Takes the place of the suggested words.
    var offers: [Offer] = []
    var mic: UIView? { didSet { if let mic { addSubview(mic) } } }
    private weak var delegate: KeyboardViewDelegate?
    private var keys: [Keys.Key] = [], slots: [(rect: CGRect, title: String, primary: Bool, run: () -> Void)] = [], pressedSlot: Int?

    private final class Finger { var key: Keys.Key; let start: CGPoint; var x: CGFloat; var dragging = false, open = false, choice = 0; var timer: Timer?
        init(_ k: Keys.Key, _ p: CGPoint) { key = k; start = p; x = p.x } }
    private var fingers: [ObjectIdentifier: Finger] = [:]

    init(delegate: KeyboardViewDelegate) {
        self.delegate = delegate; super.init(frame: .zero)
        isMultipleTouchEnabled = true; backgroundColor = Palette.back; contentMode = .redraw; clipsToBounds = false
    }
    required init?(coder: NSCoder) { nil }
    override func layoutSubviews() { super.layoutSubviews(); relayout() }

    func relayout() {
        guard bounds.width > 0 else { return }
        keys = Keys.layout(page, emoji: emojiSet, width: bounds.width, top: Self.strip, row: (bounds.height - Self.strip - 4) / 4, globe: globe)
        slots = []
        var left: CGFloat = 4; let right = bounds.width - 58
        mic?.frame = CGRect(x: bounds.width - 54, y: 3, width: 50, height: Self.strip - 6)
        if voice != nil {
            slots.append((CGRect(x: left, y: 0, width: 50, height: Self.strip), "Болих", false, { [weak self] in self?.delegate?.cancelVoice() }))
        } else if english && convertible && offers.isEmpty { slots.append((CGRect(x: left, y: 0, width: 66, height: Self.strip), convert ? "Кирилл" : "Латин", convert, { [weak self] in self?.delegate?.toggleConvert() })); left += 70 }
        if voice != nil {
        } else if !offers.isEmpty {
            let one = (right - left) / offers.reduce(0) { $0 + $1.weight }
            for o in offers { let w = one * o.weight; slots.append((CGRect(x: left, y: 0, width: w, height: Self.strip), o.title, o.main, { [weak self] in self?.delegate?.take(o) })); left += w }
        } else if let draft {
            slots.append((CGRect(x: left, y: 0, width: right - left, height: Self.strip), "Оруулах: " + draft, true, { [weak self] in self?.delegate?.insertDraft() }))
        } else {
            let w = (right - left) / CGFloat(max(1, suggestions.count))
            for (i, s) in suggestions.enumerated() { slots.append((CGRect(x: left + CGFloat(i) * w, y: 0, width: w, height: Self.strip), s.text, s.primary, { [weak self] in self?.delegate?.pick(s.text) })) }
        }
        accessibilityElements = slots.map { slot in element(slot.title, slot.rect, slot.run) } + [mic].compactMap { $0 }
            + keys.map { k in element(name(k), rect(k), { [weak self] in self.map { $0.delegate?.press(k, $0.shown(k)) } }) }
        setNeedsDisplay()
    }
    private func rect(_ k: Keys.Key) -> CGRect { CGRect(x: k.x, y: k.y, width: k.width, height: k.height) }
    private var upper: Bool { shift || capsLock }
    private func shown(_ k: Keys.Key) -> String { upper ? k.text.uppercased() : k.text }

    // MARK: drawing

    private func fill(_ r: CGRect, _ radius: CGFloat, _ color: UIColor) { color.setFill(); UIBezierPath(roundedRect: r, cornerRadius: radius).fill() }
    private func label(_ s: String, _ r: CGRect, _ size: CGFloat, _ color: UIColor, _ weight: UIFont.Weight = .regular) {
        let style = NSMutableParagraphStyle(); style.alignment = .center; style.lineBreakMode = .byTruncatingTail
        func face(_ size: CGFloat) -> UIFont { UIFont(name: weight == .medium ? "Onest-Medium" : "Onest-Regular", size: size) ?? .systemFont(ofSize: size, weight: weight) }
        var font = face(size)
        let wide = (s as NSString).size(withAttributes: [.font: font]).width
        if wide > r.width { font = face(max(12, size * r.width / wide - 0.3)) }
        (s as NSString).draw(in: CGRect(x: r.minX, y: r.midY - font.lineHeight / 2, width: r.width, height: font.lineHeight), withAttributes: [.font: font, .foregroundColor: color, .paragraphStyle: style])
    }
    private func symbol(_ name: String, _ r: CGRect, _ size: CGFloat) {
        guard let i = UIImage(systemName: name, withConfiguration: UIImage.SymbolConfiguration(pointSize: size, weight: .regular))?.withTintColor(Palette.text, renderingMode: .alwaysOriginal) else { return }
        i.draw(at: CGPoint(x: r.midX - i.size.width / 2, y: r.midY - i.size.height / 2))
    }
    /// The newest sound is in the middle and travels outwards, as in the app.
    private func drawVoice(_ v: Voice) {
        let close = CGRect(x: 7, y: 6, width: 44, height: Self.strip - 12)
        fill(close, 16, pressedSlot == 0 ? Palette.key : Palette.side); symbol("xmark", close, 15)
        let room = CGRect(x: 58, y: 0, width: bounds.width - 58 - 60, height: Self.strip)
        if v.levels.isEmpty { label(v.note, room, 16, Palette.text, .medium); return }
        label(v.note, CGRect(x: room.maxX - 56, y: 0, width: 56, height: Self.strip), 13, Palette.text, .medium)
        let middle = room.minX + (room.width - 60) / 2, step: CGFloat = 6.5
        for (n, l) in v.levels.enumerated() {
            let x = CGFloat(n) * step; if x > (room.width - 60) / 2 - 4 { break }
            let h = max(4, CGFloat(l) * (1 - CGFloat(n) / 22) * (Self.strip - 12))
            for side in n == 0 ? [0] : [-x, x] { fill(CGRect(x: middle + side - 1.75, y: (Self.strip - h) / 2, width: 3.5, height: h), 1.75, Palette.voice) }
        }
    }
    override func draw(_ dirty: CGRect) {
        if let voice { drawVoice(voice) }
        for (i, s) in slots.enumerated() where voice == nil {
            let r = s.rect.insetBy(dx: 3, dy: 6), toggle = english && convertible && offers.isEmpty && i == 0
            if toggle || draft != nil || !offers.isEmpty { fill(r, 14, s.primary ? Palette.accent : Palette.side); label(s.title, r.insetBy(dx: 6, dy: 0), toggle ? 13 : offers.count > 2 ? 14 : 16, s.primary ? Palette.onAccent : Palette.text, .medium); continue }
            if s.primary || i == pressedSlot { fill(r, 8, Palette.key) }
            label(s.title, r.insetBy(dx: 5, dy: 0), 17, Palette.text, s.primary ? .medium : .regular)
        }
        let blank = fingers.values.contains { $0.dragging }
        for k in keys {
            let r = rect(k).insetBy(dx: 2.6, dy: 4.5), down = fingers.values.contains { $0.key == k }, plain = k.kind == .text || k.kind == .space
            fill(r.offsetBy(dx: 0, dy: 1), 8, Palette.edge)
            fill(r, 8, (plain || k.kind == .shift && upper) != (down && !pops(k)) ? Palette.key : Palette.side)
            if blank { continue }
            switch k.kind {
            case .text: label(shown(k), r.insetBy(dx: -1, dy: 0), page == .mn ? 21 : page == .emoji ? 26 : 23, Palette.text)
            case .space: label(page == .mn ? "Монгол" : page == .en ? "English" : "зай", r, 15, Palette.text)
            case .shift: symbol(capsLock ? "capslock.fill" : shift ? "shift.fill" : "shift", r, 18)
            case .delete: symbol("delete.left", r, 18)
            case .enter: symbol("return", r, 17)
            case .globe: symbol("globe", r, 18)
            case .emoji: k.text == "😊" ? symbol("face.smiling", r, 19) : label(k.text, r, 24, Palette.text)
            case .language: label(page == .en || page != .mn && english ? "МН" : "EN", r, 15, Palette.text, .medium)
            case .page: label(k.text == "АБВ" && english ? "ABC" : k.text, r, 15, Palette.text)
            }
        }
        for f in fingers.values { popup(f) }
    }
    private func pops(_ k: Keys.Key) -> Bool { k.kind == .text }
    private func choices(_ f: Finger) -> CGRect {
        let w = 40 * CGFloat(f.key.more.count), x = min(max(4, f.key.x + f.key.width / 2 - 20), bounds.width - 4 - w)
        return CGRect(x: x, y: max(0, f.key.y - 50), width: w, height: 50)
    }
    private func popup(_ f: Finger) {
        guard pops(f.key), let c = UIGraphicsGetCurrentContext() else { return }
        let k = rect(f.key), wide = k.width + 16
        let r = f.open ? choices(f) : CGRect(x: min(max(2, k.minX - 8), bounds.width - 2 - wide), y: max(0, k.minY - 48), width: wide, height: min(54, k.minY + 6))
        c.saveGState(); c.setShadow(offset: CGSize(width: 0, height: 1), blur: 5, color: UIColor.black.withAlphaComponent(0.3).cgColor); fill(r, 9, Palette.key); c.restoreGState()
        if !f.open { label(shown(f.key), r, 32, Palette.text); return }
        for (i, s) in f.key.more.enumerated() {
            let one = CGRect(x: r.minX + CGFloat(i) * 40, y: r.minY, width: 40, height: r.height), on = i == f.choice
            if on { fill(one.insetBy(dx: 3, dy: 4), 7, Palette.accent) }
            label(upper ? s.uppercased() : s, one, 22, on ? Palette.onAccent : Palette.text)
        }
    }

    // MARK: fingers

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
        for t in touches {
            let p = t.location(in: self)
            if p.y < Self.strip { pressedSlot = slots.firstIndex { $0.rect.contains(p) }; continue }
            // Fast typing: the second finger lands before the first lifts. Finish the first key now, in order.
            for (id, f) in fingers where f.key.kind != .shift && !f.dragging { finish(id) }
            guard let k = Keys.at(keys, p.x, p.y) else { continue }
            let f = Finger(k, p); fingers[ObjectIdentifier(t)] = f
            switch k.kind {
            case .delete: delegate?.press(k, ""); repeatDelete(f, 0)
            case .space: wait(f, 0.32) { f.dragging = true }
            case .text: hold(f)
            default: break
            }
        }
        setNeedsDisplay()
    }
    private func wait(_ f: Finger, _ s: TimeInterval, _ run: @escaping @MainActor () -> Void) {
        f.timer?.invalidate(); f.timer = Timer.scheduledTimer(withTimeInterval: s, repeats: false) { [weak self] _ in
            MainActor.assumeIsolated { run(); self?.setNeedsDisplay() } // the timer fires on the main run loop
        }
    }
    private func hold(_ f: Finger) { f.timer?.invalidate(); if !f.key.more.isEmpty { wait(f, 0.33) { f.open = true } } }
    private func repeatDelete(_ f: Finger, _ n: Int) {
        wait(f, n == 0 ? 0.38 : n > 18 ? 0.18 : 0.055) { [weak self] in
            n > 18 ? self?.delegate?.deleteWord() : self?.delegate?.press(f.key, ""); self?.repeatDelete(f, n + 1)
        }
    }
    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {
        for t in touches {
            guard let f = fingers[ObjectIdentifier(t)] else { continue }
            let p = t.location(in: self)
            if f.open { f.choice = min(max(0, Int(((p.x - choices(f).minX) / 40).rounded(.down))), f.key.more.count - 1) }
            else if f.key.kind == .space {
                if !f.dragging && abs(p.x - f.start.x) > 24 { f.dragging = true; f.timer?.invalidate(); f.x = p.x }
                else if f.dragging { let n = Int((p.x - f.x) / 9); if n != 0 { f.x += CGFloat(n) * 9; delegate?.moveCursor(n) } }
            } else if f.key.kind == .text, !rect(f.key).insetBy(dx: -6, dy: -6).contains(p), let k = Keys.at(keys, p.x, p.y), k.kind == .text { f.key = k; hold(f) }
        }
        setNeedsDisplay()
    }
    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {
        for t in touches {
            let id = ObjectIdentifier(t)
            if fingers[id] != nil { finish(id); continue }
            if let s = pressedSlot, slots.indices.contains(s), slots[s].rect.contains(t.location(in: self)) { pressedSlot = nil; slots[s].run() }
        }
        pressedSlot = nil; setNeedsDisplay()
    }
    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) { stop() }
    func stop() { for f in fingers.values { f.timer?.invalidate() }; fingers = [:]; pressedSlot = nil; setNeedsDisplay() }
    private func finish(_ id: ObjectIdentifier) {
        guard let f = fingers.removeValue(forKey: id) else { return }
        f.timer?.invalidate()
        if f.dragging || f.key.kind == .delete { return }
        let s = f.open ? f.key.more[f.choice] : f.key.text
        delegate?.press(f.key, upper ? s.uppercased() : s)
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
        case .enter: return "Шинэ мөр"
        case .page: return k.text == "АБВ" ? "Үсэг" : "Тоо, тэмдэг"
        case .language: return "Хэл солих"
        case .globe: return "Дараагийн гар"
        case .emoji: return k.text == "‹" ? "Өмнөх эможи" : k.text == "›" ? "Дараагийн эможи" : "Эможи"
        case .text: return shown(k)
        }
    }
}
#endif
