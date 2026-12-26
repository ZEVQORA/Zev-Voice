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
    private var speech: Speech?
    /// Speech that did not get through. In memory, until it does or the user goes on.
    private var lost: (speech: Speech, field: UUID, about: About)?
    /// What "Зэв ээ, ..." or the button is about: the selected or copied text, or what was said last.
    private struct About { var asked = false, text = "", earlier: Said? }
    private var about = About()
    private let ear = WebMic()
    private var here = Here.off, note: String?, noted = Date.distantPast
    private lazy var backend: Backend = {
        func info(_ k: String) -> String { Bundle.main.object(forInfoDictionaryKey: k) as? String ?? "" }
        return Backend(.init(api: info("ZevAPIBaseURL"), key: info("ZevFirebaseWebKey")), KeychainVault(group: shared.name))
    }()
    /// Signed in and allowed. What is missing is said when the user taps the voice button: the app never opens by itself.
    private var mayListen = false
    /// How loud the app hears it, when somebody speaks through the app.
    private var appLoud: Float = 0
    /// The words so far, while they are spoken. They go into the field when the speech is over.
    private var saying = ""
    /// The user tapped before the page was ready: it starts as soon as it is.
    private var wanted: (about: About, until: Date)?
    private var triedAgain = false
    /// What was just put into the field, while it can still be taken back. `instead`: what stood there before.
    private struct Said: Equatable { var text: String, gap = "", instead = "", changed = false; var whole: String { gap + text } }
    private var said: Said?
    private var busy = false, copyThere = false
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
        mic.opening = { [weak self] in self?.throughApp() }
        view.backgroundColor = .clear
        board.wave.loud = { [weak self] in guard let self else { return 0 }; if case .listening = here { return ear.levels.first ?? 0 }; return appLoud }
        ear.ended = { [weak self] why in self?.earEnded(why) }
        ear.heard = { [weak self] sound in self?.speech?.hear(sound) }
        let link = UIHostingController(rootView: MicLink(mic: mic))
        link.view.backgroundColor = .clear; addChild(link); board.mic = link.view; link.didMove(toParent: self)
        Task { @MainActor [weak self] in let words = await Self.loader.value; self?.typist.words = words; self?.refresh() }
    }
    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        if own.integer(forKey: "wipes") != shared.wipes { own.set(shared.wipes, forKey: "wipes"); own.removeObject(forKey: "style"); typist.style = Style() }
        typist.learning = shared.learn; typist.style.start = shared.age
        typist.convert = shared.correct && own.bool(forKey: "convert"); board.convertible = shared.correct
        dress(); board.touched = hasFullAccess && shared.haptics ? { [weak self] in self?.tap.impactOccurred(intensity: 0.7); self?.tap.prepare() } : nil; if board.touched != nil { tap.prepare() }
        board.page = typist.english ? .en : .mn; adapt()
        asked = own.string(forKey: "asked"); finished = false; lookAtCopy(); prepareEar(); watch()
        clock?.invalidate(); clock = Timer.scheduledTimer(withTimeInterval: 0.12, repeats: true) { [weak self] _ in MainActor.assumeIsolated { self?.watch() } }
    }
    private var worn = -1
    private let tap = UIImpactFeedbackGenerator(style: .light)
    /// The look chosen in the app. A picture that cannot be read leaves the chosen theme.
    private func dress() {
        let n = shared.photo
        if n != worn { worn = n; board.photoDark = shared.photoDark; board.photo = n > 0 ? shared.photoFile.flatMap { UIImage(contentsOfFile: $0.path) } : nil }
        let theme = Theme.number(shared.look), dark = board.photo == nil ? theme?.dark : shared.photoDark
        overrideUserInterfaceStyle = dark.map { $0 ? .dark : .light } ?? .unspecified
        board.paint = board.photo == nil ? .of(theme) : .photo(dark: shared.photoDark, solid: shared.solid); mic.paint = board.paint
    }
    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated); board.stop(); clock?.invalidate(); clock = nil; ear.unload(); if case .listening = here { here = .off; speech?.cancel(); speech = nil }; mayListen = false; lost = nil; wanted = nil; note = nil; mic.open = false; board.opens = false
        if typist.learning { own.set(typist.style.encode(), forKey: "style") }
    }
    override func viewWillLayoutSubviews() {
        super.viewWillLayoutSubviews()
        let wide = (view.window?.windowScene?.screen.bounds).map { $0.width > $0.height } ?? false
        height?.constant = KeyboardView.height(landscape: wide)
        if board.globe != needsInputModeSwitchKey { board.globe = needsInputModeSwitchKey; board.relayout() }
    }
    override func textDidChange(_ textInput: UITextInput?) { super.textDidChange(textInput); typist.fieldChanged(); adapt() }
    override func selectionDidChange(_ textInput: UITextInput?) { super.selectionDidChange(textInput); refresh() }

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
        board.offers = offers
        board.draft = draft.map { typist.dictated($0.text) }
        board.suggestions = shared.suggest ? typist.suggestions() : []; board.relayout()
    }

    /// Only what fits the moment, three at most.
    private var offers: [Offer] {
        if lost != nil { return [.again, .forget] }
        if busy { return [] }
        if let said { return said.changed ? [.putBack, .done] : mayListen ? [.remove, .tidy, .english] : [.remove, .done] }
        guard mayListen, typist.assist else { return [] }
        if !selected.isEmpty { return [.ask, .tidySelection, .englishSelection] }
        return copyThere && empty ? [.answerCopied, .hideCopied] : []
    }
    private var selected: String { let s = textDocumentProxy.selectedText ?? ""; return s.allSatisfy(\.isWhitespace) ? "" : s }
    private var empty: Bool { (textDocumentProxy.documentContextBeforeInput ?? "").isEmpty && (textDocumentProxy.documentContextAfterInput ?? "").isEmpty }
    /// Whether something was copied since the keyboard last looked. What it is stays unread until the user taps the button;
    /// iOS then asks them as well.
    private func lookAtCopy() {
        guard hasFullAccess, shared.copied else { copyThere = false; return }
        let now = UIPasteboard.general.changeCount, seen = own.object(forKey: "copySeen") as? Int
        copyThere = seen != nil && seen != now && UIPasteboard.general.hasStrings; own.set(now, forKey: "copySeen")
    }
    func take(_ offer: Offer) {
        switch offer {
        case .remove, .putBack: takeBack()
        case .done: said = nil; refresh()
        case .tidy, .english: if let s = said { change(s.text, .init(earlier: s)) { [backend] in try await backend.rewrite(s.text, offer == .tidy ? "natural" : "translate").final } }
        case .tidySelection, .englishSelection: let s = selected; change(s, .init(text: s)) { [backend] in try await backend.rewrite(s, offer == .tidySelection ? "natural" : "translate").final }
        case .ask: listenHere(.init(asked: true, text: selected))
        case .answerCopied: copyThere = false; let s = UIPasteboard.general.string ?? ""; if s.isEmpty { refresh() } else { listenHere(.init(asked: true, text: s)) }
        case .hideCopied: copyThere = false; refresh()
        case .again: if let l = lost { lost = nil; here = .writing(field: l.field); answer(l.speech, l.field, l.about); watch(); refresh() }
        case .forget: lost?.speech.cancel(); lost = nil; refresh()
        }
    }
    /// A quick change of one text: the answer goes in only when that text is still there.
    private func change(_ text: String, _ about: About, _ work: @escaping @Sendable () async throws -> String?) {
        guard !busy, !text.isEmpty else { return }
        guard text.unicodeScalars.count <= 2000 else { tell(BackendError("selection_long").message); watch(); return }
        busy = true; tell("Түр хүлээнэ үү…", for: 30); refresh(); watch(); let field = textDocumentProxy.documentIdentifier
        Task { [weak self] in
            let out: Result<String?, Error>; do { out = .success(try await work()) } catch { out = .failure(error) }
            guard let self else { return }
            busy = false; note = nil; if let u = await backend.usage { shared.usage = u }
            switch out {
            case .success(let new?) where view.window != nil && textDocumentProxy.documentIdentifier == field: place(new, about)
            case .success: tell("Болсонгүй. Бичвэр хэвээрээ")
            case .failure(let e): tell((e as? BackendError ?? BackendError("engine_error")).message)
            }
            watch(); refresh()
        }
    }
    /// The new text takes the place of what it was about; otherwise it goes in at the cursor. It can be taken back.
    private func place(_ text: String, _ about: About) {
        if let was = about.earlier, said == was || said == nil, stands(was.whole) {
            for _ in was.whole { textDocumentProxy.deleteBackward() }
            said = Said(text: text, gap: was.gap, instead: was.text, changed: true)
        } else if !about.text.isEmpty, about.text == selected { said = Said(text: text, instead: about.text, changed: true) }
        else { said = Said(text: text, gap: before.last.map { $0.isWhitespace ? "" : " " } ?? "") }
        if let s = said { textDocumentProxy.insertText(s.whole) }
        refresh()
    }

    // MARK: speaking through the app

    /// True: the app is listening already and nothing has to be opened.
    private func speak() {
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
        switch here {
        case .listening(_, let field): send(from: field); return
        case .writing: return
        case .off: break
        }
        switch mic.face {
        case .listening: finished = true; shared.voice.ask(.finish); mic.face = .writing // through the app
        case .writing: break
        case .ready:
            // The user let the app keep its microphone open, and it still is.
            if shared.voice.state != nil { finished = false; asked = shared.voice.ask(.start); own.set(asked, forKey: "asked") }
            else if hasFullAccess, mayListen, ear.ready { triedAgain = false; need(nil); listenHere(.init(text: selected, earlier: standing ? said : nil)) }
            else { triedAgain = false; begin(.init(text: selected, earlier: standing ? said : nil)) }
        }
    }
    /// The user chose to speak through the app: its button is a link, this only leaves the question for it.
    private func throughApp() { finished = false; asked = shared.voice.ask(.start); own.set(asked, forKey: "asked") }
    /// Listens here. Says what is missing instead of opening anything.
    private func begin(_ about: About) {
        need(nil)
        guard hasFullAccess else { need("Full Access-ийг асаа"); return }
        Task { [weak self] in
            guard let self else { return }
            await backend.reload(); mayListen = await backend.email != nil
            guard case .off = here, view.window != nil else { return } // tapped twice, or the keyboard has gone
            guard mayListen else { need("Аппад нэг удаа нэвтэр"); return }
            ear.load(in: view)
            if ear.ready { listenHere(about) } else { wanted = (about, Date() + 6); tell("Бэлдэж байна…", for: 6); watch() }
        }
    }
    /// What the user has to do in the app, with a button that opens it. Nil: nothing.
    private func need(_ text: String?) {
        if let text { tell(text, for: 12) } else { note = nil }
        mic.open = text != nil; board.opens = mic.open; watch()
    }
    func cancelVoice() {
        wanted = nil
        if case .listening = here { ear.stop(); speech?.cancel(); speech = nil; here = .off; watch(); refresh(); return }
        if case .writing = here { speech?.cancel(); speech = nil; here = .off; watch(); refresh(); return }
        shared.voice.ask(.cancel); asked = nil; own.removeObject(forKey: "asked"); board.voice = nil; refresh()
    }
    /// What is left of the month is said here when it is getting low.
    private var waiting: String { shared.usage.flatMap { $0.low ? "Бичиж байна · " + $0.brief : nil } ?? "Бичиж байна…" }
    /// Follows what the app says. Draws only when something changed.
    private func watch() {
        if let v = hereVoice() { if mic.face != v.face { mic.face = v.face }; board.voice = v.voice; return }
        let s = shared.voice.state, mine = s?.take != nil && s?.take == asked
        if let w = wanted { if ear.ready { wanted = nil; note = nil; listenHere(w.about); return }; if Date() > w.until { wanted = nil; earEnded(.broken("page")); return } }
        if mic.open, Date() >= noted { need(nil) }
        var face = Mic.Face.ready, voice: KeyboardView.Voice?
        switch s?.phase {
        case nil: if mic.face == .writing || mic.face == .listening { asked = nil }
        case .listening?: face = mine ? .listening : .writing; if mine, let s { appLoud = s.levels.first ?? 0; voice = .init(sound: true, note: Self.clock(s.seconds)) }
        case .writing?: face = .writing; if mine { voice = .init(note: waiting) }
        case .ready?: face = .ready
        case .failed?: face = .ready; if mine, let p = s?.problem { voice = .init(note: p) }
        case .done?:
            face = .ready
            if mine, let d = draft, d.id == s?.draft {
                asked = nil; own.removeObject(forKey: "asked")
                if finished { insertDraft(); shared.voice.ask(.taken) } else { refresh() } // the time ran out by itself: the user puts it in
                finished = false
            }
        }
        // Just pressed "done": the app has not said so yet.
        if finished, face == .listening { face = .writing; voice = .init(note: waiting) }
        if voice == nil, let note, Date() < noted { voice = .init(note: note) }
        if mic.face != face { mic.face = face }
        board.voice = voice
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
        if [.text, .space, .enter, .delete].contains(key.kind) { said = nil; copyThere = false; lost = nil } // typing on means the text is fine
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
        own.set(d.id, forKey: "used"); let now = About(text: selected, earlier: standing ? said : nil)
        if let told = Speech.told(d.text), mayListen { zev(told, now) } else { put(d.text) }
    }
    // MARK: speaking right here

    private func prepareEar() {
        guard hasFullAccess else { mayListen = false; return }
        Task { [weak self] in
            // Before anybody taps, but not while the keyboard is still sliding in: making the page holds everything up for a moment.
            try? await Task.sleep(for: .milliseconds(450))
            guard let self, view.window != nil else { return }
            ear.load(in: view)
            await backend.reload(); mayListen = await backend.email != nil
            refresh()
        }
    }
    private func tell(_ text: String, for seconds: Double = 4) { note = text; noted = Date() + seconds }
    private static func clock(_ s: Int) -> String { "\(s / 60):" + (s % 60 < 10 ? "0" : "") + "\(s % 60)" }
    private func listenHere(_ about: About) {
        guard mayListen, ear.ready else { begin(about); return }
        let names = shared.words.names, backend = backend
        speech?.cancel(); lost = nil; note = nil; self.about = about
        saying = ""
        speech = Speech(line: { backend.line(words: names, show: $0) }, show: { [weak self] t in Task { @MainActor in self?.saying = t } }) { let t = try await backend.transcribe(Wav.pack($0), words: names); return t.final ?? t.raw }
        here = .listening(since: Date(), field: textDocumentProxy.documentIdentifier); ear.start(); watch()
    }
    /// What the strip shows while speaking here. Nil: not speaking here.
    private func hereVoice() -> (face: Mic.Face, voice: KeyboardView.Voice)? {
        switch here {
        case .off: return nil
        case .writing: return (.writing, .init(note: waiting))
        case .listening(let since, let field):
            let s = Int(Date().timeIntervalSince(since))
            if s >= Speech.most { send(from: field); return (.writing, .init(note: waiting)) }
            // Two seconds to read what is expected, then the wave.
            if about.asked, s < 2 { return (.listening, .init(note: "Юу хийхээ хэлээрэй")) }
            if !about.asked, !saying.isEmpty { return (.listening, .init(said: true, note: shared.words.apply(saying))) }
            return (.listening, .init(sound: true, note: Self.clock(s)))
        }
    }
    private func send(from field: UUID) {
        ear.stop()
        guard let speech, speech.end() else { self.speech = nil; here = .off; tell(BackendError("empty_result").message); watch(); refresh(); return }
        here = .writing(field: field); answer(speech, field, about); watch()
    }
    private func answer(_ speech: Speech, _ field: UUID, _ about: About) {
        self.speech = speech
        Task { [weak self] in
            guard let self else { return }
            do {
                let heard = try await speech.answer(); guard self.speech === speech else { return } // cancelled meanwhile
                if let told = about.asked ? heard.text : Speech.told(heard.text), !heard.cut {
                    let made = try await backend.edit(about.text.isEmpty ? about.earlier?.text ?? "" : about.text, told, manner: typist.style.manner()); guard self.speech === speech else { return }
                    if made.look { tell("Тоо, утгаа шалгаарай") }
                    if here(field) { place(made.text, about) } else { shared.offer(made.text) }
                } else {
                    if heard.cut { tell("Хязгаар дууслаа. Энд хүртэл бичлээ") }
                    // The user went to another field meanwhile: nothing goes in by itself there.
                    if here(field) { put(heard.text) } else { shared.offer(heard.text) }
                }
                self.speech = nil
            } catch {
                guard self.speech === speech else { return }
                self.speech = nil; let e = (error as? BackendError) ?? BackendError("engine_error"); tell(e.message)
                if e.code == "unauthorized" { mayListen = false; need("Аппад дахин нэвтэр") }
                else if Speech.retryable(e.code), view.window != nil { lost = (speech, field, about) }
            }
            here = .off; if let u = await backend.usage { shared.usage = u }
            watch(); refresh()
        }
    }
    private func here(_ field: UUID) -> Bool { view.window != nil && textDocumentProxy.documentIdentifier == field }
    /// A text that came through the app and is meant for Zev.
    private func zev(_ told: String, _ about: About) {
        let text = about.text.isEmpty ? about.earlier?.text ?? "" : about.text
        let manner = typist.style.manner()
        change(text.isEmpty ? told : text, about) { [backend] in try await backend.edit(text, told, manner: manner).text }
    }
    /// It did not open or stopped by itself. Once more with a fresh page, and then the user hears why.
    private func earEnded(_ why: WebMic.End) {
        // It worked until now, a call came in for example: what was said so far is not thrown away.
        if case .broken = why, !ear.levels.isEmpty, case .listening(_, let field) = here { ear.unload(); ear.load(in: view); send(from: field); return }
        let about = about; here = .off; speech?.cancel(); speech = nil
        switch why {
        case .refused: need("Аппад микрофоноо зөвшөөр")
        case .broken(let reason):
            ear.unload(); ear.load(in: view)
            if !triedAgain { triedAgain = true; wanted = (about, Date() + 6); tell("Бэлдэж байна…", for: 6) } else { need("Микрофон нээгдсэнгүй (\(reason))") }
        }
        watch(); refresh()
    }
    private func put(_ text: String) {
        let short = shared.snippets
        said = Said(text: short.fill(typist.dictated(shared.words.apply(short.mark(text)))), gap: before.last.map { $0.isWhitespace ? "" : " " } ?? "")
        textDocumentProxy.insertText(said!.whole); refresh()
    }
    /// Only while it stands right before the cursor. iOS may show the keyboard just the last part of a long text.
    private func stands(_ text: String) -> Bool {
        guard let before = textDocumentProxy.documentContextBeforeInput, !before.isEmpty else { return false }
        return before.hasSuffix(text) || before.count >= 20 && text.hasSuffix(before)
    }
    private var standing: Bool { said.map { stands($0.whole) } ?? false }
    /// Takes away exactly what was put in, and gives back what stood there before. Anything else in the field stays.
    private func takeBack() {
        if standing, let said {
            for _ in said.whole { textDocumentProxy.deleteBackward() }
            if !said.instead.isEmpty { textDocumentProxy.insertText(said.gap + said.instead) }
        }
        said = nil; refresh()
    }
}

