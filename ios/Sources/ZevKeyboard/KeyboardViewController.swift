#if canImport(UIKit)
import SwiftUI
import UIKit
import ZevCore

/// The keyboard. Typing uses no network, with or without Full Access. With Full Access it can also listen, but only after
/// a tap on the voice button: through its own page (WebMic), or, when that does not open, through the Zev Voice app.
@objc(KeyboardViewController)
final class KeyboardViewController: UIInputViewController, @preconcurrency Editor, KeyboardViewDelegate {
    nonisolated private static let loader = Task.detached(priority: .userInitiated) { () -> Lexicon? in
        func read(_ n: String) -> Data? { Bundle.main.url(forResource: n, withExtension: "tsv").flatMap { try? Data(contentsOf: $0, options: .mappedIfSafe) } }
        guard let w = read("lexicon"), let c = read("chat") else { return nil }
        return Lexicon(words: w, chat: c)
    }
    private let mic = Mic()
    /// What this keyboard asked for, and whether the user pressed "done" here: only then the text goes in by itself.
    private var asked: String?, finished = false, clock: Timer?
    /// Speaking right here. `field` is where it began: the text goes nowhere else.
    private enum Here { case off, listening(since: Date, field: UUID), writing(field: UUID) }
    private let ear = WebMic()
    private var here = Here.off, note: String?, noted = Date.distantPast
    private lazy var backend: Backend = {
        func info(_ k: String) -> String { Bundle.main.object(forInfoDictionaryKey: k) as? String ?? "" }
        return Backend(.init(api: info("ZevAPIBaseURL"), key: info("ZevFirebaseWebKey")), KeychainVault(group: shared.name))
    }()
    /// Signed in, allowed, and it has not failed three times in a row on this version of iOS.
    private var mayListen = false
    private var failures: Int {
        get { own.string(forKey: "earOn") == UIDevice.current.systemVersion ? own.integer(forKey: "earFailed") : 0 }
        set { own.set(UIDevice.current.systemVersion, forKey: "earOn"); own.set(newValue, forKey: "earFailed") }
    }
    /// The dictation just put into the field, while it can still be taken back.
    private var said: String?
    private let typist = Typist(), shared = Shared(isExtension: true), own = UserDefaults.standard
    private lazy var board = KeyboardView(delegate: self)
    private var height: NSLayoutConstraint?, lastSpace = 0.0, lastShift = 0.0, shiftHeld = false

