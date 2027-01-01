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
        guard let w = read("lexicon"), let c = read("chat"), let e = read("english"), let s = read("sounds") else { return nil }
        return Lexicon(words: w, chat: c, english: e, sounds: s)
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
    private var talk: [Backend.Turn] = []
    private var talked = Date.distantPast
    private var reply: UIViewController?
    /// The user tapped before the page was ready: it starts as soon as it is.
    private var wanted: (about: About, until: Date)?
    private var triedAgain = false
    /// What was just put into the field, while it can still be taken back. `instead`: what stood there before.
    private struct Said: Equatable {
        var text: String
        var gap = ""
        var instead = ""
        var changed = false
        /// Everything was deleted: what stands before the cursor since then.
        var left = ""
        var whole: String { gap + text }
    }
    private var said: Said?
    private var busy = false
    /// What was copied since the keyboard last looked. Only its kind: the thing itself is read after a tap, and iOS then asks as well.
    private enum Copy { case none, text, picture }
    private var copyThere = Copy.none
    /// Kept while the keyboard's process lives; the pinned ones stay.
    private static var clips: Clips?
    private var asking: Task<Void, Never>?
    /// The line where the user types to Zev, and whether it is open: then the keys write there and nothing reaches the field.
    private let line = AskLine()
    private var panel = false
    /// What is being said through the app is for Zev: the line was open when it began.
    private var forZev = false
    /// The keys' hands: in the app's field, or in the line.
    private var hand: Typist { panel ? line.typist : typist }
    private let typist = Typist(), shared = Shared(isExtension: true), own = UserDefaults.standard
    private lazy var board = KeyboardView(delegate: self)
    private var height: NSLayoutConstraint?, lastSpace = 0.0, lastShift = 0.0, shiftHeld = false

    override func viewDidLoad() {
        super.viewDidLoad()
        typist.editor = self
        typist.english = own.bool(forKey: "english"); typist.convert = own.bool(forKey: "convert"); typist.style = learnedStyle()
        board.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(board)
        NSLayoutConstraint.activate([board.leadingAnchor.constraint(equalTo: view.leadingAnchor), board.trailingAnchor.constraint(equalTo: view.trailingAnchor),
                                     board.topAnchor.constraint(equalTo: view.topAnchor), board.bottomAnchor.constraint(equalTo: view.bottomAnchor)])
        let h = view.heightAnchor.constraint(equalToConstant: KeyboardView.height(landscape: false, form: shared.form)); h.priority = .init(999); h.isActive = true; height = h
        mic.tap = { [weak self] in self?.speak() }
        mic.opening = { [weak self] in self?.throughApp() }
        view.backgroundColor = .clear; board.face = Face.load(Bundle.main.path(forResource: "temuge_wink", ofType: "webp")); board.grew = { [weak self] in self?.fit() }
        board.wave.loud = { [weak self] in guard let self else { return 0 }; if case .listening = here { return ear.levels.first ?? 0 }; return appLoud }
        ear.ended = { [weak self] why in self?.earEnded(why) }
        ear.heard = { [weak self] sound in self?.speech?.hear(sound) }
        let link = UIHostingController(rootView: MicLink(mic: mic))
        link.view.backgroundColor = .clear; addChild(link); board.mic = link.view; link.didMove(toParent: self)
        Task { @MainActor [weak self] in let words = await Self.loader.value; self?.typist.words = words; self?.line.typist.words = words; self?.refresh()
            // The ways for sliding, after the keys are there. Not for those who turned it off: a keyboard gets little memory.
            guard let words, words.slides == nil, self?.shared.slide == true else { return }
            let made = await Task.detached(priority: .utility) { words.makeSlides() }.value; words.slides = made; self?.refresh()
        }
    }
    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        if own.integer(forKey: "wipes") != shared.wipes { own.set(shared.wipes, forKey: "wipes"); own.removeObject(forKey: "style"); own.removeObject(forKey: "recent"); unread = false; typist.style = Style() }
        if own.integer(forKey: "leaves") != shared.leaves { // another person may have the phone now
            own.set(shared.leaves, forKey: "leaves"); own.removeObject(forKey: "style"); own.removeObject(forKey: "recent"); own.removeObject(forKey: "clips"); unread = false
            typist.style = Style(); Self.clips = nil; Self.waits = nil; shown = nil; lost = nil; said = nil; line.clear()
        }
        typist.learning = shared.learn; typist.style.start = shared.age
        typist.convert = shared.correct && own.bool(forKey: "convert")
        dress(); board.touched = hasFullAccess && shared.haptics ? { [weak self] in self?.tap.impactOccurred(intensity: 0.7); self?.tap.prepare() } : nil; if board.touched != nil { tap.prepare() }
        seen = nil; board.hunt = nil; find = nil; board.page = letters; adapt()
        asked = own.string(forKey: "asked"); finished = false; lookAtCopy(); prepareEar(); watch()
        clock?.invalidate(); clock = Timer.scheduledTimer(withTimeInterval: 0.12, repeats: true) { [weak self] _ in MainActor.assumeIsolated { self?.watch() } }
    }
    private var worn = -1
    private let tap = UIImpactFeedbackGenerator(style: .light)
    /// The look chosen in the app. A picture that cannot be read leaves the chosen theme.
    private func dress() {
        let n = shared.photo; board.form = shared.form; board.dim = CGFloat(shared.dim)
        if n != worn { worn = n; board.photoDark = shared.photoDark; board.photo = n > 0 ? shared.photoFile.flatMap { UIImage(contentsOfFile: $0.path) } : nil }
        let theme = Theme.number(shared.look), dark = board.photo == nil ? theme?.dark : shared.photoDark
        overrideUserInterfaceStyle = dark.map { $0 ? .dark : .light } ?? .unspecified
        board.paint = board.photo == nil ? (theme == nil ? .plain(shared.form.make) : .of(theme)) : .photo(dark: shared.photoDark, solid: shared.solid); mic.paint = board.paint
    }
    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated); if panel { asking?.cancel(); asking = nil; busy = false }; panel = false; board.line = nil; line.clear(); forZev = false; shown = nil; closeAnswer(); board.stop(); clock?.invalidate(); clock = nil; ear.unload(); if case .listening = here { here = .off; speech?.cancel(); speech = nil }; mayListen = false; lost = nil; wanted = nil; note = nil; mic.open = false; board.opens = false
        if typist.learning, !unread { safe.write(Data(typist.style.encode().utf8), "style", own) }
    }
    /// The learned style and the pinned texts are the keyboard's alone, and so is their key.
    private let safe = Safe(name: "zev-keyboard-own", group: nil)
    /// The style is there but its key is out of reach: it is left alone.
    private var unread = false
    private func learnedStyle() -> Style {
        if let old = own.string(forKey: "style") { safe.write(Data(old.utf8), "style", own); return Style.decode(old) } // before 0.24
        let kept = own.data(forKey: "style"), open = safe.open(kept); unread = kept != nil && open == nil
        return Style.decode(open.map { String(decoding: $0, as: UTF8.self) })
    }
    private func pinned() -> [String] {
        if let old = own.stringArray(forKey: "clips") { keep(old); return old } // before 0.24
        return safe.read("clips", own).flatMap { try? JSONDecoder().decode([String].self, from: $0) } ?? []
    }
    private func keep(_ pinned: [String]) { safe.write(try? JSONEncoder().encode(pinned), "clips", own) }
    override func viewWillLayoutSubviews() {
        super.viewWillLayoutSubviews()
        fit()
        if board.globe != needsInputModeSwitchKey { board.globe = needsInputModeSwitchKey; board.relayout() }
    }
    /// As high as the keys need, and the line to Zev over them.
    private func fit() {
        let wide = (view.window?.windowScene?.screen.bounds).map { $0.width > $0.height } ?? false
        let want = KeyboardView.height(landscape: wide, form: shared.form) + board.lift
        if let height, height.constant != want { height.constant = want }
    }
    override func textDidChange(_ textInput: UITextInput?) { super.textDidChange(textInput); typist.fieldChanged(); adapt() }
    override func selectionDidChange(_ textInput: UITextInput?) { super.selectionDidChange(textInput); refresh() }

    /// The field the keyboard was last fitted to, and whether its page of numbers was our choice.
    private var seen: (UUID, UIKeyboardType)?, numbered = false
    /// An address is in Latin letters, whatever language the user writes in, until they choose otherwise there.
    private var address = false
    private var letters: Keys.Page { typist.english || address ? .en : .mn }
    /// Once for each field: what the user turned to afterwards stays.
    private func turn(_ type: UIKeyboardType) {
        let now = (textDocumentProxy.documentIdentifier, type); if let seen, seen == now { return }; let first = seen == nil; seen = now
        address = [.URL, .emailAddress].contains(type)
        if [.numberPad, .decimalPad, .asciiCapableNumberPad, .numbersAndPunctuation].contains(type) { board.page = .numbers; numbered = true }
        else if first || numbered || board.page == .mn || board.page == .en { board.page = letters; numbered = false }
    }
    /// Return does what the app says. Sending is left to the app's own button, so its sign stays a plain Return.
    private var action: String {
        switch textDocumentProxy.returnKeyType ?? .default {
        case .search, .google, .yahoo: return "magnifyingglass"
        case .done: return "checkmark"
        case .go, .next, .continue, .join, .route: return "arrow.right"
        default: return "return"
        }
    }

    /// Addresses and numbers are typed letter by letter. iOS itself replaces every custom keyboard in password fields.
    private func adapt() {
        let type = textDocumentProxy.keyboardType ?? .default
        typist.assist = ![.URL, .emailAddress, .numberPad, .decimalPad, .phonePad, .asciiCapableNumberPad].contains(type) && textDocumentProxy.isSecureTextEntry != true
        typist.autoCapital = shared.capitals && (textDocumentProxy.autocapitalizationType ?? .sentences) != UITextAutocapitalizationType.none
        if panel, !typist.assist { closePanel() }
        if !panel { turn(type) }; board.field = type == .emailAddress ? .email : type == .URL ? .web : .text; board.action = action
        refresh()
    }
    /// Spoken here, but the user went to another field meanwhile. In memory only.
    private static var waits: Shared.Draft?
    private var draft: Shared.Draft? { if let d = Self.waits, d.stands() { return d }; Self.waits = nil; return shared.draft.flatMap { $0.id == own.string(forKey: "used") ? nil : $0 } }
    private func refresh() {
        if board.hunt != nil, board.voice != nil || panel { board.hunt = nil; board.found = []; find = nil } // speaking or asking Zev: the word is gone
        if !board.capsLock && !shiftHeld { board.shift = board.hunt == nil && hand.capital }
        board.english = letters == .en; board.convertible = shared.correct && typist.assist; board.convert = typist.convert; board.idle = rests || resting == nil; board.sliding = board.hunt == nil && typist.assist && shared.slide && board.voice == nil && !busy && typist.words?.slides != nil
        if said != nil && !standing { said = nil } // sent, or the cursor went elsewhere
        var words = shared.suggest && !panel ? typist.suggestions() : []
        // Nobody types now, and a text stands there: Temuge comes beside the words. While typing they have the whole strip.
        board.beside = rests && !words.isEmpty && mayListen && typist.assist && said == nil && lost == nil && !busy && shown == nil && draft == nil && selected.isEmpty && Clips.several(around)
        if board.beside, board.english, board.convertible { words = Array(words.prefix(2)) }
        board.mends = panel && line.text.isEmpty && !busy && board.voice == nil && selected.isEmpty && Clips.several(around) ? [.mend, .gentle, Clips.foreign(around) && typist.words?.mongolian(around) == nil ? .fieldMongolian : .fieldEnglish] : []
        board.line = panel ? line.text : nil
        board.offers = offers(words.isEmpty)
        board.draft = panel ? nil : shown ?? draft.map { typist.dictated($0.text) }
        board.suggestions = words; board.relayout()
    }

    private var rests = false, resting: Task<Void, Never>?
    private func typed() {
        rests = false; resting?.cancel()
        resting = Task { [weak self] in
            try? await Task.sleep(for: .seconds(1.2)); guard !Task.isCancelled, let self, view.window != nil else { return }
            rests = true; refresh()
        }
    }
    /// Only what fits the moment, three at most.
    private func offers(_ quiet: Bool) -> [Offer] {
        if lost != nil { return [.again, .forget] }
        if busy { return [] }
        if panel { return [] }
        if let said { return said.changed ? [.putBack, .done] : mayListen ? [.remove, .tidy, .english] : [.remove, .done] }
        // Pasting stays on the phone: it needs no account, and a code or an address is often what was copied.
        if empty, copyThere == .text, !(typist.assist && mayListen), textDocumentProxy.isSecureTextEntry != true { return typist.assist ? [.zev, .paste] : [.paste] }
        guard typist.assist else { return [] }
        let idle = quiet && typist.between && shown == nil && draft == nil
        guard mayListen else { return idle ? [.zev] : [] }
        if !selected.isEmpty { return [.ask, .tidySelection, .englishSelection] }
        if empty, copyThere == .text { return [.paste, .answerCopied] }
        if empty, copyThere == .picture { return [.pictureInMongolian, .answerPicture] }
        return idle ? [.zev, .clips] : []
    }
    private var selected: String { let s = textDocumentProxy.selectedText ?? ""; return s.allSatisfy(\.isWhitespace) ? "" : s }
    private var empty: Bool { (textDocumentProxy.documentContextBeforeInput ?? "").isEmpty && (textDocumentProxy.documentContextAfterInput ?? "").isEmpty }
    /// Whether something was copied since the keyboard last looked. What it is stays unread until the user taps the button;
    /// iOS then asks them as well.
    private func lookAtCopy() {
        guard hasFullAccess, shared.copied else { copyThere = .none; return }
        let now = UIPasteboard.general.changeCount, seen = own.object(forKey: "copySeen") as? Int
        copyThere = seen == nil || seen == now ? .none : UIPasteboard.general.hasImages ? .picture : UIPasteboard.general.hasStrings ? .text : .none; own.set(now, forKey: "copySeen")
    }
    /// What is on the clipboard now. iOS asks the user before it gives it out.
    private func copiedText() -> String? {
        guard let s = UIPasteboard.general.string, !s.allSatisfy(\.isWhitespace) else { return nil }
        if shared.copied { edit { $0.add(s) } }; return s
    }
    private func edit(_ change: (inout Clips) -> Void) {
        var c = Self.clips ?? Clips(pinned: pinned()); let before = c.pinned
        change(&c); Self.clips = c; if c.pinned != before { keep(c.pinned) }
    }
    /// Puts a copied text in, as it is.
    private func paste(_ text: String?) {
        copyThere = .none; closeAnswer()
        if let text { textDocumentProxy.insertText(text); typist.fieldChanged() } else { tell(BackendError("nothing_copied").message); watch() }
        refresh()
    }
    /// Answers what was copied, or turns it into Mongolian. It is only shown: the user puts it in.
    private func about(_ text: String?, _ picture: String?, mongolian: Bool, scam: Bool = false) {
        copyThere = .none; closeAnswer(); guard !busy else { return }
        guard text != nil || picture != nil else { tell(BackendError("nothing_copied").message); watch(); refresh(); return }
        guard (text ?? "").unicodeScalars.count <= 2000 else { tell(BackendError("copied_long").message); watch(); refresh(); return }
        busy = true; tell(scam ? "Шалгаж байна…" : text == nil ? "Зургийг уншиж байна…" : mongolian ? "Орчуулж байна…" : "Хариу бодож байна…", for: 40); refresh(); watch()
        let field = textDocumentProxy.documentIdentifier, manner = typist.style.manner(), about = shared.about, backend = backend
        asking = Task { [weak self] in
            let out: Result<Backend.Edited, Error>
            do {
                if scam { out = .success(.init(text: try await backend.scam(text, picture), look: false, new: true, answer: true)) }
                else if let text, mongolian { let made = try await backend.rewrite(text, "mongolian"); guard let new = made.final else { throw BackendError("reply_failed") }; out = .success(.init(text: new, look: false, new: true)) }
                else { out = .success(try await backend.edit(text ?? "", mongolian ? "Энэ зурган дээрх бичвэрийг монгол руу орчуул" : nil, picture: picture, manner: manner, about: about)) }
            } catch { out = .failure(error) }
            guard let self, !Task.isCancelled else { return }
            asking = nil; busy = false; note = nil; if let u = await backend.usage { shared.usage = u }
            switch out {
            case .success(let new):
                guard here(field) else { break }
                var more: (name: String, go: () -> Void)?
                if let text, !mongolian, !scam {
                    if Clips.risky(text) { more = (name: "Залилан шалгах", go: { [weak self] in self?.about(text, nil, mongolian: false, scam: true) }) }
                    else if Clips.foreign(text), typist.words?.mongolian(text) == nil { more = (name: "Монголоор", go: { [weak self] in self?.about(text, nil, mongolian: true) }) }
                    else { more = (name: "Өөрөөр хэлэх", go: { [weak self] in self?.closeAnswer(); self?.listenHere(.init(asked: true, text: text)) }) }
                }
                card(new.text, more, new.others, warning: scam)
            case .failure(let e): let e = e as? BackendError ?? BackendError("engine_error"); tell(e.code == "edit_failed" ? BackendError("reply_failed") : e)
            }
            watch(); refresh()
        }
    }
    private func openClips() {
        var all: [Clips.Clip] = []; edit { all = $0.list() }; let board = UIPasteboard.general, free = hasFullAccess && shared.copied
        let list = ClipList(clips: all, text: free && board.hasStrings && !board.hasImages, picture: free && board.hasImages, paint: self.board.paint, copied: { [weak self] act in
            guard let self else { return }
            switch act {
            case .put: paste(copiedText())
            case .mongolian: about(nil, Paper.picture(), mongolian: true)
            case .scam: if UIPasteboard.general.hasImages { about(nil, Paper.picture(), mongolian: false, scam: true) } else { about(copiedText(), nil, mongolian: false, scam: true) }
            default: if UIPasteboard.general.hasImages { about(nil, Paper.picture(), mongolian: false) } else { about(copiedText(), nil, mongolian: false) }
            }
        }, act: { [weak self] act, c in
            guard let self else { return }
            switch act {
            case .put: paste(c.text)
            case .answer: about(c.text, nil, mongolian: false)
            case .mongolian: about(c.text, nil, mongolian: true)
            case .scam: about(c.text, nil, mongolian: false, scam: true)
            case .pin: edit { $0.pin(c.text, !c.pinned) }; openClips()
            case .drop: edit { $0.drop(c.text) }; openClips()
            }
        }, close: { [weak self] in self?.closeAnswer() })
        over(UIHostingController(rootView: list), from: 0)
    }
    func take(_ offer: Offer) {
        switch offer {
        case .remove, .putBack: takeBack()
        case .done: said = nil; refresh()
        case .tidy, .english: if let s = said { change(s.text, .init(earlier: s)) { [backend] in try await backend.rewrite(s.text, offer == .tidy ? "natural" : "translate").final } }
        case .tidySelection, .englishSelection: let s = selected; change(s, .init(text: s)) { [backend] in try await backend.rewrite(s, offer == .tidySelection ? "natural" : "translate").final }
        case .ask: listenHere(.init(asked: true, text: selected))
        case .zev: openLine()
        case .clips: openClips()
        case .paste: paste(copiedText())
        case .answerCopied: about(copiedText(), nil, mongolian: false)
        case .pictureInMongolian: about(nil, Paper.picture(), mongolian: true)
        case .answerPicture: about(nil, Paper.picture(), mongolian: false)
        case .again: if let l = lost { lost = nil; here = .writing(field: l.field); answer(l.speech, l.field, l.about); watch(); refresh() }
        case .mend, .gentle, .fieldEnglish, .fieldMongolian: mend(offer)
        case .forget: lost?.speech.cancel(); lost = nil; refresh()
        }
    }
    /// All that is in the field, changed in its place. «Буцаах» brings the old text back, and nothing is sent in the app.
    private func mend(_ offer: Offer) {
        let was = around, bare = was.trimmingCharacters(in: .whitespacesAndNewlines); guard !busy, !bare.isEmpty else { return }
        closePanel()
        guard was.unicodeScalars.count <= 2000 else { tell(BackendError("selection_long").message); watch(); return }
        let end = String(was.reversed().prefix { $0.isWhitespace }.reversed()), latin = typist.words?.mongolian(bare), sent = latin ?? bare, field = textDocumentProxy.documentIdentifier
        busy = true; tell(offer == .mend ? "Алдааг засаж байна…" : offer == .gentle ? "Эелдэг болгож байна…" : "Орчуулж байна…", for: 30); refresh(); watch()
        Task { [weak self, backend] in
            let out: Result<Backend.Edited?, Error>
            do {
                if offer == .gentle { out = .success(try await backend.edit(sent, "Илүү эелдэг болго")) }
                else { out = .success(try await backend.rewrite(sent, offer == .mend ? "proofread" : offer == .fieldEnglish ? "translate" : "mongolian").final.map { .init(text: $0, look: false, new: false) }) }
            } catch { out = .failure(error) }
            guard let self else { return }
            busy = false; note = nil; if let u = await backend.usage { shared.usage = u }
            switch out {
            case .success(let made?) where view.window != nil && textDocumentProxy.documentIdentifier == field:
                let text = latin != nil && (offer == .mend || offer == .gentle) ? Translit.toLatin(made.text, typist.style) : made.text
                if made.text == sent || text == bare { tell(offer == .mend ? "Алдаа алга" : "Өөрчлөх зүйл алга") }
                else { await replaceAround(was, with: text + end); if made.look { tell("Тоо, утгаа шалгаарай") } }
            case .success: tell("Болсонгүй. Бичвэр хэвээрээ")
            case .failure(let e): tell(e as? BackendError ?? BackendError("engine_error"))
            }
            watch(); refresh()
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
            case .failure(let e): tell(e as? BackendError ?? BackendError("engine_error"))
            }
            watch(); refresh()
        }
    }
    /// The new text takes the place of what it was about; otherwise it goes in at the cursor. It can be taken back.
    private func place(_ text: String, _ about: About) {
        closePanel()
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
        if panel, busy { return } // one request at a time
        let about = panel ? forLine : About(text: selected, earlier: standing ? said : nil)
        switch mic.face {
        case .listening: finished = true; shared.voice.ask(.finish); mic.face = .writing // through the app
        case .writing: break
        case .ready:
            guard hasFullAccess else { need("Full Access-ийг асаа"); return }
            // The user let the app keep its microphone open, and it still is.
            if shared.voice.state != nil { forZev = panel; finished = false; asked = shared.voice.ask(.start); own.set(asked, forKey: "asked") }
            // The recogniser is in the app: a keyboard has too little memory for it.
            else if Voices.phone(shared.hear, ready: shared.hears, server: true, online: Net.shared.online, trouble: false) { need(Self.inApp) }
            else if hasFullAccess, mayListen, ear.ready { triedAgain = false; need(nil); listenHere(about) }
            else { triedAgain = false; begin(about) }
        }
    }
    /// The user chose to speak through the app: its button is a link, this only leaves the question for it.
    private func throughApp() { forZev = panel; finished = false; asked = shared.voice.ask(.start); own.set(asked, forKey: "asked") }
    /// Listens here. Says what is missing instead of opening anything.
    private func begin(_ about: About) {
        need(nil)
        guard hasFullAccess else { need("Full Access-ийг асаа"); return }
        Task { [weak self] in
            guard let self else { return }
            await backend.reload(); mayListen = await backend.email != nil && shared.maySend
            guard case .off = here, view.window != nil else { return } // tapped twice, or the keyboard has gone
            guard mayListen else { need(shared.hears && shared.hear == .auto ? Self.inApp : shared.maySend ? "Аппад нэг удаа нэвтэр" : "Аппад зөвшөөрлөө өг"); return }
            ear.load(in: view)
            if ear.ready { listenHere(about) } else { wanted = (about, Date() + 6); tell("Бэлдэж байна…", for: 6); watch() }
        }
    }
    /// What the user has to do in the app, with a button that opens it. In the App Store only the words. Nil: nothing.
    private func need(_ text: String?) {
        if let text { tell(text, for: 12) } else { note = nil }
        mic.open = text != nil && !Channel.store; offer(nil); watch()
    }
    func cancelVoice() {
        wanted = nil
        if let job = asking { job.cancel(); asking = nil; busy = false; note = nil; watch(); refresh(); return }
        if case .listening = here { stopHere(); watch(); refresh(); return }
        if case .writing = here { stopHere(); watch(); refresh(); return }
        if panel, !forZev { need(nil); refresh(); return }
        forZev = false; shared.voice.ask(.cancel); asked = nil; own.removeObject(forKey: "asked"); board.voice = nil; refresh()
    }
    /// What is left of the month is said here when it is getting low.
    private var waiting: String { shared.usage.flatMap { $0.low ? "Бичиж байна · " + $0.brief : nil } ?? "Бичиж байна…" }
    /// Follows what the app says. Draws only when something changed.
    private func watch() {
        if let v = hereVoice() { if mic.face != v.face { mic.face = v.face }; board.voice = v.voice; return }
        let s = shared.voice.state, mine = s?.take != nil && s?.take == asked
        if let w = wanted { if ear.ready { wanted = nil; note = nil; listenHere(w.about); return }; if Date() > w.until { wanted = nil; earEnded(.broken("page")); return } }
        if mic.open, Date() >= noted { need(nil) }
        if mic.more != nil, Date() >= noted { offer(nil) }
        var face = Mic.Face.ready, voice: KeyboardView.Voice?
        switch s?.phase {
        case nil: if mic.face == .writing || mic.face == .listening { asked = nil }
        case .listening?: face = mine ? .listening : .writing; if mine, let s { appLoud = s.levels.first ?? 0; voice = .init(sound: true, note: (s.near == true ? "Офлайн " : "") + Self.clock(s.seconds)) }
        case .writing?: face = .writing; if mine { voice = .init(note: waiting) }
        case .ready?: face = .ready
        case .failed?: face = .ready; if mine { forZev = false; finished = false; asked = nil; own.removeObject(forKey: "asked"); if let p = s?.problem { tell(p) } }
        case .done?:
            face = .ready
            if mine, s?.draft != nil, shared.draft?.id == s?.draft { Self.waits = nil } // the newer one counts
            if mine, let d = draft, d.id == s?.draft {
                asked = nil; own.removeObject(forKey: "asked")
                if finished || forZev { insertDraft(); shared.voice.ask(.taken) } else { refresh() } // the time ran out by itself: the user puts it in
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

    // MARK: an emoji by its word. The word goes nowhere, not into the field and not to the server.
    private var find: Find?
    func hunt() {
        if find == nil, let u = Bundle.main.url(forResource: "emojifind", withExtension: "tsv"), let t = try? String(contentsOf: u, encoding: .utf8) { find = Find(t) }
        guard find != nil else { return }
        board.page = letters; board.capsLock = false; hunting("")
    }
    func found(_ emoji: String) { hand.sign(emoji); used(emoji); refresh() }
    func hunted() { board.hunt = nil; board.found = []; find = nil; if board.page != .emoji { board.page = letters }; shiftHeld = false; refresh() }
    private func hunting(_ word: String) { board.hunt = word; board.found = word.allSatisfy(\.isWhitespace) ? Array(Keys.emoji[0].prefix(12)) : find?.find(word, 12) ?? []; refresh() }
    /// While an emoji is looked for, the letters write its word. False: the key does what it always does.
    private func hunts(_ key: Keys.Key, _ text: String) -> Bool {
        guard let word = board.hunt else { return false }
        switch key.kind {
        case .text: if word.count < 30 { hunting(word + text.lowercased()) }
        case .space: if !word.isEmpty, word.last != " " { hunting(word + " ") }
        case .delete: word.isEmpty ? hunted() : hunting(String(word.dropLast()))
        case .enter: if let first = board.found.first { found(first) }
        case .emoji: hunted(); return false
        default: return false
        }
        UIDevice.current.playInputClick(); return true
    }

    // MARK: keys
    func press(_ key: Keys.Key, _ text: String) {
        let now = ProcessInfo.processInfo.systemUptime; typed(); if hunts(key, text) { return }
        if [.text, .space, .enter, .delete].contains(key.kind) {
            if panel {
                if !busy { need(nil) } // a message goes when the user types on
                if busy || board.voice != nil { return }
            } else { said = nil; copyThere = .none; lost = nil } // typing on means the text is fine
        }
        switch key.kind {
        case .shift:
            if board.capsLock { board.capsLock = false; board.shift = false; shiftHeld = true }
            else if now - lastShift < 0.35 { board.capsLock = true; board.shift = false }
            else { board.shift.toggle(); shiftHeld = true }
            lastShift = now; board.setNeedsDisplay(); return
        case .page: board.page = key.text == "123" ? .numbers : key.text == "#+=" ? .more : letters; board.relayout(); return
        case .emoji:
            if board.page != .emoji { faces() }
            board.emoji(key.text); return
        case .language:
            typist.english = board.page != .en && !(board.page != .mn && letters == .en); address = false; line.typist.english = typist.english; own.set(typist.english, forKey: "english")
            board.page = letters; board.capsLock = false; shiftHeld = false; refresh(); return
        case .globe: advanceToNextInputMode(); return
        case .delete: if panel { line.delete() } else if hasSelection || !typist.delete() { textDocumentProxy.deleteBackward() }
        case .space:
            hand.space(quick: now - lastSpace < 0.6); lastSpace = now
            if board.page == .numbers || board.page == .more { board.page = letters }
        case .enter: if panel { sendLine() } else { typist.type("\n") }
        case .text: if board.page == .emoji { hand.sign(text); used(text) } else { hand.type(text) }
        }
        UIDevice.current.playInputClick()
        if key.kind != .space { lastSpace = 0 }
        shiftHeld = false; refresh()
    }
    /// Read when the emoji are opened, and what was used last comes first.
    private func faces() {
        if aged != shared.age, let u = Bundle.main.url(forResource: "emoji", withExtension: "tsv"), let t = try? String(contentsOf: u, encoding: .utf8) { aged = shared.age; Keys.emoji = Keys.pages(t, age: shared.age); start = Keys.emoji[0] }
        Keys.emoji[0] = Keys.recent(lately, start)
    }
    private var aged = -1, start: [String] = []
    private var lately: [String] { safe.read("recent", own).map { String(decoding: $0, as: UTF8.self).split(separator: " ").map(String.init) } ?? [] }
    /// Its place changes when the emoji are opened again, not under the finger.
    private func used(_ s: String) { if typist.assist, !panel { safe.write(Data(Keys.recent([s] + lately, []).joined(separator: " ").utf8), "recent", own) } }
    /// The ways of the letters are the largest thing in memory; typing does without them.
    override func didReceiveMemoryWarning() { super.didReceiveMemoryWarning(); typist.words?.slides = nil; board.sliding = false }
    func slid(_ way: Glide.Way) {
        typed(); if board.voice != nil || busy { return }
        if panel { need(nil) } else { said = nil; copyThere = .none; lost = nil }
        hand.slide(way, first: board.shift, all: board.capsLock); lastSpace = 0; lastShift = 0; shiftHeld = false; refresh()
    }
    func deleteWord() {
        if board.hunt != nil { hunting(""); return }
        if panel { if board.voice == nil { line.deleteWord(); refresh() }; return }
        _ = typist.delete()
        var b = before; if b.isEmpty { return }
        repeat { textDocumentProxy.deleteBackward(); b.removeLast() } while !(b.last?.isWhitespace ?? true)
        refresh()
    }
    func moveCursor(_ steps: Int) { if !panel, board.hunt == nil { textDocumentProxy.adjustTextPosition(byCharacterOffset: steps) } }
    func pick(_ text: String) { typist.pick(text); shiftHeld = false; refresh() }
    func toggleConvert() { typist.convert.toggle(); own.set(typist.convert, forKey: "convert"); refresh() }
    /// Inserts only. Nothing here ever presses send.
    func insertDraft() {
        if !forZev, let text = shown { shown = nil; enter(text); return }
        guard let d = draft else { return }
        own.set(d.id, forKey: "used"); if Self.waits == nil, hasFullAccess { shared.clearDraft() }; Self.waits = nil; let now = About(text: selected, earlier: standing ? said : nil), called = forZev; forZev = false
        if let told = Speech.told(d.text) ?? (called ? d.text : nil), mayListen || shared.hear == .phone { zev(told, now, spoken: true) } else { put(d.text) }
    }
    // MARK: the line to Zev

    /// What a request from the line is about: the selected text, or what was said last. What stands in the field is read only
    /// when Zev is asked to change it.
    private var forLine: About { About(asked: true, text: selected, earlier: standing ? said : nil) }
    /// Temuge's button. The keys write into the line from now on.
    func openLine() {
        need(nil)
        guard hasFullAccess else { need("Full Access-ийг асаа"); return }
        guard mayListen else {
            Task { [weak self] in
                guard let self else { return }
                await backend.reload(); mayListen = await backend.email != nil && shared.maySend
                guard view.window != nil else { return }
                if mayListen { openLine() } else { need(shared.maySend ? "Аппад нэг удаа нэвтэр" : "Аппад зөвшөөрлөө өг") }
            }
            return
        }
        guard !panel, !busy, case .off = here else { return }
        closeAnswer(); line.typist.style = typist.style; line.typist.english = typist.english; line.typist.convert = typist.convert; line.typist.autoCapital = shared.capitals
        if board.page != .mn && board.page != .en { board.page = letters }
        board.capsLock = false; shiftHeld = false; panel = true; refresh()
        UIAccessibility.post(notification: .layoutChanged, argument: nil)
        Task { [backend] in await backend.warm() }
    }
    /// «×»: the keys belong to the field again. What was typed waits in memory.
    func closeLine() { closePanel() }
    private func closePanel() {
        guard panel else { return }
        panel = false; closeAnswer(); shiftHeld = false; refresh()
        UIAccessibility.post(notification: .layoutChanged, argument: nil)
    }
    /// Enter, which says «Асуух» here. It asks Zev; nothing is ever sent in the app.
    private func sendLine() {
        guard let told = line.request else { return }
        zev(told, forLine)
    }

    // MARK: speaking right here

    private static let inApp = "Офлайн ярихад аппаа нээ"
    private func prepareEar() {
        _ = Net.shared // knows whether there is a connection before the first tap
        guard hasFullAccess else { mayListen = false; return }
        Task { [weak self] in
            // Before anybody taps, but not while the keyboard is still sliding in: making the page holds everything up for a moment.
            try? await Task.sleep(for: .milliseconds(450))
            guard let self, view.window != nil else { return }
            ear.load(in: view)
            await backend.reload(); mayListen = await backend.email != nil && shared.maySend
            refresh()
        }
    }
    private func tell(_ text: String, for seconds: Double = 4) { note = text; noted = Date() + seconds; offer(nil) }
    /// What went wrong. When something of the plan is used up, the way to more stands beside it for a moment.
    private func tell(_ e: BackendError) {
        tell(e.message, for: e.ranOut ? 12 : 4)
        if e.ranOut { offer(e.code == "plan_required" ? "Plus" : shared.usage.map(\.next) ?? "Plus") }
    }
    private func offer(_ plan: String?) { let plan = Channel.store ? nil : plan; if mic.more != plan { mic.more = plan }; board.opens = mic.open || plan != nil }
    private static func clock(_ s: Int) -> String { "\(s / 60):" + (s % 60 < 10 ? "0" : "") + "\(s % 60)" }
    private func listenHere(_ about: About) {
        guard mayListen, ear.ready else { begin(about); return }
        let names = shared.words.names, backend = backend
        speech?.cancel(); lost = nil; note = nil; self.about = about; closeAnswer()
        shown = nil; let tidy = shared.tone == 1 && !about.asked
        speech = Speech(line: { backend.line(words: names, tidy: tidy, show: $0) }, show: { _ in }) { let t = try await backend.transcribe(Wav.pack($0), words: names, tidy: tidy); return t.final ?? t.raw }
        here = .listening(since: Date(), field: textDocumentProxy.documentIdentifier); ear.start(); watch()
    }
    /// What the strip shows while speaking here. Nil: not speaking here.
    private func hereVoice() -> (face: Mic.Face, voice: KeyboardView.Voice)? {
        switch here {
        case .off: return nil
        case .writing: return (.writing, .init(note: about.asked ? Self.thinking : waiting))
        case .listening(let since, let field):
            let s = Int(Date().timeIntervalSince(since))
            if s >= Speech.most { send(from: field); return (.writing, .init(note: waiting)) }
            // Two seconds to read what is expected, then the wave.
            if about.asked, s < 2 { return (.listening, .init(note: "Юу хийхээ хэлээрэй")) }
            return (.listening, .init(sound: true, note: Self.clock(s)))
        }
    }
    private func stopHere() { ear.stop(); speech?.cancel(); speech = nil; here = .off }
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
                if let told = Speech.told(heard.text) ?? (about.asked ? heard.text : nil), !heard.cut {
                    // The user went to another field meanwhile: nothing is changed there.
                    guard here(field) else { throw BackendError("selection_changed") }
                    try await zev(told, about, around) { self.speech === speech && here(field) }
                    guard self.speech === speech else { return }
                } else {
                    if heard.cut { tell("Хязгаар дууслаа. Энд хүртэл бичлээ") }
                    // The user went to another field meanwhile: nothing goes in by itself there.
                    if here(field) { put(heard.text) } else { Self.waits = .init(heard.text) }
                }
                self.speech = nil
            } catch {
                guard self.speech === speech else { return }
                self.speech = nil; let e = (error as? BackendError) ?? BackendError("engine_error"); tell(e)
                if e.code == "unauthorized" { mayListen = false; need("Аппад дахин нэвтэр") }
                else if Speech.retryable(e.code), view.window != nil { lost = (speech, field, about) }
            }
            here = .off; if let u = await backend.usage { shared.usage = u }
            watch(); refresh()
        }
    }
    private func here(_ field: UUID) -> Bool { view.window != nil && textDocumentProxy.documentIdentifier == field }
    private static let thinking = "Бодож байна…"
    /// A request that was typed, tapped, or came through the app. Typed words leave the line only when it worked.
    private func zev(_ told: String, _ about: About, spoken: Bool = false) {
        guard !busy, case .off = here else { return }
        closeAnswer(); lost = nil
        busy = true; tell(Self.thinking, for: 90); refresh(); watch(); let field = textDocumentProxy.documentIdentifier
        asking = Task { [weak self] in
            guard let self else { return }
            var failed: BackendError?
            do {
                if spoken, shared.hear == .phone, Order.of(told) == nil { throw BackendError("voice_only") } // what was said stays on this phone
                try await zev(told, about, around) { !Task.isCancelled && here(field) }
                if !here(field) { failed = BackendError("selection_changed") }
            } catch { failed = error as? BackendError ?? BackendError("engine_error") }
            guard !Task.isCancelled else { return }
            asking = nil; busy = false; if note == Self.thinking { note = nil }
            if let u = await backend.usage { shared.usage = u }
            if let e = failed { tell(e); if e.code == "unauthorized" { mayListen = false; need("Аппад дахин нэвтэр") } } else if line.request == told { line.clear() }
            watch(); refresh()
        }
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
    /// What was said, shown first because the user asked for that («Шууд оруулах» off). Only in memory, and only for this field.
    private var shown: String?
    private func put(_ text: String) {
        let short = shared.snippets
        let text = shared.tone == 2 && text.hasSuffix(".") && !text.hasSuffix("..") ? String(text.dropLast()) : text
        let ready = short.fill(typist.dictated(shared.words.apply(short.mark(text))))
        if shared.direct { enter(ready) } else { shown = ready; refresh() }
    }
    private func enter(_ text: String) {
        said = Said(text: text, gap: before.last.map { $0.isWhitespace ? "" : " " } ?? "")
        textDocumentProxy.insertText(said!.whole); refresh()
    }
    /// Only while it stands right before the cursor. iOS may show the keyboard just the last part of a long text.
    private func stands(_ text: String) -> Bool {
        guard let before = textDocumentProxy.documentContextBeforeInput, !before.isEmpty else { return false }
        return before.hasSuffix(text) || before.count >= 20 && text.hasSuffix(before)
    }
    private var standing: Bool {
        guard let said else { return false }
        return said.whole.isEmpty ? left == said.left : stands(said.whole)
    }
    private var left: String { String((textDocumentProxy.documentContextBeforeInput ?? "").suffix(20)) }

    // MARK: what stands in the field

    /// The text around the cursor, as much of it as iOS shows a keyboard. It goes nowhere unless the user asks to change it.
    private var around: String {
        guard !hasSelection else { return "" }
        let all = (textDocumentProxy.documentContextBeforeInput ?? "") + (textDocumentProxy.documentContextAfterInput ?? "")
        return all.allSatisfy(\.isWhitespace) ? "" : all
    }
    /// Another text in place of it, if it still says the same. The rest of a long text, which iOS does not show, stays.
    private func replaceAround(_ was: String, with text: String) async {
        guard around == was else { tell("Болсонгүй. Бичвэр хэвээрээ"); return }
        let after = textDocumentProxy.documentContextAfterInput ?? ""
        if !after.isEmpty {
            // The cursor has to stand at the end, and the app moves it in its own time.
            textDocumentProxy.adjustTextPosition(byCharacterOffset: after.count)
            for _ in 0..<10 { try? await Task.sleep(for: .milliseconds(30)); if (textDocumentProxy.documentContextBeforeInput ?? "").hasSuffix(after) { break } }
        }
        guard stands(was) else { tell("Болсонгүй. Бичвэр хэвээрээ"); return }
        closePanel()
        for _ in was { textDocumentProxy.deleteBackward() }
        if !text.isEmpty { textDocumentProxy.insertText(text) }
        said = Said(text: text, instead: was, changed: true, left: left)
        typist.fieldChanged(); refresh()
    }

    // MARK: what Zev is asked to do

    /// Mongolian in Latin letters goes to the server as Cyrillic and comes back in its own letters: that spoils no words.
    private func ask(_ text: String, _ told: String) async throws -> Backend.Edited {
        let latin = typist.words?.mongolian(text), manner = typist.style.manner()
        let made = try await backend.edit(latin ?? text, told, manner: manner, about: shared.about, talk: Date().timeIntervalSince(talked) < 300 ? talk : [])
        let small = told.lowercased(), cyrillic = ["кирил", "cyril", "kiril"].contains { small.contains($0) }
        if latin == nil || made.new || cyrillic { return made }
        return Backend.Edited(text: Translit.toLatin(made.text, typist.style), look: made.look, new: false)
    }
    /// "Make it gentler" with nothing chosen: "it" is what stands in the field.
    private func zev(_ told: String, _ about: About, _ all: String, _ still: () -> Bool) async throws {
        if let order = Order.of(told) { await obey(order, about, all); return }
        // "Хуулсныг орчуул": only then what was copied is read.
        if about.text.isEmpty, hasFullAccess, Order.copied(told) {
            let picture = UIPasteboard.general.hasImages ? Paper.picture() : nil, copy = picture == nil ? copiedText() : nil
            guard picture != nil || copy != nil else { throw BackendError("nothing_copied") }
            let made = try await copy == nil ? backend.edit("", told, picture: picture, manner: typist.style.manner(), about: shared.about) : ask(copy ?? "", told)
            guard still() else { return }
            if made.answer { answered(told, made.text) } else { place(made.text, About()) }
            return
        }
        let text = about.text.isEmpty ? about.earlier?.text ?? "" : about.text
        var made: Backend.Edited, whole = false
        do { made = try await ask(text, told) } catch let e as BackendError where e.code == "no_selection" && text.isEmpty && !all.isEmpty { made = try await ask(all, told); whole = !made.new }
        guard still() else { return }
        if made.answer { answered(told, made.text); return }
        if made.look { tell("Тоо, утгаа шалгаарай") }
        if whole { await replaceAround(all, with: made.text) } else { place(made.text, about) }
    }
    /// Zev's answer, over the keys until the user closes it or puts it in. The last few stay in memory for five minutes, so
    /// that "and how high is it?" works.
    private func answered(_ asked: String, _ text: String) {
        if Date().timeIntervalSince(talked) > 300 { talk = [] }
        talk = Array((talk + [Backend.Turn(asked, text)]).suffix(4)); talked = Date()
        card(text, nil)
    }
    private func card(_ text: String, _ more: (name: String, go: () -> Void)?, _ others: [String] = [], warning: Bool = false) {
        over(UIHostingController(rootView: AnswerCard(text: text, others: others, paint: board.paint, warning: warning, more: more, put: { [weak self] in self?.closeAnswer(); self?.place($0, About()) }, close: { [weak self] in self?.closeAnswer(); self?.refresh() }, report: { [weak self] in self?.report(([text] + others).joined(separator: "\n")) })), from: 46)
    }
    /// The user has just said yes to sending this one answer. Nothing else goes along.
    private func report(_ text: String) {
        closeAnswer(); refresh()
        Task { [weak self, backend] in
            let done = (try? await backend.report(text)) != nil
            self?.tell(done ? "Илгээлээ. Баярлалаа" : "Болсонгүй. Цагт нэг хариулт мэдэгдэж болно")
        }
    }
    /// A page of its own over the keys, one at a time.
    private func over(_ host: UIViewController, from top: CGFloat) {
        closeAnswer()
        host.view.backgroundColor = board.paint.back.last ?? UIColor { $0.userInterfaceStyle == .dark ? UIColor(white: 0.13, alpha: 1) : UIColor(red: 0.82, green: 0.83, blue: 0.86, alpha: 1) }
        host.view.translatesAutoresizingMaskIntoConstraints = false
        addChild(host); view.addSubview(host.view); host.didMove(toParent: self); reply = host
        NSLayoutConstraint.activate([host.view.leadingAnchor.constraint(equalTo: view.leadingAnchor), host.view.trailingAnchor.constraint(equalTo: view.trailingAnchor),
                                     host.view.topAnchor.constraint(equalTo: view.topAnchor, constant: top), host.view.bottomAnchor.constraint(equalTo: view.bottomAnchor)])
        UIAccessibility.post(notification: .screenChanged, argument: host.view)
        guard !UIAccessibility.isReduceMotionEnabled else { return }
        // The page comes up over the keys. It can be touched from the first moment.
        host.view.alpha = 0; host.view.transform = CGAffineTransform(translationX: 0, y: 26)
        UIView.animate(withDuration: 0.42, delay: 0, usingSpringWithDamping: 0.86, initialSpringVelocity: 0.4, options: [.allowUserInteraction, .beginFromCurrentState]) { host.view.alpha = 1; host.view.transform = .identity }
    }
    private func closeAnswer() {
        guard let host = reply else { return }
        host.willMove(toParent: nil); host.removeFromParent(); reply = nil
        guard !UIAccessibility.isReduceMotionEnabled, view.window != nil else { host.view.removeFromSuperview(); return }
        // The keys are back at once: what fades out over them takes no finger.
        host.view.isUserInteractionEnabled = false; host.view.accessibilityElementsHidden = true
        UIView.animate(withDuration: 0.16, delay: 0, options: [.curveEaseOut, .allowUserInteraction]) { host.view.alpha = 0; host.view.transform = CGAffineTransform(translationX: 0, y: 14) } completion: { _ in host.view.removeFromSuperview() }
    }
    /// What needs no server: "Зэв ээ, буцаа". About the selected text, what was said last, or everything in the field.
    private func obey(_ order: Order, _ about: About, _ all: String) async {
        let chosen = !about.text.isEmpty && about.text == selected, before = about.earlier
        said = before; let stands = standing; if !stands { said = nil }
        switch order {
        case .undo: if stands { closePanel(); takeBack(); tell("Буцаалаа") } else { tell("Буцаах зүйл алга") }
        case .clear:
            if chosen {
                closePanel(); textDocumentProxy.deleteBackward(); said = Said(text: "", instead: about.text, changed: true, left: left)
            } else if all.isEmpty { tell("Устгах бичвэр алга") } else { await replaceAround(all, with: "") }
        case .latin, .cyrillic:
            let old = chosen ? about.text : stands ? before?.text ?? "" : all
            let new = order == .latin ? Translit.toLatin(old, typist.style) : typist.words?.mongolian(old)
            guard let new, !old.isEmpty, new != old else { tell("Солих үг олдсонгүй"); break }
            if chosen || stands { place(new, about) } else { await replaceAround(all, with: new) }
        case .remember(let say, let write):
            var short = shared.snippets
            if short.add(say, write) { shared.snippets = short; tell(shared.snippets == short ? "Санлаа: \(say)" : "Санаж чадсангүй") } else { tell("Санаж чадсангүй") }
        }
    }
    /// Takes away exactly what was put in, and gives back what stood there before. Anything else in the field stays.
    private func takeBack() {
        if standing, let said {
            for _ in said.whole { textDocumentProxy.deleteBackward() }
            if !said.instead.isEmpty { textDocumentProxy.insertText(said.gap + said.instead) }
        }
        said = nil; refresh()
    }
}
#endif
