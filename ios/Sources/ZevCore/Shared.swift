import Foundation

/// What the app hands to the keyboard. The keyboard can read this without "Full Access" and never writes here.
public final class Shared {
    /// xtool adds a prefix to the bundle ID and to the group when it signs, so the group name is derived, not fixed.
    public static func group(bundleID: String, isExtension: Bool) -> String {
        "group." + (isExtension ? bundleID.split(separator: ".").dropLast().joined(separator: ".") : bundleID)
    }
    private let d: UserDefaults?
    public init(isExtension: Bool) { d = UserDefaults(suiteName: Shared.group(bundleID: Bundle.main.bundleIdentifier ?? "", isExtension: isExtension)) }

    public var learn: Bool { get { d?.bool(forKey: "learn") ?? false } set { d?.set(newValue, forKey: "learn") } }
    /// Raised by the app's "forget" button; the keyboard then empties its own store.
    public var wipes: Int { get { d?.integer(forKey: "wipes") ?? 0 } set { d?.set(newValue, forKey: "wipes") } }

    public struct Draft: Equatable { public let id: String, text: String }
    public func offer(_ text: String) { d?.set(["id": UUID().uuidString, "text": text, "at": Date().timeIntervalSince1970], forKey: "draft") }
    public func clearDraft() { d?.removeObject(forKey: "draft") }
    /// A dictated text waits ten minutes for the keyboard.
    public var draft: Draft? {
        guard let m = d?.dictionary(forKey: "draft"), let id = m["id"] as? String, let text = m["text"] as? String, let at = m["at"] as? Double,
              abs(Date().timeIntervalSince1970 - at) < 600 else { return nil }
        return Draft(id: id, text: text)
    }
}