@MainActor final class Mic: ObservableObject {
    enum Face { case ready, listening, writing }
    @Published var face = Face.ready
    /// Something has to be done in the app: its button stands next to the voice button.
    @Published var open = false
    @Published var paint = Palette.apple
    var tap: () -> Void = {}, opening: () -> Void = {}
}

/// The voice button. It never opens the app. When the app is needed, a button that says so stands beside it.
private struct MicLink: View {
    @ObservedObject var mic: Mic
    var body: some View {
        HStack(spacing: 6) {
            if mic.open {
                Link(destination: URL(string: "zevvoice://speak")!) { Text("Апп нээх").font(.system(size: 15, weight: .medium)).foregroundStyle(Color(uiColor: mic.paint.onAccent)).frame(width: 100, height: 34).background(Color(uiColor: mic.paint.accent), in: Capsule()) }
                    .simultaneousGesture(TapGesture().onEnded { mic.opening() })
            }
            Button { mic.tap() } label: { face }.buttonStyle(.plain).disabled(mic.face == .writing)
                .accessibilityLabel(mic.face == .listening ? "Дуусгаад оруулах" : mic.face == .writing ? "Бичиж байна" : "Ярих")
        }.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .trailing).padding(.trailing, 7).animation(.easeOut(duration: 0.18), value: mic.face)
    }
    private var face: some View {
        ZStack {
            switch mic.face {
            case .listening: Image(systemName: "checkmark").font(.system(size: 17, weight: .semibold)).foregroundStyle(.white)
            case .writing: ProgressView().tint(.white)
            case .ready: Image(systemName: "mic.fill").font(.system(size: 17, weight: .medium)).foregroundStyle(.white)
            }
        }
        .frame(width: 38, height: 38).background(Color(uiColor: mic.paint.voice), in: Circle()).contentShape(Rectangle())
    }
}
#endif
