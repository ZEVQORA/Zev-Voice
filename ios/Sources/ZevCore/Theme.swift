import Foundation

/// How the keyboard looks. Number 0 is the phone's own keyboard: its background, its grays, by day or night.
/// The others are the Android keyboard's (`Skin.java`), colour for colour; a test compares the two.
public struct Theme: Equatable, Sendable {
    public let name: String, dark: Bool, top, bottom, key, side, text, accent, on, voice: UInt32
    init(_ name: String, _ dark: Bool, _ top: UInt32, _ bottom: UInt32, _ key: UInt32, _ side: UInt32, _ text: UInt32, _ accent: UInt32, _ on: UInt32, _ voice: UInt32) {
        self.name = name; self.dark = dark; self.top = top; self.bottom = bottom; self.key = key; self.side = side; self.text = text; self.accent = accent; self.on = on; self.voice = voice
    }
    public static let all: [Theme] = [
        .init("Тэнгэр", false, 0xd3e2f6, 0xd3e2f6, 0xffffff, 0xb9cde9, 0x022259, 0x022259, 0xffffff, 0x179bfc),
        .init("Нар жаргах", false, 0xffd9b8, 0xf7b6c8, 0xfffaf5, 0xf6d3c4, 0x4a1530, 0x8a1f4d, 0xffffff, 0xe8526f),
        .init("Тал нутаг", false, 0xe4f1cf, 0xb9dca6, 0xfbfff4, 0xc8e2b2, 0x173a1c, 0x1d5c2a, 0xffffff, 0x3fa34d),
        .init("Говь", false, 0xf6e7c9, 0xe6cb9a, 0xfffcf4, 0xead7b1, 0x47300c, 0x6b4710, 0xffffff, 0xd1932b),
        .init("Нил цэцэг", false, 0xe9e0ff, 0xcfc0fb, 0xfdfbff, 0xd8ccf8, 0x2a1760, 0x4b2ba8, 0xffffff, 0x7a5cf0),
        .init("Гүн хар", true, 0x000000, 0x000000, 0x1c1c1f, 0x0f0f11, 0xf5f5f7, 0x76c8fc, 0x022259, 0x179bfc),
        .init("Туйлын туяа", true, 0x0b1f3a, 0x0c4a4a, 0x16385a, 0x0f2b48, 0xeafff8, 0x6ff0c8, 0x05302a, 0x12b39a),
        .init("Шөнийн хот", true, 0x1b1035, 0x43164f, 0x33205c, 0x261747, 0xfff0fb, 0xff9ddb, 0x3a0a36, 0xe0459b),
    ]
    /// The plain look of each make (`ZevUi.java`): Zev by day and night, Samsung's grays. Nil: iPhone, the phone's own.
    public static func plain(_ make: Int, night: Bool) -> Theme? {
        switch make {
        case KeyForm.zev: return night ? .init("Zev", true, 0x1b4b8a, 0x1b4b8a, 0x3b74bd, 0x2a61a9, 0xffffff, 0xb5e1ff, 0x022259, 0x179bfc) : .init("Zev", false, 0xd3e2f6, 0xd3e2f6, 0xffffff, 0xb9cde9, 0x022259, 0x022259, 0xffffff, 0x179bfc)
        case KeyForm.samsung: return night ? .init("Samsung", true, 0x17181b, 0x17181b, 0x3b3d42, 0x282a2e, 0xffffff, 0xffffff, 0x1c1c1e, 0x179bfc) : .init("Samsung", false, 0xeceef2, 0xeceef2, 0xffffff, 0xd9dde4, 0x000000, 0x1c1c1e, 0xffffff, 0x179bfc)
        default: return nil
        }
    }
    /// Nil: the phone's own look.
    public static func number(_ n: Int) -> Theme? { n > 0 && n <= all.count ? all[n - 1] : nil }
}

