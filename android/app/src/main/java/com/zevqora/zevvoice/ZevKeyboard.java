package com.zevqora.zevvoice;

import android.Manifest;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class ZevKeyboard extends InputMethodService implements KeyboardView.Listener {
    private final DraftFlow flow = new DraftFlow();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final MockProvider provider = new MockProvider(new MockProvider.Scheduler() {
        public void after(long ms, Runnable task) { handler.postDelayed(task, ms); }
        public void clear() { handler.removeCallbacksAndMessages(null); }
    });
    private SystemDictation systemVoice;
    private final Recorder recorder = new Recorder(handler);
    private Sfx sfx;
    private Runnable opening; // waits for the start cue to end before the microphone opens
    private final ExecutorService network = Executors.newSingleThreadExecutor(), disk = Executors.newSingleThreadExecutor();
    private static volatile Lexicon lexicon; // about 100k short strings: loaded once per process
    private volatile AsrClient request; // tidying, translating or an edit on its way
    private Speech speech; // the dictation on its way. RAM only, kept for "Дахин илгээх"; dropped on cancel, insert and field change
    /** A text the user gave to Zev by a tap: the selected one or the one they copied. */
    private static final class Ask { final String text; Ask(String text) { this.text = text; } } // null: Zev was asked by its button, about whatever is there
    /** The words in the app's own field while they are being said. Null: they are shown on the keyboard. */
    private Ask ask; private String chosen = ""; private DraftFlow.Said earlier; // what "Зэв ээ, ..." may be about
    private boolean selecting, listing; private long clipSeen;
    /** Kept by the process, so that a new field does not lose them. */
    private static final Clips clips = new Clips(); private static ZevKeyboard here;
    private static final class Fresh { final String text; final boolean picture, chosen; Fresh(String text, boolean picture, boolean chosen) { this.text = text; this.picture = picture; this.chosen = chosen; } }
    private Fresh copied; // what was copied or chosen a moment ago
    private String pasted; // the same for a field where only plain keys work: put in as it is, nothing else
    /** What the phone has saved for this field. `room`: something stood over the keys in this field, so its place stays and nothing jumps. */
    private Fill fill; private boolean room;
    private Keys.Page turned; // the letters the user chose in a password or address field
    private String reading; // what Zev is doing with it now
    private Clips.Clip opened; // the one in the list whose buttons are open
    private final android.content.ClipboardManager.OnPrimaryClipChangedListener copying = () -> { remember(); if (isInputViewShown() && flow.state == DraftFlow.State.IDLE) draw(); };
    private Words words = new Words(); private Snippets snippets = new Snippets();
    /** What the app in front is for, when the user wants the text to fit it. */
    private Apps.Kind place = Apps.Kind.OTHER;
    private DraftFlow.Said said; // the dictation just put into the field, while it can still be taken back
    private boolean demoRun, stopping, debuggable, rewriting;
    private Here nearby; private Voices voices; private long trouble; // until when the server is taken to be out of reach
    private final Runnable leave = () -> { if (nearby != null) nearby.close(); };
    private MockProvider.Case scenario = MockProvider.Case.OK;
    private EditorInfo editor;
    private int generation;
    private long ignoreStartUntil, lastSpace, lastShift;
    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent event) { reset(null); }
    };
    private LinearLayout root, panel;
    private KeyboardView board;
    private TextView label;
    /** Zev's line, opened by Temuge's face: while `asking` the keys write into it and not into the field. In memory until the keyboard is hidden. */
    private AskLine line; private boolean asking, slide = true; private long warmed = -60_000;
    private LevelView levels; private Orb orb;
    private boolean voiceAllowed;
    private ZevUi ui; private String look = "";
    private Store store;
    private Account account;
    private final Typist typist = new Typist();
    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    // ---- life cycle ----

    @Override public void onCreate() {
        super.onCreate(); version(this);
        debuggable = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        store = new Store(this); typist.style = Style.decode(store.secret("style")); typist.words = lexicon;
        typist.english = store.flag("english", false); typist.convert = store.flag("convert", false);
        if (lexicon == null) disk.execute(() -> {
            try {
                Lexicon loaded = Lexicon.load(getAssets().open("lexicon.tsv"), getAssets().open("chat.tsv"), getAssets().open("english.tsv"), getAssets().open("sounds.tsv"));
                new Handler(Looper.getMainLooper()).post(() -> { lexicon = typist.words = loaded; refresh(); });
                loaded.slides();
            } catch (java.io.IOException e) { /* typing works without suggestions */ }
        });
        sfx = new Sfx(this); here = this; clips.decode(store.secret("clips")); getSystemService(android.content.ClipboardManager.class).addPrimaryClipChangedListener(copying);
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenOff,filter,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(screenOff,filter);
    }
    @Override public View onCreateInputView() {
        look = Skin.signature(store); ui = new ZevUi(this).wear(Skin.of(this));
        root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(ui.bg);
        if (ui.skin.background() != null) root.setBackground(ui.skin.background());
        panel = new LinearLayout(this); panel.setOrientation(LinearLayout.VERTICAL); panel.setPadding(dp(4),dp(4),dp(4),0); panel.setClipToPadding(false);
        board = new KeyboardView(this, ui, this); board.layout = store.flag("loose", false) ? 0 : store.number("layout", 0); board.tall = store.number("tall", 1);
        fill = new Fill(this, ui, this::show); root.addView(panel); root.addView(fill, new LinearLayout.LayoutParams(-1, dp(Fill.HEIGHT))); root.addView(board, new LinearLayout.LayoutParams(-1,-2));
        if (Build.VERSION.SDK_INT >= 30) root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(0,0,0,insets.getInsets(WindowInsets.Type.navigationBars()).bottom); return insets;
        });
        String kept = line == null ? "" : line.text(); line = new AskLine(ui); line.put(kept); line.moved = () -> { typist.forget(); refresh(); }; if (asking) aim();
        loose = null; if (store.flag("loose", false)) { loose = new Loose(ui, store, root, () -> { store.set("loose", false); setInputView(onCreateInputView()); }); if (Build.VERSION.SDK_INT >= 30) { root.setOnApplyWindowInsetsListener(null); loose.setOnApplyWindowInsetsListener((v, insets) -> { v.setPadding(0,0,0,insets.getInsets(WindowInsets.Type.navigationBars()).bottom); return insets; }); } }
        draw(); return loose == null ? root : loose;
    }
    private Loose loose;
    /** Off its place the keyboard covers nothing: the app keeps its height, and what is beside the keys is still the app's. */
    @Override public void onComputeInsets(Insets out) {
        super.onComputeInsets(out); if (loose == null || !loose.isShown()) return;
        int[] at = new int[2]; loose.getLocationInWindow(at); android.graphics.Rect r = loose.where(); r.offset(at[0], at[1]);
        out.contentTopInsets = out.visibleTopInsets = getWindow().getWindow().getDecorView().getHeight(); out.touchableInsets = Insets.TOUCHABLE_INSETS_REGION; out.touchableRegion.set(r);
    }
    @android.annotation.TargetApi(30) @Override public android.view.inputmethod.InlineSuggestionsRequest onCreateInlineSuggestionsRequest(Bundle extras) {
        return Fill.request(this, ui != null ? ui : new ZevUi(this).wear(Skin.of(this)));
    }
    @android.annotation.TargetApi(30) @Override public boolean onInlineSuggestionsResponse(android.view.inputmethod.InlineSuggestionsResponse found) {
        if (fill == null) return false; InputConnection ic = getCurrentInputConnection(); CharSequence written = !typist.assist || ic == null ? null : ic.getTextBeforeCursor(1,0);
        if (written != null && written.length() > 0) { fill.clear(); show(); return true; } // the words are of more use there
        fill.offer(found, this::show); return true;
    }
    /** Our own version, said to our own server with every request. */
    static void version(Context c) { try { AsrClient.app(c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName); } catch (PackageManager.NameNotFoundException e) { /* not said */ } }
    private static int faces = -1; // the age the emoji pages are for
    /** The full-screen landscape editor would hide the chat. */
    @Override public boolean onEvaluateFullscreenMode() { return false; }
    @Override public void onStartInput(EditorInfo info, boolean restarting) { super.onStartInput(info,restarting); reset(info); }
    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info,restarting); busy();
        typist.learning = store.flag("learn", false); typist.style.start = age();
        typist.correct = store.flag("correct", true); typist.capitals = store.flag("capitals", true); typist.suggest = store.flag("suggest", true); slide = store.flag("slide", true);
        if (ui != null && (!Skin.signature(store).equals(look) || ui.skin.theme == null && ui.skin.photo == null && ui.dark != ZevUi.night(this))) setInputView(onCreateInputView()); // the look was changed
        if (store.flag("wipe", false)) { store.remove("wipe"); store.remove("style"); store.remove("recent"); lately = null; fresh = false; typist.style = new Style(); saved = 0; }
        account = account(); lists(); place = place(info); board.appear();
        board.haptics = store.flag("haptics", true); sfx.on = store.flag("sounds", true);
        reset(info); handler.removeCallbacks(leave); if (near() && phoneNow()) nearby.warm(store.text("hearLang"));
    }
    /** This phone can hear a language by itself. */
    private boolean near() {
        if (!Offline.fits() || SystemDictation.enabled(this)) return false;
        if (voices == null) { voices = Offline.of(this); nearby = new Here(this); } return !voices.langs().isEmpty();
    }
    private boolean phoneNow() { int mode = store.number("hear", Voices.AUTO); return Voices.phone(mode, near(), refusal() == null, mode != Voices.AUTO || Offline.online(this), SystemClock.elapsedRealtime() < trouble); }
    @Override public void onFinishInputView(boolean finishingInput) { handler.postDelayed(leave, 60_000); hunt = null; handler.removeCallbacks(rest); rests = false; if (asking) { asking = false; aim(); } save(); if (fresh) { fresh = false; String now = String.join(" ", lately); disk.execute(() -> store.secret("recent", now)); } bring(); reset(null); super.onFinishInputView(finishingInput); }
    private long brought;
    /** Mongolian for hearing with two ears, when the app was set up away from Wi-Fi. Looked at once an hour, never while somebody types. */
    private void bring() {
        long t = android.os.SystemClock.elapsedRealtime(); if (brought > 0 && t - brought < 3_600_000) return; brought = t;
        disk.execute(() -> { if (store.flag("welcomed", false)) SetupActivity.Getting.settle(getApplicationContext(), store); });
    }
    @Override public void onFinishInput() { reset(null); super.onFinishInput(); }
    @Override public void onWindowHidden() { reset(null); super.onWindowHidden(); }
    @Override public void onUnbindInput() { reset(null); super.onUnbindInput(); }
    @Override public void onDestroy() {
        unregisterReceiver(screenOff); getSystemService(android.content.ClipboardManager.class).removePrimaryClipChangedListener(copying); if (here == this) here = null;
        root = null; reset(null); handler.removeCallbacks(leave); leave.run(); network.shutdownNow(); disk.shutdown(); sfx.release(); super.onDestroy();
    }
    @Override public void onUpdateSelection(int a, int b, int start, int end, int c, int d) {
        super.onUpdateSelection(a,b,start,end,c,d);
        if (start == 0 && end == 0 && !asking) typist.fieldChanged();
        if (said != null && !rewriting && !standing(getCurrentInputConnection())) { said = null; draw(); } // sent, or the cursor went elsewhere
        boolean now = start != end; if (now != selecting || copied != null || pasted != null) { selecting = now; if (flow.state == DraftFlow.State.IDLE) draw(); }
        typist.stale(); typist.selected(now); show();
    }
    /** The user's lists. Taking them out of the phone's key store is slow, so only when they were changed. */
    private String wordsWere, shortWere; private int saved;
    private void lists() {
        String w = store.text("words"), s = store.text("snippets");
        if (!w.equals(wordsWere)) { words = Words.decode(store.secret("words")); wordsWere = w; }
        if (!s.equals(shortWere)) { snippets = Snippets.decode(store.secret("snippets")); shortWere = s; }
    }
    private void save() {
        if (!typist.learning || !typist.assist || typist.style.version == saved) return;
        String habits = typist.style.encode(); saved = typist.style.version;
        disk.execute(() -> { if (store.flag("learn", false)) store.secret("style", habits); });
    }
    private Account account() {
        Account a = new Account(TeamAuth.client(this, store, meta("ZEV_FIREBASE_KEY")), vault(store));
        return (TeamAuth.enabled(this) || a.configured()) ? a : null;
    }
    static Account.Vault vault(Store store) {
        return new Account.Vault() {
            public String load() { return store.secret("session"); }
            public boolean save(String session) { return store.secret("session", session); }
            public void clear() { store.remove("session"); }
        };
    }
    private boolean unlocked() {
        return getSystemService(PowerManager.class).isInteractive()
                && !getSystemService(KeyguardManager.class).isKeyguardLocked();
    }
    private boolean same(EditorInfo info) { return info != null && editor != null && info.fieldId == editor.fieldId && info.inputType == editor.inputType && String.valueOf(info.packageName).equals(String.valueOf(editor.packageName)); }
    /** Any field change, hide, lock or screen-off drops recording, request and preview. */
    private void reset(EditorInfo info) {
        stopWork(); if (said != null && (info == null || !standing(getCurrentInputConnection()))) said = null;
        if (board != null) board.stop();
        boolean sameField = same(info);
        editor = info; if (!sameField) hunt = null; if (!sameField) { selecting = false; listing = false; room = false; turned = null; if (fill != null) fill.clear(); }
        InputConnection ic = info == null ? null : getCurrentInputConnection(); if (info == null && line != null) line.put(""); // hidden: what was written to Zev is gone
        boolean safe = ic != null && safe(info);
        voiceAllowed = safe && unlocked();
        flow.bind(voiceAllowed ? ic : null); if (!voiceAllowed || !sameField) asking = false;
        if (ic == null) { typist.bind(null); typist.assist = false; }
        else {
            aim();
            if (board != null && !sameField) {
                int kind = info.inputType & InputType.TYPE_MASK_CLASS;
                boolean digits = kind == InputType.TYPE_CLASS_NUMBER || kind == InputType.TYPE_CLASS_PHONE || kind == InputType.TYPE_CLASS_DATETIME;
                board.page = digits ? Keys.Page.NUMBERS : letters(); board.field = !literal(info) ? Keys.Field.TEXT : (info.inputType & InputType.TYPE_MASK_VARIATION) == InputType.TYPE_TEXT_VARIATION_URI ? Keys.Field.WEB : Keys.Field.EMAIL;
                board.capsLock = false;
            }
        }
        draw();
    }
    /** Where the keys write: into Zev's line while it is open, otherwise into the field. Nothing is learned from the line. */
    private void aim() {
        InputConnection ic = typing(); lastSpace = lastShift = 0; typist.learning = !asking && store.flag("learn", false); typist.assist = asking || safe(editor) && !literal(editor); typist.bind(ic == null ? null : field(ic));
        typist.autoCapital = asking || editor != null && (editor.inputType & (InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE)) != 0;
    }
    private InputConnection typing() { return asking ? line.in : getCurrentInputConnection(); }
    /** Passwords and addresses are in Latin letters, whatever the user writes in, until they choose otherwise there. */
    private Keys.Page letters() { return !asking && turned != null ? turned : typist.english || !asking && plain(editor) ? Keys.Page.EN : Keys.Page.MN; }
    private static boolean plain(EditorInfo info) { return secret(info) || literal(info); }
    private static boolean secret(EditorInfo info) {
        if (info == null) return false; int type = info.inputType & InputType.TYPE_MASK_CLASS, value = info.inputType & InputType.TYPE_MASK_VARIATION;
        return type == InputType.TYPE_CLASS_NUMBER ? value == InputType.TYPE_NUMBER_VARIATION_PASSWORD
                : type == InputType.TYPE_CLASS_TEXT && (value == InputType.TYPE_TEXT_VARIATION_PASSWORD || value == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || value == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD);
    }
    private void stopWork() {
        if (systemVoice != null) { systemVoice.cancel(); systemVoice = null; }
        provider.cancel();
        if (opening != null) { handler.removeCallbacks(opening); opening = null; }
        recorder.stopAndDiscard();
        AsrClient pending = request; request = null; dropSpeech();
        if (pending != null) {
            pending.markCanceled();
            new Thread(pending::disconnectActive, "zev-cancel").start();
        }
        ask = null; answer = null; others = new ArrayList<>(); flagging = false; reading = null; chosen = ""; earlier = null; demoRun = false; stopping = false; rewriting = false;
    }
    private boolean valid() {
        return voiceAllowed && isInputViewShown() && editor == getCurrentInputEditorInfo()
                && safe(editor) && unlocked() && flow.matches(getCurrentInputConnection());
    }
    /** Voice, suggestions and learning are off in password, incognito and non-text fields; only plain keys work there. */
    private static boolean safe(EditorInfo info) {
        if (info == null) return false;
        int type = info.inputType;
        if ((type & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return false;
        return !secret(info) && (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0;
    }
    /** Addresses are typed letter by letter. */
    private static boolean literal(EditorInfo info) {
        int value = info == null || (info.inputType & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT ? 0 : info.inputType & InputType.TYPE_MASK_VARIATION;
        return value == InputType.TYPE_TEXT_VARIATION_URI || value == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS || value == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS;
    }
    private static Typist.Editor field(InputConnection ic) {
        return new Typist.Editor() {
            public String before(int n) { CharSequence s = ic.getTextBeforeCursor(n,0); return s == null ? "" : s.toString(); }
            public void replace(int delete, String text) {
                if (delete == 0) { ic.commitText(text,1); return; }
                ic.beginBatchEdit(); ic.deleteSurroundingText(delete,0); ic.commitText(text,1); ic.endBatchEdit();
            }
            public boolean hasSelection() { CharSequence s = ic.getSelectedText(0); return s != null && s.length() > 0; }
        };
    }
    private String meta(String name) {
        try {
            ApplicationInfo ai = getPackageManager().getApplicationInfo(getPackageName(), PackageManager.GET_META_DATA);
            return ai.metaData == null ? null : ai.metaData.getString(name);
        } catch (PackageManager.NameNotFoundException e) { return null; }
    }
    private String baseUrl() { return meta("ZEV_API_BASE_URL"); }

    // ---- keys ----

    /** Suggestions and shift follow the text around the cursor. */
    private void refresh() { typist.stale(); show(); }
    private boolean rests; private final Runnable rest = () -> { rests = true; show(); };
    private void busy() { rests = false; handler.removeCallbacks(rest); handler.postDelayed(rest, 1200); }
    /** After a key: the typist knows what it has just written. */
    private void show() {
        if (board != null && asking && offered && !line.blank()) { draw(); return; } // the user writes: the ready-made buttons make room
        if (board == null) return;
        boolean idle = flow.state == DraftFlow.State.IDLE;
        if (hunt != null && (!idle || asking)) hunt = null; board.hunt = hunt; // speaking or asking Zev: the word is gone
        if (!board.capsLock && lastShift == 0) board.shift = hunt == null && idle && typist.capital();
        board.english = letters() == Keys.Page.EN; board.convert = typist.convert; board.convertible = typist.correct && typist.assist; board.idle = rests; board.micOn = voiceAllowed && typist.assist; board.asks = asking; board.action = hunt == null ? action(editor) : EditorInfo.IME_ACTION_DONE;
        board.sliding = hunt == null && typist.assist && slide && (idle || asking) && typist.words != null && typist.words.slidable();
        boolean words = !asking && typist.assist && idle && said == null, saved = idle && !asking && said == null && !listing && fill.full(), bring = pasted != null && !saved, before = board.filled, strip = board.stripVisible; room |= saved || bring;
        board.filled = saved || !bring && room && idle && !asking && !typist.assist; board.stripVisible = !board.filled && (words || bring);
        fill.setVisibility(saved ? View.VISIBLE : board.filled ? View.INVISIBLE : View.GONE); fill.closing(words);
        if (before != board.filled || strip != board.stripVisible) { board.requestLayout(); board.relayout(); }
        board.password = editor != null && !safe(editor);
        List<Typist.Suggestion> next = idle && !asking ? typist.suggestions() : java.util.Collections.<Typist.Suggestion>emptyList();
        boolean free = idle && !asking && voiceAllowed && panel != null && panel.getVisibility() == View.GONE && server(), quiet = free && typist.between();
        // Nobody types now, and a text stands there: Temuge comes beside the words. While typing they have the whole strip.
        boolean beside = free && rests && copied == null && !next.isEmpty() && several(field());
        if (beside && board.english && board.convertible && next.size() > 2) next = next.subList(0, 2);
        board.askOn = typist.assist && (beside || quiet && next.isEmpty() && copied == null); board.show(next, bring ? java.util.Collections.singletonList(new KeyboardView.Tool(Clips.brief(pasted, 26), "Буулгах: " + Clips.brief(pasted, 80), true, () -> { if (pasted != null && isInputViewShown() && unlocked()) paste(pasted); })) : quiet && typist.assist ? tools() : java.util.Collections.<KeyboardView.Tool>emptyList());
    }
    /** The word an emoji is looked for by: it goes nowhere, not into the field and not to the server. */
    private String hunt; private static Find find;
    @Override public void hunt() { hunt = ""; board.page = letters(); board.capsLock = false; hunting(); board.relayout(); }
    @Override public void found(String emoji) { typist.sign(emoji); used(emoji); show(); }
    @Override public void hunted() { hunt = null; board.page = letters(); board.found = java.util.Collections.emptyList(); refresh(); board.relayout(); }
    private void hunting() {
        if (find == null) try { java.util.Set<String> drawn = new java.util.HashSet<>(); for (String[] g : Keys.EMOJI) drawn.addAll(java.util.Arrays.asList(g)); find = Find.load(new java.io.InputStreamReader(getAssets().open("emojifind.tsv"), java.nio.charset.StandardCharsets.UTF_8), drawn::contains); } catch (java.io.IOException e) { hunt = null; return; }
        board.found = hunt.trim().isEmpty() ? java.util.Arrays.asList(Keys.EMOJI[0]) : find.find(hunt, 12); show();
    }
    /** While an emoji is looked for, the letters write its word. False: the key does what it always does. */
    private boolean hunts(Keys.Key key, String text) {
        if (hunt == null) return false;
        switch (key.kind) {
            case TEXT: if (hunt.length() < 30) hunt += text.toLowerCase(java.util.Locale.ROOT); break;
            case SPACE: if (!hunt.isEmpty() && !hunt.endsWith(" ")) hunt += " "; break;
            case DELETE: if (hunt.isEmpty()) { hunted(); return true; } hunt = hunt.substring(0, hunt.length() - 1); break;
            case RETURN: if (!board.found.isEmpty()) found(board.found.get(0)); return true;
            case EMOJI: hunt = null; return false;
            default: return false;
        }
        hunting(); return true;
    }
    @Override public void key(Keys.Key key, String text) {
        long now = SystemClock.uptimeMillis(); busy(); if (hunts(key, text)) return;
        if (key.kind == Keys.Kind.TEXT || key.kind == Keys.Kind.SPACE || key.kind == Keys.Kind.RETURN || key.kind == Keys.Kind.DELETE) if (asking) again(); else keep(); // typing on means the text is fine
        switch (key.kind) {
            case SHIFT:
                if (board.capsLock) { board.capsLock = board.shift = false; lastShift = now; }
                else if (lastShift != 0 && now - lastShift < 350) { board.capsLock = true; board.shift = false; }
                else { board.shift = !board.shift; lastShift = now; }
                board.invalidate(); return;
            case PAGE:
                board.page = key.text.equals("123") ? Keys.Page.NUMBERS : key.text.equals("#+=") ? Keys.Page.MORE : letters();
                board.relayout(); return;
            case EMOJI:
                if (board.page != Keys.Page.EMOJI) { faces(); board.emoji(0); } else board.emoji(Math.max(0, java.util.Arrays.asList(Keys.ICONS).indexOf(key.text)));
                return;
            case LANGUAGE:
                boolean latin = !board.latin(); // in a password or an address only there: the chats keep their letters
                if (!asking && plain(editor)) turned = latin ? Keys.Page.EN : Keys.Page.MN; else { typist.english = latin; store.set("english", latin); }
                board.page = latin ? Keys.Page.EN : Keys.Page.MN; board.capsLock = false; lastShift = 0;
                board.requestLayout(); refresh(); board.relayout(); return;
            case DELETE: erase(); break;
            case SPACE:
                if (ready(" ")) break;
                typist.space(now - lastSpace < 600); lastSpace = now;
                if (board.page == Keys.Page.NUMBERS || board.page == Keys.Page.MORE) if (safe(editor)) { board.page = letters(); board.relayout(); }
                break;
            case RETURN: if (asking) ask(); else if (!ready("\n")) enter(); break;
            default: if (!ready(text)) { if (board.page == Keys.Page.EMOJI) { typist.sign(text); used(text); } else typist.type(text); }
        }
        if (key.kind != Keys.Kind.SPACE) lastSpace = 0;
        lastShift = 0; if (typist.assist && !asking && fill != null) fill.clear();
        if (copied != null || pasted != null) draw(); else show(); // the user writes: no longer an answer to what they copied
    }
    /** The emoji this phone can draw, and first those used last. Read when they are opened: it takes a moment. */
    private void faces() {
        int years = store.number("age", 0);
        if (faces != years) {
            android.graphics.Paint see = new android.graphics.Paint();
            try { Keys.EMOJI = Keys.pages(new java.io.InputStreamReader(getAssets().open("emoji.tsv"), java.nio.charset.StandardCharsets.UTF_8), years, s -> s.codePointAt(0) < 0x2100 || s.codePointCount(0, s.length()) > 3 && s.indexOf('\u200d') < 0 || see.hasGlyph(s)); faces = years; start = Keys.EMOJI[0]; } catch (java.io.IOException e) { return; }
        }
        Keys.EMOJI[0] = Keys.recent(lately(), start);
    }
    private static String[] start = {};
    /** What was used last, the newest first: written down when the keyboard closes, locked like the rest of what is the user's own. */
    private java.util.List<String> lately; private boolean fresh;
    private java.util.List<String> lately() {
        if (lately == null) { String kept = store.secret("recent"); lately = kept == null || kept.isEmpty() ? new java.util.ArrayList<>() : new java.util.ArrayList<>(java.util.Arrays.asList(kept.split(" "))); }
        return lately;
    }
    /** Its place changes when the emoji are opened again, not under the finger. Nothing is kept from a password or incognito field. */
    private void used(String emoji) { if (!typist.assist || asking) return; lately().add(0, emoji); lately = new java.util.ArrayList<>(java.util.Arrays.asList(Keys.recent(lately, new String[0]))); fresh = true; }
    /** What Return does in this field: search, go, next, previous, done. 0: a line break. Sending is left to the app's own button. */
    static int action(EditorInfo info) {
        if (info == null || (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) return 0;
        int a = info.imeOptions & EditorInfo.IME_MASK_ACTION; return a == EditorInfo.IME_ACTION_NONE || a == EditorInfo.IME_ACTION_SEND ? 0 : a;
    }
    /** Only after the user's own tap on Return. A search field has no room for a line break: it would turn into a space. */
    private void enter() {
        int a = action(editor); InputConnection ic = getCurrentInputConnection();
        if (a == 0 || ic == null) { typist.type("\n"); return; }
        typist.finish(); ic.performEditorAction(a);
    }
    /** While a dictated draft is open, keys edit the draft. True when the key was used or must be ignored. */
    private boolean ready(String text) {
        if (flow.state == DraftFlow.State.IDLE) return false;
        if (flow.state == DraftFlow.State.READY) { flow.append(text); updateLabel(0); }
        return true;
    }
    private void erase() {
        if (flow.state == DraftFlow.State.READY) { flow.erase(); updateLabel(0); return; }
        InputConnection ic = typing();
        if (flow.state != DraftFlow.State.IDLE || ic == null) return;
        CharSequence selection = ic.getSelectedText(0);
        if (selection != null && selection.length() > 0) { typist.forget(); ic.commitText("",1); }
        else if (!typist.delete()) {
            CharSequence before = ic.getTextBeforeCursor(32,0); // a flag, a family, a heart: many characters but one picture
            if (before == null || before.length() == 0) ic.deleteSurroundingTextInCodePoints(1, 0); else ic.deleteSurroundingText(last(before.toString()), 0);
        }
        typist.cleared(); // deleting is not sending
    }
    /** How long the last sign of a text is, as a person counts signs. */
    static int last(String s) {
        android.icu.text.BreakIterator signs = android.icu.text.BreakIterator.getCharacterInstance(Locale.ROOT); signs.setText(s); int end = signs.last(), from = signs.previous(); return from == android.icu.text.BreakIterator.DONE ? end : end - from;
    }
    @Override public void deleteWord() {
        if (hunt != null) { hunt = ""; hunting(); return; }
        if (asking) again(); else keep();
        InputConnection ic = typing();
        if (flow.state != DraftFlow.State.IDLE || ic == null) { erase(); return; }
        CharSequence s = ic.getTextBeforeCursor(64,0); int n = s == null ? 0 : s.length(), i = n;
        while (i > 0 && Character.isWhitespace(s.charAt(i-1))) i--;
        while (i > 0 && !Character.isWhitespace(s.charAt(i-1))) i--;
        typist.forget(); typist.cleared(); ic.deleteSurroundingText(Math.max(1,n-i),0); refresh();
    }
    @Override public void moveCursor(int steps) {
        if (hunt != null) return;
        if (asking) { typist.forget(); line.move(steps); return; }
        InputConnection ic = getCurrentInputConnection();
        ExtractedText t = flow.state != DraftFlow.State.IDLE || ic == null ? null : ic.getExtractedText(new ExtractedTextRequest(),0);
        if (t == null || t.text == null) return;
        int at = Math.max(0, Math.min(t.text.length(), t.selectionEnd + steps));
        if (at > 0 && at < t.text.length() && Character.isLowSurrogate(t.text.charAt(at))) at += steps > 0 ? 1 : -1;
        typist.forget(); ic.setSelection(t.startOffset + at, t.startOffset + at);
    }
    @Override public void suggestion(String text) { if (asking) again(); typist.pick(text); lastShift = 0; lastSpace = 0; refresh(); }
    @Override public void slid(Glide.Way way) {
        busy(); if (flow.state != DraftFlow.State.IDLE) return; if (asking) again(); else keep();
        typist.slide(way, board.shift, board.capsLock); lastShift = lastSpace = 0;
        if (copied != null) draw(); else show();
    }
    @Override public void toggleConvert() { typist.convert = !typist.convert; store.set("convert", typist.convert); refresh(); }
    @Override public void pickKeyboard() { cancel(); getSystemService(InputMethodManager.class).showInputMethodPicker(); }
    @Override public void mic() { startVoice(null); }
    @Override public void temuge() { openLine(); }
    @Override public void tapped(boolean low) { sfx.play(low ? sfx.low : sfx.key); }

    // ---- voice panel ----

    private LinearLayout row() { LinearLayout row = new LinearLayout(this); row.setBaselineAligned(false); panel.addView(row); return row; }
    private void action(LinearLayout row, String text, String hint, float weight, boolean main, Runnable click) {
        Button view=new Button(this); view.setText(text); view.setContentDescription(hint);
        view.setAllCaps(false); view.setMinWidth(0); view.setMinimumWidth(0); view.setMinHeight(0); view.setMinimumHeight(0);
        view.setPadding(dp(4),0,dp(4),0); view.setGravity(Gravity.CENTER); view.setMaxLines(1);
        view.setTextColor(main?ui.onAccent:ui.fg);
        view.setAutoSizeTextTypeUniformWithConfiguration(dp(10), Math.max(dp(10)+1, Math.round(15*getResources().getDisplayMetrics().scaledDensity)), 1, android.util.TypedValue.COMPLEX_UNIT_PX);
        view.setBackground(ui.touch(main?ui.accent:ui.control,16,false)); view.setTypeface(ui.medium); view.setLetterSpacing(-.01f); ui.springy(view);
        int whenDrawn = generation;
        view.setOnClickListener(v -> {
            if (whenDrawn != generation || !isInputViewShown()) return;
            if (!valid()) { reset(null); return; }
            click.run();
        });
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(0,dp(48),weight);
        size.setMargins(dp(2),dp(2),dp(2),dp(4)); row.addView(view,size);
    }
    /** What the panel last showed: only something new moves in. */
    private String seen = "";
    private void draw() {
        if (root == null) return;
        generation++;
        label = null; levels = null; orb = null; if (!voiceAllowed && asking) { asking = false; aim(); }
        panel.removeAllViews(); panel.animate().cancel(); panel.setAlpha(1);
        boolean qa = debuggable && store.flag("qa", false), idle = flow.state == DraftFlow.State.IDLE;
        String selection = voiceAllowed && idle && !asking && said == null && selecting && server() ? selection() : "";
        copied = voiceAllowed && idle && !asking && !qa && said == null && selection.isEmpty() && server() ? fresh() : null; if (!voiceAllowed || !idle) listing = false;
        pasted = editor != null && idle && !asking && !typist.assist && !secret(editor) && unlocked() ? plainCopy() : null;
        panel.setVisibility(voiceAllowed && (asking || !idle || qa || said != null || answer != null || reading != null || listing || !selection.isEmpty()) ? View.VISIBLE : View.GONE);
        if (asking) askPanel();
        else if (voiceAllowed && idle && listing) clipList();
        else if (voiceAllowed && idle && qa) {
            LinearLayout demo = row();
            action(demo,"Жишээ","QA жишээ бичвэр, микрофонгүй",1,false,this::startDemo);
            action(demo,scenario.title,"Жишээний төлөв солих · "+scenario.title,1,false,() -> { scenario = scenario.next(); draw(); });
        } else if (voiceAllowed && idle && (answer != null || reading != null)) answerCard();
        else if (voiceAllowed && idle && said != null) {
            LinearLayout after = row();
            if (said.instead.isEmpty()) action(after,"Устгах","Сая ярьсан бичвэрийг талбараас устгах",1.2f,true,this::takeBack);
            else action(after,"Буцаах","Өмнөх бичвэрийг буцаах",1.2f,true,this::takeBack);
            // Three at most, and each says what it does. Typing on also means the text is fine.
            if (rewriting) action(after,"Засаж байна…","Засаж байна",2,false,() -> {});
            else if (said.whole().isEmpty()) action(after,"Болсон","Устгасан хэвээр үлдээх",1,false,this::keep);
            else if (!said.original.equals(said.text) && said.styled.isEmpty()) { action(after,"Эх нь","Эх бичвэрийг сэргээх",1,false,() -> change(said.with(said.original))); action(after,"Болсон","Хэвээр үлдээх",1,false,this::keep); }
            else {
                if (!said.styled.isEmpty()) action(after,Translit.hasCyrillic(said.text)?"Латинаар":"Кириллээр","Үсгийн хэлбэр солих",1.1f,false,() -> change(said.swapped()));
                else if (server()) action(after,"Цэгцлэх","Бөглөөс үг, цэг таслалыг цэгцлэх",1.1f,false,() -> rewriteSaid("natural"));
                if (server()) action(after,"Англиар","Англи руу орчуулах",1.1f,false,() -> rewriteSaid("translate"));
                else action(after,"Болсон","Хэвээр үлдээх",1,false,this::keep);
            }
        } else if (!selection.isEmpty()) {
            LinearLayout about = row();
            if (rewriting) action(about,"Засаж байна…","Засаж байна",1,false,() -> {});
            else {
                action(about,"Дуугаар засах","Сонгосон бичвэрийг яаж өөрчлөхийг дуугаар хэлэх",1.4f,true,() -> startVoice(new Ask(selection)));
                action(about,"Цэгцлэх","Сонгосон бичвэрийг цэгцлэх",1.1f,false,() -> rewriteSelection(selection, "natural"));
                action(about,"Англиар","Сонгосон бичвэрийг англи руу орчуулах",1,false,() -> rewriteSelection(selection, "translate"));
            }
        } else if (voiceAllowed && !idle) {
            boolean stage = flow.state == DraftFlow.State.RECORDING || flow.state == DraftFlow.State.PROCESSING;
            label=ui.text("",16,ui.fg,false);
            label.setPadding(dp(16),dp(11),dp(16),dp(12)); label.setMaxLines(4); label.setVerticalScrollBarEnabled(true);
            label.setMovementMethod(new android.text.method.ScrollingMovementMethod());
            label.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            label.setBackground(ui.shape(ui.panel,18,false));
            LinearLayout.LayoutParams labelBox=new LinearLayout.LayoutParams(-1,-2);
            labelBox.setMargins(0,0,0,dp(4)); panel.addView(label,labelBox);
            if (stage) { voiceStage(); updateLabel(0); } else {
            LinearLayout actions=row();
            switch (flow.state) {
                case READY:
                    action(actions,"Оруулах","Идэвхтэй талбарт бичвэр оруулах",1.5f,true,this::insert);
                    if (!flow.styled.isEmpty())
                        action(actions,Translit.hasCyrillic(flow.draft)?"Латин":"Кирилл","Үсгийн хэлбэр солих",1,false,() -> { flow.swap(); draw(); });
                    else if (!flow.original.equals(flow.draft))
                        action(actions,"Эх рүү","Эх бичвэрийг сэргээх",1,false,() -> { flow.restore(); draw(); });
                    if (!demoRun && !rewriting && !SystemDictation.enabled(this)) {
                        if (flow.styled.isEmpty() && flow.original.equals(flow.draft)) action(actions,"Цэгцлэх","Бөглөөс үг, цэг таслалыг цэгцлэх",1.1f,false,() -> rewrite("natural"));
                        action(actions,"Англиар","Англи руу орчуулах",1,false,() -> rewrite("translate"));
                    }
                    break;
                case ERROR:
                    fix(actions);
                    break;
                default:
            }
            action(actions,flow.state==DraftFlow.State.READY?"✕":"Цуцлах","Цуцлах",flow.state==DraftFlow.State.READY?.6f:1,false,this::cancel);
            updateLabel(0);
            }
        }
        boolean stage = panel.getVisibility() == View.VISIBLE && (orb != null || listing);
        String now = panel.getVisibility() != View.VISIBLE ? "" : orb != null ? "voice" : listing ? "clips" : (asking ? "ask" : "") + (offered && asking ? "+" : "") + (reading != null ? "reading" : answer != null ? "answer" + flagging : said != null ? "said" + rewriting + said.whole().isEmpty() : flow.state + (selection.isEmpty() ? "" : "selection" + rewriting));
        if (!now.equals(seen)) { if (!now.isEmpty()) Moves.rows(ui, panel); if (board != null && (seen.equals("voice") || seen.equals("clips")) && !stage) board.back(); seen = now; }
        ViewGroup.LayoutParams room = panel.getLayoutParams(); room.height = stage && board != null ? board.fullHeight() : ViewGroup.LayoutParams.WRAP_CONTENT; panel.setLayoutParams(room);
        if (board != null) board.setVisibility(stage ? View.GONE : View.VISIBLE);
        refresh();
        if (board != null) { board.requestLayout(); board.relayout(); }
    }
    private void answerCard() {
        if (reading == null && !flagging && !others.isEmpty()) { replies(); return; }
        TextView says = ui.text(reading != null ? reading : flagging ? "Энэ хариуг буруу, доромж гэж Zev-ийн багт илгээх үү? Зөвхөн энэ хариулт очно, хүн уншина." : answer, 16, ui.fg, false); if (warning && reading == null && !flagging) says.setText(verdict(answer)); says.setPadding(dp(16),dp(12),dp(16),dp(12)); says.setLineSpacing(0, 1.15f); says.setMaxLines(Math.max(2, Math.min(warning ? 11 : 7, (getResources().getConfiguration().screenHeightDp - 480) / 22))); // never the whole screen of a small phone
        says.setMovementMethod(new android.text.method.ScrollingMovementMethod());
        says.setBackground(ui.shape(ui.panel,18,false)); says.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); LinearLayout.LayoutParams room = new LinearLayout.LayoutParams(-1,-2); room.setMargins(0,0,0,dp(4));
        if (reading != null || flagging) panel.addView(says, room);
        else { // the way to say that an answer is wrong or offensive stays in its corner
            FrameLayout whole = new FrameLayout(this); says.setPadding(dp(16),dp(12),dp(48),dp(12)); whole.addView(says, new FrameLayout.LayoutParams(-1,-2)); whole.addView(flag(), new FrameLayout.LayoutParams(dp(44),dp(44),Gravity.TOP | Gravity.END)); panel.addView(whole, room);
        }
        LinearLayout under = row();
        if (reading != null) action(under,"Цуцлах","Цуцлах",1,false,() -> { stopWork(); draw(); });
        else if (flagging) { action(under,"Илгээх","Энэ хариуг Zev-ийн багт илгээх",1,true,this::report); action(under,"Болих","Илгээхгүй",1,false,() -> { flagging = false; draw(); }); }
        else {
            if (!warning) action(under,"Оруулах","Хариултыг талбарт оруулах",1,true,this::putAnswer); String about = answering;
            if (about != null) action(under,"Өөрөөр хэлэх","Яаж хариулахыг дуугаар хэлэх",1.15f,false,() -> startVoice(new Ask(about)));
            action(under,"Хаах","Хариултыг хаах",1,warning,() -> { answer = null; draw(); });
        }
    }
    /** What was found stands first and bold: it must be understood at a glance. */
    private CharSequence verdict(String text) {
        android.text.SpannableString s = new android.text.SpannableString(text); int end = text.indexOf('\n'); if (end < 0) return s;
        s.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, end, 0); s.setSpan(new android.text.style.RelativeSizeSpan(1.15f), 0, end, 0); return s;
    }
    /** What to answer to a message: the person picks, and only a tap puts one in. */
    private void replies() {
        List<String> all = new ArrayList<>(others); all.add(0, answer); int drawn = generation;
        for (String s : all) {
            TextView one = ui.text(s,16,ui.fg,false); one.setPadding(dp(16),dp(10),dp(16),dp(10)); one.setMinHeight(dp(46)); one.setGravity(Gravity.CENTER_VERTICAL); one.setMaxLines(3); one.setEllipsize(android.text.TextUtils.TruncateAt.END);
            one.setBackground(ui.touch(ui.panel,16,false)); one.setContentDescription("Оруулах: " + s); one.setOnClickListener(v -> { if (drawn == generation) { answer = s; putAnswer(); } });
            LinearLayout.LayoutParams room = new LinearLayout.LayoutParams(-1,-2); room.setMargins(0,0,0,dp(4)); panel.addView(one, room);
        }
        LinearLayout under = row(); String about = answering;
        if (about != null) action(under,"Өөрөөр хэлэх","Яаж хариулахыг дуугаар хэлэх",1.15f,false,() -> startVoice(new Ask(about)));
        action(under,"Хаах","Хариултыг хаах",1,false,() -> { answer = null; draw(); }); under.addView(flag(), new LinearLayout.LayoutParams(dp(44),dp(44)));
    }
    private View flag() {
        android.widget.ImageButton flag = new android.widget.ImageButton(this); flag.setImageResource(R.drawable.flag); flag.setColorFilter(ui.muted); flag.setBackground(ui.touch(0,16,false)); flag.setContentDescription("Буруу хариу мэдэгдэх");
        int drawn = generation; flag.setOnClickListener(v -> { if (drawn == generation) { flagging = true; draw(); } }); return flag;
    }
    private String whole() { StringBuilder s = new StringBuilder(answer); for (String o : others) s.append('\n').append(o); return s.toString(); }
    /** The one thing that helps after an error. */
    private void fix(LinearLayout row) {
        if ("permission_denied".equals(flow.errorCode) || "not_agreed".equals(flow.errorCode))
            action(row,"Зөвшөөрөл өгөх","Зөвшөөрлийн хуудсыг апп дотор нээх",1.6f,true,() -> openSetup(SetupActivity.EXTRA_FOCUS_MIC));
        else if ("unauthorized".equals(flow.errorCode))
            action(row,"Нэвтрэх","Zev Voice апп нээж нэвтрэх",1.6f,true,() -> openSetup(SetupActivity.EXTRA_FOCUS_ACCOUNT));
        else if (more() != null)
            action(row,more()+" үзэх","Багц, үнийг апп дотор нээх",1.6f,true,() -> openSetup(SetupActivity.EXTRA_FOCUS_PLANS));
        else if (flow.errorCode.startsWith("voice_") && !"voice_only".equals(flow.errorCode))
            action(row,"Хэл татах","Офлайн ярих хэлийг апп дотор татах",1.6f,true,() -> openSetup(SetupActivity.EXTRA_FOCUS_HEAR));
        else if (speech != null && speech.canNear() && DraftFlow.retryable(flow.errorCode)) {
            action(row,"Офлайн таних","Ижил бичлэгийг утсан дээрээ бичвэр болгох",1.3f,true,() -> { if (speech != null && speech.near()) retry(); });
            action(row,"Дахин илгээх","Ижил бичлэгийг дахин илгээх",1.2f,false,this::retry);
        }
        else if (speech != null && DraftFlow.retryable(flow.errorCode))
            action(row,"Дахин илгээх","Ижил бичлэгийг дахин илгээх",1.6f,true,this::retry);
        else if (!asking && !"not_configured".equals(flow.errorCode) && !"insecure_url".equals(flow.errorCode) && !"quota_exceeded".equals(flow.errorCode) && !"plan_required".equals(flow.errorCode))
            action(row,"Дахин бичих","Шинээр бичиж эхлэх",1.6f,true,demoRun ? this::startDemo : () -> startVoice(null));
    }
    // ---- Zev's line ----

    private View round(boolean voice, String name, Runnable click) {
        AskLine.Round b = new AskLine.Round(ui, voice, name); int drawn = generation; b.setOnClickListener(v -> { if (drawn != generation || !isInputViewShown()) return; if (valid()) click.run(); else reset(null); }); return b;
    }
    /** One row in the strip's place: close, the line, the voice key. What happens is said where the line is; then the words are back. */
    /** Two words or more stand in the field, and nothing was written to Zev yet: what can be done with that text, in one tap. */
    private boolean offered;
    private static boolean several(String s) { int n = 0; for (String w : s.split("[^\\p{L}]+")) if (!w.isEmpty() && ++n > 1) return true; return false; }
    private void mend() {
        LinearLayout row = row(); String has = field(); boolean foreign = Clips.foreign(has) && (typist.words == null || typist.words.mongolian(has.trim()) == null);
        action(row,"Алдаа засах","Бичсэн бичвэрийнхээ алдааг засах",1.1f,true,() -> mend("proofread", null, "Алдааг засаж байна…"));
        action(row,"Эелдэг болгох","Бичсэн бичвэрээ илүү эелдэг болгох",1.2f,false,() -> mend("edit", "Илүү эелдэг болго", "Эелдэг болгож байна…"));
        if (foreign) action(row,"Монголоор","Бичсэн бичвэрээ монгол руу орчуулах",1,false,() -> mend("mongolian", null, "Орчуулж байна…"));
        else action(row,"Англиар","Бичсэн бичвэрээ англи руу орчуулах",.9f,false,() -> mend("translate", null, "Орчуулж байна…"));
    }
    /** All that is in the field, changed in its place. «Буцаах» brings the old text back, and nothing is sent in the app. */
    private void mend(String task, String told, String wait) {
        if (!beginAllowed()) return; InputConnection ic = getCurrentInputConnection(); String was = field(), no = refusal();
        if (no == null && was.codePointCount(0, was.length()) > 2000) no = "selection_long";
        if (no != null) { flow.refuse(ic, no); draw(); return; } if (was.isEmpty()) { draw(); return; }
        AsrClient client = client(); request = client; asking = false; aim(); answer = null; reading = wait; draw();
        String bare = was.trim(), end = was.substring(was.lastIndexOf(bare) + bare.length()), latin = typist.words == null ? null : typist.words.mongolian(bare), sent = latin == null ? bare : latin; boolean proof = task.equals("proofread");
        network.execute(() -> {
            AsrClient.Result r = told != null ? edit(client, was, told) : client.rewrite(sent, task); String made = r.cleaned == null || !proof || latin == null ? r.cleaned : Translit.toLatin(r.cleaned, typist.style); store.usage(client.usage);
            handler.post(() -> {
                if (request != client) return; request = null; reading = null; if (!valid()) { reset(null); return; }
                if (made == null && r.status != 200) flow.refuse(getCurrentInputConnection(), r.code == null ? "edit_failed" : r.code);
                else if (made == null) toast("Болсонгүй. Бичвэр хэвээр");
                else if (proof && r.cleaned.equals(sent) || made.equals(bare)) toast(proof ? "Алдаа алга" : "Өөрчлөх зүйл алга");
                else { replaceField(getCurrentInputConnection(), made + end, was); if ("check_meaning".equals(r.code)) toast("Тоо, утгаа шалгаарай"); sfx.play(sfx.ready); }
                draw();
            });
        });
    }
    private void askPanel() {
        boolean idle = flow.state == DraftFlow.State.IDLE, wrong = flow.state == DraftFlow.State.ERROR, hears = flow.state == DraftFlow.State.RECORDING; if (idle && answer != null) answerCard(); offered = idle && answer == null && line.blank() && several(field()); if (offered) mend(); int high = board.stripRoom();
        LinearLayout whole = new LinearLayout(this); whole.setBaselineAligned(false); whole.setGravity(Gravity.BOTTOM); whole.setMinimumHeight(high); LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-1,-2); place.setMargins(-dp(4), idle && answer != null ? 0 : -dp(4), -dp(4), 0);
        if (ui.skin == null || ui.skin.make == Keys.ZEV) whole.setBackground(new android.graphics.drawable.InsetDrawable(ui.shape(ui.panel,18,false), dp(4), dp(4), dp(4), dp(3))); whole.setPadding(dp(4),0,dp(4),0); panel.addView(whole, place);
        whole.addView(round(false, idle || wrong ? "Хаах" : "Цуцлах", idle || wrong ? this::closeLine : this::cancel), new LinearLayout.LayoutParams(dp(48),high));
        if (idle) { if (line.getParent() != null) ((ViewGroup) line.getParent()).removeView(line); line.setMinHeight(high); line.setMinimumHeight(high); whole.addView(line, new LinearLayout.LayoutParams(0,-2,1)); }
        else {
            if (hears) { levels = new LevelView(ui, false); LinearLayout.LayoutParams wave = new LinearLayout.LayoutParams(0,dp(30),1); wave.setMargins(0,0,dp(8),dp(11)); whole.addView(levels, wave); }
            label = ui.text("", wrong ? 14 : 16, wrong ? ui.fg : ui.muted, false); label.setGravity(Gravity.CENTER_VERTICAL); label.setMaxLines(2); if (wrong) label.setAutoSizeTextTypeUniformWithConfiguration(11, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP); label.setPadding(dp(4),0,dp(6),0); if (!hears) label.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            whole.addView(label, hears ? new LinearLayout.LayoutParams(-2,high) : new LinearLayout.LayoutParams(0,high,1)); updateLabel(0);
        }
        if (idle) whole.addView(round(true, "Дуугаар хэлэх", () -> startVoice(new Ask(null))), new LinearLayout.LayoutParams(dp(48),high));
        else if (hears) whole.addView(round(true, "Дуусгах", this::process), new LinearLayout.LayoutParams(dp(48),high));
        else if (wrong) {
            int n = whole.getChildCount(); fix(whole);
            if (whole.getChildCount() > n) { Button help = (Button) whole.getChildAt(n); help.setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE); help.setTextSize(14); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Math.round(help.getPaint().measureText(help.getText().toString())) + dp(30), dp(37)); p.setMargins(0,0,dp(4),dp(7.5f)); help.setLayoutParams(p); }
            else { int drawn = generation; handler.postDelayed(() -> { if (drawn == generation) again(); }, 4000); }
        }
    }
    /** Temuge was touched. The server wakes up while the user is still writing. */
    private void openLine() {
        if (!beginAllowed()) return; String no = refusal(); if (no != null) { flow.refuse(getCurrentInputConnection(), no); draw(); return; }
        if (reading != null || rewriting) stopWork(); asking = true; listing = false; if (board.page != Keys.Page.MN && board.page != Keys.Page.EN) board.page = letters(); board.capsLock = false; aim();
        if (SystemClock.elapsedRealtime() - warmed > 60_000) { warmed = SystemClock.elapsedRealtime(); new Thread(client()::warm, "zev-warm").start(); }
        draw();
    }
    /** The keys write into the field again. What was written to Zev waits until the keyboard is hidden. */
    private void closeLine() { stopWork(); flow.cancel(); asking = false; aim(); draw(); }
    /** Zev did it: the line is empty and closed. */
    private void done() { if (!asking) return; line.put(""); asking = false; aim(); }
    /** The user writes on after an error: it is read, the words stay. */
    private void again() { if (flow.state == DraftFlow.State.ERROR) { stopWork(); flow.cancel(); draw(); } }
    /** The same road as after "Зэв ээ, …", only without the microphone. Never sends anything in the app. */
    private void ask() {
        if (line.blank() || flow.state != DraftFlow.State.IDLE && flow.state != DraftFlow.State.ERROR || !beginAllowed()) return;
        InputConnection ic = getCurrentInputConnection(); String told = line.text().trim(), no = refusal(); DraftFlow.Said before = standing(ic) ? said : null; String selection = selection();
        if (no != null) { flow.refuse(ic, no); draw(); return; }
        if (!flow.start(ic)) return; dropSpeech(); ask = new Ask(null); chosen = selection; earlier = before; long id = flow.process(); draw(); send(id, null, told);
    }
    /** While listening and waiting, the wave takes the place of the keys, as in the site's phone. */
    private void voiceStage() {
        boolean thinking = flow.state == DraftFlow.State.PROCESSING; int whenDrawn = generation;
        levels = new LevelView(ui, thinking); LinearLayout.LayoutParams wave = new LinearLayout.LayoutParams(-1,0,1); wave.setMargins(dp(14),dp(2),dp(14),0); panel.addView(levels, wave);
        FrameLayout dock = new FrameLayout(this); panel.addView(dock, new LinearLayout.LayoutParams(-1,dp(104)));
        orb = new Orb(ui, thinking); orb.setContentDescription(thinking ? "Бичвэр болгож байна" : "Дуусгах");
        if (!thinking) orb.setOnClickListener(v -> { if (whenDrawn == generation && isInputViewShown()) { if (valid()) process(); else reset(null); } });
        dock.addView(orb, new FrameLayout.LayoutParams(dp(104),dp(104),Gravity.CENTER));
        LinearLayout side = new LinearLayout(this); side.setGravity(Gravity.CENTER_VERTICAL); dock.addView(side, new FrameLayout.LayoutParams(dp(108),-1,Gravity.START)); action(side,"Цуцлах","Цуцлах",1,false,this::cancel);
        // How much is left is always in sight while speaking, so that it never ends by surprise.
        Usage month = SystemDictation.enabled(this) || demoRun ? null : store.usage();
        if (month != null) {
            LinearLayout count = new LinearLayout(this); count.setOrientation(LinearLayout.VERTICAL); count.setGravity(Gravity.CENTER); count.setContentDescription("Энэ сард " + month.line());
            TextView left = ui.text(month.brief(), 15, ui.fg, true), word = ui.text(month.left > 0 ? "үлдсэн" : "өнөөдөр", 12, ui.muted, false); left.setGravity(Gravity.CENTER); word.setGravity(Gravity.CENTER);
            if (month.low()) { left.setBackground(ui.shape(0xffecbf5c, 11, false)); left.setTextColor(0xff022259); left.setPadding(dp(9),dp(2),dp(9),dp(3)); }
            count.addView(left, new LinearLayout.LayoutParams(-2,-2)); count.addView(word, new LinearLayout.LayoutParams(-2,-2)); dock.addView(count, new FrameLayout.LayoutParams(dp(108),-1,Gravity.END));
        }
    }
    // ---- the text goes straight into the field; the keyboard can take it back ----

    /** The answer is here. It goes in at the cursor, unless the user wants to look first or it looks wrong. Never sends.
     *  Everyone who calls this has just checked valid(). */
    private Apps.Kind place(EditorInfo info) {
        Apps.Kind always = store.number("appTone", 0) == 1 ? Apps.Kind.WORK : store.number("appTone", 0) == 2 ? Apps.Kind.CHAT : Apps.Kind.OTHER, here = Apps.Kind.OTHER; // what the user chose for everywhere
        if (info != null && store.flag("fit", false)) try { here = Apps.kind(getAssets().open("apps.tsv"), info.packageName); } catch (java.io.IOException e) { /* as everywhere */ }
        return here == Apps.Kind.OTHER ? always : here;
    }
    private void arrived() {
        inMyStyle();
        if (place == Apps.Kind.CHAT && flow.draft.endsWith(".") && !flow.draft.endsWith("..")) flow.draft = flow.draft.substring(0, flow.draft.length() - 1);
        flow.fill(snippets);
        if (flow.state == DraftFlow.State.READY && !flow.doubtful && !demoRun && store.flag("direct", true)) {
            InputConnection ic = getCurrentInputConnection(); CharSequence b = ic.getTextBeforeCursor(1,0);
            DraftFlow.Said now = new DraftFlow.Said(b != null && b.length() == 1 && !Character.isWhitespace(b.charAt(0)) ? " " : "", flow.draft, flow.original, flow.styled);
            if (flow.insert(ic, value -> ic.commitText(now.whole(),1))) { said = now; board.heard(); dropSpeech(); typist.forget(); }
        }
        draw(); // an error, or a text to look at first
    }
    private boolean standing(InputConnection ic) {
        if (said != null && ic != null && said.whole().isEmpty()) { CharSequence b = ic.getTextBeforeCursor(20,0); return said.original.equals(b == null ? "" : b.toString()); } // everything was deleted: it can come back while the cursor stays
        return said != null && ic != null && said.stands(ic.getTextBeforeCursor(said.whole().length(),0));
    }
    private void keep() { if (answer != null) { answer = null; draw(); } if (said != null) { if (rewriting) stopWork(); said = null; draw(); } }
    /** Takes away exactly what was dictated. Anything else in the field stays. */
    private void takeBack() {
        InputConnection ic = getCurrentInputConnection();
        if (rewriting) stopWork();
        if (standing(ic)) { int n = said.whole().length(); DraftFlow.Said was = said; said = null; ic.beginBatchEdit(); ic.deleteSurroundingText(n,0); if (!was.instead.isEmpty()) ic.commitText(was.gap + was.instead,1); ic.endBatchEdit(); typist.cleared(); }
        said = null; draw();
    }
    private boolean change(DraftFlow.Said other) {
        InputConnection ic = getCurrentInputConnection();
        if (!standing(ic)) { said = null; draw(); return false; }
        int n = said.whole().length(); said = other;
        ic.beginBatchEdit(); ic.deleteSurroundingText(n,0); ic.commitText(other.whole(),1); ic.endBatchEdit(); draw(); return true;
    }
    /** Why the text stays as it was. */
    private static String unchanged(String task, String code) {
        return java.util.Arrays.asList("no_network", "timeout", "busy", "rate_limited", "quota_exceeded", "unauthorized").contains(code) ? DraftFlow.why(code)
                : task.equals("natural") ? "Цэгцэлж чадсангүй. Бичвэр хэвээр" : "Орчуулж чадсангүй. Бичвэр хэвээр";
    }
    private void rewriteSaid(String task) {
        if (said == null || rewriting) return;
        DraftFlow.Said before = said; String source = before.styled.isEmpty() || Translit.hasCyrillic(before.text) ? before.text : before.styled;
        AsrClient client = client(); request = client; rewriting = true; draw();
        network.execute(() -> {
            AsrClient.Result r = client.rewrite(source, task); store.usage(client.usage);
            handler.post(() -> {
                if (request != client) return;
                request = null; rewriting = false;
                if (!valid()) { reset(null); return; }
                if (said == before && r.cleaned != null) change(before.with(r.cleaned));
                else { draw(); if (r.cleaned == null) toast(unchanged(task, r.code)); }
            });
        });
    }
    // ---- what Zev does with a text the user chose ----

    private boolean server() { return !SystemDictation.enabled(this) && AsrClient.check(baseUrl(), debuggable) == null; }
    private String selection() { InputConnection ic = getCurrentInputConnection(); CharSequence s = ic == null ? null : ic.getSelectedText(0); return s == null || s.toString().trim().isEmpty() ? "" : s.toString(); }
    private android.content.ClipboardManager clipboard() { return getSystemService(android.content.ClipboardManager.class); }
    /** What is on the clipboard now, or null. Never what another app marked as secret, a password for example. */
    private android.content.ClipDescription clip() {
        android.content.ClipDescription d = clipboard().getPrimaryClipDescription();
        return d == null || d.getExtras() != null && d.getExtras().getBoolean("android.content.extra.IS_SENSITIVE") ? null : d;
    }
    private String clipText() {
        android.content.ClipDescription d = clip(); android.content.ClipData c = d == null || !d.hasMimeType("text/*") ? null : clipboard().getPrimaryClip();
        CharSequence s = c == null || c.getItemCount() == 0 ? null : c.getItemAt(0).getText(); return s == null || s.toString().trim().isEmpty() ? null : s.toString();
    }
    private android.net.Uri clipPicture() {
        android.content.ClipDescription d = clip(); android.content.ClipData c = d == null || !d.hasMimeType("image/*") ? null : clipboard().getPrimaryClip();
        return c == null || c.getItemCount() == 0 ? null : c.getItemAt(0).getUri();
    }
    private void remember() { if (store.flag("copied", true)) clips.add(clipText(), System.currentTimeMillis()); }
    /** A picture chosen for Zev waits three minutes for the keyboard to come back. */
    static void chosen(String picture) { clips.picture = picture; clips.chosen = System.currentTimeMillis(); if (here != null && here.isInputViewShown()) here.draw(); }
    private Fresh fresh() {
        long now = System.currentTimeMillis(); if (clips.picture != null) { if (now - clips.chosen < 180_000) return new Fresh(null, true, true); clips.picture = null; }
        // Offered only in an empty field, for three minutes after a copy.
        InputConnection ic = getCurrentInputConnection(); CharSequence b = ic == null ? "x" : ic.getTextBeforeCursor(1,0), a = ic == null ? "x" : ic.getTextAfterCursor(1,0);
        if (!store.flag("copied", true) || b != null && b.length() > 0 || a != null && a.length() > 0) return null;
        android.content.ClipDescription d = clip(); long at = d == null ? 0 : d.getTimestamp(), age = now - at; if (at == 0 || at == clipSeen || age < 0 || age >= 180_000) return null;
        if (clipPicture() != null) return new Fresh(null, true, false); String text = clipText(); return text == null ? null : new Fresh(text, false, false);
    }
    private String plainCopy() {
        Fresh f = clips.picture != null ? null : fresh(); if (f == null || f.picture) return null;
        return Clips.fits(f.text, (editor.inputType & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT ? Clips.DIGITS : literal(editor) ? Clips.ADDRESS : Clips.ANY) ? f.text.trim() : null;
    }
    private void seen() { android.content.ClipDescription d = clip(); if (d != null) clipSeen = d.getTimestamp(); }
    private KeyboardView.Tool tool(String text, String hint, boolean clip, Runnable run) { return new KeyboardView.Tool(text, hint, clip, () -> { if (valid()) run.run(); else reset(null); }); }
    /** Between Temuge and the voice key when no word is suggested. After a copy: what can be done with it. */
    private List<KeyboardView.Tool> tools() {
        Fresh f = copied; List<KeyboardView.Tool> t = new ArrayList<>();
        if (f == null) { t.add(tool("Хуулсан","Хуулсан бичвэрүүд, зураг сонгох",true,() -> { listing = true; opened = null; remember(); draw(); })); return t; }
        if (f.picture) t.add(tool("Зургийг орчуулах","Зурган дээрх бичвэрийг монгол болгох",false,() -> about(null, f.chosen, MONGOLIAN)));
        else if (Clips.foreign(f.text) && (typist.words == null || typist.words.mongolian(f.text.trim()) == null)) t.add(tool("Монголоор","Хуулсан бичвэрийг монгол болгох",false,() -> about(f.text, false, MONGOLIAN)));
        else t.add(tool(Clips.brief(f.text, 14),"Буулгах: " + Clips.brief(f.text, 80),true,() -> paste(f.text)));
        if (!f.picture && Clips.risky(f.text)) { t.add(tool("Залилан шалгах","Хуулсан мессеж залилан эсэхийг шалгах",false,() -> about(f.text, false, SCAM))); return t; }
        t.add(tool(f.picture ? "Зурагт хариулах" : "Хариулах","Хуулсан асуулт, мессежид хариулах",false,() -> about(f.text, f.chosen, REPLY))); return t;
    }
    private void paste(String text) {
        InputConnection ic = getCurrentInputConnection(); seen(); listing = false; if (ic != null) { ic.commitText(text, 1); typist.forget(); } draw();
    }
    private static final int REPLY = 0, MONGOLIAN = 1, SCAM = 2;
    /** Answers what the user copied or chose, turns it into Mongolian or looks for the signs of a fraud. text null: the picture.
     *  The answer is only shown; a warning is not for the field at all. */
    private String answering; private boolean warning;
    private void about(String text, boolean chosen, int what) {
        boolean mongolian = what == MONGOLIAN;
        if (!beginAllowed()) return; InputConnection ic = getCurrentInputConnection(); seen(); listing = false;
        String no = refusal(); if (no == null && text != null && text.codePointCount(0, text.length()) > 2000) no = "copied_long";
        if (no != null) { flow.refuse(ic, no); draw(); return; }
        String picked = chosen ? clips.picture : null; android.net.Uri uri = text == null && picked == null ? clipPicture() : null; clips.picture = null;
        AsrClient client = client(); client.manner = typist.style.manner(); client.about = () -> store.secret("about"); request = client; answer = null; warning = what == SCAM; others = new ArrayList<>(); reading = what == SCAM ? "Шалгаж байна…" : text == null ? "Зургийг уншиж байна…" : mongolian ? "Орчуулж байна…" : "Хариу бодож байна…"; draw();
        network.execute(() -> {
            String picture = picked != null ? picked : uri == null ? null : PickActivity.read(this, uri);
            AsrClient.Result r = text == null && picture == null ? new AsrClient.Result(0, null, null, "nothing_copied") : what == SCAM ? client.scam(text, picture) : text == null ? client.edit("", mongolian ? PICTURE : null, picture) : mongolian ? client.rewrite(text, "mongolian") : client.edit(text, null, null);
            store.usage(client.usage);
            handler.post(() -> {
                if (request != client) return; request = null; reading = null; if (!valid()) { reset(null); return; }
                if (r.cleaned != null) { answering = text != null && what == REPLY ? text : null; answer = r.cleaned; others = r.others; sfx.play(sfx.ready); }
                else flow.refuse(getCurrentInputConnection(), r.code == null || r.code.equals("edit_failed") ? "reply_failed" : r.code);
                draw();
            });
        });
    }
    private static final String PICTURE = "Энэ зурган дээрх бичвэрийг монгол руу орчуул";
    /** The list takes the place of the keys. A tap puts a text into the field; "⋯" shows what else can be done with it. */
    private void clipList() {
        LinearLayout top = row(); top.setGravity(Gravity.CENTER_VERTICAL); TextView title = ui.text("Хуулсан",17,ui.fg,true); title.setPadding(dp(14),0,0,0); top.addView(title, new LinearLayout.LayoutParams(0,-2,1));
        action(top,"Зураг сонгох","Зураг, screenshot сонгоод Зэвээс асуух",1.1f,false,() -> { listing = false; try { startActivity(new Intent(this, PickActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (RuntimeException e) { draw(); } });
        action(top,"Буцах","Гар руу буцах",.8f,true,() -> { listing = false; draw(); });
        android.widget.ScrollView scroll = new android.widget.ScrollView(this); scroll.setVerticalScrollBarEnabled(false); LinearLayout list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL); list.setPadding(0,0,0,dp(6)); scroll.addView(list); panel.addView(scroll, new LinearLayout.LayoutParams(-1,0,1));
        List<Clips.Clip> all = clips.list(System.currentTimeMillis()); boolean picture = clipPicture() != null;
        if (picture) { LinearLayout card = card(list, "Хуулсан зураг", null); buttons(card, null); }
        for (Clips.Clip c : all) { LinearLayout card = card(list, c.text.trim(), c); if (c == opened) buttons(card, c); }
        if (all.isEmpty() && !picture) { TextView none = ui.text(store.flag("copied", true) ? "Хуулсан бичвэр чинь энд 1 цаг харагдана. Зөвхөн энэ утсанд, хаашаа ч явахгүй." : "Хуулсныг санах унтраалттай байна. Zev Voice апп → Гар → Бичих",15,ui.muted,false); none.setGravity(Gravity.CENTER); none.setPadding(dp(28),dp(34),dp(28),0); list.addView(none); }
    }
    private LinearLayout card(LinearLayout list, String text, Clips.Clip c) {
        LinearLayout card = new LinearLayout(this), line = new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL); card.setBackground(ui.shape(ui.panel,16,false)); LinearLayout.LayoutParams room = new LinearLayout.LayoutParams(-1,-2); room.setMargins(dp(2),0,dp(2),dp(5)); list.addView(card, room); card.addView(line);
        TextView says = ui.text(text.length() > 400 ? text.substring(0, 400) : text,15,ui.fg,false); says.setMaxLines(c != null && c == opened ? 5 : 2); says.setEllipsize(android.text.TextUtils.TruncateAt.END); says.setPadding(dp(14),dp(11),dp(6),dp(11)); says.setMinHeight(dp(46)); says.setGravity(Gravity.CENTER_VERTICAL); line.addView(says, new LinearLayout.LayoutParams(0,-2,1));
        if (c == null) return card; int drawn = generation;
        says.setBackground(ui.touch(0,16,false)); says.setContentDescription("Оруулах: " + text); says.setOnClickListener(v -> { if (drawn == generation) { if (valid()) paste(c.text); else reset(null); } });
        TextView more = ui.text(c == opened ? "✕" : c.pinned ? "★" : "⋯",18,ui.fg,true); more.setGravity(Gravity.CENTER); more.setBackground(ui.touch(0,16,false)); more.setContentDescription(c == opened ? "Хаах" : "Өөр үйлдэл"); more.setOnClickListener(v -> { if (drawn == generation) { opened = c == opened ? null : c; draw(); } }); line.addView(more, new LinearLayout.LayoutParams(dp(50),dp(46)));
        return card;
    }
    private void buttons(LinearLayout card, Clips.Clip c) {
        LinearLayout line = new LinearLayout(this); line.setPadding(dp(6),0,dp(6),dp(3)); card.addView(line);
        if (c == null) { action(line,"Хариулах","Зураг дээрх асуулт, мессежид хариулах",1,true,() -> about(null, false, REPLY)); action(line,"Монголоор","Зурган дээрх бичвэрийг монгол болгох",1,false,() -> about(null, false, MONGOLIAN)); action(line,"Залилан шалгах","Зураг дээрх мессеж залилан эсэхийг шалгах",1.1f,false,() -> about(null, false, SCAM)); return; }
        boolean foreign = Clips.foreign(c.text), risky = Clips.risky(c.text); Runnable check = () -> about(c.text, false, SCAM);
        action(line,"Хариулах","Энэ асуулт, мессежид хариулах",1,true,() -> about(c.text, false, REPLY));
        if (foreign) action(line,"Монголоор","Монгол болгох",1.05f,false,() -> about(c.text, false, MONGOLIAN));
        else if (risky) action(line,"Залилан шалгах","Залилан эсэхийг шалгах",1.1f,false,check);
        else action(line,"Устгах","Жагсаалтаас устгах",1,false,() -> { clips.drop(c); pins(); draw(); });
        if (foreign && risky) action(line,"Залилан шалгах","Залилан эсэхийг шалгах",1.1f,false,check);
        else action(line,c.pinned ? "Болих" : "Тогтоох",c.pinned ? "Тогтоосныг болих" : "Энд үргэлж байлгах",1,false,() -> { if (!clips.pin(c, !c.pinned)) toast("20-оос олныг тогтоохгүй"); else if (!pins()) { clips.pin(c, false); toast("Хадгалж чадсангүй"); } opened = null; draw(); });
    }
    /** The setting was turned on or off. */
    static void forgetClips() { clips.forget(); }
    /** The pinned ones too: somebody else takes over this phone. */
    static void forgetPins() { clips.decode(null); clips.forget(); }
    /** Encrypted, or not kept at all. */
    private boolean pins() { return store.secret("clips", clips.encode()); }
    /** What Zev wrote takes the place of what it was about; otherwise it goes in at the cursor. It can be taken back. */
    private boolean place(InputConnection ic, String text, String about, DraftFlow.Said before) {
        DraftFlow.Said now; int drop = 0;
        if (!about.isEmpty() && about.equals(selection())) now = new DraftFlow.Said("", text, text, "", about);
        else if (before != null && about.equals(before.text) && before.stands(ic.getTextBeforeCursor(before.whole().length(),0))) { drop = before.whole().length(); now = new DraftFlow.Said(before.gap, text, text, "", before.text); }
        else { CharSequence b = ic.getTextBeforeCursor(1,0); now = new DraftFlow.Said(b != null && b.length() == 1 && !Character.isWhitespace(b.charAt(0)) ? " " : "", text, text, ""); }
        ic.beginBatchEdit(); if (drop > 0) ic.deleteSurroundingText(drop,0); boolean done = ic.commitText(now.whole(),1); ic.endBatchEdit();
        if (done) { said = now; board.heard(); typist.forget(); } return done;
    }
    private void rewriteSelection(String text, String task) {
        if (rewriting) return;
        if (text.codePointCount(0, text.length()) > 2000) { toast("Хэт урт байна. 2000 тэмдэгт хүртэл сонгоорой"); return; }
        if (!agreed(this, store)) { openSetup(SetupActivity.EXTRA_FOCUS_MIC); return; }
        AsrClient client = client(); request = client; rewriting = true; draw();
        network.execute(() -> {
            AsrClient.Result r = client.rewrite(text, task); store.usage(client.usage);
            handler.post(() -> {
                if (request != client) return;
                request = null; rewriting = false;
                if (!valid()) { reset(null); return; }
                if (r.cleaned == null || !text.equals(selection())) toast(r.cleaned == null ? unchanged(task, r.code) : "Болсонгүй. Бичвэр хэвээр"); else place(getCurrentInputConnection(), r.cleaned, text, null);
                draw();
            });
        });
    }
    private void toast(String s) { android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show(); }

    private void cancel() { stopWork(); flow.cancel(); draw(); }
    private boolean beginAllowed() {
        if (SystemClock.uptimeMillis() < ignoreStartUntil) return false;
        if (flow.state == DraftFlow.State.ERROR) { stopWork(); flow.cancel(); }
        return valid();
    }
    /** The user said that what they speak and what they give Zev may go to the server and to Google. The microphone is asked for
     *  only on the page that says so; whoever said no there is asked again when they want it. */
    static boolean agreed(android.content.Context c, Store store) { int said = store.number("agreed", 0); return said == 1 || !Channel.STORE && said == 0 && c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED; }
    /** Why the server cannot be asked now, or null. */
    private String refusal() {
        String config = AsrClient.check(baseUrl(), debuggable); if (config == null && !agreed(this, store)) return "not_agreed"; return config == null && ((account != null && !account.signedIn()) || (TeamAuth.enabled(this) && (account == null || !account.configured()))) ? "unauthorized" : config;
    }
    /** Microphone starts only from this tap. Permission is never requested from the keyboard itself. */
    private void startVoice(Ask about) {
        if (!beginAllowed()) return;
        InputConnection ic = getCurrentInputConnection();
        DraftFlow.Said before = standing(ic) ? said : null; String selection = selection(); said = null;
        if (SystemDictation.enabled(this)) { startSystemVoice(ic); return; }
        boolean here = phoneNow(); int mode = store.number("hear", Voices.AUTO); String config = here ? !near() ? "voice_none" : store.room() ? null : "quota_exceeded" : refusal();
        if (config != null) { flow.refuse(ic, config); draw(); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            flow.refuse(ic, "permission_denied"); draw(); return;
        }
        if (!flow.start(ic)) return;
        dropSpeech(); answer = null; demoRun = false; stopping = false; ask = about; chosen = selection; earlier = before;
        draw();
        Account a = account; String base = baseUrl(), names = words.names(), lang = store.text("hearLang"); boolean tidy = place == Apps.Kind.WORK && about == null; listing = false;
        speech = new Speech(() -> { AsrClient c = new AsrClient(base, 10_000, 30_000, debuggable, a); c.words = names; c.tidy = tidy; return c; }, t -> { }, // connects while the start sound plays
                near() && store.room() ? () -> nearby.take(lang, names) : null, here ? Voices.PHONE : mode);
        sfx.play(sfx.start);
        opening = () -> { opening = null; record(); };
        if (sfx.on) handler.postDelayed(opening, Sfx.START_MS); else opening.run();
    }
    private void startSystemVoice(InputConnection ic) {
        if (!store.flag("systemVoiceConsent", false) ||
                checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            flow.refuse(ic, "permission_denied"); draw(); return;
        }
        if (!flow.start(ic)) return;
        stopping = demoRun = false;
        dropSpeech();
        systemVoice = new SystemDictation(handler, new SystemDictation.Sink() {
            private long id = -1;
            public void level(float value, long ms) {
                if (levels != null) levels.push(value);
                if (orb != null) orb.push(value);
                updateLabel(ms);
            }
            public void waiting() {
                if (!valid()) { reset(null); return; }
                if (id < 0) { id = flow.process(); draw(); }
            }
            public void complete(String text, String error) {
                systemVoice = null;
                if (!valid()) { reset(null); return; }
                if (id < 0) id = flow.process();
                if (flow.receive(id, getCurrentInputConnection(), text, text, error)) {
                    boolean good = flow.state == DraftFlow.State.READY; arrived(); if (good) sfx.play(sfx.ready);
                }
            }
        });
        draw();
        systemVoice.start(this, store.flag("speechEnglish", false) ? "en-US" : "mn-MN");
    }
    private void record() {
        Speech speaking = speech;
        recorder.start(new Recorder.Listener() {
            public void sound(byte[] pcm, int length) { if (speaking != null) speaking.hear(pcm, length); }
            public void level(float value, long elapsedMs) {
                if (flow.state != DraftFlow.State.RECORDING || demoRun) return;
                if (levels != null) levels.push(value);
                if (orb != null) orb.push(value);
                updateLabel(elapsedMs);
            }
            public void finished() { ended("empty_result"); }
            /** A call took the microphone, or a headset was pulled out: what was said until then is not lost. */
            public void failed(String code) { ended(code); }
            private void ended(String nothing) {
                if (flow.state != DraftFlow.State.RECORDING || demoRun) return;
                if (!valid()) { reset(null); return; }
                if (speaking == null || !speaking.end()) { dropSpeech(); stopping = false; if (flow.refuse(getCurrentInputConnection(), nothing)) draw(); return; }
                long id = flow.process();
                if (id < 0) return;
                stopping = false;
                draw();
                send(id, speaking);
            }
        });
    }
    /** Said once for each new version. It is put in from the app. */
    private void news() {
        Updater u = Updater.look(this, store); if (u == null || store.number("told", 0) >= u.code) return;
        store.number("told", u.code, false); handler.post(() -> toast("Zev Voice " + u.version + " гарлаа. Аппаа нээгээд шинэчлээрэй"));
    }
    private int age() { return Math.max(0, Math.min(4, store.number("age", 0))); }
    private AsrClient client() { return new AsrClient(baseUrl(), 10_000, 30_000, debuggable, account); }
    private void dropSpeech() { Speech s = speech; speech = null; if (s != null) s.cancel(); }
    /** All that is written in the field. It goes nowhere unless the user asks to change it. */
    private String field() {
        InputConnection ic = getCurrentInputConnection(); if (ic == null || !selection().isEmpty()) return "";
        CharSequence b = ic.getTextBeforeCursor(2100, 0), a = ic.getTextAfterCursor(2100, 0); String all = (b == null ? "" : b.toString()) + (a == null ? "" : a);
        return all.trim().isEmpty() ? "" : all;
    }
    /** The changed text in place of everything in the field, if it still says the same. */
    private boolean replaceField(InputConnection ic, String text, String was) {
        if (!was.equals(field())) { toast("Болсонгүй. Бичвэр хэвээр"); return true; }
        CharSequence b = ic.getTextBeforeCursor(2100, 0); int before = b == null ? 0 : b.length();
        ic.beginBatchEdit(); ic.deleteSurroundingText(before, was.length() - before); boolean done = ic.commitText(text, 1); ic.endBatchEdit();
        if (done) { said = new DraftFlow.Said("", text, text, "", was); board.heard(); typist.forget(); } return done;
    }
    /** Latin Mongolian goes as Cyrillic and comes back in its own letters. */
    private AsrClient.Result edit(AsrClient client, String text, String told) {
        if (text.codePointCount(0, text.length()) > 2000) return new AsrClient.Result(0, null, null, "selection_long");
        Lexicon known = typist.words; String latin = known == null || text.isEmpty() ? null : known.mongolian(text.trim());
        AsrClient.Result r = client.edit(latin == null ? text.trim() : latin, told);
        boolean cyrillic = told.toLowerCase(Locale.ROOT).matches("(?s).*(кирил|cyril|kiril).*");
        return latin == null || r.cleaned == null || r.fresh || cyrillic ? r : new AsrClient.Result(r.status, r.raw, Translit.toLatin(r.cleaned, typist.style), r.code);
    }
    /** Waits for the text off the main thread. When it is meant for Zev, asks the server to do it. */
    private void send(long id, Speech speaking) { send(id, speaking, null); }
    /** `typed`: what was written to Zev in place of speech. */
    private void send(long id, Speech speaking, String typed) {
        Ask about = ask; DraftFlow.Said before = earlier; String selection = chosen; AsrClient client = client(); client.manner = typist.style.manner(); client.about = () -> store.secret("about"); client.talk = SystemClock.elapsedRealtime() - talked < 300_000 ? new ArrayList<>(talk) : new ArrayList<>(); String field = field(); request = client;
        network.execute(() -> {
            AsrClient.Result heard = typed != null ? new AsrClient.Result(200, typed, typed, null) : speaking.answer(); String called = heard.raw == null ? null : Speech.told(heard.raw), told = about != null && called == null ? heard.raw : called;
            // "Хуулсныг орчуул": only then what was copied is read.
            boolean paper = told != null && (about == null || about.text == null) && selection.isEmpty() && Orders.copied(told); String picked = paper ? clips.picture : null, taken = !paper || picked != null ? null : clipText(); android.net.Uri uri = paper && picked == null && taken == null ? clipPicture() : null;
            String text = paper ? taken == null ? "" : taken : about != null && about.text != null ? about.text : !selection.isEmpty() ? selection : before != null ? before.text : "";
            Orders order = told == null ? null : Orders.of(told);
            String picture = picked != null ? picked : uri == null ? null : PickActivity.read(this, uri);
            AsrClient.Result first = told == null || order != null ? null : speaking != null && store.number("hear", Voices.AUTO) == Voices.PHONE ? new AsrClient.Result(0, null, null, "voice_only") : paper && taken == null ? picture == null ? new AsrClient.Result(0, null, null, "nothing_copied") : client.edit("", told, picture) : edit(client, text, told);
            // "Make it gentler" with nothing chosen: "it" is what stands in the field.
            boolean whole = first != null && text.isEmpty() && !field.isEmpty() && "no_selection".equals(first.code);
            AsrClient.Result made = whole ? edit(client, field, told) : first; String over = whole && !made.fresh ? field : paper ? "" : text;
            boolean mine = speaking != null && speaking.here; if (mine && speaking.fell()) trouble = SystemClock.elapsedRealtime() + 120_000; if (!mine) disk.execute(this::news); if (speaking != null) { store.usage(speaking.usage()); store.heard(speaking.cost); } store.usage(client.usage); if (!mine) disk.execute(() -> store.tell(this::client)); if (!mine && Lists.due(store)) disk.execute(() -> Lists.sync(store, client()::lists));
            handler.post(() -> {
                if (request == client) request = null; if (speech != speaking || !flow.current(id)) return;
                if (!valid()) { reset(null); return; }
                InputConnection ic = getCurrentInputConnection();
                if (order != null) { flow.cancel(); dropSpeech(); if (obey(order, ic, selection, before)) done(); draw(); return; }
                if (paper && made != null && made.cleaned != null) clips.picture = null;
                if (made != null && made.answer && made.cleaned != null) { flow.cancel(); dropSpeech(); answered(told, made.cleaned); return; }
                if (made == null) {
                    if (flow.receive(id, ic, words.apply(snippets.mark(heard.raw)), words.apply(snippets.mark(heard.cleaned)), heard.code)) { boolean good = flow.state == DraftFlow.State.READY; arrived(); if (good) { sfx.play(sfx.ready); if (label != null && flow.warning.isEmpty()) Reveal.show(label, flow.draft); } }
                } else if (made.cleaned == null) { if (flow.fail(id, made.code == null ? "edit_failed" : made.code)) draw(); }
                else if (flow.told(id, ic, made.cleaned)) {
                    done();
                    if (!store.flag("direct", true)) { if ("check_meaning".equals(made.code)) flow.warning = "Тоо, утгаа шалгаарай"; }
                    else if (flow.insert(ic, value -> whole && !over.isEmpty() ? replaceField(ic, value, over) : place(ic, value, over, before))) { dropSpeech(); if ("check_meaning".equals(made.code)) toast("Тоо, утгаа шалгаарай"); }
                    draw(); sfx.play(sfx.ready);
                }
            });
        });
    }
    /** Zev's answer, above the keys until the user closes it, puts it in or types on. The last few stay in memory for five
     *  minutes, so that "and how high is it?" works. */
    private String answer; private List<String> others = new ArrayList<>(); private boolean flagging; private long talked; private final List<String[]> talk = new ArrayList<>();
    private void answered(String asked, String text) {
        if (SystemClock.elapsedRealtime() - talked > 300_000) talk.clear(); talk.add(new String[]{asked.length() > 500 ? asked.substring(0, 500) : asked, text}); while (talk.size() > 4) talk.remove(0);
        talked = SystemClock.elapsedRealtime(); flagging = false; answer = text; warning = false; others = new ArrayList<>(); answering = null; if (asking) { line.put(""); typist.forget(); } draw(); sfx.play(sfx.ready);
    }
    /** The user has just said yes to sending this one answer. Nothing else goes along. */
    private void report() {
        String text = answer == null ? null : whole(); others = new ArrayList<>(); flagging = false; answer = null; draw(); if (text == null) return; AsrClient client = client();
        network.execute(() -> { boolean ok = client.report(text); handler.post(() -> toast(ok ? "Илгээлээ. Баярлалаа" : "Болсонгүй. Цагт нэг хариулт мэдэгдэж болно, дараа дахин оролдоорой")); });
    }
    private void putAnswer() {
        InputConnection ic = getCurrentInputConnection(); String text = answer; if (flow.state == DraftFlow.State.PROCESSING) { stopWork(); flow.cancel(); } answer = null; done(); if (ic == null || text == null || !valid()) { draw(); return; }
        place(ic, text, "", null); draw();
    }
    /** What needs no server: "Зэв ээ, буцаа". About the selected text, what was said last, or everything in the field. */
    private boolean obey(Orders order, InputConnection ic, String selection, DraftFlow.Said before) {
        said = before; boolean stands = standing(ic), chosen = !selection.isEmpty() && selection.equals(selection()); said = null;
        switch (order.kind) {
            case UNDO: if (stands) { said = before; takeBack(); toast("Буцаалаа"); return true; } toast("Буцаах зүйл алга"); return false;
            case CLEAR: {
                String all = chosen ? selection : field(); if (all.isEmpty()) { toast("Устгах бичвэр алга"); return false; }
                CharSequence b = ic.getTextBeforeCursor(2100,0); ic.beginBatchEdit(); if (chosen) ic.commitText("",1); else { int n = b == null ? 0 : b.length(); ic.deleteSurroundingText(n, all.length() - n); } ic.endBatchEdit();
                CharSequence left = ic.getTextBeforeCursor(20,0); said = new DraftFlow.Said("", "", left == null ? "" : left.toString(), "", all); typist.forget(); return true;
            }
            case LATIN: case CYRILLIC: {
                boolean latin = order.kind == Orders.Kind.LATIN; String old = chosen ? selection : stands ? before.text : field();
                String now = old.isEmpty() ? null : latin ? Translit.toLatin(old, typist.style) : typist.words == null ? null : typist.words.mongolian(old);
                if (now == null || now.equals(old)) { toast("Солих үг олдсонгүй"); said = stands ? before : null; return false; }
                if (chosen || stands) place(ic, now, old, stands ? before : null); else replaceField(ic, now, old); return true;
            }
            case REMEMBER: {
                Snippets all = Snippets.decode(store.secret("snippets")); if (!all.add(order.say, order.write) || !store.secret("snippets", all.encode())) { toast("Санаж чадсангүй"); return false; }
                snippets = all; store.number("synced", 0, false); toast("Санлаа: " + order.say); if (Lists.due(store)) disk.execute(() -> Lists.sync(store, client()::lists)); return true;
            }
            default: return false;
        }
    }
    /** Mongolian speech while writing in Latin letters comes out the way this user spells. */
    private void inMyStyle() {
        if (flow.state != DraftFlow.State.READY) return;
        if (typist.dictateInLatin()) flow.style(typist.dictated(flow.draft));
        else flow.draft = typist.style.finish(flow.draft);
    }
    /** One tap on one draft. The answer is dropped if the draft changed or closed meanwhile. */
    private void rewrite(String task) {
        if (flow.state != DraftFlow.State.READY || rewriting) return;
        String before = flow.draft, source = flow.styled.isEmpty() || Translit.hasCyrillic(flow.draft) ? flow.draft : flow.styled;
        AsrClient client = client(); request = client; rewriting = true; draw();
        network.execute(() -> {
            AsrClient.Result r = client.rewrite(source, task); store.usage(client.usage);
            handler.post(() -> {
                if (request != client) return;
                request = null; rewriting = false;
                if (!valid() || flow.state != DraftFlow.State.READY) { draw(); return; }
                if (r.cleaned != null && before.equals(flow.draft)) { flow.replace(r.cleaned); if (task.equals("natural")) inMyStyle(); }
                else if (r.cleaned == null) flow.warning = unchanged(task, r.code);
                draw();
            });
        });
    }
    private void retry() {
        Speech speaking = speech;
        if (speaking == null || !valid()) return;
        long id = flow.retry(getCurrentInputConnection());
        if (id < 0) return;
        draw();
        send(id, speaking);
    }
    /** What the user ran out of just now is what this plan gives more of. Null: nothing ran out, or there is no bigger plan. */
    private String more() {
        boolean zev = "plan_required".equals(flow.errorCode); if (Channel.STORE || !zev && !"quota_exceeded".equals(flow.errorCode)) return null;
        Usage u = store.usage(); return zev || u == null ? "Plus" : u.next();
    }
    private void openSetup(String focus) {
        cancel();
        startActivity(new Intent(this, SetupActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(focus, true));
    }
    /** QA builds only: offline fixtures, clearly labelled, never in release. */
    private void startDemo() {
        if (!debuggable || !beginAllowed()) return;
        if (flow.start(getCurrentInputConnection())) { demoRun = true; draw(); }
    }
    private void process() {
        if (flow.state != DraftFlow.State.RECORDING || stopping) return;
        if (systemVoice != null) { systemVoice.finish(); return; }
        if (opening != null) { cancel(); return; } // stopped before anything was recorded
        if (!demoRun) { stopping = true; recorder.finish(); sfx.play(sfx.stop); updateLabel(0); return; }
        long request = flow.process();
        if (request < 0) return;
        draw();
        provider.process(request, scenario, (id, raw, cleaned, code) -> {
            if (!flow.current(id)) return;
            if (!valid()) { reset(null); return; }
            if (flow.receive(id,getCurrentInputConnection(),raw,cleaned,code)) { inMyStyle(); draw(); }
        });
    }
    private void updateLabel(long elapsedMs) {
        if (label == null) return;
        String tag = demoRun ? "Mock · " : "";
        switch (flow.state) {
            case RECORDING:
                if (asking) { long s = elapsedMs / 1000; if (!stopping) label.setText(String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)); }
                else if (demoRun) label.setText("Mock · Бичлэгийн туршилт, микрофон идэвхгүй");
                else if (stopping) label.setText("Бичлэгийг дуусгаж байна…");
                else { long s = elapsedMs / 1000; label.setText(String.format(Locale.ROOT, "%s · %d:%02d / 5:00", (speech != null && speech.here ? "Офлайн · " : "") + (ask != null ? "Юу хийх вэ?" : "Сонсож байна"), s / 60, s % 60)); }
                break;
            case PROCESSING: label.setText(asking ? "Бодож байна…" : tag + (speech != null && speech.here ? "Офлайн · " : "") + "Бичвэр болгож байна…"); break;
            case READY:
                label.setText(tag + (rewriting ? "Засаж байна…\n" : flow.warning.isEmpty() ? "" : flow.warning + "\n") + flow.draft);
                label.post(() -> {
                    if (label != null && label.getLayout() != null && flow.state == DraftFlow.State.READY)
                        label.scrollTo(0,Math.max(0,label.getLayout().getHeight()-label.getHeight()
                                +label.getPaddingTop()+label.getPaddingBottom()));
                });
                break;
            case ERROR: label.setText(tag + flow.error); break;
            default:
        }
    }
    /** Commits text only; never presses send/enter, so nothing is auto-sent to a chat. */
    private void insert() {
        InputConnection ic = getCurrentInputConnection();
        if (!valid()) { reset(null); return; }
        if (flow.insert(ic, value -> {
            CharSequence b = ic.getTextBeforeCursor(1,0); // keep a space between the old text and the new
            String gap = b != null && b.length() == 1 && !Character.isWhitespace(b.charAt(0)) ? " " : "";
            return valid() && ic == getCurrentInputConnection() && ic.commitText(gap + value,1);
        })) {
            dropSpeech(); demoRun = false;
            ignoreStartUntil = SystemClock.uptimeMillis() + android.view.ViewConfiguration.getDoubleTapTimeout();
            draw();
        }
        else if (label != null) label.setText("Оруулж чадсангүй. Бичвэрээ шалгана уу.\n"+flow.draft);
    }
}
