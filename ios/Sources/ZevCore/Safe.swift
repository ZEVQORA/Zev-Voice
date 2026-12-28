import Foundation
#if canImport(CryptoKit) && canImport(Security)
import CryptoKit
import Security
#endif

/// Locks what is the user's own (words, short phrases, learned style, pinned texts) before it lies on the phone. The key is
/// in the Keychain and never leaves this phone, so a backup or a copy of the settings says nothing.
public struct Safe {
    private static let mark = Data("zev1".utf8)
    private let seal: (Data) -> Data?, unseal: (Data) -> Data?
    public init(seal: @escaping (Data) -> Data?, open: @escaping (Data) -> Data?) { self.seal = seal; unseal = open }

    /// Nil: nothing is there, or the key is out of reach. What older versions left unlocked is read as it is.
    public func open(_ kept: Data?) -> Data? {
        guard let kept else { return nil }
        return Safe.locked(kept) ? unseal(Data(kept.dropFirst(Safe.mark.count))) : kept
    }
    public static func locked(_ kept: Data?) -> Bool { kept?.starts(with: mark) == true }
    /// What to keep instead of `kept`. Where this phone gives no key it stays unlocked, as before; but what is locked is never
    /// replaced while its key is out of reach. Nil: leave everything as it is.
    public func lock(_ new: Data, over kept: Data?) -> Data? {
        if let s = seal(new) { return Safe.mark + s }
        return Safe.locked(kept) ? nil : new
    }
    public func read(_ name: String, _ d: UserDefaults?) -> Data? { open(d?.data(forKey: name)) }
    public func write(_ new: Data?, _ name: String, _ d: UserDefaults?) {
        guard let new else { d?.removeObject(forKey: name); return }
        if let out = lock(new, over: d?.data(forKey: name)) { d?.set(out, forKey: name) }
    }
}

#if canImport(CryptoKit) && canImport(Security)
extension Safe {
    /// `group`: shared by the app and its keyboard. Nil: for the one that asks alone.
    public init(name: String, group: String?) {
        let key = Key(name: name, group: group)
        self.init(seal: { d in key.value.flatMap { try? AES.GCM.seal(d, using: $0).combined } },
                  open: { d in key.value.flatMap { k in (try? AES.GCM.SealedBox(combined: d)).flatMap { try? AES.GCM.open($0, using: k) } } })
    }
    /// Asked for once. Made the first time.
    private final class Key {
        private let query: [String: Any], turn = NSLock()
        private var known: SymmetricKey?
        init(name: String, group: String?) {
            var q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: name]
            if let group { q[kSecAttrAccessGroup as String] = group }
            query = q
        }
        var value: SymmetricKey? {
            turn.lock(); defer { turn.unlock() }
            if known == nil { known = find() }
            return known
        }
        private func find() -> SymmetricKey? {
            let (found, status) = read()
            guard found == nil, status == errSecItemNotFound else { return found }
            var q = query; q[kSecValueData as String] = SymmetricKey(size: .bits256).withUnsafeBytes { Data($0) }
            q[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
            SecItemAdd(q as CFDictionary, nil) // the app and the keyboard may do it at once: the first one counts
            return read().0
        }
        private func read() -> (SymmetricKey?, OSStatus) {
            var q = query, out: CFTypeRef?; q[kSecReturnData as String] = true
            let status = SecItemCopyMatching(q as CFDictionary, &out)
            return ((out as? Data).map { SymmetricKey(data: $0) }, status)
        }
    }
}
#endif
