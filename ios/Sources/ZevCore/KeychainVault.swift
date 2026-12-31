#if canImport(Security)
import Foundation
import Security

/// Keeps the session in the Keychain, on this phone only. The app and its keyboard share it through their App Group, so
/// that the keyboard can speak by itself. Nothing outside the group can read it.
public struct KeychainVault: Vault {
    private let group: String?
    public init(group: String?) { self.group = group }
    private func query(_ group: String?) -> [String: Any] {
        var q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "zev-session"]
        if let group { q[kSecAttrAccessGroup as String] = group }
        return q
    }
    private func read(_ group: String?) -> Data? {
        var q = query(group), out: CFTypeRef?; q[kSecReturnData as String] = true
        return SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess ? out as? Data : nil
    }
    /// Versions before 0.9 kept it for the app alone: found there, it moves.
    public func load() -> Data? {
        if let d = read(group) { return d }
        guard group != nil, let old = read(nil) else { return nil }
        save(old); return old
    }
    public func save(_ d: Data?) {
        SecItemDelete(query(nil) as CFDictionary) // in every group this process can see
        guard let d else { return }
        func add(_ group: String?) -> OSStatus {
            var q = query(group); q[kSecValueData as String] = d; q[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
            return SecItemAdd(q as CFDictionary, nil)
        }
        // Signed without the group: the app still stays signed in, only the keyboard has to ask it.
        if add(group) != errSecSuccess, group != nil { _ = add(nil) }
    }
}
#endif
