#if canImport(UIKit) && !STORE
import UIKit
import WebKit
import ZevCore

/// A microphone inside the keyboard, through MicPage. When it cannot open, the keyboard says so.
@MainActor final class WebMic: NSObject, WKUIDelegate, WKNavigationDelegate {
    enum End: Equatable { case refused, broken(String) }
    private(set) var ready = false
    /// Newest first, 0 to 1.
    private(set) var levels: [Float] = []
    var ended: (End) -> Void = { _ in }
    /// The sound as it comes. Nothing is kept here.
    var heard: ([Int16]) -> Void = { _ in }
    private var web: WKWebView?, take = 0, open = false, last = Date(), beat: Timer?

    /// The page must be in the keyboard's window, or WebKit lets it sleep. One transparent point is enough.
    func load(in host: UIView) {
        guard web == nil else { return }
        let c = WKWebViewConfiguration()
        c.allowsInlineMediaPlayback = true; c.mediaTypesRequiringUserActionForPlayback = []; c.websiteDataStore = .nonPersistent()
        c.userContentController.add(Ear(self), name: "mic")
        let w = WKWebView(frame: CGRect(x: 0, y: 0, width: 1, height: 1), configuration: c)
        w.uiDelegate = self; w.navigationDelegate = self; w.alpha = 0.01; w.isUserInteractionEnabled = false; w.accessibilityElementsHidden = true
        host.insertSubview(w, at: 0); web = w; fill()
    }
    private func fill() { ready = false; web?.loadHTMLString(MicPage.html, baseURL: URL(string: MicPage.origin)) }
    func unload() {
        stop(); web?.configuration.userContentController.removeScriptMessageHandler(forName: "mic")
        web?.stopLoading(); web?.removeFromSuperview(); web = nil; ready = false
    }

    func start() {
        guard ready, beat == nil else { ended(.broken("not ready")); return }
        take += 1; open = false; levels = []; last = Date()
        web?.evaluateJavaScript("micStart(\(take)); 0")
        beat = Timer.scheduledTimer(withTimeInterval: 0.5, repeats: true) { [weak self] _ in MainActor.assumeIsolated { self?.pulse() } }
    }
    /// Tells the page we are still here, and notices when no sound comes.
    private func pulse() {
        web?.evaluateJavaScript("micAlive(); 0")
        if Date().timeIntervalSince(last) > (open ? 2 : 4) { fail(.broken(open ? "silent" : "slow")) }
    }
    private func close() { beat?.invalidate(); beat = nil; take += 1; web?.evaluateJavaScript("micStop(); 0") }
    private func fail(_ why: End) { guard beat != nil else { return }; close(); ended(why) }
    func stop() { if beat != nil { close() } }

    fileprivate func hear(_ body: Any) {
        guard let m = body as? [String: Any] else { return }
        if m["ready"] != nil { ready = true; return }
        guard beat != nil, (m["take"] as? NSNumber)?.intValue == take else { return } // from a dictation that is over
        if let why = m["lost"] as? String { fail(why == "NotAllowedError" ? .refused : .broken(why)); return }
        last = Date()
        if m["open"] != nil { open = true; return }
        guard let s = m["sound"] as? String, let d = Data(base64Encoded: s) else { return }
        levels = [(m["level"] as? NSNumber)?.floatValue ?? 0] + levels.prefix(15)
        heard(d.withUnsafeBytes { raw in raw.bindMemory(to: Int16.self).map(Int16.init(littleEndian:)) })
    }

    /// Only our own page asks, and only for the microphone. The phone's own permission for Zev Voice still decides.
    func webView(_ webView: WKWebView, requestMediaCapturePermissionFor origin: WKSecurityOrigin, initiatedByFrame frame: WKFrameInfo,
                 type: WKMediaCaptureType, decisionHandler: @escaping (WKPermissionDecision) -> Void) {
        decisionHandler(type == .microphone && beat != nil && frame.isMainFrame ? .grant : .deny)
    }
    /// The page goes nowhere.
    func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction, decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        decisionHandler(action.request.url?.absoluteString == MicPage.origin || action.request.url?.scheme == "about" ? .allow : .cancel)
    }
    func webViewWebContentProcessDidTerminate(_ webView: WKWebView) { fail(.broken("page")); fill() }
}

/// WebKit keeps its listener forever; this one does not keep the keyboard.
private final class Ear: NSObject, WKScriptMessageHandler {
    private weak var mic: WebMic?
    init(_ mic: WebMic) { self.mic = mic }
    func userContentController(_ c: WKUserContentController, didReceive m: WKScriptMessage) { MainActor.assumeIsolated { mic?.hear(m.body) } }
}
#elseif canImport(UIKit)
import UIKit

/// The App Store's keyboard has no microphone of its own and no web page: it speaks only through the app, which the user
/// opened and told to listen (guideline 4.4.1, docs/stores.md).
@MainActor final class WebMic {
    enum End: Equatable { case refused, broken(String) }
    let ready = false, levels: [Float] = []
    var ended: (End) -> Void = { _ in }, heard: ([Int16]) -> Void = { _ in }
    func load(in host: UIView) {}
    func unload() {}
    func start() {}
    func stop() {}
}
#endif
