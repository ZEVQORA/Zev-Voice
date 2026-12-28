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
    /// The App Group. The Keychain knows it by the same name.
    public let name: String
    /// The keyboard's way to the app's microphone.
    public let voice: VoiceLink
    public init(isExtension: Bool) {
        let signed = Bundle.main.url(forResource: "embedded", withExtension: "mobileprovision").flatMap { try? Data(contentsOf: $0) }.flatMap(Shared.group(profile:))
        name = signed ?? Shared.group(bundleID: Bundle.main.bundleIdentifier ?? "", isExtension: isExtension)
        d = UserDefaults(suiteName: name)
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
    public var learn: Bool { get { d?.bool(forKey: "learn") ?? false } set { d?.set(newValue, forKey: "learn") } }
    /// The keyboard's switches in the app. Without `correct` nothing that was typed is ever changed.
    public var correct: Bool { get { d?.object(forKey: "correct") as? Bool ?? true } set { d?.set(newValue, forKey: "correct") } }
    public var suggest: Bool { get { d?.object(forKey: "suggest") as? Bool ?? true } set { d?.set(newValue, forKey: "suggest") } }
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
        get { KeyForm(make: d?.object(forKey: "make") as? Int ?? KeyForm.iphone, shape: d?.integer(forKey: "shape") ?? 0, place: d?.integer(forKey: "layout") ?? 0, flat: d?.bool(forKey: "flat") ?? false) }
        set { d?.set(newValue.make, forKey: "make"); d?.set(newValue.shape, forKey: "shape"); d?.set(newValue.place, forKey: "layout"); d?.set(newValue.flat, forKey: "flat") }
    }
    /// Spoken text goes straight into the field. Off: the keyboard shows it first and it goes in with a tap.
    public var direct: Bool { get { d?.object(forKey: "direct") as? Bool ?? true } set { d?.set(newValue, forKey: "direct") } }
    public let photoFile: URL?
    /// The app: 0 as the phone, 1 day, 2 night.
    public var theme: Int { get { d?.integer(forKey: "theme") ?? 0 } set { d?.set(newValue, forKey: "theme") } }
    /// The month's use, for the app at once and for the keyboard. Nil when the month is over.
    public var usage: Usage? {
        get { d?.data(forKey: "usage").flatMap { try? JSONDecoder().decode(Usage.self, from: $0) }.flatMap { $0.stands() ? $0 : nil } }
        set { d?.set(newValue.flatMap { try? JSONEncoder().encode($0) }, forKey: "usage") }
    }
    /// The user's own names and terms, written in the app.
    public var words: Words {
        get { d?.data(forKey: "words").flatMap { try? JSONDecoder().decode(Words.self, from: $0) } ?? Words() }
        set { d?.set(try? JSONEncoder().encode(newValue), forKey: "words") }
    }
    /// Said for short, written in full. They stay on the phone.
    public var snippets: Snippets {
        get { d?.data(forKey: "snippets").flatMap { try? JSONDecoder().decode(Snippets.self, from: $0) } ?? Snippets() }
        set { d?.set(try? JSONEncoder().encode(newValue), forKey: "snippets") }
    }
    /// The same words and phrases on the user's other devices. Off until they say so.
    public var sync: Bool { get { d?.bool(forKey: "sync") ?? false } set { d?.set(newValue, forKey: "sync") } }
    /// What was the same everywhere last time, so that what is removed here is removed everywhere.
    public var common: Lists? {
        get { d?.data(forKey: "common").flatMap { try? JSONDecoder().decode(Lists.self, from: $0) } }
        set { if let v = newValue { d?.set(try? JSONEncoder().encode(v), forKey: "common") } else { d?.removeObject(forKey: "common") } }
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

    public struct Draft: Equatable { public let id: String, text: String }
    @discardableResult public func offer(_ text: String) -> String {
        let id = UUID().uuidString; d?.set(["id": id, "text": text, "at": Date().timeIntervalSince1970], forKey: "draft"); return id
    }
    public func clearDraft() { d?.removeObject(forKey: "draft") }
    /// A dictated text waits ten minutes for the keyboard.
    public var draft: Draft? {
        guard let m = d?.dictionary(forKey: "draft"), let id = m["id"] as? String, let text = m["text"] as? String, let at = m["at"] as? Double,
              abs(Date().timeIntervalSince1970 - at) < 600 else { return nil }
        return Draft(id: id, text: text)
    }
}