    override func viewDidLoad() {
        super.viewDidLoad()
        typist.editor = self
        typist.english = own.bool(forKey: "english"); typist.convert = own.bool(forKey: "convert"); typist.style = Style.decode(own.string(forKey: "style"))
        board.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(board)
        NSLayoutConstraint.activate([board.leadingAnchor.constraint(equalTo: view.leadingAnchor), board.trailingAnchor.constraint(equalTo: view.trailingAnchor),
                                     board.topAnchor.constraint(equalTo: view.topAnchor), board.bottomAnchor.constraint(equalTo: view.bottomAnchor)])
        let h = view.heightAnchor.constraint(equalToConstant: KeyboardView.height(landscape: false)); h.priority = .init(999); h.isActive = true; height = h
        mic.tap = { [weak self] in self?.speak() }
        ear.ended = { [weak self] why in self?.earEnded(why) }
        let link = UIHostingController(rootView: MicLink(mic: mic))
        link.view.backgroundColor = .clear; addChild(link); board.mic = link.view; link.didMove(toParent: self)
        Task { @MainActor [weak self] in let words = await Self.loader.value; self?.typist.words = words; self?.refresh() }
    }
    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        if own.integer(forKey: "wipes") != shared.wipes { own.set(shared.wipes, forKey: "wipes"); own.removeObject(forKey: "style"); typist.style = Style() }
        typist.learning = shared.learn
        typist.convert = shared.correct && own.bool(forKey: "convert"); board.convertible = shared.correct
        overrideUserInterfaceStyle = [.unspecified, .light, .dark][min(2, max(0, shared.theme))]
        board.page = typist.english ? .en : .mn; adapt()
        asked = own.string(forKey: "asked"); finished = false; prepareEar(); watch()
        clock?.invalidate(); clock = Timer.scheduledTimer(withTimeInterval: 0.12, repeats: true) { [weak self] _ in MainActor.assumeIsolated { self?.watch() } }
    }
    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated); board.stop(); clock?.invalidate(); clock = nil; ear.unload(); if case .listening = here { here = .off }; mayListen = false
        if typist.learning { own.set(typist.style.encode(), forKey: "style") }
    }
    override func viewWillLayoutSubviews() {
        super.viewWillLayoutSubviews()
        let wide = (view.window?.windowScene?.screen.bounds).map { $0.width > $0.height } ?? false
        height?.constant = KeyboardView.height(landscape: wide)
        if board.globe != needsInputModeSwitchKey { board.globe = needsInputModeSwitchKey; board.relayout() }
    }
    override func textDidChange(_ textInput: UITextInput?) { super.textDidChange(textInput); typist.fieldChanged(); adapt() }

    /// Addresses and numbers are typed letter by letter. iOS itself replaces every custom keyboard in password fields.
    private func adapt() {
        let type = textDocumentProxy.keyboardType ?? .default
        typist.assist = ![.URL, .emailAddress, .numberPad, .decimalPad, .phonePad, .asciiCapableNumberPad].contains(type) && textDocumentProxy.isSecureTextEntry != true
        typist.autoCapital = shared.capitals && (textDocumentProxy.autocapitalizationType ?? .sentences) != UITextAutocapitalizationType.none
        if [.numberPad, .decimalPad, .asciiCapableNumberPad, .numbersAndPunctuation].contains(type), board.page == .mn || board.page == .en { board.page = .numbers }
        refresh()
    }
    private var draft: Shared.Draft? { shared.draft.flatMap { $0.id == own.string(forKey: "used") ? nil : $0 } }
    private func refresh() {
        if !board.capsLock && !shiftHeld { board.shift = typist.capital }
        board.english = typist.english; board.convert = typist.convert
        if said != nil && !standing { said = nil } // sent, or the cursor went elsewhere
        board.said = said != nil
        board.draft = draft.map { typist.dictated($0.text) }
        board.suggestions = shared.suggest ? typist.suggestions() : []; board.relayout()
    }

    // MARK: speaking through the app

    /// True: the app is listening already and nothing has to be opened.
    private func speak() {
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
        switch here {
        case .listening(_, let field): send(from: field); return
        case .writing: return
        case .off: if mayListen, ear.ready, shared.voice.state == nil { listenHere(); return }
        }
        switch mic.face {
        case .listening: finished = true; shared.voice.ask(.finish); mic.face = .writing
        case .writing: break
        case .ready, .asleep: finished = false; asked = shared.voice.ask(.start); own.set(asked, forKey: "asked")
        }
    }
    func cancelVoice() {
        if case .listening = here { ear.cancel(); here = .off; watch(); return }
        shared.voice.ask(.cancel); asked = nil; own.removeObject(forKey: "asked"); board.voice = nil; refresh()
    }
    /// What is left of the month is said here when it is getting low.
    private var waiting: String { shared.usage.flatMap { $0.low ? "Бичиж байна · " + $0.brief : nil } ?? "Бичиж байна…" }
    /// Follows what the app says. Draws only when something changed.
    private func watch() {
        if let v = hereVoice() { if mic.face != v.face { mic.face = v.face }; if board.voice != v.voice { board.voice = v.voice; board.relayout() }; return }
        let s = shared.voice.state, mine = s?.take != nil && s?.take == asked
        var face = Mic.Face.asleep, voice: KeyboardView.Voice?
        switch s?.phase {
        case nil: if mic.face == .writing || mic.face == .listening { asked = nil }
        case .listening?: face = mine ? .listening : .writing; if mine, let s { voice = .init(levels: s.levels, note: "\(s.seconds) / 30") }
        case .writing?: face = .writing; if mine { voice = .init(levels: [], note: waiting) }
        case .ready?: face = .ready
        case .failed?: face = .ready; if mine, let p = s?.problem { voice = .init(levels: [], note: p) }
        case .done?:
            face = .ready
            if mine, let d = draft, d.id == s?.draft {
                asked = nil; own.removeObject(forKey: "asked")
                if finished { insertDraft(); shared.voice.ask(.taken) } else { refresh() } // the time ran out by itself: the user puts it in
                finished = false
            }
        }
        // Just pressed "done": the app has not said so yet.
        if finished, face == .listening { face = .writing; voice = .init(levels: [], note: waiting) }
        if s == nil, face == .asleep, mayListen, ear.ready { face = .ready }
        if voice == nil, let note, Date().timeIntervalSince(noted) < 4 { voice = .init(levels: [], note: note) }
        if mic.face != face { mic.face = face }
        if board.voice != voice { board.voice = voice; board.relayout() }
    }

    // MARK: Editor
    var before: String { String((textDocumentProxy.documentContextBeforeInput ?? "").suffix(160)) }
    var hasSelection: Bool { !(textDocumentProxy.selectedText ?? "").isEmpty }
    func replace(_ n: Int, _ text: String) {
        for _ in 0..<n { textDocumentProxy.deleteBackward() }
        textDocumentProxy.insertText(text)
    }

    // MARK: keys
    func press(_ key: Keys.Key, _ text: String) {
        let now = ProcessInfo.processInfo.systemUptime
        if [.text, .space, .enter, .delete].contains(key.kind) { said = nil } // typing on means the text is fine
        switch key.kind {
        case .shift:
            if board.capsLock { board.capsLock = false; board.shift = false; shiftHeld = true }
            else if now - lastShift < 0.35 { board.capsLock = true; board.shift = false }
            else { board.shift.toggle(); shiftHeld = true }
            lastShift = now; board.setNeedsDisplay(); return
        case .page: board.page = key.text == "123" ? .numbers : key.text == "#+=" ? .more : typist.english ? .en : .mn; board.relayout(); return
        case .emoji:
            let n = Keys.emoji.count
            if board.page != .emoji { board.page = .emoji } else { board.emojiSet = (board.emojiSet + (key.text == "‹" ? n - 1 : 1)) % n }
            board.relayout(); return
        case .language:
            typist.english = board.page != .en && !(board.page != .mn && typist.english); own.set(typist.english, forKey: "english")
            board.page = typist.english ? .en : .mn; board.capsLock = false; shiftHeld = false; refresh(); return
        case .globe: advanceToNextInputMode(); return
        case .delete: if hasSelection || !typist.delete() { textDocumentProxy.deleteBackward() }
        case .space:
            typist.space(quick: now - lastSpace < 0.6); lastSpace = now
            if board.page == .numbers || board.page == .more { board.page = typist.english ? .en : .mn }
        case .enter: typist.type("\n")
        case .text: typist.type(text)
        }
        UIDevice.current.playInputClick()
        if key.kind != .space { lastSpace = 0 }
        shiftHeld = false; refresh()
    }
    func deleteWord() {
        _ = typist.delete()
        var b = before; if b.isEmpty { return }
        repeat { textDocumentProxy.deleteBackward(); b.removeLast() } while !(b.last?.isWhitespace ?? true)
        refresh()
    }
    func moveCursor(_ steps: Int) { textDocumentProxy.adjustTextPosition(byCharacterOffset: steps) }
    func pick(_ text: String) { typist.pick(text); shiftHeld = false; refresh() }
    func toggleConvert() { typist.convert.toggle(); own.set(typist.convert, forKey: "convert"); refresh() }
    /// Inserts only. Nothing here ever presses send.
    func insertDraft() {
        guard let d = draft else { return }
        own.set(d.id, forKey: "used"); put(d.text)
    }
    // MARK: speaking right here

    private func prepareEar() {
        guard hasFullAccess, failures < 3 else { mayListen = false; return }
        Task { [weak self] in
            guard let self else { return }
            await backend.reload(); mayListen = await backend.email != nil
            if mayListen, view.window != nil { ear.load(in: view) }
        }
    }
    private func tell(_ text: String) { note = text; noted = Date() }
    private func listenHere() { note = nil; here = .listening(since: Date(), field: textDocumentProxy.documentIdentifier); ear.start(); watch() }
    /// What the strip shows while speaking here. Nil: not speaking here.
    private func hereVoice() -> (face: Mic.Face, voice: KeyboardView.Voice)? {
        switch here {
        case .off: return nil
        case .writing: return (.writing, .init(levels: [], note: waiting))
        case .listening(let since, let field):
            let s = Int(Date().timeIntervalSince(since))
            if s >= 30 { send(from: field); return (.writing, .init(levels: [], note: waiting)) }
            return (.listening, .init(levels: ear.levels.isEmpty ? [0] : ear.levels, note: "\(s) / 30"))
        }
    }
    private func send(from field: UUID) {
        let samples = ear.finish(); here = .writing(field: field)
        Task { [weak self] in
            guard let self else { return }
            do {
                guard let speech = Wav.trim(samples) else { throw BackendError("empty_result") }
                let t = try await backend.transcribe(Wav.pack(speech)), text = (t.final ?? t.raw).trimmingCharacters(in: .whitespacesAndNewlines)
                failures = 0; if let u = await backend.usage { shared.usage = u }
                here = .off
                // The user went to another field meanwhile: nothing goes in by itself there.
                if view.window != nil, textDocumentProxy.documentIdentifier == field { put(text) } else { shared.offer(text) }
            } catch {
                here = .off; let e = (error as? BackendError) ?? BackendError("engine_error"); tell(e.message)
                if e.code == "unauthorized" { mayListen = false } // the next tap opens the app, where one signs in
            }
            watch(); refresh()
        }
    }
    /// It did not open or stopped by itself. The next tap goes through the app, as before.
    private func earEnded(_ why: WebMic.End) {
        here = .off; mayListen = false
        if why != .refused { failures += 1 }
        tell(why == .refused ? "Дахин дарж микрофоноо зөвшөөр" : "Дахин дар. Апп нээгдэнэ"); watch()
    }
    private func put(_ text: String) {
        let gap = before.last.map { $0.isWhitespace ? "" : " " } ?? "", whole = gap + typist.dictated(text)
        textDocumentProxy.insertText(whole); said = whole; refresh()
    }
    /// Only while it stands right before the cursor. iOS may show the keyboard just the last part of a long text.
    private var standing: Bool {
        guard let said, let before = textDocumentProxy.documentContextBeforeInput, !before.isEmpty else { return false }
        return before.hasSuffix(said) || before.count >= 20 && said.hasSuffix(before)
    }
    /// Takes away exactly what was dictated. Anything else in the field stays.
    func takeBack() {
        if standing, let said { for _ in said { textDocumentProxy.deleteBackward() } }
        said = nil; refresh()
    }
    func keepSaid() { said = nil; refresh() }
}

