/// The build for the App Store (`SWIFT_ACTIVE_COMPILATION_CONDITIONS=STORE`, docs/stores.md): the store updates it, and it sells
/// and offers nothing. A plan the account has works. Same as Channel.java.
public enum Channel {
    #if STORE
    public static let store = true
    #else
    public static let store = false
    #endif
}
