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
    private static final class Ask { final String text; Ask(String text) { this.text = text; } }
    private Ask ask; private String chosen = ""; private DraftFlow.Said earlier; // what "Зэв ээ, ..." may be about
    private boolean selecting; private long clipSeen; private String copied; // copied: null, or the label of a fresh copy
    private Words words = new Words(); private Snippets snippets = new Snippets();
    /** What the app in front is for, when the user wants the text to fit it. */
    private Apps.Kind place = Apps.Kind.OTHER;
    private DraftFlow.Said said; // the dictation just put into the field, while it can still be taken back
    private boolean demoRun, stopping, debuggable, rewriting;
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
    private LevelView levels; private Orb orb;
    private boolean voiceAllowed;
    private ZevUi ui; private String look = "";
    private Store store;
    private Account account;
    private final Typist typist = new Typist();
    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    // ---- life cycle ----

    @Override public void onCreate() {
        super.onCreate();
        debuggable = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        store = new Store(this); typist.style = Style.decode(store.secret("style")); typist.words = lexicon;
        typist.english = store.flag("english", false); typist.convert = store.flag("convert", false);
        if (lexicon == null) disk.execute(() -> {
            try {
                Lexicon loaded = Lexicon.load(getAssets().open("lexicon.tsv"), getAssets().open("chat.tsv"));
                new Handler(Looper.getMainLooper()).post(() -> { lexicon = typist.words = loaded; refresh(); });
            } catch (java.io.IOException e) { /* typing works without suggestions */ }
        });
        sfx = new Sfx(this);
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenOff,filter,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(screenOff,filter);
    }
    @Override public View onCreateInputView() {
        look = Skin.signature(store); ui = new ZevUi(this).wear(Skin.of(this));
        root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(ui.bg);
        if (ui.skin.background() != null) root.setBackground(ui.skin.background());
        panel = new LinearLayout(this); panel.setOrientation(LinearLayout.VERTICAL); panel.setPadding(dp(4),dp(4),dp(4),0);
        board = new KeyboardView(this, ui, this); board.layout = store.number("layout", 0);
        root.addView(panel); root.addView(board, new LinearLayout.LayoutParams(-1,-2));
        if (Build.VERSION.SDK_INT >= 30) root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(0,0,0,insets.getInsets(WindowInsets.Type.navigationBars()).bottom); return insets;
        });
        draw(); return root;
    }
    private static int faces = -1; // the age the emoji pages are for
    /** The full-screen landscape editor would hide the chat. */
    @Override public boolean onEvaluateFullscreenMode() { return false; }
    @Override public void onStartInput(EditorInfo info, boolean restarting) { super.onStartInput(info,restarting); reset(info); }
    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info,restarting);
        typist.learning = store.flag("learn", false); typist.style.start = age();
        typist.correct = store.flag("correct", true); typist.capitals = store.flag("capitals", true); typist.suggest = store.flag("suggest", true);
        if (ui != null && (!Skin.signature(store).equals(look) || ui.skin.theme == null && ui.skin.photo == null && ui.dark != ZevUi.night(this))) setInputView(onCreateInputView()); // the look was changed
        int years = store.number("age", 0); if (faces != years) { android.graphics.Paint see = new android.graphics.Paint(); try { Keys.EMOJI = Keys.pages(new java.io.InputStreamReader(getAssets().open("emoji.tsv"), java.nio.charset.StandardCharsets.UTF_8), years, s -> s.codePointCount(0, s.length()) > 3 || see.hasGlyph(s)); faces = years; } catch (java.io.IOException e) { /* the one page */ } }
        if (store.flag("wipe", false)) { store.remove("wipe"); store.remove("style"); typist.style = new Style(); }
        account = account(); words = Words.decode(store.secret("words")); snippets = Snippets.decode(store.secret("snippets")); place = place(info); board.appear();
        board.haptics = store.flag("haptics", true); sfx.on = store.flag("sounds", true);
        reset(info);
    }
    @Override public void onFinishInputView(boolean finishingInput) { save(); reset(null); super.onFinishInputView(finishingInput); }
    @Override public void onFinishInput() { reset(null); super.onFinishInput(); }
    @Override public void onWindowHidden() { reset(null); super.onWindowHidden(); }
    @Override public void onUnbindInput() { reset(null); super.onUnbindInput(); }
    @Override public void onDestroy() {
        unregisterReceiver(screenOff);
        root = null; reset(null); network.shutdownNow(); disk.shutdown(); sfx.release(); super.onDestroy();
    }
    @Override public void onUpdateSelection(int a, int b, int start, int end, int c, int d) {
        super.onUpdateSelection(a,b,start,end,c,d);
        if (start == 0 && end == 0) typist.fieldChanged();
        if (said != null && !rewriting && !standing(getCurrentInputConnection())) { said = null; draw(); } // sent, or the cursor went elsewhere
        boolean now = start != end; if (now != selecting || copied != null) { selecting = now; if (flow.state == DraftFlow.State.IDLE) draw(); }
        refresh();
    }
    private void save() {
        if (!typist.learning || !typist.assist) return;
        String habits = typist.style.encode();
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
    /** Any field change, hide, lock or screen-off drops recording, request and preview. */
    private void reset(EditorInfo info) {
        stopWork(); if (said != null && (info == null || !standing(getCurrentInputConnection()))) said = null;
        if (board != null) board.stop();
        boolean sameField = info != null && editor != null && info.fieldId == editor.fieldId && info.inputType == editor.inputType && String.valueOf(info.packageName).equals(String.valueOf(editor.packageName));
        editor = info; if (!sameField) selecting = false;
        InputConnection ic = info == null ? null : getCurrentInputConnection();
        boolean safe = ic != null && safe(info);
        voiceAllowed = safe && unlocked();
        flow.bind(voiceAllowed ? ic : null);
        if (ic == null) { typist.bind(null); typist.assist = false; }
        else {
            typist.assist = safe && !literal(info); typist.bind(field(ic));
            typist.autoCapital = (info.inputType & (InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE)) != 0;
            if (board != null && !sameField) {
                int kind = info.inputType & InputType.TYPE_MASK_CLASS;
                boolean digits = kind == InputType.TYPE_CLASS_NUMBER || kind == InputType.TYPE_CLASS_PHONE || kind == InputType.TYPE_CLASS_DATETIME;
                board.page = digits ? Keys.Page.NUMBERS : letters();
                board.capsLock = false;
            }
        }
        draw();
    }
    private Keys.Page letters() { return typist.english || !safe(editor) || literal(editor) ? Keys.Page.EN : Keys.Page.MN; }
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
        ask = null; answer = null; chosen = ""; earlier = null; demoRun = false; stopping = false; rewriting = false;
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
        int value = type & InputType.TYPE_MASK_VARIATION;
        return value != InputType.TYPE_TEXT_VARIATION_PASSWORD &&
               value != InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD &&
               value != InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD &&
               (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0;
    }
    /** Addresses are typed letter by letter. */
    private static boolean literal(EditorInfo info) {
        int value = info == null ? 0 : info.inputType & InputType.TYPE_MASK_VARIATION;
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
    private void refresh() {
        if (board == null) return;
        boolean idle = flow.state == DraftFlow.State.IDLE;
        if (!board.capsLock && lastShift == 0) board.shift = idle && typist.capital();
        board.english = typist.english; board.convert = typist.convert; board.convertible = typist.correct; board.micOn = voiceAllowed;
        board.stripVisible = typist.assist && idle && said == null; board.password = editor != null && !safe(editor);
        board.show(idle ? typist.suggestions() : java.util.Collections.<Typist.Suggestion>emptyList());
    }
    @Override public void key(Keys.Key key, String text) {
        long now = SystemClock.uptimeMillis();
        if (key.kind == Keys.Kind.TEXT || key.kind == Keys.Kind.SPACE || key.kind == Keys.Kind.RETURN || key.kind == Keys.Kind.DELETE) keep(); // typing on means the text is fine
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
                int n = Keys.EMOJI.length;
                if (board.page != Keys.Page.EMOJI) board.page = Keys.Page.EMOJI;
                else board.emoji = (board.emoji + (key.text.equals("‹") ? n - 1 : 1)) % n;
                board.relayout(); return;
            case LANGUAGE:
                typist.english = !board.latin(); store.set("english", typist.english);
                board.page = typist.english ? Keys.Page.EN : Keys.Page.MN; board.capsLock = false; lastShift = 0;
                board.requestLayout(); refresh(); board.relayout(); return;
            case DELETE: erase(); break;
            case SPACE:
                if (ready(" ")) break;
                typist.space(now - lastSpace < 600); lastSpace = now;
                if (board.page == Keys.Page.NUMBERS || board.page == Keys.Page.MORE) if (safe(editor)) { board.page = letters(); board.relayout(); }
                break;
            case RETURN: if (!ready("\n")) typist.type("\n"); break; // a line break only; the app's own button sends
            default: if (!ready(text)) { if (board.page == Keys.Page.EMOJI) typist.sign(text); else typist.type(text); }
        }
        if (key.kind != Keys.Kind.SPACE) lastSpace = 0;
        lastShift = 0;
        if (copied != null) draw(); else refresh(); // the user writes: no longer an answer to what they copied
    }
    /** While a dictated draft is open, keys edit the draft. True when the key was used or must be ignored. */
    private boolean ready(String text) {
        if (flow.state == DraftFlow.State.IDLE) return false;
        if (flow.state == DraftFlow.State.READY) { flow.append(text); updateLabel(0); }
        return true;
    }
    private void erase() {
        if (flow.state == DraftFlow.State.READY) { flow.erase(); updateLabel(0); return; }
        InputConnection ic = getCurrentInputConnection();
        if (flow.state != DraftFlow.State.IDLE || ic == null) return;
        CharSequence selection = ic.getSelectedText(0);
        if (selection != null && selection.length() > 0) { typist.forget(); ic.commitText("",1); }
        else if (!typist.delete()) {
            CharSequence last = ic.getTextBeforeCursor(1,0); // ❤️ is two code points but one picture
            ic.deleteSurroundingTextInCodePoints("\ufe0f".contentEquals(last == null ? "" : last) ? 2 : 1, 0);
        }
        typist.cleared(); // deleting is not sending
    }
    @Override public void deleteWord() {
        keep();
        InputConnection ic = getCurrentInputConnection();
        if (flow.state != DraftFlow.State.IDLE || ic == null) { erase(); return; }
        CharSequence s = ic.getTextBeforeCursor(64,0); int n = s == null ? 0 : s.length(), i = n;
        while (i > 0 && Character.isWhitespace(s.charAt(i-1))) i--;
        while (i > 0 && !Character.isWhitespace(s.charAt(i-1))) i--;
        typist.forget(); typist.cleared(); ic.deleteSurroundingText(Math.max(1,n-i),0); refresh();
    }
    @Override public void moveCursor(int steps) {
        InputConnection ic = getCurrentInputConnection();
        ExtractedText t = flow.state != DraftFlow.State.IDLE || ic == null ? null : ic.getExtractedText(new ExtractedTextRequest(),0);
        if (t == null || t.text == null) return;
        int at = Math.max(0, Math.min(t.text.length(), t.selectionEnd + steps));
        if (at > 0 && at < t.text.length() && Character.isLowSurrogate(t.text.charAt(at))) at += steps > 0 ? 1 : -1;
        typist.forget(); ic.setSelection(t.startOffset + at, t.startOffset + at);
    }
    @Override public void suggestion(String text) { typist.pick(text); lastShift = 0; lastSpace = 0; refresh(); }
    @Override public void toggleConvert() { typist.convert = !typist.convert; store.set("convert", typist.convert); refresh(); }
    @Override public void pickKeyboard() { cancel(); getSystemService(InputMethodManager.class).showInputMethodPicker(); }
    @Override public void mic() { startVoice(null); }
    @Override public void tapped(boolean low) { sfx.play(low ? sfx.low : sfx.key); }

    // ---- voice panel ----

    private LinearLayout row() { LinearLayout row = new LinearLayout(this); panel.addView(row); return row; }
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
    private void draw() {
        if (root == null) return;
        generation++;
        label = null; levels = null; orb = null;
        panel.removeAllViews();
        boolean qa = debuggable && store.flag("qa", false), idle = flow.state == DraftFlow.State.IDLE;
        String selection = voiceAllowed && idle && said == null && selecting && server() ? selection() : "";
        copied = voiceAllowed && idle && !qa && said == null && selection.isEmpty() && server() ? freshCopy() : null;
        panel.setVisibility(voiceAllowed && (!idle || qa || said != null || answer != null || !selection.isEmpty() || copied != null) ? View.VISIBLE : View.GONE);
        if (voiceAllowed && idle && qa) {
            LinearLayout demo = row();
            action(demo,"Жишээ","QA жишээ бичвэр, микрофонгүй",1,false,this::startDemo);
            action(demo,scenario.title,"Жишээний төлөв солих · "+scenario.title,1,false,() -> { scenario = scenario.next(); draw(); });
        } else if (voiceAllowed && idle && answer != null) {
            TextView says = ui.text(answer, 16, ui.fg, false); says.setPadding(dp(16),dp(12),dp(16),dp(12)); says.setLineSpacing(0, 1.15f); says.setMaxLines(7); says.setMovementMethod(new android.text.method.ScrollingMovementMethod());
            says.setBackground(ui.shape(ui.panel,18,false)); says.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); LinearLayout.LayoutParams room = new LinearLayout.LayoutParams(-1,-2); room.setMargins(0,0,0,dp(4)); panel.addView(says, room);
            LinearLayout under = row(); action(under,"Оруулах","Хариултыг талбарт оруулах",1,true,this::putAnswer); action(under,"Хаах","Хариултыг хаах",1,false,() -> { answer = null; draw(); });
        } else if (voiceAllowed && idle && said != null) {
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
        } else if (copied != null) {
            LinearLayout reply = row();
            action(reply,"Хуулсан мессежид хариу бичих","Хуулсан мессежийг уншаад, таны хэлснээр хариу бичнэ",3,true,this::answerCopied);
            action(reply,"✕","Нуух",.6f,false,() -> { clipSeen = clipTime(); draw(); });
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
                    if ("permission_denied".equals(flow.errorCode))
                        action(actions,"Зөвшөөрөл өгөх","Микрофоны зөвшөөрлийн тохиргоо нээх",1.6f,true,() -> openSetup(SetupActivity.EXTRA_FOCUS_MIC));
                    else if ("unauthorized".equals(flow.errorCode))
                        action(actions,"Нэвтрэх","Zev Voice апп нээж нэвтрэх",1.6f,true,() -> openSetup(SetupActivity.EXTRA_FOCUS_ACCOUNT));
                    else if (more() != null)
                        action(actions,more()+" үзэх","Багц, үнийг хөтчөөр нээх",1.6f,true,this::openPlans);
                    else if (speech != null && DraftFlow.retryable(flow.errorCode))
                        action(actions,"Дахин илгээх","Ижил бичлэгийг дахин илгээх",1.6f,true,this::retry);
                    else if (!"not_configured".equals(flow.errorCode) && !"insecure_url".equals(flow.errorCode) && !"quota_exceeded".equals(flow.errorCode) && !"plan_required".equals(flow.errorCode))
                        action(actions,"Дахин бичих","Шинээр бичиж эхлэх",1.6f,true,demoRun ? this::startDemo : () -> startVoice(null));
                    break;
                default:
            }
            action(actions,flow.state==DraftFlow.State.READY?"✕":"Цуцлах","Цуцлах",flow.state==DraftFlow.State.READY?.6f:1,false,this::cancel);
            updateLabel(0);
            }
        }
        boolean stage = panel.getVisibility() == View.VISIBLE && orb != null;
        ViewGroup.LayoutParams room = panel.getLayoutParams(); room.height = stage && board != null ? board.fullHeight() : ViewGroup.LayoutParams.WRAP_CONTENT; panel.setLayoutParams(room);
        if (board != null) board.setVisibility(stage ? View.GONE : View.VISIBLE);
        refresh();
        if (board != null) { board.requestLayout(); board.relayout(); }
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
    /** The words as they are spoken, on the keyboard. They go into the field only when the speech is over. */
    private String saying = "";
    private void saying(String text) {
        if (label == null || flow.state != DraftFlow.State.RECORDING || stopping || ask != null || text.isEmpty()) return;
        String all = words.apply(text); saying = all.length() > 90 ? "…" + all.substring(all.length() - 88).replaceFirst("^\\S*\\s", "") : all; label.setText(saying);
    }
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
            if (flow.insert(ic, value -> ic.commitText(now.whole(),1))) { said = now; dropSpeech(); typist.forget(); }
        }
        draw();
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
                else { draw(); if (r.cleaned == null) toast(task.equals("natural") ? "Цэгцэлж чадсангүй. Бичвэр хэвээр" : "Орчуулж чадсангүй. Бичвэр хэвээр"); }
            });
        });
    }
    // ---- what Zev does with a text the user chose ----

    private boolean server() { return !SystemDictation.enabled(this) && AsrClient.check(baseUrl(), debuggable) == null; }
    private String selection() { InputConnection ic = getCurrentInputConnection(); CharSequence s = ic == null ? null : ic.getSelectedText(0); return s == null || s.toString().trim().isEmpty() ? "" : s.toString(); }
    /** The time of the last copy, without reading what was copied. */
    private long clipTime() {
        android.content.ClipDescription d = getSystemService(android.content.ClipboardManager.class).getPrimaryClipDescription();
        if (d == null || !d.hasMimeType("text/*") || Build.VERSION.SDK_INT >= 33 && d.getExtras() != null && d.getExtras().getBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE)) return 0;
        return d.getTimestamp();
    }
    /** Offered only in an empty field, for three minutes after a copy. What was copied is read only after the tap. */
    private String freshCopy() {
        InputConnection ic = getCurrentInputConnection(); CharSequence b = ic == null ? "x" : ic.getTextBeforeCursor(1,0), a = ic == null ? "x" : ic.getTextAfterCursor(1,0);
        if (!store.flag("copied", true) || b != null && b.length() > 0 || a != null && a.length() > 0) return null;
        long at = clipTime(), age = System.currentTimeMillis() - at; return at != 0 && at != clipSeen && age >= 0 && age < 180_000 ? "" : null;
    }
    private void answerCopied() {
        clipSeen = clipTime(); android.content.ClipData c = getSystemService(android.content.ClipboardManager.class).getPrimaryClip();
        CharSequence s = c == null || c.getItemCount() == 0 ? null : c.getItemAt(0).coerceToText(this);
        if (s == null || s.toString().trim().isEmpty()) { draw(); return; }
        startVoice(new Ask(s.toString()));
    }
    /** What Zev wrote takes the place of what it was about; otherwise it goes in at the cursor. It can be taken back. */
    private boolean place(InputConnection ic, String text, String about, DraftFlow.Said before) {
        DraftFlow.Said now; int drop = 0;
        if (!about.isEmpty() && about.equals(selection())) now = new DraftFlow.Said("", text, text, "", about);
        else if (before != null && about.equals(before.text) && before.stands(ic.getTextBeforeCursor(before.whole().length(),0))) { drop = before.whole().length(); now = new DraftFlow.Said(before.gap, text, text, "", before.text); }
        else { CharSequence b = ic.getTextBeforeCursor(1,0); now = new DraftFlow.Said(b != null && b.length() == 1 && !Character.isWhitespace(b.charAt(0)) ? " " : "", text, text, ""); }
        ic.beginBatchEdit(); if (drop > 0) ic.deleteSurroundingText(drop,0); boolean done = ic.commitText(now.whole(),1); ic.endBatchEdit();
        if (done) { said = now; typist.forget(); } return done;
    }
    private void rewriteSelection(String text, String task) {
        if (rewriting) return;
        if (text.codePointCount(0, text.length()) > 2000) { toast("Хэт урт байна. 2000 тэмдэгт хүртэл сонгоорой"); return; }
        AsrClient client = client(); request = client; rewriting = true; draw();
        network.execute(() -> {
            AsrClient.Result r = client.rewrite(text, task); store.usage(client.usage);
            handler.post(() -> {
                if (request != client) return;
                request = null; rewriting = false;
                if (!valid()) { reset(null); return; }
                if (r.cleaned == null || !text.equals(selection())) toast("unauthorized".equals(r.code) ? "Эхлээд нэвтэрнэ үү" : "Болсонгүй. Бичвэр хэвээр"); else place(getCurrentInputConnection(), r.cleaned, text, null);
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
    /** Microphone starts only from this tap. Permission is never requested from the keyboard itself. */
    private void startVoice(Ask about) {
        if (!beginAllowed()) return;
        InputConnection ic = getCurrentInputConnection();
        DraftFlow.Said before = standing(ic) ? said : null; String selection = selection(); said = null;
        if (SystemDictation.enabled(this)) { startSystemVoice(ic); return; }
        String config = AsrClient.check(baseUrl(), debuggable);
        if (config == null && ((account != null && !account.signedIn()) || (TeamAuth.enabled(this) && (account == null || !account.configured())))) config = "unauthorized";
        if (config != null) { flow.refuse(ic, config); draw(); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            flow.refuse(ic, "permission_denied"); draw(); return;
        }
        if (!flow.start(ic)) return;
        dropSpeech(); saying = ""; answer = null; demoRun = false; stopping = false; ask = about; chosen = selection; earlier = before;
        draw();
        Account a = account; String base = baseUrl(), names = words.names(); boolean tidy = place == Apps.Kind.WORK && about == null;
        speech = new Speech(() -> { AsrClient c = new AsrClient(base, 10_000, 30_000, debuggable, a); c.words = names; c.tidy = tidy; return c; }, t -> handler.post(() -> saying(t))); // connects while the start sound plays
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
            public void finished() {
                if (flow.state != DraftFlow.State.RECORDING || demoRun) return;
                if (!valid()) { reset(null); return; }
                if (speaking == null || !speaking.end()) { dropSpeech(); stopping = false; if (flow.refuse(getCurrentInputConnection(), "empty_result")) draw(); return; }
                long id = flow.process();
                if (id < 0) return;
                stopping = false;
                draw();
                send(id, speaking);
            }
            public void failed(String code) {
                if (flow.state != DraftFlow.State.RECORDING || demoRun) return;
                dropSpeech(); stopping = false;
                if (flow.refuse(getCurrentInputConnection(), code)) draw();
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
        if (done) { said = new DraftFlow.Said("", text, text, "", was); typist.forget(); } return done;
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
    private void send(long id, Speech speaking) {
        Ask about = ask; DraftFlow.Said before = earlier; String selection = chosen; AsrClient client = client(); client.manner = typist.style.manner(); client.talk = SystemClock.elapsedRealtime() - talked < 300_000 ? new ArrayList<>(talk) : new ArrayList<>(); String field = field();
        network.execute(() -> {
            AsrClient.Result heard = speaking.answer(); String told = heard.raw == null ? null : about != null ? heard.raw : Speech.told(heard.raw);
            String text = about != null ? about.text : !selection.isEmpty() ? selection : before != null ? before.text : "";
            Orders order = told == null ? null : Orders.of(told);
            AsrClient.Result first = told == null || order != null ? null : edit(client, text, told);
            // "Make it gentler" with nothing chosen: "it" is what stands in the field.
            boolean whole = first != null && text.isEmpty() && !field.isEmpty() && "no_selection".equals(first.code);
            AsrClient.Result made = whole ? edit(client, field, told) : first; String over = whole && !made.fresh ? field : text;
            disk.execute(this::news); store.usage(speaking.usage()); store.usage(client.usage); if (Lists.due(store)) disk.execute(() -> Lists.sync(store, client()::lists));
            handler.post(() -> {
                if (speech != speaking || !flow.current(id)) return;
                if (!valid()) { reset(null); return; }
                InputConnection ic = getCurrentInputConnection();
                if (order != null) { flow.cancel(); dropSpeech(); obey(order, ic, selection, before); draw(); return; }
                if (made != null && made.answer && made.cleaned != null) { flow.cancel(); dropSpeech(); answered(told, made.cleaned); return; }
                if (made == null) {
                    if (flow.receive(id, ic, words.apply(snippets.mark(heard.raw)), words.apply(snippets.mark(heard.cleaned)), heard.code)) { boolean good = flow.state == DraftFlow.State.READY; arrived(); if (good) { sfx.play(sfx.ready); if (label != null && flow.warning.isEmpty()) Reveal.show(label, flow.draft); } }
                } else if (made.cleaned == null) { if (flow.fail(id, made.code == null ? "edit_failed" : made.code)) draw(); }
                else if (flow.told(id, ic, made.cleaned)) {
                    if (!store.flag("direct", true)) { if ("check_meaning".equals(made.code)) flow.warning = "Тоо, утгаа шалгаарай"; }
                    else if (flow.insert(ic, value -> whole && !over.isEmpty() ? replaceField(ic, value, over) : place(ic, value, over, before))) { dropSpeech(); if ("check_meaning".equals(made.code)) toast("Тоо, утгаа шалгаарай"); }
                    draw(); sfx.play(sfx.ready);
                }
            });
        });
    }
    /** Zev's answer, above the keys until the user closes it, puts it in or types on. The last few stay in memory for five
     *  minutes, so that "and how high is it?" works. */
    private String answer; private long talked; private final List<String[]> talk = new ArrayList<>();
    private void answered(String asked, String text) {
        if (SystemClock.elapsedRealtime() - talked > 300_000) talk.clear(); talk.add(new String[]{asked.length() > 500 ? asked.substring(0, 500) : asked, text}); while (talk.size() > 4) talk.remove(0);
        talked = SystemClock.elapsedRealtime(); answer = text; draw(); sfx.play(sfx.ready);
    }
    private void putAnswer() {
        InputConnection ic = getCurrentInputConnection(); String text = answer; answer = null; if (ic == null || text == null || !valid()) { draw(); return; }
        place(ic, text, "", null); draw();
    }
    /** What needs no server: "Зэв ээ, буцаа". About the selected text, what was said last, or everything in the field. */
    private void obey(Orders order, InputConnection ic, String selection, DraftFlow.Said before) {
        said = before; boolean stands = standing(ic), chosen = !selection.isEmpty() && selection.equals(selection()); said = null;
        switch (order.kind) {
            case UNDO: if (stands) { said = before; takeBack(); toast("Буцаалаа"); } else toast("Буцаах зүйл алга"); break;
            case CLEAR: {
                String all = chosen ? selection : field(); if (all.isEmpty()) { toast("Устгах бичвэр алга"); break; }
                CharSequence b = ic.getTextBeforeCursor(2100,0); ic.beginBatchEdit(); if (chosen) ic.commitText("",1); else { int n = b == null ? 0 : b.length(); ic.deleteSurroundingText(n, all.length() - n); } ic.endBatchEdit();
                CharSequence left = ic.getTextBeforeCursor(20,0); said = new DraftFlow.Said("", "", left == null ? "" : left.toString(), "", all); typist.forget(); break;
            }
            case LATIN: case CYRILLIC: {
                boolean latin = order.kind == Orders.Kind.LATIN; String old = chosen ? selection : stands ? before.text : field();
                String now = old.isEmpty() ? null : latin ? Translit.toLatin(old, typist.style) : typist.words == null ? null : typist.words.mongolian(old);
                if (now == null || now.equals(old)) { toast("Солих үг олдсонгүй"); said = stands ? before : null; break; }
                if (chosen || stands) place(ic, now, old, stands ? before : null); else replaceField(ic, now, old); break;
            }
            case REMEMBER: {
                Snippets all = Snippets.decode(store.secret("snippets")); if (!all.add(order.say, order.write) || !store.secret("snippets", all.encode())) { toast("Санаж чадсангүй"); break; }
                snippets = all; store.number("synced", 0, false); toast("Санлаа: " + order.say); if (Lists.due(store)) disk.execute(() -> Lists.sync(store, client()::lists)); break;
            }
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
                else if (r.cleaned == null) flow.warning = task.equals("natural") ? "Цэгцэлж чадсангүй. Бичвэр хэвээр" : "Орчуулж чадсангүй. Бичвэр хэвээр";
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
        boolean zev = "plan_required".equals(flow.errorCode); if (!zev && !"quota_exceeded".equals(flow.errorCode)) return null;
        Usage u = store.usage(); return zev || u == null ? "Plus" : u.next();
    }
    private void openPlans() {
        cancel();
        try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Updater.PLANS)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (android.content.ActivityNotFoundException e) { /* no browser */ }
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
                if (demoRun) label.setText("Mock · Бичлэгийн туршилт, микрофон идэвхгүй");
                else if (stopping) label.setText("Бичлэгийг дуусгаж байна…");
                else if (!saying.isEmpty()) label.setText(saying);
                else { long s = elapsedMs / 1000; label.setText(String.format(Locale.ROOT, "%s · %d:%02d / 5:00", ask != null ? "Юу хийх вэ?" : "Сонсож байна", s / 60, s % 60)); }
                break;
            case PROCESSING: label.setText(tag + "Бичвэр болгож байна…"); break;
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