@MainActor final class Mic: ObservableObject {
    /// asleep: the app is not running, so the button opens it once.
    enum Face { case asleep, ready, listening, writing }
    @Published var face = Face.asleep
    var tap: () -> Void = {}
}

/// Apple gives keyboards no microphone. The first tap opens the app, which starts listening; later taps only talk to it.
private struct MicLink: View {
    @ObservedObject var mic: Mic
    var body: some View {
        Group {
            if mic.face == .asleep {
                Link(destination: URL(string: "zevvoice://speak")!) { face }.simultaneousGesture(TapGesture().onEnded { mic.tap() })
                    .accessibilityLabel("Ярьж бичих. Zev Voice апп нээгдэнэ")
            } else {
                Button { mic.tap() } label: { face }.buttonStyle(.plain).disabled(mic.face == .writing)
                    .accessibilityLabel(mic.face == .listening ? "Дуусгаад оруулах" : mic.face == .writing ? "Бичиж байна" : "Ярих")
            }
        }.animation(.spring(duration: 0.3), value: mic.face)
    }
    private var face: some View {
        ZStack {
            switch mic.face {
            case .listening: Image(systemName: "checkmark").font(.system(size: 18, weight: .bold)).foregroundStyle(.white)
            case .writing: ProgressView().tint(.white)
            case .asleep, .ready: ZevMark().fill(.white).frame(width: 19, height: 22)
            }
        }
        .frame(width: 46, height: 36).background(Color(uiColor: mic.face == .listening ? Palette.listening : Palette.voice), in: Capsule())
    }
}
#endif
