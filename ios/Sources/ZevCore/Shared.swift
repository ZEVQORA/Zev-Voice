import Foundation

/// What the app hands to the keyboard. The keyboard can read this without "Full Access" and never writes here.
/// What the keyboard says back goes through `voice`.
public final class Shared {
    /// xtool adds a prefix to the bundle ID and to the group when it signs, so the group name is derived, not fixed.
    public static func group(bundleID: String, isExtension: Bool) -> String {
        "group." + (isExtension ? bundleID.split(separator: ".").dropLast().joined(separator: ".") : bundleID)
    }
    /// Tools that sign with a free Apple ID rename the group in their own way. The profile they put in the app says how.
    /// TestFlight and App Store builds have no profile inside and keep the original name.
    public static func group(profile: Data) -> String? {
        guard let a = profile.range(of: Data("<plist".utf8)), let b = profile.range(of: Data("</plist>".utf8), in: a.lowerBound..<profile.endIndex),
              let plist = try? PropertyListSerialization.propertyList(from: profile.subdata(in: a.lowerBound..<b.upperBound), format: nil) as? [String: Any],
              let groups = (plist["Entitlements"] as? [String: Any])?["com.apple.security.application-groups"] as? [String] else { return nil }
        return groups.first { $0.contains("zevvoice") } ?? groups.first
    }
    private let d: UserDefaults?
    /// For what is the user's own. The app and its keyboard have one key.
    private let safe: Safe
    /// The App Group. The Keychain knows it by the same name.
    public let name: String
    /// The keyboard's way to the app's microphone.
    public let voice: VoiceLink
    public init(isExtension: Bool) {
        let signed = Bundle.main.url(forResource: "embedded", withExtension: "mobileprovision").flatMap { try? Data(contentsOf: $0) }.flatMap(Shared.group(profile:))
        name = signed ?? Shared.group(bundleID: Bundle.main.bundleIdentifier ?? "", isExtension: isExtension)
        d = UserDefaults(suiteName: name)
        #if canImport(CryptoKit) && canImport(Security)
        safe = Safe(name: "zev-own", group: name)
        #else
        safe = Safe(seal: { _ in nil }, open: { _ in nil })
        #endif
        #if canImport(Darwin)
        let folder = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: name)
        voice = VoiceLink(folder: folder); photoFile = folder?.appendingPathComponent("keyboard.jpg")
        #else
        voice = VoiceLink(folder: nil); photoFile = nil
        #endif
    }

    /// Whether what is spoken and given to Zev may go to the server and to Google or Anthropic: 0 not asked, 1 yes, 2 no.
    public var agreed: Int { get { d?.integer(forKey: "agreed") ?? 0 } set { d?.set(newValue, forKey: "agreed") } }
    /// Those who had the app before it asked read the same on the page about the microphone. In the App Store everybody is asked.
    public var maySend: Bool { agreed == 1 || agreed == 0 && !Channel.store }
    /// Who listens, in which language ("" finds out by itself), and whether the app has one that it can hear without the internet.
    public var hear: Voices.Mode { get { Voices.on ? Voices.Mode(rawValue: d?.integer(forKey: "hear") ?? 0) ?? .auto : .cloud } set { d?.set(newValue.rawValue, forKey: "hear") } }
    public var hearLang: String { get { d?.string(forKey: "hearLang") ?? "" } set { d?.set(newValue, forKey: "hearLang") } }
    public var hears: Bool { get { Voices.on && d?.bool(forKey: "hears") ?? false } set { d?.set(newValue, forKey: "hears") } }
    /// Whether the app asked to fetch Mongolian.
    public var hearAsked: Bool { get { d?.bool(forKey: "hearAsked") ?? false } set { d?.set(newValue, forKey: "hearAsked") } }
    /// Whether the user ever said yes or no to that.
    public var learnAsked: Bool { d?.object(forKey: "learn") != nil }
    public var learn: Bool { get { d?.bool(forKey: "learn") ?? false } set { d?.set(newValue, forKey: "learn") } }
    /// The keyboard's switches in the app. Without `correct` nothing that was typed is ever changed.
    public var correct: Bool { get { d?.object(forKey: "correct") as? Bool ?? true } set { d?.set(newValue, forKey: "correct") } }
    public var suggest: Bool { get { d?.object(forKey: "suggest") as? Bool ?? true } set { d?.set(newValue, forKey: "suggest") } }
    public var slide: Bool { get { d?.object(forKey: "slide") as? Bool ?? true } set { d?.set(newValue, forKey: "slide") } }
    public var capitals: Bool { get { d?.object(forKey: "capitals") as? Bool ?? true } set { d?.set(newValue, forKey: "capitals") } }
    /// The keyboard's look: 0 is the phone's own, the others are in `Theme.all`.
    public var look: Int { get { d?.integer(forKey: "look") ?? 0 } set { d?.set(newValue, forKey: "look") } }
    /// The user's own picture behind the keys: 0 none, otherwise it grows with every new picture. It never leaves the phone.
    public var photo: Int { get { d?.integer(forKey: "photo") ?? 0 } set { d?.set(newValue, forKey: "photo") } }
    public var photoDark: Bool { get { d?.bool(forKey: "photoDark") ?? true } set { d?.set(newValue, forKey: "photoDark") } }
    /// How solid the keys on it are, 0 to 1. Never less than what can be read.
    public var solid: Double { get { max(d?.object(forKey: "solid") as? Double ?? 0.6, Picture.needed(dim: dim, dark: photoDark)) } set { d?.set(newValue, forKey: "solid") } }
    /// How much the picture is dimmed.
    public var dim: Double { get { min(0.7, max(0.2, d?.object(forKey: "dim") as? Double ?? Picture.dim)) } set { d?.set(newValue, forKey: "dim") } }
    /// Whose keyboard it is like, the keys' shape and where they stand.
    public var form: KeyForm {
        get { KeyForm(make: d?.object(forKey: "make") as? Int ?? KeyForm.iphone, shape: d?.integer(forKey: "shape") ?? 0, place: d?.integer(forKey: "layout") ?? 0, flat: d?.bool(forKey: "flat") ?? false, font: d?.integer(forKey: "font") ?? 0, high: d?.object(forKey: "tall") as? Int ?? 1) }
        set { d?.set(newValue.make, forKey: "make"); d?.set(newValue.shape, forKey: "shape"); d?.set(newValue.place, forKey: "layout"); d?.set(newValue.flat, forKey: "flat"); d?.set(newValue.font, forKey: "font"); d?.set(newValue.high, forKey: "tall") }
    }
    /// Spoken text goes straight into the field. Off: the keyboard shows it first and it goes in with a tap.
    public var direct: Bool { get { d?.object(forKey: "direct") as? Bool ?? true } set { d?.set(newValue, forKey: "direct") } }
    public let photoFile: URL?
    /// The app: 0 as the phone, 1 day, 2 night.
    public var theme: Int { get { d?.integer(forKey: "theme") ?? 0 } set { d?.set(newValue, forKey: "theme") } }
    /// The month's use, for the app at once and for the keyboard. Nil when the month is over.
    public var usage: Usage? {
        get { said.flatMap { $0.stands() ? minutes.shown(Minutes.day(), $0) : nil } }
        set {
            var u = newValue; if u?.day == nil { u?.day = Minutes.day() }; if u?.until == nil, let old = said, old.plan == u?.plan { u?.until = old.until }
            d?.set(u.flatMap { try? JSONEncoder().encode($0) }, forKey: "usage")
        }
    }
    /// What the server last said, also when its month is over: which plan it was.
    private var said: Usage? { d?.data(forKey: "usage").flatMap { try? JSONDecoder().decode(Usage.self, from: $0) } }
    /// What this phone heard by itself. Only the app hears, so only the app writes it.
    private var minutes: Minutes {
        get { d?.data(forKey: "minutes").flatMap { try? JSONDecoder().decode(Minutes.self, from: $0) } ?? Minutes() }
        set { d?.set(try? JSONEncoder().encode(newValue), forKey: "minutes") }
    }
    public func heard(_ seconds: Int) { if seconds > 0 { var m = minutes; m.heard(Minutes.day(), seconds); minutes = m } }
    public func told(_ seconds: Int) { var m = minutes; m.told(Minutes.day(), seconds); minutes = m }
    /// Seconds the server does not know yet, at most what it takes at once.
    public var owed: Int { min(3600, minutes.owed(Minutes.day())) }
    /// There is time left to speak on this phone.
    public var room: Bool { minutes.room(Minutes.day(), said) }
    /// The user's own names and terms, written in the app.
    public var words: Words {
        get { safe.read("words", d).flatMap { try? JSONDecoder().decode(Words.self, from: $0) } ?? Words() }
        set { safe.write(try? JSONEncoder().encode(newValue), "words", d) }
    }
    /// Said for short, written in full. They stay on the phone.
    public var snippets: Snippets {
        get { safe.read("snippets", d).flatMap { try? JSONDecoder().decode(Snippets.self, from: $0) } ?? Snippets() }
        set { safe.write(try? JSONEncoder().encode(newValue), "snippets", d) }
    }
    /// Who the user is and how they write, as they told Zev on «Миний тухай». It goes along only when Zev writes.
    public var about: String {
        get { safe.read("about", d).flatMap { String(data: $0, encoding: .utf8) } ?? "" }
        set { if newValue.isEmpty { d?.removeObject(forKey: "about") } else { safe.write(Data(newValue.utf8), "about", d) } }
    }
    /// The same words and phrases on the user's other devices. Off until they say so.
    public var sync: Bool { get { d?.bool(forKey: "sync") ?? false } set { d?.set(newValue, forKey: "sync") } }
    /// What was the same everywhere last time, so that what is removed here is removed everywhere.
    public var common: Lists? {
        get { safe.read("common", d).flatMap { try? JSONDecoder().decode(Lists.self, from: $0) } }
        set { safe.write(newValue.flatMap { try? JSONEncoder().encode($0) }, "common", d) }
    }
    /// How a reply in the user's name begins before their own way is learned: 0 not chosen, 1-4 by age. It stays on the phone.
    public var age: Int { get { min(4, max(0, d?.integer(forKey: "age") ?? 0)) } set { d?.set(newValue, forKey: "age") } }
    /// How speech is written everywhere: 0 as it was said, 1 tidied, 2 without the last full stop.
    public var tone: Int { get { d?.integer(forKey: "tone") ?? 0 } set { d?.set(newValue, forKey: "tone") } }
    /// A small tap under the finger with every key.
    public var haptics: Bool { get { d?.object(forKey: "haptics") as? Bool ?? true } set { d?.set(newValue, forKey: "haptics") } }
    /// The keyboard may offer to put in or answer what was just copied.
    public var copied: Bool { get { d?.object(forKey: "copied") as? Bool ?? true } set { d?.set(newValue, forKey: "copied") } }
    /// Raised by the app's "forget" button; the keyboard then empties its own store.
    public var wipes: Int { get { d?.integer(forKey: "wipes") ?? 0 } set { d?.set(newValue, forKey: "wipes") } }

    /// Raised when the user leaves and wants nothing of theirs to stay: the keyboard then empties all it keeps.
    public var leaves: Int { get { d?.integer(forKey: "leaves") ?? 0 } set { d?.set(newValue, forKey: "leaves") } }
    /// The next person on this phone must not find these, let alone send them to their own account.
    public func clearOwn() { for name in ["words", "snippets", "common", "draft", "about"] { d?.removeObject(forKey: name) }; leaves += 1 }
    /// Called by the app when it opens: locks what older versions left readable, and drops a text nobody came for.
    public func tidy() {
        for name in ["words", "snippets", "common"] { if let kept = d?.data(forKey: name), !Safe.locked(kept) { safe.write(kept, name, d) } }
        if draft == nil { clearDraft() }
    }

    /// A dictated text on its way into a field. It waits ten minutes.
    public struct Draft: Codable, Equatable {
        public let id: String, text: String, at: Double
        public init(_ text: String, now: Double = Date().timeIntervalSince1970) { id = UUID().uuidString; self.text = text; at = now }
        public func stands(_ now: Double = Date().timeIntervalSince1970) -> Bool { abs(now - at) < 600 }
    }
    /// From the app's microphone to the keyboard: the only way between the two. Locked, and gone as soon as it was used.
    @discardableResult public func offer(_ text: String) -> String {
        let new = Draft(text); safe.write(try? JSONEncoder().encode(new), "draft", d); return new.id
    }
    public func clearDraft() { d?.removeObject(forKey: "draft") }
    public var draft: Draft? { safe.read("draft", d).flatMap { try? JSONDecoder().decode(Draft.self, from: $0) }.flatMap { $0.stands() ? $0 : nil } }
}