/// How the keys are built and laid out, apart from their colours: the same choices, numbers and names as `Skin.java` and `Keys.java`.
public struct KeyForm: Equatable, Sendable {
    public static let zev = 0, iphone = 1, samsung = 2
    public static let makes = Channel.store ? ["Zev", "Сонгодог", "Тоон мөртэй"] : ["Zev", "iPhone шиг", "Samsung шиг"], shapes = ["Энгийн", "Дугуй", "Хурц"], places = ["Энгийн", "Хуваасан", "Зүүн", "Баруун"]
    /// The letters: the phone's own font, the brand's, or the phone's in bold.
    public static let fonts = ["Утасных", "Zev", "Тод"]
    public static let heights = ["Намхан", "Энгийн", "Өндөр"]
    public var make = KeyForm.iphone, shape = 0, place = 0, flat = false, font = 0, high = 1
    public init(make: Int = KeyForm.iphone, shape: Int = 0, place: Int = 0, flat: Bool = false, font: Int = 0, high: Int = 1) { self.high = min(2, max(0, high)); self.font = min(2, max(0, font)); self.make = min(2, max(0, make)); self.shape = min(2, max(0, shape)); self.place = min(3, max(0, place)); self.flat = flat }
    public var radius: Double { [8.5, 17, 3][shape] }
    /// Samsung's has a row of digits, so it is a little taller.
    public var tall: Double { make == KeyForm.samsung ? 1.06 : 1 }
    /// The user's own choice of height, as on Android.
    public var rise: Double { [0.88, 1, 1.13][high] }
    /// Room between a key's area and what is drawn.
    public func inset(mongolian: Bool) -> (x: Double, y: Double) { make == KeyForm.samsung ? (2.2, 3.2) : make == KeyForm.zev ? (2.6, 4.3) : (mongolian ? 2.5 : 3, 5.5) }
}

/// The user's own picture behind the keys, with Android's rule: a letter can always be read, whatever is behind it.
public enum Picture {
    public static let width = 1080.0, height = 820.0
    /// How much the picture is dimmed.
    public static let dim = 0.2
    private static func gray(_ v: Double) -> Double {
        if v <= 0.04045 { return v / 12.92 }
        return pow((v + 0.055) / 1.055, 2.4)
    }
    private static func contrast(_ a: Double, _ b: Double) -> Double { (max(a, b) + 0.05) / (min(a, b) + 0.05) }
    /// How solid a key must be for 4.5 to 1 on the worst spot of any picture. Dark keys carry white letters: the worst is
    /// white. Light keys carry navy letters: the worst is black.
    public static func needed(dim: Double = Picture.dim, dark: Bool) -> Double {
        let navy = 0.2126 * gray(2.0 / 255) + 0.7152 * gray(34.0 / 255) + 0.0722 * gray(89.0 / 255)
        for n in 0..<100 {
            let left = (1 - dim) * (1 - Double(n) / 100)
            if contrast(dark ? 1 : navy, gray(dark ? left : 1 - left)) >= 4.5 { return Double(n) / 100 }
        }
        return 1
    }
}

/// The sound as a moving picture: every bar shows how loud it was a moment earlier than the bar before it. It is asked anew
/// for every frame of the screen, so it flows however seldom the sound itself comes.
public struct Flow {
    private var past: [(at: Double, loud: Double)] = [], loud = 0.0
    /// How long the sound takes from one bar to the next.
    public static let step = 0.035
    public init() {}
    /// Rises quickly and falls slowly, as the ear expects.
    public mutating func hear(_ target: Double, at now: Double) {
        let dt = min(0.1, max(0, now - (past.first?.at ?? now)))
        loud += (min(1, max(0, target)) - loud) * (1 - Self.decay(dt / (target > loud ? 0.045 : 0.16)))
        past.insert((now, loud), at: 0)
        while past.count > 2, let old = past.last, now - old.at > 1.4 { past.removeLast() }
    }
    private static func decay(_ x: Double) -> Double { 1 / (1 + x + x * x / 2 + x * x * x / 6) }
    /// Bar 0 is in the middle.
    public func bars(_ count: Int, at now: Double) -> [Double] {
        var i = 0
        return (0..<count).map { n in
            let t = now - Double(n) * Self.step
            while i + 1 < past.count, past[i + 1].at > t { i += 1 }
            guard i < past.count else { return 0 }
            guard i + 1 < past.count else { return past[i].at <= t ? past[i].loud : 0 }
            let a = past[i], b = past[i + 1]; if a.at <= t { return a.loud }
            return b.loud + (a.loud - b.loud) * (t - b.at) / max(1e-6, a.at - b.at)
        }
    }
}
