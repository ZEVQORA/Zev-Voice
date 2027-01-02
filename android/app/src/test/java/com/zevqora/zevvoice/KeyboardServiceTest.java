package com.zevqora.zevvoice;

import static org.junit.Assert.*;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.text.InputType;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.EditText;
import android.widget.LinearLayout;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/**
 * Real service, real views, real touches, simulated Android (Robolectric). Pictures go to
 * app/build/screens. This is not a phone: feel, latency and other apps still need a device.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w393dp-h851dp-420dpi")
public class KeyboardServiceTest {
    private ZevKeyboard service; private EditText field; private InputConnection connection; private View root; private KeyboardView board;

    @Before public void open() throws Exception { open(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, 0); }
    private void open(int type, int options) throws Exception {
        service = Robolectric.setupService(ZevKeyboard.class);
        field = new EditText(RuntimeEnvironment.getApplication()); field.setInputType(type);
        EditorInfo info = new EditorInfo(); info.inputType = type; info.imeOptions = options; info.packageName = "chat"; info.fieldId = 1;
        connection = new BaseInputConnection(field, true) { @Override public android.text.Editable getEditable() { return field.getText(); }
            @Override public boolean performEditorAction(int a) { pressed.add(a); return true; } @Override public boolean sendKeyEvent(android.view.KeyEvent e) { throw new AssertionError("a key was pressed for the user"); } };
        set(android.inputmethodservice.InputMethodService.class, "mInputConnection", connection);
        set(android.inputmethodservice.InputMethodService.class, "mStartedInputConnection", connection);
        set(android.inputmethodservice.InputMethodService.class, "mInputEditorInfo", info);
        if (new Store(service).number("agreed", 0) == 0) new Store(service).number("agreed", 1, true); // said on the page about the microphone
        root = service.onCreateInputView(); board = (KeyboardView) get("board");
        for (int i = 0; i < 100 && get("lexicon") == null; i++) { Thread.sleep(50); Shadows.shadowOf(Looper.getMainLooper()).idle(); }
        assertNotNull("word list loads from assets", get("lexicon"));
        service.onStartInputView(info, false); layout();
    }
    private void set(Class<?> c, String name, Object v) throws Exception { Field f = c.getDeclaredField(name); f.setAccessible(true); f.set(service, v); }
    private Object get(String name) throws Exception { Field f = ZevKeyboard.class.getDeclaredField(name); f.setAccessible(true); return f.get(service); }
    private void layout() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        int w = root.getResources().getDisplayMetrics().widthPixels;
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        root.layout(0, 0, w, root.getMeasuredHeight());
    }
    private float[] at(Keys.Kind kind, String text) throws Exception {
        Field f = KeyboardView.class.getDeclaredField("keys"); f.setAccessible(true);
        for (Object o : (java.util.List<?>) f.get(board)) { Keys.Key k = (Keys.Key) o; if (k.kind == kind && (text == null || k.text.equals(text))) return new float[]{(k.left + k.right) / 2, (k.top + k.bottom) / 2}; }
        throw new AssertionError(kind + " " + text);
    }
    private void touch(int action, float[] p) { MotionEvent e = MotionEvent.obtain(0, 0, action, p[0], p[1], 0); board.dispatchTouchEvent(e); e.recycle(); }
    private void tap(float[] p) { touch(MotionEvent.ACTION_DOWN, p); touch(MotionEvent.ACTION_UP, p); layout(); }
    private void type(String s) throws Exception { for (char c : s.toCharArray()) { if (c == ' ') { tap(at(Keys.Kind.SPACE, null)); Robolectric.getForegroundThreadScheduler().advanceBy(1, TimeUnit.SECONDS); } else tap(at(Keys.Kind.TEXT, String.valueOf(c))); } }
    private String text() { return field.getText().toString(); }
    private void shoot(String name) throws Exception {
        Bitmap b = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888); Canvas canvas = new Canvas(b); canvas.drawColor(new ZevUi(root.getContext()).bg); root.draw(canvas);
        File f = new File("build/screens/" + name + ".png"); f.getParentFile().mkdirs();
        try (FileOutputStream o = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }

    /** The letters look for an emoji; nothing of the word reaches the field. */
    @Test public void emojiByAWord() throws Exception {
        type("сайн "); tap(at(Keys.Kind.EMOJI, "😊")); layout(); shoot("emoji-line"); service.hunt(); layout(); assertTrue("what was used last, before a word is written", board.found.size() > 3); shoot("hunt-empty");
        for (char c : "зүрх".toCharArray()) tap(at(Keys.Kind.TEXT, String.valueOf(c))); assertEquals("Сайн ", text()); assertEquals("❤️", board.found.get(0)); settle(); shoot("hunt");
        tap(at(Keys.Kind.RETURN, null)); assertEquals("Сайн ❤️", text()); service.found(board.found.get(1)); assertEquals("Сайн ❤️💔", text());
        for (int i = 0; i < 4; i++) tap(at(Keys.Kind.DELETE, null)); assertEquals("", board.hunt); assertEquals("Сайн ❤️💔", text());
        for (char c : "ййй".toCharArray()) tap(at(Keys.Kind.TEXT, String.valueOf(c))); assertTrue(board.found.isEmpty()); settle(); shoot("hunt-none");
        service.hunted(); layout(); assertNull(board.hunt); type("а"); assertEquals("Сайн ❤️💔а", text());
        tap(at(Keys.Kind.LANGUAGE, null)); tap(at(Keys.Kind.EMOJI, "😊")); service.hunt(); layout(); for (char c : "mori".toCharArray()) tap(at(Keys.Kind.TEXT, String.valueOf(c))); assertEquals("🐎", board.found.get(0)); settle(); shoot("hunt-latin");
        for (int i = 0; i < 5; i++) tap(at(Keys.Kind.DELETE, null)); assertNull("one more closes it", board.hunt); assertEquals("Сайн ❤️💔а", text());
    }
    @Test public void heightAndOffItsPlace() throws Exception {
        Store s = new Store(root.getContext()); int usual = board.getHeight(); s.number("tall", 0, true); again(); int low = board.getHeight(); s.number("tall", 2, true); again(); assertTrue(low < usual && usual < board.getHeight()); type("сайн"); assertEquals("Сайн", text()); shoot("tall");
        s.number("tall", 1, true); s.set("loose", true); again(); assertTrue(root instanceof Loose); settle(); type(" уу"); assertEquals("Сайн уу", text());
        android.graphics.Rect r = ((Loose) root).where(); assertTrue("beside the keys the app is touched", r.width() < root.getWidth() && r.height() < root.getHeight() / 2 && r.bottom <= root.getHeight()); shoot("loose");
        s.set("loose", false); again(); assertFalse(root instanceof Loose);
    }
    @Test public void mongolianTyping() throws Exception {
        assertTrue("capital at the start", board.shift);
        type("сайн байн"); assertEquals("Сайн байн", text()); shoot("mn-suggestions");
        touch(MotionEvent.ACTION_DOWN, at(Keys.Kind.TEXT, "ш")); Shadows.shadowOf(Looper.getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS); shoot("mn-long-press");
        touch(MotionEvent.ACTION_UP, at(Keys.Kind.TEXT, "ш")); assertEquals("Сайн байнщ", text());
        tap(at(Keys.Kind.DELETE, null)); assertEquals("Сайн байн", text());
    }
    @Test public void latinMongolian() throws Exception {
        tap(at(Keys.Kind.LANGUAGE, null)); assertEquals(Keys.Page.EN, board.page);
        type("sain bna uu zugeer"); assertEquals("Sain bna uu zugeer", text()); shoot("en-latin");
        service.toggleConvert(); layout(); type(" medku"); shoot("en-convert"); type(" ");
        assertEquals("Sain bna uu зүгээр мэдэхгүй ", text());
        tap(at(Keys.Kind.DELETE, null)); assertEquals("Sain bna uu зүгээр medku ", text());
    }
    @Test public void popupAndPages() throws Exception {
        touch(MotionEvent.ACTION_DOWN, at(Keys.Kind.TEXT, "р")); shoot("mn-popup"); touch(MotionEvent.ACTION_CANCEL, at(Keys.Kind.TEXT, "р"));
        tap(at(Keys.Kind.PAGE, "123")); assertEquals(Keys.Page.NUMBERS, board.page); shoot("numbers");
        tap(at(Keys.Kind.PAGE, "#+=")); assertEquals(Keys.Page.MORE, board.page); tap(at(Keys.Kind.PAGE, "АБВ")); assertEquals(Keys.Page.MN, board.page);
        tap(at(Keys.Kind.EMOJI, "😊")); layout(); tap(at(Keys.Kind.TEXT, "😂")); tap(at(Keys.Kind.TEXT, "❤️")); assertEquals("😂❤️", text()); shoot("emoji");
        tap(at(Keys.Kind.DELETE, null)); assertEquals("😂", text()); tap(at(Keys.Kind.DELETE, null)); assertEquals("", text());
    }
    /** A sum on the number page: its answer stands above the keys and goes in after a tap, not before. */
    @Test public void sumOnTheKeys() throws Exception {
        tap(at(Keys.Kind.PAGE, "123")); type("3"); tap(at(Keys.Kind.PAGE, "#+=")); type("*"); tap(at(Keys.Kind.PAGE, "123")); type("4500"); tap(at(Keys.Kind.PAGE, "#+=")); type("=");
        assertEquals("3*4500=", text()); settle(); shoot("sum"); tap(new float[]{board.getWidth() / 2f, 20}); assertEquals("3*4500=13500 ", text());
    }
    /** All emoji: a finger scrolls them, a key goes to a group, and the one used last stands first the next time. */
    @Test public void everyEmoji() throws Exception {
        tap(at(Keys.Kind.EMOJI, "😊")); layout(); float d = root.getResources().getDisplayMetrics().density; float[] p = at(Keys.Kind.TEXT, "😂");
        touch(MotionEvent.ACTION_DOWN, p); for (int i = 1; i < 9; i++) touch(MotionEvent.ACTION_MOVE, new float[]{p[0], p[1] - i * 20 * d}); touch(MotionEvent.ACTION_UP, new float[]{p[0], p[1] - 160 * d}); layout();
        assertEquals("scrolling types nothing", "", text()); shoot("emoji-people");
        tap(at(Keys.Kind.EMOJI, "🏁")); Shadows.shadowOf(Looper.getMainLooper()).idleFor(600, TimeUnit.MILLISECONDS); board.computeScroll(); layout(); shoot("emoji-flags");
        board.emoji(0); board.page = Keys.Page.MN; board.emoji(4); layout(); tap(at(Keys.Kind.TEXT, "🏆")); assertEquals("🏆", text());
        tap(at(Keys.Kind.PAGE, "АБВ")); tap(at(Keys.Kind.EMOJI, "😊")); layout(); assertEquals("🏆", Keys.EMOJI[0][0]); tap(at(Keys.Kind.TEXT, "🏆")); assertEquals("🏆🏆", text()); shoot("emoji-recent");
        tap(at(Keys.Kind.DELETE, null)); assertEquals("🏆", text());
    }
    /** The three fonts, and the look a Samsung has before its owner chose one. */
    @Test public void fonts() throws Exception {
        Store s = new Store(service); type("сайн"); shoot("font-0"); for (int i = 1; i < 3; i++) { s.number("font", i, true); again(); type("а"); shoot("font-" + i); } s.number("font", 0, true);
        String was = android.os.Build.MANUFACTURER; org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build.class, "MANUFACTURER", "samsung"); s.remove("make");
        try { assertEquals(Keys.SAMSUNG, Skin.of(service).make); s.number("make", 0, true); assertEquals("what they chose stays", Keys.ZEV, Skin.of(service).make); } finally { org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build.class, "MANUFACTURER", was); s.remove("make"); }
    }
    @Test public void slidingOnSpaceMovesTheCursor() throws Exception {
        type("сайн"); float[] p = at(Keys.Kind.SPACE, null); float d = root.getResources().getDisplayMetrics().density;
        touch(MotionEvent.ACTION_DOWN, p); touch(MotionEvent.ACTION_MOVE, new float[]{p[0] - 26 * d, p[1]}); touch(MotionEvent.ACTION_MOVE, new float[]{p[0] - 45 * d, p[1]}); touch(MotionEvent.ACTION_UP, new float[]{p[0] - 45 * d, p[1]});
        assertEquals("Сайн", text()); // no space typed
    }
    /** A finger that goes from letter to letter without lifting, twelve points between two of them. */
    private void slide(String word, String shot) throws Exception {
        float[] from = at(Keys.Kind.TEXT, word.substring(0, 1)); touch(MotionEvent.ACTION_DOWN, from);
        for (int i = 1; i < word.length(); i++) { float[] to = at(Keys.Kind.TEXT, word.substring(i, i + 1)); for (int k = 1; k <= 12; k++) touch(MotionEvent.ACTION_MOVE, new float[]{from[0] + (to[0] - from[0]) * k / 12, from[1] + (to[1] - from[1]) * k / 12}); from = to; }
        if (shot != null) shoot(shot); touch(MotionEvent.ACTION_UP, from); layout();
    }
    @Test public void slidingWritesWords() throws Exception {
        slide("сайн", null); slide("байна", "mn-slide"); assertEquals("Сайн байна ", text()); shoot("mn-slid");
        tap(at(Keys.Kind.DELETE, null)); assertEquals("one backspace takes the word", "Сайн ", text());
        slide("байна", null); tap(at(Keys.Kind.SPACE, null)); type("уу"); assertEquals("typing goes on after it", "Сайн байна уу", text());
        tap(at(Keys.Kind.LANGUAGE, null)); slide("hello", "en-slide"); assertEquals("Сайн байна уу hello ", text());
    }
    @Test @Config(qualifiers = "+night") public void slidingAtNight() throws Exception { slide("маргааш", "mn-slide-dark"); assertEquals("Маргааш ", text()); }
    @Test public void aSlipToTheNextKeyIsNotAWord() throws Exception {
        float[] a = at(Keys.Kind.TEXT, "а"), b = at(Keys.Kind.TEXT, "х"); touch(MotionEvent.ACTION_DOWN, a); touch(MotionEvent.ACTION_MOVE, b); touch(MotionEvent.ACTION_UP, b); assertEquals("Х", text());
    }
    private static final int PASSWORD = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, EMAIL = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS;
    /** What Android itself would draw: a chip with a name and dots. */
    private java.util.List<View> chips(String... names) {
        java.util.List<View> out = new java.util.ArrayList<>(); ZevUi ui = new ZevUi(service).wear(Skin.of(service)); float d = root.getResources().getDisplayMetrics().density;
        for (String n : names) { android.widget.TextView v = new android.widget.TextView(service); v.setText(n); v.setTextSize(14.5f); v.setTextColor(ui.fg); v.setGravity(android.view.Gravity.CENTER); v.setPadding((int) (12 * d), 0, (int) (12 * d), 0); android.graphics.drawable.Drawable back = service.getDrawable(R.drawable.chip); back.setTint(ui.control); v.setBackground(back); out.add(v); } return out;
    }
    private boolean shown(View v) { return v.getVisibility() == View.VISIBLE; }
    /** Google's, or another password manager's: this keyboard only makes room for them. */
    @Test public void savedPasswordsStandOverTheKeys() throws Exception {
        android.view.inputmethod.InlineSuggestionsRequest asks = service.onCreateInlineSuggestionsRequest(new android.os.Bundle()); assertEquals(1, asks.getInlinePresentationSpecs().size());
        android.os.Bundle style = asks.getInlinePresentationSpecs().get(0).getStyle(); assertEquals(java.util.Collections.singletonList("androidx.autofill.inline.ui.version:v1"), style.getStringArrayList("androidx.autofill.inline.ui.version:key")); assertTrue(style.getBundle("androidx.autofill.inline.ui.version:v1").getBundle("title_style").getBoolean("text_view_style"));
        open(PASSWORD, 0); Fill fill = (Fill) get("fill"); assertEquals(View.GONE, fill.getVisibility()); int plain = root.getMeasuredHeight();
        fill.put(chips("bat@mail.mn", "Нууц үг санал болгох")); draw(); layout(); assertTrue(shown(fill)); assertFalse(board.stripVisible); assertTrue(root.getMeasuredHeight() > plain); int tall = root.getMeasuredHeight(); shoot("saved-password");
        type("ab"); assertEquals("ab", text()); assertTrue("the choice is Android's to change", shown(fill)); fill.clear(); draw(); layout(); assertEquals("its room stays: nothing jumps", tall, root.getMeasuredHeight()); assertEquals(View.INVISIBLE, fill.getVisibility());
        open(InputType.TYPE_CLASS_TEXT, 0); fill = (Fill) get("fill"); fill.put(chips("Бат-Эрдэнэ")); draw(); layout(); assertTrue(shown(fill)); assertFalse(board.stripVisible);
        assertTrue("a way back to the words", shown(fill.getChildAt(1))); shoot("saved-name");
        type("б"); assertFalse(shown(fill)); assertTrue("the words are back", board.stripVisible);
    }
    @Test public void lettersInPasswordsAndAddresses() throws Exception {
        for (int type : new int[]{PASSWORD, EMAIL}) {
            open(type, 0); assertEquals(Keys.Page.EN, board.page); tap(at(Keys.Kind.LANGUAGE, null)); assertEquals(Keys.Page.MN, board.page); tap(at(Keys.Kind.PAGE, "123")); tap(at(Keys.Kind.PAGE, "АБВ")); assertEquals("as chosen", Keys.Page.MN, board.page);
            tap(at(Keys.Kind.LANGUAGE, null)); assertEquals(Keys.Page.EN, board.page); open(InputType.TYPE_CLASS_TEXT, 0); assertEquals("the chats keep theirs", Keys.Page.MN, board.page);
        }
        open(EMAIL, 0); type("bat@"); assertEquals("bat@", text()); shoot("email"); open(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING); assertEquals("incognito is no address", Keys.Page.MN, board.page);
        open(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, 0); assertNotNull(at(Keys.Kind.TEXT, "/"));
    }
    @Test public void aCopiedCodeOrAddressIsOneTapAway() throws Exception {
        copy(android.content.ClipData.newPlainText("", " 482913 "));
        open(InputType.TYPE_CLASS_NUMBER, 0); assertTrue(board.stripVisible); settle(); shoot("paste-code"); for (String f : new String[]{"mDecorViewVisible", "mIsInputViewShown"}) set(android.inputmethodservice.InputMethodService.class, f, true); tool(0); assertEquals("482913", text());
        copy(android.content.ClipData.newPlainText("", "Таны код 482913")); open(InputType.TYPE_CLASS_NUMBER, 0); assertFalse(board.stripVisible);
        open(PASSWORD, 0); assertFalse("never in a password", board.stripVisible);
    }
    @Test public void onePictureIsOneBackspace() throws Exception {
        for (String s : new String[]{"🇲🇳", "👨‍👩‍👧‍👦", "❤️", "👍🏽", "1️⃣", "й", "a"}) { field.setText("за " + s); field.setSelection(field.length()); service.onUpdateSelection(0, 0, field.length(), field.length(), -1, -1); tap(at(Keys.Kind.DELETE, "⌫")); assertEquals(s, "за ", text()); }
    }
    @Test public void shiftIsHeldAndWordsAreSweptAway() throws Exception {
        open(InputType.TYPE_CLASS_TEXT, 0); float[] shift = at(Keys.Kind.SHIFT, "⇧"), a = at(Keys.Kind.TEXT, "а"), del = at(Keys.Kind.DELETE, "⌫"); float d = root.getResources().getDisplayMetrics().density;
        two(shift, a); two(null, at(Keys.Kind.TEXT, "б")); touch(MotionEvent.ACTION_UP, shift); layout(); tap(a); assertEquals("АБа", text());
        field.setText("нэг хоёр гурав "); field.setSelection(field.length()); touch(MotionEvent.ACTION_DOWN, del); assertEquals("нэг хоёр гурав", text()); for (int i = 1; i <= 6; i++) touch(MotionEvent.ACTION_MOVE, new float[]{del[0] - i * 10 * d, del[1]}); touch(MotionEvent.ACTION_UP, del); layout(); assertEquals("нэг ", text());
    }
    /** A second finger taps while the first stays down. */
    private void two(float[] first, float[] second) {
        long now = android.os.SystemClock.uptimeMillis(); if (first != null) { touch(MotionEvent.ACTION_DOWN, first); stays = first; }
        MotionEvent.PointerProperties[] who = {new MotionEvent.PointerProperties(), new MotionEvent.PointerProperties()}; who[1].id = 1; MotionEvent.PointerCoords[] where = {new MotionEvent.PointerCoords(), new MotionEvent.PointerCoords()}; where[0].x = stays[0]; where[0].y = stays[1]; where[1].x = second[0]; where[1].y = second[1];
        for (int act : new int[]{MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP}) { MotionEvent e = MotionEvent.obtain(now, now, act | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT, 2, who, where, 0, 0, 1, 1, 0, 0, 0, 0); board.onTouchEvent(e); e.recycle(); }
    }
    private float[] stays;
    @Test public void slidingCanBeTurnedOff() throws Exception { new Store(service).set("slide", false); service.onStartInputView(service.getCurrentInputEditorInfo(), false); layout(); slide("сайн", null); assertEquals("Н", text()); }
    @Test public void neverInAPassword() throws Exception { open(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, 0); assertFalse(board.sliding); }
    /** Two thumbs: the second finger lands before the first lifts. Letters must stay in order. */
    @Test public void overlappingFingers() throws Exception {
        touch(MotionEvent.ACTION_DOWN, at(Keys.Kind.TEXT, "б")); float[] a = at(Keys.Kind.TEXT, "б"), b = at(Keys.Kind.TEXT, "и");
        MotionEvent.PointerProperties[] pp = {new MotionEvent.PointerProperties(), new MotionEvent.PointerProperties()}; pp[1].id = 1;
        MotionEvent.PointerCoords[] pc = {new MotionEvent.PointerCoords(), new MotionEvent.PointerCoords()}; pc[0].x = a[0]; pc[0].y = a[1]; pc[1].x = b[0]; pc[1].y = b[1];
        for (int action : new int[]{MotionEvent.ACTION_POINTER_DOWN | 1 << 8, MotionEvent.ACTION_POINTER_UP}) board.dispatchTouchEvent(MotionEvent.obtain(0, 0, action, 2, pp, pc, 0, 0, 1, 1, 0, 0, 0, 0));
        MotionEvent up = MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, 1, new MotionEvent.PointerProperties[]{pp[1]}, new MotionEvent.PointerCoords[]{pc[1]}, 0, 0, 1, 1, 0, 0, 0, 0); board.dispatchTouchEvent(up);
        assertEquals("Би", text());
    }
    @Test @Config(qualifiers = "+night") public void dark() throws Exception { type("маргааш "); shoot("mn-dark"); }
    @Test @Config(qualifiers = "w320dp-h568dp-320dpi") public void smallPhone() throws Exception { type("би "); shoot("mn-small"); }

    private final java.util.List<Integer> pressed = new java.util.ArrayList<>();
    /** Return searches, goes on or finishes where the field asks for it, and leaves no space behind. It never sends, and a chat keeps its new line. */
    @Test public void returnDoesWhatTheFieldAsks() throws Exception {
        int line = InputType.TYPE_CLASS_TEXT, lines = line | InputType.TYPE_TEXT_FLAG_MULTI_LINE;
        for (int a : new int[]{EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_NEXT, EditorInfo.IME_ACTION_DONE}) {
            open(line, a | EditorInfo.IME_FLAG_NO_EXTRACT_UI); pressed.clear(); type("би"); shoot("return-" + a); assertTrue("typing presses nothing", pressed.isEmpty()); enter();
            assertEquals("би", text().toLowerCase()); assertEquals(java.util.Collections.singletonList(a), pressed);
        }
        for (int options : new int[]{0, EditorInfo.IME_ACTION_SEND, EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_ENTER_ACTION, EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_ENTER_ACTION}) {
            open(lines, options); pressed.clear(); type("би"); enter(); assertEquals("би\n", text().toLowerCase()); assertTrue("nothing is sent", pressed.isEmpty());
        }
        open(line, EditorInfo.IME_ACTION_SEARCH); pressed.clear(); tap(at(Keys.Kind.LANGUAGE, null)); service.toggleConvert(); layout(); type("medku"); enter();
        assertEquals("the last word is made ready as with a space", "мэдэхгүй", text().toLowerCase()); assertEquals(1, pressed.size());
    }

    @Test public void passwordGetsPlainKeys() throws Exception {
        open(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, 0);
        assertFalse(board.stripVisible); assertFalse(board.micOn); assertEquals(Keys.Page.EN, board.page);
        type("bna "); assertEquals("bna ", text()); shoot("password");
    }
    @Test public void incognitoLearnsNothing() throws Exception {
        new Store(service).set("learn", true); open(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING); tap(at(Keys.Kind.LANGUAGE, null));
        type("bna "); assertEquals(0, ((Typist) get("typist")).style.learnedWords());
    }

    /** A dictated Mongolian sentence with the EN keyboard open is shown in Latin; Cyrillic is one tap away. */
    @Test public void dictationPanel() throws Exception {
        tap(at(Keys.Kind.LANGUAGE, null)); set(ZevKeyboard.class, "voiceAllowed", true);
        DraftFlow flow = (DraftFlow) get("flow"); flow.bind(connection); assertTrue(flow.start(connection)); draw(); speak(); shoot("voice-recording");
        long id = flow.process(); draw(); settle(); shoot("voice-thinking");
        assertTrue(flow.receive(id, connection, "Маргааш арван цагт уулзъя, завтай юу?", "Маргааш арван цагт уулзъя, завтай юу?", null));
        java.lang.reflect.Method m = ZevKeyboard.class.getDeclaredMethod("inMyStyle"); m.setAccessible(true); m.invoke(service);
        assertEquals("Margaash arvan tsagt uulzya, zavtai yu?", flow.draft); draw(); shoot("voice-latin");
        flow.swap(); assertEquals("Маргааш арван цагт уулзъя, завтай юу?", flow.draft); assertEquals("nothing is inserted by itself", "", text());
    }
    private void hear(String raw) throws Exception {
        DraftFlow flow = (DraftFlow) get("flow"); flow.bind(connection); assertTrue(flow.start(connection)); assertTrue(flow.receive(flow.process(), connection, raw, raw, null)); call("arrived");
    }
    private void call(String name) throws Exception { java.lang.reflect.Method m = ZevKeyboard.class.getDeclaredMethod(name); m.setAccessible(true); m.invoke(service); layout(); }
    /** Dictated text goes straight in; the keyboard takes back exactly that, and only while it stands before the cursor. */
    @Test public void dictationGoesStraightIn() throws Exception {
        set(ZevKeyboard.class, "voiceAllowed", true); type("за"); hear("маргааш уулзъя");
        assertEquals("За маргааш уулзъя", text()); shoot("voice-inserted"); assertFalse("the bar takes the strip's place", board.stripVisible);
        call("takeBack"); assertEquals("За", text()); assertTrue(board.stripVisible);
        hear("GitHub руу push"); type("."); assertNull("typing on keeps it", get("said")); call("takeBack"); assertEquals("За GitHub руу push.", text());
        hear("дахин"); field.setSelection(2); call("takeBack"); assertEquals("the cursor moved: nothing is deleted", "За GitHub руу push. дахин", text());
        field.setSelection(text().length()); tap(at(Keys.Kind.LANGUAGE, null)); field.setText(""); hear("Маргааш уулзъя"); assertEquals("Margaash uulzya", text());
        java.lang.reflect.Method m = ZevKeyboard.class.getDeclaredMethod("change", DraftFlow.Said.class); m.setAccessible(true); m.invoke(service, ((DraftFlow.Said) get("said")).swapped()); assertEquals("Маргааш уулзъя", text()); layout(); shoot("voice-inserted-latin");
        new Store(service).set("direct", false); call("keep"); field.setText(""); hear("эхлээд үзье"); assertEquals("shown first when the user wants so", "", text()); new Store(service).set("direct", true);
    }
    private void select(int a, int b) { field.setSelection(a, b); service.onUpdateSelection(0, 0, a, b, -1, -1); layout(); }
    private boolean put(String text, String about, DraftFlow.Said before) throws Exception { java.lang.reflect.Method m = ZevKeyboard.class.getDeclaredMethod("place", InputConnection.class, String.class, String.class, DraftFlow.Said.class); m.setAccessible(true); boolean b = (boolean) m.invoke(service, connection, text, about, before); draw(); return b; }
    /** Zev changes the selected text or the last dictation in its place, and gives the old one back. */
    @Test public void zevChangesWhatWasChosen() throws Exception {
        set(ZevKeyboard.class, "voiceAllowed", true); field.setText("Сайн уу. маргааш ир"); select(9, 19); shoot("zev-selected");
        assertTrue(put("Маргааш ирээрэй.", "маргааш ир", null)); assertEquals("Сайн уу. Маргааш ирээрэй.", text()); shoot("zev-changed");
        call("takeBack"); assertEquals("Сайн уу. маргааш ир", text());
        field.setText(""); hear("маргааш ирнэ"); DraftFlow.Said last = (DraftFlow.Said) get("said"); assertTrue(put("I will come tomorrow.", "маргааш ирнэ", last)); assertEquals("I will come tomorrow.", text());
        call("takeBack"); assertEquals("маргааш ирнэ", text());
        assertTrue(put("Маргааш завтай.", "Болд: хэзээ завтай вэ?", null)); assertEquals("a reply goes to the cursor", "маргааш ирнэ Маргааш завтай.", text()); call("takeBack"); assertEquals("маргааш ирнэ", text());
    }
    /** From the last word to the changed field, with a small server on this computer in place of ours. */
    @Test public void askingZevFromTheKeyboard() throws Exception {
        String[] heard = {""}, asked = {""}; boolean[] down = {false};
        java.net.ServerSocket s = new java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1")); java.nio.charset.Charset utf = java.nio.charset.StandardCharsets.UTF_8;
        Thread serving = new Thread(() -> { while (!s.isClosed()) try (java.net.Socket x = s.accept()) {
            java.io.InputStream in = x.getInputStream(); StringBuilder head = new StringBuilder(); while (head.indexOf("\r\n\r\n") < 0) { int c = in.read(); if (c < 0) break; head.append((char) c); }
            java.util.regex.Matcher n = java.util.regex.Pattern.compile("(?i)content-length: (\\d+)").matcher(head); String body = n.find() ? new String(in.readNBytes(Integer.parseInt(n.group(1))), utf) : "", path = head.toString().split(" ")[1];
            if (path.equals("/v1/text") && !down[0]) asked[0] = body;
            byte[] b = (down[0] ? "{\"error\":{\"code\":\"busy\"}}" : path.equals("/v1/transcribe") ? "{\"mode\":\"asr\",\"raw_text\":\"" + heard[0] + "\",\"final_text\":\"" + heard[0] + "\",\"warnings\":[]}"
                    : path.equals("/v1/text") && body.contains("\"text\":\"\"") ? "{\"raw_text\":\"\",\"final_text\":null,\"warnings\":[{\"code\":\"no_selection\",\"message\":\"\"}]}"
                    : path.equals("/v1/text") && body.contains("өндөр уул") ? "{\"raw_text\":\"\",\"final_text\":\"Монголын хамгийн өндөр уул бол Алтай Таван Богд уулын Хүйтэн оргил. Далайн түвшнээс дээш 4374 метр өндөр.\",\"new_text\":true,\"answer\":true,\"warnings\":[]}"
                    : path.equals("/v1/text") && body.contains("gentle") ? "{\"raw_text\":\"\",\"final_text\":\"За okay, миний яриаг ойлгож байна уу?\",\"new_text\":false,\"warnings\":[]}"
                    : path.equals("/v1/text") ? "{\"raw_text\":\"\",\"final_text\":\"See you tomorrow.\",\"new_text\":false,\"warnings\":[]}" : "{\"stream\":false}").getBytes(utf);
            x.getOutputStream().write(("HTTP/1.1 " + (down[0] ? 503 : 200) + " X\r\nContent-Length: " + b.length + "\r\nConnection: close\r\n\r\n").getBytes(utf)); x.getOutputStream().write(b);
        } catch (java.io.IOException | RuntimeException e) { } }); serving.setDaemon(true); serving.start(); String url = "http://127.0.0.1:" + s.getLocalPort();
        try {
            Shadows.shadowOf(service.getPackageManager()).getInternalMutablePackageInfo(service.getPackageName()).applicationInfo.metaData.putString("ZEV_API_BASE_URL", url);
            for (String f : new String[]{"mDecorViewVisible", "mIsInputViewShown"}) set(android.inputmethodservice.InputMethodService.class, f, true);
            set(ZevKeyboard.class, "voiceAllowed", true); set(ZevKeyboard.class, "account", null); ((DraftFlow) get("flow")).bind(connection);
            java.lang.reflect.Method ok = ZevKeyboard.class.getDeclaredMethod("valid"); ok.setAccessible(true); assertTrue("the keyboard counts as open", (boolean) ok.invoke(service));
            field.setText("маргааш уулзъя"); select(0, 14); heard[0] = "Зэв ээ, англиар болго."; say(url, "маргааш уулзъя", null);
            assertEquals("See you tomorrow.", text()); assertTrue(asked[0], asked[0].contains("\"text\":\"маргааш уулзъя\",\"instruction\":\"англиар болго.\"")); call("takeBack"); assertEquals("маргааш уулзъя", text());
            field.setText(""); heard[0] = "Zev Voice дээр уулзъя"; say(url, "", null); assertEquals("an ordinary sentence stays one", "Zev Voice дээр уулзъя", text());
            DraftFlow.Said last = (DraftFlow.Said) get("said"); heard[0] = "зэв ээ үүнийг англиар болго"; say(url, "", last); assertEquals("about what was just said", "See you tomorrow.", text()); assertTrue(asked[0].contains("Zev Voice дээр уулзъя"));
            // Nothing chosen, the cursor inside a word: the whole field changes, nothing is put into its middle.
            String latin = "Za okay, minii yariag oilgoj bn uu"; for (int k = 0; k < 200 && ((Typist) get("typist")).words == null; k++) { Thread.sleep(20); settled(); }
            field.setText(latin); select(25, 25); heard[0] = "Zev ээ can you make it more gentle?"; say(url, "", null); assertEquals(((DraftFlow) get("flow")).errorCode + " / " + asked[0] + " / " + (((Typist) get("typist")).words == null), "Za okay, minii yariag oilgoj baina uu?", text());
            assertTrue(asked[0], asked[0].contains("миний яриаг ойлгож")); call("takeBack"); assertEquals(latin, text());
            field.setText(""); say(url, "", null); assertEquals("", text()); assertEquals("no_selection", ((DraftFlow) get("flow")).errorCode); ((DraftFlow) get("flow")).cancel(); ((DraftFlow) get("flow")).bind(connection);
            // What needs no server. Each can be taken back.
            asked[0] = ""; field.setText(latin); select(latin.length(), latin.length()); heard[0] = "Зэв ээ, бүгдийг устга."; say(url, "", null); assertEquals("", text()); shoot("zev-erased"); call("takeBack"); assertEquals(latin, text());
            heard[0] = "Зэв ээ, кирилл болго"; say(url, "", null); assertEquals("За okay, миний яриаг ойлгож байна уу", text()); call("takeBack"); assertEquals(latin, text());
            field.setText("маргааш уулзъя"); select(0, 14); heard[0] = "зэв ээ латинаар бич"; say(url, "маргааш уулзъя", null); assertEquals("margaash uulzya", text());
            last = (DraftFlow.Said) get("said"); heard[0] = "Зэв ээ, буцаа!"; say(url, "", last); assertEquals("маргааш уулзъя", text());
            select(0, 7); heard[0] = "Зэв ээ, үүнийг устга"; say(url, "маргааш", null); assertEquals(" уулзъя", text()); call("takeBack"); assertEquals("маргааш уулзъя", text());
            assertEquals("the server was not asked", "", asked[0]);
            // Zev's own answer is shown and goes nowhere by itself.
            field.setText("за "); select(3, 3); heard[0] = "Зэв ээ, Монголын хамгийн өндөр уул юу вэ?"; say(url, "", null); assertEquals("за ", text()); assertTrue(asked[0], asked[0].endsWith("\"talk\":[]}")); settle(); shoot("zev-answer");
            heard[0] = "Зэв ээ, тэр уул хаана вэ?"; say(url, "", null); assertTrue(asked[0], asked[0].contains("\"talk\":[{\"asked\":\"Монголын хамгийн өндөр уул юу вэ?\",\"answered\":\"Монголын хамгийн өндөр уул бол"));
            call("putAnswer"); assertTrue(text(), text().startsWith("за Монголын хамгийн")); call("takeBack"); assertEquals("за ", text()); assertNull(get("answer"));
            call("keep"); field.setText(""); heard[0] = "алдагдах ёсгүй"; down[0] = true; say(url, "", null); assertEquals("", text()); assertEquals("busy", ((DraftFlow) get("flow")).errorCode); shoot("zev-retry");
            down[0] = false; call("retry"); settled(); assertEquals("Алдагдах ёсгүй".toLowerCase(), text().toLowerCase());
            call("keep"); set(ZevKeyboard.class, "talked", -400_000L); field.setText(""); copy(android.content.ClipData.newPlainText("", "Маргааш хурал 10 цагт")); heard[0] = "Зэв ээ, хуулсныг англи руу орчуул"; say(url, "", null); assertEquals(((DraftFlow) get("flow")).errorCode + asked[0], "See you tomorrow.", text()); assertTrue(asked[0], asked[0].contains("\"text\":\"Маргааш хурал 10 цагт\""));
            call("keep"); field.setText("маргааш уулзъя"); select(14, 14); heard[0] = "англиар болго"; sayToZev(url); assertTrue("no name needed", asked[0].contains("\"instruction\":\"англиар болго\"")); assertFalse("the clipboard is left alone", asked[0].contains("хурал"));
        } finally { s.close(); }
    }
    private void say(String url, String chosen, DraftFlow.Said earlier) throws Exception {
        DraftFlow flow = (DraftFlow) get("flow"); assertTrue(flow.start(connection)); Speech speech = new Speech(() -> new AsrClient(url, 2000, 5000, true, null)); set(ZevKeyboard.class, "speech", speech); set(ZevKeyboard.class, "chosen", chosen); set(ZevKeyboard.class, "earlier", earlier); set(ZevKeyboard.class, "said", null);
        byte[] b = new byte[64000]; for (int k = 0; k < b.length / 2; k++) { int v = (int) (Math.sin(k * .17) * 9000); b[2 * k] = (byte) v; b[2 * k + 1] = (byte) (v >> 8); } speech.hear(b, b.length); assertTrue(speech.end());
        java.lang.reflect.Method m = ZevKeyboard.class.getDeclaredMethod("send", long.class, Speech.class); m.setAccessible(true); m.invoke(service, flow.process(), speech); settled();
    }
    private void sayToZev(String url) throws Exception {
        Class<?> ask = Class.forName("com.zevqora.zevvoice.ZevKeyboard$Ask"); java.lang.reflect.Constructor<?> c = ask.getDeclaredConstructor(String.class); c.setAccessible(true); set(ZevKeyboard.class, "ask", c.newInstance((Object) null)); say(url, "", null); set(ZevKeyboard.class, "ask", null);
    }
    private void settled() throws Exception { for (int i = 0; i < 100 && ((DraftFlow) get("flow")).state == DraftFlow.State.PROCESSING; i++) { Thread.sleep(50); Shadows.shadowOf(Looper.getMainLooper()).idle(); } layout(); }
    private void copy(android.content.ClipData d) throws Exception {
        android.content.ClipboardManager c = service.getSystemService(android.content.ClipboardManager.class);
        java.lang.reflect.Method m = android.content.ClipDescription.class.getDeclaredMethod("setTimestamp", long.class); m.setAccessible(true); c.setPrimaryClip(d); m.invoke(c.getPrimaryClipDescription(), System.currentTimeMillis()); draw();
    }
    private java.util.List<String> tools() throws Exception { Field f = KeyboardView.class.getDeclaredField("tools"); f.setAccessible(true); java.util.List<String> out = new java.util.ArrayList<>(); for (Object o : (java.util.List<?>) f.get(board)) out.add(((KeyboardView.Tool) o).text); return out; }
    private void tool(int i) throws Exception { Field f = KeyboardView.class.getDeclaredField("tools"); f.setAccessible(true); ((KeyboardView.Tool) ((java.util.List<?>) f.get(board)).get(i)).run.run(); layout(); }
    private void open(String url) throws Exception {
        Shadows.shadowOf(service.getPackageManager()).getInternalMutablePackageInfo(service.getPackageName()).applicationInfo.metaData.putString("ZEV_API_BASE_URL", url);
        for (String f : new String[]{"mDecorViewVisible", "mIsInputViewShown"}) set(android.inputmethodservice.InputMethodService.class, f, true);
        set(ZevKeyboard.class, "voiceAllowed", true); set(ZevKeyboard.class, "account", null); ((DraftFlow) get("flow")).bind(connection); draw();
    }
    private static View named(View v, String text) {
        if (v instanceof android.widget.TextView && ((android.widget.TextView) v).getText().toString().equals(text)) return v; if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) { View x = named(((android.view.ViewGroup) v).getChildAt(i), text); if (x != null) return x; } return null;
    }
    private void click(String text) throws Exception { View v = named(root, text); assertNotNull(text, v); v.performClick(); layout(); }
    private void read() throws Exception { for (int i = 0; i < 100 && get("reading") != null; i++) { Thread.sleep(50); Shadows.shadowOf(Looper.getMainLooper()).idle(); } layout(); }
    private AskLine line() throws Exception { return (AskLine) get("line"); }
    private void round(String name) throws Exception { java.util.ArrayList<View> found = new java.util.ArrayList<>(); root.findViewsWithText(found, name, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION); found.removeIf(v -> !(v instanceof AskLine.Round || v instanceof android.widget.ImageButton)); assertEquals(name, 1, found.size()); found.get(0).performClick(); layout(); }
    /** A finger on Temuge, at the left of the idle tools. */
    private void face() throws Exception { assertTrue(board.askOn); float d = root.getResources().getDisplayMetrics().density; tap(new float[]{26 * d, 26 * d}); draw(); } // drawn again: a view without a window does not animate
    private void enter() throws Exception { tap(at(Keys.Kind.RETURN, null)); }
    private float row(String name) throws Exception { View v = named(root, name); return v == null ? -1 : v.getHeight(); }
    private String strip() throws Exception { Field f = KeyboardView.class.getDeclaredField("stripNames"); f.setAccessible(true); return f.get(board).toString(); }
    private static final class Asked { final String path, body, app; Asked(String p, String b, String a) { path = p; body = b; app = a; } }
    /** A small server in place of ours. `says` answers a request; "" means 503. */
    private java.net.ServerSocket serve(java.util.List<Asked> asked, java.util.function.Function<Asked, String> says) throws Exception {
        java.net.ServerSocket s = new java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1")); java.nio.charset.Charset utf = java.nio.charset.StandardCharsets.UTF_8;
        Thread serving = new Thread(() -> { while (!s.isClosed()) try (java.net.Socket x = s.accept()) {
            java.io.InputStream in = x.getInputStream(); StringBuilder head = new StringBuilder(); while (head.indexOf("\r\n\r\n") < 0) { int c = in.read(); if (c < 0) break; head.append((char) c); }
            java.util.regex.Matcher n = java.util.regex.Pattern.compile("(?i)content-length: (\\d+)").matcher(head), a = java.util.regex.Pattern.compile("(?i)x-zev-app: (\\S+)").matcher(head);
            Asked q = new Asked(head.toString().split(" ")[1], n.find() ? new String(in.readNBytes(Integer.parseInt(n.group(1))), utf) : "", a.find() ? a.group(1) : ""); asked.add(q); String say = says.apply(q); byte[] b = (say.isEmpty() ? "{\"error\":{\"code\":\"busy\"}}" : say).getBytes(utf);
            x.getOutputStream().write(("HTTP/1.1 " + (say.isEmpty() ? 503 : say.contains("\"error\"") ? 402 : 200) + " X\r\nContent-Length: " + b.length + "\r\nConnection: close\r\n\r\n").getBytes(utf)); x.getOutputStream().write(b);
        } catch (java.io.IOException | RuntimeException e) { } }); serving.setDaemon(true); serving.start(); return s;
    }
    private static String made(String text, boolean answer) { return "{\"raw_text\":\"\",\"final_text\":\"" + text + "\",\"new_text\":" + answer + ",\"answer\":" + answer + ",\"warnings\":[]}"; }
    /** Temuge opens one row in the strip's place: the keys write into it, Return asks, and the field changes only when Zev changed its text or after «Оруулах». */
    @Test public void writingToZev() throws Exception {
        java.util.List<Asked> asked = java.util.Collections.synchronizedList(new java.util.ArrayList<>()); String[] reply = {made("Алтай Таван Богд уулын Хүйтэн оргил, 4374 метр.", true)};
        java.util.concurrent.atomic.AtomicBoolean thinks = new java.util.concurrent.atomic.AtomicBoolean(); // the server is slower than the look at the waiting row, on every computer
        java.net.ServerSocket s = serve(asked, q -> { if (q.path.equals("/v1/warm")) return "{\"stream\":true}"; try { for (int i = 0; i < 1000 && thinks.get(); i++) Thread.sleep(5); } catch (InterruptedException e) { /* the test is over */ } return reply[0]; });
        try {
            type("за"); open("http://127.0.0.1:" + s.getLocalPort()); assertFalse("words have the whole strip", board.askOn); assertTrue(strip(), strip().startsWith("[Ярьж бичих, ")); shoot("ask-strip"); type(" ");
            if (!board.askOn) { field.setText("За ?"); field.setSelection(4); draw(); } String had = text(); shoot("ask-tools"); int tall = root.getHeight(); face(); assertEquals("nothing gets taller", tall, root.getHeight()); assertFalse(board.stripVisible); assertFalse(board.askOn); assertEquals("Зэвээс асуу", line().getHint().toString()); shoot("ask-open");
            for (int i = 0; i < 100 && asked.isEmpty(); i++) Thread.sleep(20); assertEquals("woken up while the user writes", "/v1/warm", asked.get(0).path); assertEquals("nothing goes along", "", asked.get(0).body); assertTrue(asked.get(0).app, asked.get(0).app.matches("android/[0-9.]+"));
            // Writing: capitals, words, delete, languages. The field is left alone.
            type("хамгийн өндөр уул"); assertEquals("Хамгийн өндөр уул", line().text()); assertEquals(had, text()); assertEquals(tall, root.getHeight()); shoot("ask-typed"); type(" алм"); tap(at(Keys.Kind.DELETE, null)); assertEquals("Хамгийн өндөр уул ал", line().text());
            service.moveCursor(-3); type("ч"); assertEquals("Хамгийн өндөр уулч ал", line().text()); tap(at(Keys.Kind.DELETE, null)); service.moveCursor(99); service.deleteWord(); assertEquals("Хамгийн өндөр уул ", line().text());
            tap(at(Keys.Kind.LANGUAGE, null)); type("ok"); tap(at(Keys.Kind.LANGUAGE, null)); assertEquals("Хамгийн өндөр уул ok", line().text()); tap(at(Keys.Kind.DELETE, null)); tap(at(Keys.Kind.DELETE, null)); assertEquals(had, text());
            // Closing gives the keys back; what was written waits.
            round("Хаах"); assertFalse((boolean) get("asking")); assertEquals(tall, root.getHeight()); type("я"); assertEquals(had + "я", text()); field.setText("За ?"); field.setSelection(4); draw(); face(); assertEquals("Хамгийн өндөр уул ", line().text());
            thinks.set(true); enter(); assertTrue(row("Бодож байна…") > 0); assertEquals(tall, root.getHeight()); shoot("ask-thinking"); thinks.set(false); settled(); assertEquals("Return asks and is no new line, and an answer goes nowhere by itself", "За ?", text());
            Asked last = asked.get(asked.size() - 1); assertTrue(last.body, last.body.startsWith("{\"task\":\"edit\"") && last.body.contains("\"instruction\":\"Хамгийн өндөр уул\"") && last.app.startsWith("android/")); assertEquals("", line().text()); shoot("ask-answer"); assertTrue(named(root, "Оруулах") != null && named(root, "Хаах") != null);
            // A wrong answer can be told to us. Nothing goes before the second tap.
            String wrong = (String) get("answer"); round("Буруу хариу мэдэгдэх"); assertNotNull(named(root, "Илгээх")); assertNull(named(root, "Оруулах")); shoot("ask-flag"); click("Болих"); assertEquals(wrong, get("answer")); assertTrue(asked.stream().noneMatch(q -> q.path.equals("/v1/report")));
            type("тэр"); service.onUpdateSelection(2, 2, 0, 0, -1, -1); type(" хаана"); assertEquals("the app's cursor does not touch the line", "Тэр хаана", line().text()); assertNotNull("the answer stays while asking on", get("answer")); enter(); settled(); last = asked.get(asked.size() - 1); assertTrue(last.body, last.body.contains("\"asked\":\"Хамгийн өндөр уул\""));
            click("Оруулах"); assertEquals("За ? Алтай Таван Богд уулын Хүйтэн оргил, 4374 метр.", text()); assertFalse((boolean) get("asking")); assertFalse(board.askOn); shoot("ask-inserted"); call("takeBack"); assertEquals("За ?", text());
            // A request that changes the text that is there. It can be taken back.
            reply[0] = made("За, болно.", false); face(); type("алдааг зас"); enter(); settled(); assertEquals("За ? За, болно.", text()); assertFalse((boolean) get("asking")); assertEquals("", line().text()); call("takeBack"); assertEquals("За ?", text());
            // What needs no server.
            long before = asked.stream().filter(q -> q.path.equals("/v1/text")).count(); face(); type("бүгдийг устга"); enter(); settled(); assertEquals("", text()); call("takeBack"); assertEquals("За ?", text()); assertEquals("the server was not asked", before, asked.stream().filter(q -> q.path.equals("/v1/text")).count());
            // Waiting can be stopped: the words are back.
            face(); type("ном"); thinks.set(true); enter(); round("Цуцлах"); thinks.set(false); assertEquals("Ном", line().text()); assertTrue((boolean) get("asking")); assertEquals(DraftFlow.State.IDLE, ((DraftFlow) get("flow")).state);
            // An error is said in the row for a few seconds, then the words are back. Writing on brings them back at once.
            reply[0] = ""; enter(); settled(); assertEquals("busy", ((DraftFlow) get("flow")).errorCode); assertTrue(row("Сервер завгүй. Түр хүлээнэ үү") > 0); assertEquals(tall, root.getHeight()); shoot("ask-error");
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(4100, TimeUnit.MILLISECONDS); layout(); assertEquals("", ((DraftFlow) get("flow")).errorCode); assertEquals("Ном", line().text()); assertTrue(line().isAttachedToWindow() || line().getParent() != null);
            enter(); settled(); type("ы"); assertEquals("", ((DraftFlow) get("flow")).errorCode); assertEquals("Номы", line().text());
            reply[0] = "{\"error\":{\"code\":\"plan_required\"}}"; enter(); settled(); assertNotNull(named(root, "Plus үзэх")); assertEquals(tall, root.getHeight()); Shadows.shadowOf(Looper.getMainLooper()).idleFor(9, TimeUnit.SECONDS); layout(); assertNotNull("a button does not run away from the finger", named(root, "Plus үзэх")); shoot("ask-plan"); assertEquals("Номы", line().text());
            // Listening, in the same row.
            call("again"); DraftFlow flow = (DraftFlow) get("flow"); assertTrue(flow.start(connection)); draw(); java.lang.reflect.Method m = ZevKeyboard.class.getDeclaredMethod("updateLabel", long.class); m.setAccessible(true); m.invoke(service, 7000L); for (int i = 0; i < 12; i++) { ((LevelView) get("levels")).push(.3f + .6f * Math.abs((float) Math.sin(i * 1.9))); Shadows.shadowOf(Looper.getMainLooper()).idleFor(60, TimeUnit.MILLISECONDS); root.draw(new Canvas(Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888))); } layout();
            assertTrue(row("0:07") > 0); assertEquals(tall, root.getHeight()); assertEquals("the keys stay", View.VISIBLE, board.getVisibility()); type("я"); assertEquals("Номы", line().text()); shoot("ask-listening"); round("Цуцлах"); assertEquals("Номы", line().text());
            // Long: three lines at most, 500 characters.
            line().put("Энэ бол нэлээд урт хүсэлт. ".repeat(30)); layout(); settle(); assertEquals(AskLine.MOST, line().text().length()); assertEquals(3, line().getMaxLines()); assertTrue(root.getHeight() > tall);
            // In a real window: it comes in by itself and follows the caret.
            android.app.Activity w = Robolectric.buildActivity(android.app.Activity.class).setup().get(); w.setContentView(root); settle(); assertTrue("the end of a long text is in sight", line().getScrollY() > 0); round("Хаах"); call("openLine"); settle(); assertEquals(1, ((LinearLayout) get("panel")).getAlpha(), .01); shoot("ask-long"); ((android.view.ViewGroup) root.getParent()).removeView(root);
            service.onFinishInputView(false); assertEquals("hidden: gone", "", line().text()); assertFalse((boolean) get("asking"));
        } finally { s.close(); }
    }
    /** What stands in the field, put right with one tap: only there when it is of use, and it can be taken back. */
    @Test public void mendsWhatWasTyped() throws Exception {
        java.util.List<Asked> asked = java.util.Collections.synchronizedList(new java.util.ArrayList<>()); String[] reply = {made("Чи хэзээ ирэх вэ?", false)};
        java.net.ServerSocket s = serve(asked, q -> q.path.equals("/v1/warm") ? "{\"stream\":true}" : reply[0]);
        try {
            open("http://127.0.0.1:" + s.getLocalPort()); face(); assertNull("nothing to mend", named(root, "Алдаа засах")); round("Хаах");
            field.setText("чи хэзээ ирхэв "); field.setSelection(15); draw(); face(); for (String b : new String[]{"Алдаа засах", "Эелдэг болгох", "Англиар"}) assertNotNull(b, named(root, b)); shoot("mend-open");
            type("н"); assertNull("the user writes to Zev instead", named(root, "Алдаа засах")); tap(at(Keys.Kind.DELETE, null)); round("Хаах"); assertTrue("nothing went by itself", asked.stream().noneMatch(q -> q.path.equals("/v1/text")));
            face(); click("Алдаа засах"); shoot("mend-waits"); read(); assertEquals("Чи хэзээ ирэх вэ? ", text()); Asked last = asked.get(asked.size() - 1); assertEquals("{\"task\":\"proofread\",\"text\":\"чи хэзээ ирхэв\"}", last.body); assertFalse((boolean) get("asking")); assertNotNull(named(root, "Буцаах")); shoot("mend-done"); click("Буцаах"); assertEquals("чи хэзээ ирхэв ", text());
            field.setText("Чи хэзээ ирэх вэ?"); field.setSelection(17); draw(); face(); click("Алдаа засах"); read(); assertEquals("Чи хэзээ ирэх вэ?", text()); assertNull("nothing changed, nothing to take back", get("said")); assertEquals("Алдаа алга", org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
            reply[0] = "{\"raw_text\":\"\",\"final_text\":null,\"warnings\":[{\"code\":\"polish_failed\",\"message\":\"\"}]}"; face(); click("Алдаа засах"); read(); assertEquals("Чи хэзээ ирэх вэ?", text()); assertEquals("Болсонгүй. Бичвэр хэвээр", org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
            reply[0] = made("See you when you come.", false); face(); click("Англиар"); read(); assertEquals("See you when you come.", text()); assertTrue(asked.get(asked.size() - 1).body.startsWith("{\"task\":\"translate\"")); call("keep"); face(); assertNotNull("English turns into Mongolian", named(root, "Монголоор")); assertNull(named(root, "Англиар")); round("Хаах");
            reply[0] = "{\"error\":{\"code\":\"plan_required\"}}"; face(); click("Эелдэг болгох"); read(); assertEquals("See you when you come.", text()); assertNotNull(named(root, "Plus үзэх")); assertTrue(asked.get(asked.size() - 1).body.contains("\"instruction\":\"Илүү эелдэг болго\"")); call("cancel");
            face(); click("Алдаа засах"); field.setText("өөр юм бичлээ"); field.setSelection(13); reply[0] = made("Өөр.", false); read(); assertEquals("written on meanwhile: left alone", "өөр юм бичлээ", text());
        } finally { s.close(); }
    }
    /** A copied message: the person decides which reply it is. */
    @Test public void picksAReply() throws Exception {
        java.util.List<Asked> asked = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        java.net.ServerSocket s = serve(asked, q -> "{\"raw_text\":\"\",\"final_text\":\"Хараад хэлье\",\"others\":[\"Тэгье\",\"Амжихгүй нь ээ, уучлаарай\"],\"new_text\":true,\"answer\":false,\"warnings\":[]}");
        try {
            open("http://127.0.0.1:" + s.getLocalPort()); copy(android.content.ClipData.newPlainText("", "Маргааш уулзах уу?")); tool(1); read(); for (String b : new String[]{"Хараад хэлье", "Тэгье", "Амжихгүй нь ээ, уучлаарай", "Өөрөөр хэлэх", "Хаах"}) assertNotNull(b, named(root, b)); assertNull(named(root, "Оруулах")); assertEquals("", text()); shoot("reply-choices");
            round("Буруу хариу мэдэгдэх"); assertNotNull(named(root, "Илгээх")); click("Болих"); assertNotNull(named(root, "Тэгье")); click("Тэгье"); assertEquals("Тэгье", text()); assertNull(get("answer")); call("takeBack"); assertEquals("", text());
            copy(android.content.ClipData.newPlainText("", "Кино үзэх үү?")); tool(1); read(); click("Хаах"); assertEquals("", text()); assertNull(get("answer"));
        } finally { s.close(); }
    }
    /** After a pause Temuge stands beside the words, in the middle of a word too. While typing the words have the whole strip. */
    @Test public void temugeAfterAPause() throws Exception {
        open("http://127.0.0.1:9"); type("маргааш уулзъя найз"); assertFalse("while typing", board.askOn); int words = strip().split(", ").length; pause(); assertTrue(board.askOn); assertEquals("the words stay", words + 1, strip().split(", ").length); shoot("ask-beside"); type("а"); assertFalse(board.askOn);
        field.setText(""); draw(); type("са"); pause(); assertFalse("one word is nothing to mend", board.askOn);
        tap(at(Keys.Kind.LANGUAGE, null)); field.setText(""); draw(); type("margaash uulzii nai"); pause(); if (!strip().isEmpty()) assertTrue(strip(), board.askOn); shoot("ask-beside-latin"); face(); assertNotNull(named(root, "Алдаа засах"));
    }
    private void pause() { Shadows.shadowOf(Looper.getMainLooper()).idleFor(1300, TimeUnit.MILLISECONDS); }
    @Test @Config(qualifiers = "+night") public void mendDark() throws Exception { open("http://127.0.0.1:9"); type("маргааш уулзъя найз аа"); pause(); face(); shoot("mend-open-dark"); set(ZevKeyboard.class, "others", java.util.Arrays.asList("Тэгье", "Амжихгүй нь ээ, уучлаарай")); set(ZevKeyboard.class, "asking", false); set(ZevKeyboard.class, "answering", "?"); set(ZevKeyboard.class, "answer", "Хараад хэлье"); draw(); shoot("reply-choices-dark"); }
    @Test @Config(qualifiers = "w320dp-h568dp-320dpi") public void mendSmall() throws Exception { open("http://127.0.0.1:9"); type("маргааш уулзъя найз аа"); pause(); face(); shoot("mend-open-small"); }
    /** The usual Galaxy phones, with the letters as the owner set them: all of it has to fit and look the same. */
    @Test @Config(qualifiers = "w360dp-h780dp-480dpi", fontScale = 1.3f) public void galaxy() throws Exception { galaxy(""); }
    @Test @Config(qualifiers = "w384dp-h832dp-night-560dpi", fontScale = 1.1f) public void galaxyUltra() throws Exception { galaxy("-ultra"); }
    @Test @Config(qualifiers = "w673dp-h841dp-420dpi") public void galaxyFold() throws Exception { galaxy("-fold"); }
    private void galaxy(String how) throws Exception {
        open("http://127.0.0.1:9"); shoot("galaxy-tools" + how); type("маргааш уулзъя найз аа"); pause(); shoot("galaxy-beside" + how); face(); shoot("galaxy-mend" + how); for (String b : new String[]{"Алдаа засах", "Эелдэг болгох", "Англиар"}) { View v = named(root, b); assertNotNull(b, v); assertEquals("in one line " + b, named(root, "Алдаа засах").getTop(), v.getTop()); assertTrue("whole " + b, v.getBottom() <= ((View) v.getParent()).getHeight()); }
        set(ZevKeyboard.class, "others", java.util.Arrays.asList("Тэгье", "Амжихгүй нь ээ, уучлаарай")); set(ZevKeyboard.class, "answer", "Хараад хэлье"); draw(); shoot("galaxy-replies" + how);
        SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); app(a, "galaxy-welcome" + how); a.step = SetupActivity.Step.SELECT; call(a, "show"); app(a, "galaxy-select" + how); a.step = null; a.tab = 0; call(a, "show"); app(a, "galaxy-home" + how); a.tab = 1; call(a, "show"); app(a, "galaxy-keyboard" + how);
    }
    /** One answer of Zev, sent to us as wrong. Without an account nothing can be sent, and it says so. */
    @Test public void reportsAnAnswer() throws Exception {
        java.util.List<Asked> asked = java.util.Collections.synchronizedList(new java.util.ArrayList<>()); java.net.ServerSocket s = serve(asked, q -> "{}");
        try {
            AsrClient c = new AsrClient("http://127.0.0.1:" + s.getLocalPort(), 2000, 2000, true, new Account("http://127.0.0.1:1", "http://127.0.0.1:1", "AIzaTest", new Account.Vault() { public String load() { return "t\nr\n" + Long.MAX_VALUE / 2 + "\na@b.mn"; } public boolean save(String x) { return true; } public void clear() {} }));
            assertTrue(c.report("Буруу \"хариу\"")); assertEquals("/v1/report", asked.get(0).path); assertEquals("{\"text\":\"Буруу \\\"хариу\\\"\"}", asked.get(0).body); assertTrue(c.report("x".repeat(5000))); assertEquals(4000 + 11, asked.get(1).body.length());
        } finally { s.close(); }
        open("http://127.0.0.1:9"); set(ZevKeyboard.class, "answer", "Буруу хариу"); draw(); round("Буруу хариу мэдэгдэх"); click("Илгээх"); assertNull(get("answer")); assertEquals("", text());
    }
    /** Whoever said «Одоо биш» keeps typing; what needs the server asks for the permission first, and nothing leaves. */
    @Test public void nothingGoesBeforeTheUserAgrees() throws Exception {
        java.util.List<Asked> asked = java.util.Collections.synchronizedList(new java.util.ArrayList<>()); java.net.ServerSocket s = serve(asked, q -> "{}");
        try {
            new Store(service).number("agreed", 2, true); Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.RECORD_AUDIO); assertFalse("no stays no, whatever the system says", ZevKeyboard.agreed(service, new Store(service)));
            type("сайн"); assertEquals("Сайн", text()); field.setText("? "); field.setSelection(2); open("http://127.0.0.1:" + s.getLocalPort()); face(); assertEquals("not_agreed", ((DraftFlow) get("flow")).errorCode); assertNotNull(named(root, "Зөвшөөрөл өгөх")); shoot("not-agreed"); Thread.sleep(200); assertTrue(asked.toString(), asked.isEmpty());
            SetupActivity a = Robolectric.buildActivity(SetupActivity.class, new android.content.Intent().putExtra(SetupActivity.EXTRA_FOCUS_MIC, true)).setup().get(); assertEquals(SetupActivity.Step.MIC, a.step); app(a, "app-agree"); press(a, "Зөвшөөрөх"); assertTrue(ZevKeyboard.agreed(service, new Store(service)));
        } finally { s.close(); }
    }
    @Test public void zevIsNotEverywhere() throws Exception {
        open("http://127.0.0.1:9"); assertTrue(board.askOn); type("са"); assertFalse("not beside words", board.askOn); field.setText(""); draw(); assertTrue(board.askOn);
        hear("маргааш"); assertFalse(board.askOn); call("keep"); field.setText("маргааш"); select(0, 7); assertFalse(board.askOn); field.setText(""); select(0, 0);
        copy(android.content.ClipData.newPlainText("", "Маргааш уулзах уу?")); assertEquals(2, tools().size()); assertFalse("not beside what was copied", board.askOn);
        open(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, 0); assertFalse(board.askOn); open(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING); assertFalse(board.askOn);
        // Not signed in: the hint that is there for speech too.
        open(InputType.TYPE_CLASS_TEXT, 0); set(ZevKeyboard.class, "clipSeen", System.currentTimeMillis() + 9); field.setText("? "); field.setSelection(2); open("http://127.0.0.1:9"); set(ZevKeyboard.class, "account", new Account("http://127.0.0.1:1", "http://127.0.0.1:1", "AIzaTest", new Account.Vault() { public String load() { return null; } public boolean save(String x) { return true; } public void clear() {} }));
        face(); assertFalse((boolean) get("asking")); assertNotNull(named(root, "Нэвтрэх"));
    }
    private void askLooks(String how) throws Exception {
        open("http://127.0.0.1:9"); shoot("ask-tools" + how); int tall = root.getHeight(); face(); assertEquals(tall, root.getHeight()); shoot("ask-open" + how); type("маргаашийн хурал"); shoot("ask-typed" + how); line().put(""); set(ZevKeyboard.class, "answer", "Монголын хамгийн өндөр уул бол Алтай Таван Богд уулын Хүйтэн оргил. Далайн түвшнээс дээш 4374 метр өндөр. Баян-Өлгий аймагт, Хятад, Оростой хиллэх газар бий."); draw(); shoot("ask-answer" + how);
        round("Хаах"); assertNull("closed with its answer", get("answer")); assertEquals("nothing was inserted", "", text()); face(); DraftFlow flow = (DraftFlow) get("flow"); assertTrue(flow.start(connection)); draw(); shoot("ask-listening" + how); assertTrue(flow.refuse(connection, "permission_denied")); draw(); assertEquals(tall, root.getHeight()); shoot("ask-error" + how); round("Хаах");
        hear("маргааш"); shoot("ask-said" + how); call("keep"); tap(at(Keys.Kind.LANGUAGE, null)); field.setText(""); type("sai"); shoot("ask-strip-en" + how);
    }
    @Test @Config(qualifiers = "+night") public void askDark() throws Exception { askLooks("-dark"); }
    @Test @Config(qualifiers = "w320dp-h568dp-320dpi") public void askSmall() throws Exception { askLooks("-small"); }
    @Test @Config(qualifiers = "w800dp-h360dp-land-320dpi") public void askWide() throws Exception { askLooks("-wide"); }
    /** Neither tall nor small: four rows of 50, and as much while speaking. */
    private void height(String how) throws Exception { type("сайн"); shoot("size" + how); float d = root.getResources().getDisplayMetrics().density; assertEquals(256, root.getHeight() / d, 1); set(ZevKeyboard.class, "voiceAllowed", true); DraftFlow flow = (DraftFlow) get("flow"); flow.bind(connection); assertTrue(flow.start(connection)); draw(); speak(); assertEquals(256, root.getHeight() / d, 1); shoot("size-voice" + how); flow.cancel(); new Store(service).number("make", Keys.SAMSUNG, true); again(); type(" уу"); assertEquals(52 + 4 * 53 + 4, root.getHeight() / d, 1); shoot("size-samsung" + how); new Store(service).number("make", 0, true); }
    @Test @Config(qualifiers = "w320dp-h568dp-320dpi") public void height320() throws Exception { height("-320"); }
    @Test @Config(qualifiers = "w360dp-h800dp-480dpi") public void height360() throws Exception { height("-360"); }
    @Test @Config(qualifiers = "w412dp-h915dp-420dpi") public void height412() throws Exception { height("-412"); }

    // ---- speech and the field: nothing while speaking, the finished text at once ----

    /** How other apps' fields behave. 0: as Android's own. */
    private static final int SHORT = 1, SILENT = 2;
    private int kind, writes;
    private InputConnection app(int how) throws Exception {
        kind = how; writes = 0;
        connection = new BaseInputConnection(field, true) {
            @Override public android.text.Editable getEditable() { return field.getText(); }
            @Override public boolean setComposingText(CharSequence t, int n) { writes++; return super.setComposingText(t, n); }
            @Override public boolean commitText(CharSequence t, int n) { writes++; return super.commitText(t, n); }
            @Override public CharSequence getTextBeforeCursor(int n, int f) { return kind == SILENT ? null : super.getTextBeforeCursor(n, f); }
        };
        field.setFilters(kind == SHORT ? new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(12)} : new android.text.InputFilter[0]);
        for (String f : new String[]{"mInputConnection", "mStartedInputConnection"}) set(android.inputmethodservice.InputMethodService.class, f, connection); return connection;
    }
    private void listen(String url, String before) throws Exception { field.setText(before); field.setSelection(before.length()); open(url); start(); }
    private void start() throws Exception { set(ZevKeyboard.class, "said", null); set(ZevKeyboard.class, "chosen", ""); set(ZevKeyboard.class, "ask", null); DraftFlow flow = (DraftFlow) get("flow"); flow.cancel(); assertTrue(flow.start(connection)); draw(); writes = 0; }
    private String onKeyboard() throws Exception { android.widget.TextView l = (android.widget.TextView) get("label"); return l == null ? "" : l.getText().toString(); }
    private DraftFlow.State state() throws Exception { return ((DraftFlow) get("flow")).state; }
    private void ends(String url) throws Exception {
        Speech speech = new Speech(() -> new AsrClient(url, 2000, 5000, true, null)); set(ZevKeyboard.class, "speech", speech); byte[] b = new byte[64000]; for (int k = 0; k < b.length / 2; k++) { int v = (int) (Math.sin(k * .17) * 9000); b[2 * k] = (byte) v; b[2 * k + 1] = (byte) (v >> 8); } speech.hear(b, b.length); assertTrue(speech.end());
        java.lang.reflect.Method m = ZevKeyboard.class.getDeclaredMethod("send", long.class, Speech.class); m.setAccessible(true); m.invoke(service, ((DraftFlow) get("flow")).process(), speech);
    }
    private static String spoken(String text) { return "{\"mode\":\"asr\",\"raw_text\":\"" + text + "\",\"final_text\":\"" + text + "\",\"warnings\":[]}"; }
    @Test public void theFinishedTextGoesInAtOnce() throws Exception {
        String[] heard = {spoken("Маргааш 10 цагт уулзъя.")};
        java.net.ServerSocket s = serve(new java.util.ArrayList<>(), q -> q.path.equals("/v1/transcribe") ? heard[0] : "{\"stream\":false}"); String url = "http://127.0.0.1:" + s.getLocalPort();
        try {
            app(0); listen(url, "За"); assertEquals("За", text()); assertTrue(onKeyboard(), onKeyboard().startsWith("Сонсож байна")); shoot("speaking");
            ends(url); assertEquals("nothing before it is finished", 0, writes); settled(); assertEquals("За Маргааш 10 цагт уулзъя.", text()); assertEquals("in one piece", 1, writes); shoot("spoken");
            assertNotNull(named(root, "Устгах")); assertEquals("Маргааш 10 цагт уулзъя.", ((DraftFlow.Said) get("said")).text); call("takeBack"); assertEquals("За", text());
            // Cancelled, nothing heard, or an error: the field was never touched.
            listen(url, "За "); call("cancel"); assertEquals("За ", text()); assertEquals(0, writes);
            heard[0] = ""; listen(url, "За"); ends(url); settled(); assertEquals("За", text()); assertEquals("busy", ((DraftFlow) get("flow")).errorCode); heard[0] = spoken("Маргааш."); call("retry"); settled(); assertEquals("sent again, it goes in once", "За Маргааш.", text());
            heard[0] = spoken(""); listen(url, "За"); ends(url); settled(); assertEquals("За", text()); assertEquals(DraftFlow.State.ERROR, state());
            // In the middle of a text, and behind a long one.
            heard[0] = spoken("маргааш "); field.setText("За уулзъя"); field.setSelection(3); open(url); start(); ends(url); settled(); assertTrue(text(), text().startsWith("За маргааш") && text().endsWith("уулзъя"));
            heard[0] = spoken("Маргааш уулзъя."); String much = "Энэ бол нэлээд урт бичвэр бөгөөд дөчин тэмдэгтээс олон байна."; listen(url, much); ends(url); settled(); assertEquals(much + " Маргааш уулзъя.", text());
            // Fields that say nothing, or are full.
            app(SILENT); listen(url, "За"); ends(url); settled(); assertEquals("ЗаМаргааш уулзъя.", text()); app(SHORT); listen(url, "За"); ends(url); settled(); assertEquals("За Маргааш у", text());
            // Whose field is Latin gets Latin.
            app(0); listen(url, ""); tap(at(Keys.Kind.LANGUAGE, null)); field.setText("Sain bna uu "); field.setSelection(12); start(); ends(url); settled(); assertEquals("Sain bna uu Margaash uulzya.", text());
            // Letters of another script are looked at first.
            heard[0] = "{\"mode\":\"asr\",\"raw_text\":\"маргааш จ\",\"final_text\":\"маргааш จ\",\"warnings\":[{\"code\":\"unexpected_script\",\"message\":\"\"}]}"; listen(url, "За"); ends(url); settled(); assertEquals("За", text()); assertEquals(DraftFlow.State.READY, state()); call("cancel");
        } finally { s.close(); }
    }
    @Test public void wordsForZevNeverReachTheField() throws Exception {
        String[] heard = {spoken("Зэв ээ, англиар болго")}; java.util.List<Asked> asked = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        java.net.ServerSocket s = serve(asked, q -> q.path.equals("/v1/transcribe") ? heard[0] : q.path.equals("/v1/text") ? made("See you tomorrow.", false) : "{\"stream\":false}"); String url = "http://127.0.0.1:" + s.getLocalPort();
        try {
            app(0); listen(url, "маргааш уулзъя"); set(ZevKeyboard.class, "earlier", new DraftFlow.Said("", "маргааш уулзъя", "маргааш уулзъя", "")); ends(url); settled(); assertEquals("See you tomorrow.", text()); assertTrue(asked.get(asked.size() - 1).body.contains("маргааш уулзъя")); call("takeBack"); assertEquals("маргааш уулзъя", text());
            call("keep"); set(ZevKeyboard.class, "earlier", null); heard[0] = spoken("Зэв ээ, бүгдийг устга"); listen(url, "маргааш уулзъя"); ends(url); settled(); assertEquals("", text()); call("takeBack"); assertEquals("маргааш уулзъя", text());
        } finally { s.close(); }
    }
    /** A call took the microphone in the middle: what was said until then goes in. Nothing said: the reason is shown. */
    @Test public void theMicrophoneIsTakenAway() throws Exception {
        java.net.ServerSocket s = serve(new java.util.ArrayList<>(), q -> q.path.equals("/v1/transcribe") ? spoken("Маргааш уулзъя.") : "{\"stream\":false}"); String url = "http://127.0.0.1:" + s.getLocalPort(); int[] left = {30}; float[] loud = {.4f};
        org.robolectric.shadows.ShadowAudioRecord.setSource(new org.robolectric.shadows.ShadowAudioRecord.AudioRecordSource() {
            @Override public int readInByteArray(byte[] b, int from, int n, boolean blocking) { if (left[0]-- <= 0) return android.media.AudioRecord.ERROR_DEAD_OBJECT; for (int i = 0; i + 1 < n; i += 2) { int v = (int) (Math.sin(i / 9.0) * 32767 * loud[0]); b[from + i] = (byte) v; b[from + i + 1] = (byte) (v >> 8); } return n; } });
        try {
            app(0); listen(url, "За"); set(ZevKeyboard.class, "speech", new Speech(() -> new AsrClient(url, 2000, 5000, true, null))); call("record"); for (int i = 0; i < 100 && state() == DraftFlow.State.RECORDING; i++) { Thread.sleep(20); Shadows.shadowOf(Looper.getMainLooper()).idle(); } settled(); assertEquals("За Маргааш уулзъя.", text());
            left[0] = 5; loud[0] = 0; listen(url, "За"); set(ZevKeyboard.class, "speech", new Speech(() -> new AsrClient(url, 2000, 5000, true, null))); call("record"); for (int i = 0; i < 100 && state() == DraftFlow.State.RECORDING; i++) { Thread.sleep(20); Shadows.shadowOf(Looper.getMainLooper()).idle(); }
            assertEquals("За", text()); assertEquals("microphone_unavailable", ((DraftFlow) get("flow")).errorCode);
        } finally { org.robolectric.shadows.ShadowAudioRecord.clearSource(); s.close(); }
    }
    /** The field was left or the keyboard went away meanwhile: nothing goes in. */
    @Test public void anotherFieldGetsNothing() throws Exception {
        java.net.ServerSocket s = serve(new java.util.ArrayList<>(), q -> q.path.equals("/v1/transcribe") ? spoken("Маргааш уулзъя.") : "{\"stream\":false}"); String url = "http://127.0.0.1:" + s.getLocalPort();
        try {
            app(0); listen(url, "За"); ends(url); EditText other = new EditText(RuntimeEnvironment.getApplication()), mine = field; field = other; app(0); EditorInfo next = info(); next.fieldId = 2; set(android.inputmethodservice.InputMethodService.class, "mInputEditorInfo", next); service.onStartInput(next, false); settled(); assertEquals("", other.getText().toString()); assertEquals("За", mine.getText().toString()); assertEquals(DraftFlow.State.IDLE, state());
            open(InputType.TYPE_CLASS_TEXT, 0); app(0); listen(url, "За"); ends(url); service.onFinishInputView(false); settled(); assertEquals("За", text());
        } finally { s.close(); }
    }
    /** From the microphone key on: the words that come while speaking stay out of the field and off the keyboard. */
    @Test public void fromTheVoiceKey() throws Exception {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.RECORD_AUDIO); app(0); field.setText("За"); field.setSelection(2); open("http://127.0.0.1:9"); ((Sfx) get("sfx")).on = true;
        java.lang.reflect.Method m = Speech.class.getDeclaredMethod("said", int.class, String.class); m.setAccessible(true);
        service.mic(); assertEquals(DraftFlow.State.RECORDING, state()); m.invoke(get("speech"), 0, "маргааш"); Shadows.shadowOf(Looper.getMainLooper()).idle(); assertEquals("За", text()); assertFalse(onKeyboard().contains("маргааш")); assertEquals(0, writes); call("cancel"); assertEquals("За", text());
    }
    /** One key asks the app for its text once, however much was learned. */
    @Test public void oneQuestionForAKey() throws Exception {
        int[] asked = {0}; new Store(service).set("learn", true); field.setText("");
        connection = new BaseInputConnection(field, true) {
            @Override public android.text.Editable getEditable() { return field.getText(); }
            @Override public CharSequence getTextBeforeCursor(int n, int f) { asked[0]++; return super.getTextBeforeCursor(n, f); }
            @Override public CharSequence getSelectedText(int f) { asked[0]++; return super.getSelectedText(f); }
        };
        for (String f : new String[]{"mInputConnection", "mStartedInputConnection"}) set(android.inputmethodservice.InputMethodService.class, f, connection);
        open("http://127.0.0.1:9"); type("маргааш"); asked[0] = 0; type(" уулзъя"); int keys = 7; assertTrue(asked[0] + " questions for " + keys + " keys", asked[0] <= 3 * keys); assertEquals("Маргааш уулзъя", text());
    }
    /** What was copied: into the field, answered or turned into Mongolian. Nothing is sent before a tap. */
    @Test public void whatWasCopied() throws Exception {
        java.util.List<String> asked = java.util.Collections.synchronizedList(new java.util.ArrayList<>()); String[] code = {null}; java.nio.charset.Charset utf = java.nio.charset.StandardCharsets.UTF_8; java.net.ServerSocket s = new java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"));
        Thread serving = new Thread(() -> { while (!s.isClosed()) try (java.net.Socket x = s.accept()) {
            java.io.InputStream in = x.getInputStream(); StringBuilder head = new StringBuilder(); while (head.indexOf("\r\n\r\n") < 0) { int c = in.read(); if (c < 0) break; head.append((char) c); }
            java.util.regex.Matcher n = java.util.regex.Pattern.compile("(?i)content-length: (\\d+)").matcher(head); String body = n.find() ? new String(in.readNBytes(Integer.parseInt(n.group(1))), utf) : ""; asked.add(body);
            byte[] b = (code[0] != null ? "{\"error\":{\"code\":\"" + code[0] + "\"}}" : "{\"raw_text\":\"\",\"final_text\":\"" + (body.contains("\"scam\"") ? "Залилан байж магадгүй\\n\\nМөнгө шилжүүлэхээсээ өмнө тэр хүн рүүгээ өөрт чинь байсан дугаараар залгаад асуу.\\n\\n• Танил хүн яаралтай мөнгө гуйж байна.\\n• Өөр хүний данс өгсөн.\\n\\nМөнгө аль хэдийн шилжүүлсэн бол банк, цагдаа (102) руу одоо залга." : body.contains("mongolian") ? "Хурал маргааш 10 цагт." : body.contains("Монголын") ? "Алтай Таван Богд уулын Хүйтэн оргил, 4374 метр." : "Хараад хэлье.") + "\",\"new_text\":true,\"answer\":true,\"warnings\":[]}").getBytes(utf);
            x.getOutputStream().write(("HTTP/1.1 " + (code[0] != null ? 402 : 200) + " X\r\nContent-Length: " + b.length + "\r\nConnection: close\r\n\r\n").getBytes(utf)); x.getOutputStream().write(b);
        } catch (java.io.IOException | RuntimeException e) { } }); serving.setDaemon(true); serving.start();
        try {
            open("http://127.0.0.1:" + s.getLocalPort()); assertEquals(java.util.Arrays.asList("Хуулсан"), tools()); shoot("clip-tools");
            type("са"); assertEquals("words come first", java.util.Collections.emptyList(), tools()); field.setText("");
            copy(android.content.ClipData.newPlainText("", "Монголын хамгийн өндөр уул юу вэ?")); assertEquals("Хариулах", tools().get(1)); assertTrue(tools().get(0), tools().get(0).startsWith("Монголын хам")); shoot("clip-fresh"); assertTrue("nothing leaves the phone by itself", asked.isEmpty());
            tool(1); assertNotNull(get("reading")); shoot("clip-reading"); read(); assertEquals("", text()); assertTrue(asked.get(0), asked.get(0).startsWith("{\"task\":\"reply\",\"text\":\"Монголын хамгийн өндөр уул юу вэ?\"")); shoot("clip-answer");
            click("Оруулах"); assertEquals("Алтай Таван Богд уулын Хүйтэн оргил, 4374 метр.", text()); call("takeBack"); assertEquals("", text());
            copy(android.content.ClipData.newPlainText("", "The meeting is at 10 am tomorrow")); assertEquals(java.util.Arrays.asList("Монголоор", "Хариулах"), tools()); shoot("clip-foreign"); tool(0); read(); assertTrue(asked.get(1), asked.get(1).startsWith("{\"task\":\"mongolian\"")); assertEquals("Хурал маргааш 10 цагт.", get("answer")); click("Хаах");
            copy(android.content.ClipData.newPlainText("", "Маргааш уулзах уу?")); tool(0); assertEquals("one tap puts it in", "Маргааш уулзах уу?", text()); field.setText(""); draw(); assertEquals("and it is not offered again", "Хуулсан", tools().get(0));
            tool(0); shoot("clip-list"); assertNull("not the keys", named(root, "Тогтоох")); click("⋯"); shoot("clip-open"); click("Хариулах"); read(); assertEquals("Хараад хэлье.", get("answer")); assertNotNull(named(root, "Өөрөөр хэлэх")); click("Хаах");
            tool(0); click("Монголын хамгийн өндөр уул юу вэ?"); assertEquals("Монголын хамгийн өндөр уул юу вэ?", text()); field.setText("");
            android.content.ClipData secret = android.content.ClipData.newPlainText("", "нууц үг 123"); android.os.PersistableBundle b = new android.os.PersistableBundle(); b.putBoolean("android.content.extra.IS_SENSITIVE", true); secret.getDescription().setExtras(b); copy(secret); assertEquals("a password is left alone", "Хуулсан", tools().get(0)); tool(0); assertNull(named(root, "нууц үг 123")); click("Буцах");
            // Money and an account number in it: the signs of a fraud are looked for, and what is found is only shown.
            copy(android.content.ClipData.newPlainText("", "Анаа яаралтай 350000 төгрөг хэрэг болоод, 5012345678 руу явуулаач")); assertEquals("Залилан шалгах", tools().get(1)); assertEquals(2, tools().size()); shoot("clip-risky"); int had = asked.size(); tool(1); read(); assertEquals(had + 1, asked.size()); assertTrue(asked.get(had), asked.get(had).startsWith("{\"task\":\"scam\",\"text\":\"Анаа"));
            assertTrue(((String) get("answer")).startsWith("Залилан байж магадгүй")); assertNull("not for the field", named(root, "Оруулах")); assertNull(named(root, "Өөрөөр хэлэх")); shoot("clip-scam"); click("Хаах"); assertEquals("", text());
            tool(0); click("⋯"); shoot("clip-risky-open"); assertNotNull(named(root, "Залилан шалгах")); click("Хариулах"); read(); assertNotNull("an ordinary answer again", named(root, "Оруулах")); click("Хаах");
            AsrClient own = new AsrClient("http://127.0.0.1:" + s.getLocalPort(), 5000, 5000, true, null); own.edit("", "Найздаа уулзъя гэж бич"); assertFalse(asked.get(asked.size() - 1).contains("about")); own.about = () -> "Би \"сурагч\""; own.edit("", "Найздаа уулзъя гэж бич"); assertTrue(asked.get(asked.size() - 1), asked.get(asked.size() - 1).contains(",\"about\":\"Би \\\"сурагч\\\"\"")); own.scam("350000 явуул", null); assertFalse("only when Zev writes", asked.get(asked.size() - 1).contains("about"));
            // A picture, chosen or copied.
            Bitmap page = Bitmap.createBitmap(3000, 2000, Bitmap.Config.ARGB_8888); page.eraseColor(0xffffffff); java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream(); page.compress(Bitmap.CompressFormat.PNG, 100, png); android.net.Uri uri = android.net.Uri.parse("content://test/shot.png");
            Shadows.shadowOf(service.getContentResolver()).registerInputStreamSupplier(uri, () -> new java.io.ByteArrayInputStream(png.toByteArray())); String jpeg = PickActivity.read(service, uri); assertTrue(jpeg.startsWith("/9j/")); byte[] small = android.util.Base64.decode(jpeg, 0); Bitmap back = android.graphics.BitmapFactory.decodeByteArray(small, 0, small.length); assertEquals(1600, back.getWidth()); assertEquals(1067, back.getHeight());
            ZevKeyboard.chosen(jpeg); draw(); assertEquals(java.util.Arrays.asList("Зургийг орчуулах", "Зурагт хариулах"), tools()); shoot("clip-picture"); tool(1); read(); String last = asked.get(asked.size() - 1); assertTrue(last.startsWith("{\"task\":\"reply\",\"text\":\"\",\"image\":\"/9j/")); click("Хаах"); assertEquals("used once", "Хуулсан", tools().get(0));
            copy(new android.content.ClipData("", new String[]{"image/png"}, new android.content.ClipData.Item(uri))); assertEquals("Зургийг орчуулах", tools().get(0)); tool(0); read(); last = asked.get(asked.size() - 1); assertTrue(last.startsWith("{\"task\":\"edit\",\"text\":\"\",\"instruction\":\"Энэ зурган")); click("Хаах");
            code[0] = "plan_required"; tool(0); click("Хариулах"); read(); assertEquals("plan_required", ((DraftFlow) get("flow")).errorCode); assertNotNull(named(root, "Plus үзэх")); call("cancel"); code[0] = null;
            new Store(service).set("copied", false); copy(android.content.ClipData.newPlainText("", "санахгүй")); assertEquals("can be turned off", "Хуулсан", tools().get(0)); new Store(service).set("copied", true);
        } finally { s.close(); }
    }
    @Test @Config(qualifiers = "+night") public void clipListDark() throws Exception { open("http://127.0.0.1:9"); copy(android.content.ClipData.newPlainText("", "Can you send the file before Friday?")); copy(android.content.ClipData.newPlainText("", "Маргааш хэдэн цагт завтай вэ? Кофе уух уу?")); set(ZevKeyboard.class, "clipSeen", System.currentTimeMillis() + 1); field.setText("за "); draw(); shoot("clip-tools-dark"); tool(0); click("⋯"); shoot("clip-list-dark"); }
    @Test public void shortWordsAndTheAppInFront() throws Exception {
        Snippets s = new Snippets(); s.add("миний хаяг", "СБД, 5-р байр.\nКод 12."); Store store = new Store(service); store.secret("snippets", s.encode()); set(ZevKeyboard.class, "snippets", s); set(ZevKeyboard.class, "voiceAllowed", true);
        field.setText(""); hear(s.mark("Миний хаяг.")); assertEquals("nothing but the snippet, as it was written", "СБД, 5-р байр.\nКод 12.", text());
        field.setText(""); hear(s.mark("Үүнийг миний хаяг руу явуул.")); assertEquals("Үүнийг СБД, 5-р байр.\nКод 12. руу явуул.", text());
        java.lang.reflect.Method place = ZevKeyboard.class.getDeclaredMethod("place", EditorInfo.class); place.setAccessible(true); EditorInfo chat = new EditorInfo(); chat.packageName = "com.facebook.orca"; EditorInfo mail = new EditorInfo(); mail.packageName = "com.google.android.gm";
        assertEquals("off until the user wants it", Apps.Kind.OTHER, place.invoke(service, chat)); store.set("fit", true); assertEquals(Apps.Kind.CHAT, place.invoke(service, chat)); assertEquals(Apps.Kind.WORK, place.invoke(service, mail));
        set(ZevKeyboard.class, "place", Apps.Kind.CHAT); field.setText(""); hear("Маргааш уулзъя."); assertEquals("Маргааш уулзъя", text());
        SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); a.step = null; a.tab = 2; call(a, "show"); app(a, "app-style-words"); press(a, "Товч үг"); app(a, "app-snippets"); a.onBackPressed(); assertTrue("back to the list", shows(a.getWindow().getDecorView(), "Миний үгс"));
    }
    /** Robolectric has no Keystore, so nothing encrypted can be stored here: only what is sent and read. */
    @Test public void theSameWordsOnEveryDevice() throws Exception {
        Store store = new Store(service); Words w = new Words(); w.add("клауд", "Claude"); Snippets s = new Snippets(); s.add("миний хаяг", "Дархан\n5-р \"баг\"");
        String body = Lists.body(w, s, null); assertEquals("{\"words\":[[\"клауд\",\"Claude\"]],\"snippets\":[[\"миний хаяг\",\"Дархан\\u000a5-р \\\"баг\\\"\"]]}", body);
        java.util.Map<String, Object> read = Json.object(Json.parse(body)); assertEquals(w.encode(), Lists.words(read).encode()); assertEquals(s.encode(), Lists.snippets(read).encode());
        assertTrue(Lists.body(new Words(), new Snippets(), body).endsWith(",\"snippets\":[],\"before\":" + body + "}"));
        assertFalse(Lists.sync(store, b -> null)); assertFalse("off until the user wants it", Lists.due(store)); store.set("sync", true); assertTrue(Lists.due(store));
        store.number("age", 2, true); SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); a.step = null; a.tab = 2; call(a, "show"); app(a, "app-style");
    }
    @Test public void myWords() throws Exception {
        Words w = new Words(); w.add("клауд", "Claude"); w.add("", "Тэнүүн"); new Store(service).secret("words", w.encode()); SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); a.step = null; a.tab = 2; call(a, "show"); press(a, "Миний үгс"); app(a, "app-words"); press(a, "Хэв маяг"); assertTrue(shows(a.getWindow().getDecorView(), "Товч үг")); press(a, "Бичдэгээс минь сур"); app(a, "app-own");
    }
    /** The phone is turned while a phrase is being written: the page and the words stay, a password never. */
    @Test public void turningThePhone() throws Exception {
        new Store(service).set("welcomed", true); org.robolectric.android.controller.ActivityController<SetupActivity> c = Robolectric.buildActivity(SetupActivity.class).setup(); SetupActivity a = c.get(); a.step = null; a.tab = 2; call(a, "show"); press(a, "Товч үг"); java.util.List<EditText> f = fields(a.getWindow().getDecorView(), new java.util.ArrayList<>()); f.get(0).setText("миний хаяг"); f.get(1).setText("Дархан, 5-р баг");
        c.recreate(); a = c.get(); f = fields(a.getWindow().getDecorView(), new java.util.ArrayList<>()); assertEquals("миний хаяг", f.get(0).getText().toString()); assertEquals("Дархан, 5-р баг", f.get(1).getText().toString());
        webKey("AIzaTest"); c = Robolectric.buildActivity(SetupActivity.class, new android.content.Intent().putExtra(SetupActivity.EXTRA_FOCUS_ACCOUNT, true)).setup(); a = c.get(); press(a, "Имэйлээр бүртгүүлэх"); f = fields(a.getWindow().getDecorView(), new java.util.ArrayList<>()); f.get(1).setText("nuutsug1"); c.recreate(); for (EditText e : fields(c.get().getWindow().getDecorView(), new java.util.ArrayList<>())) assertNotEquals("nuutsug1", e.getText().toString());
    }
    private static java.util.List<EditText> fields(View v, java.util.List<EditText> all) { if (v instanceof EditText) all.add((EditText) v); else if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) fields(((android.view.ViewGroup) v).getChildAt(i), all); return all; }
    /** Whoever takes over the phone does not find the last person's words. */
    @Test public void leavingTakesTheWordsAlong() throws Exception {
        Store s = new Store(service); SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); assertFalse((boolean) result(a, "own")); s.set("learn", true);
        for (String kept : new String[]{"words", "snippets", "style", "clips", "about"}) s.text(kept, "x"); /* there is no key store here */ assertTrue((boolean) result(a, "own"));
        call(a, "askLeave"); android.app.AlertDialog d = (android.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog(); d.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).performClick(); Shadows.shadowOf(Looper.getMainLooper()).idle(); assertTrue((boolean) result(a, "own"));
        call(a, "askLeave"); d = (android.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog(); d.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick(); Shadows.shadowOf(Looper.getMainLooper()).idle(); assertFalse((boolean) result(a, "own")); assertEquals("", s.text("words") + s.text("snippets") + s.text("style") + s.text("clips") + s.text("about")); assertTrue("and the open keyboard forgets too", s.flag("wipe", false));
    }
    private static Object result(Object on, String name) throws Exception { java.lang.reflect.Method m = on.getClass().getDeclaredMethod(name); m.setAccessible(true); return m.invoke(on); }
    private void draw() throws Exception { java.lang.reflect.Method m = ZevKeyboard.class.getDeclaredMethod("draw"); m.setAccessible(true); m.invoke(service); layout(); }

    /** Made-up levels: this only shows how the wave is drawn. */
    private void speak() throws Exception {
        for (int i = 0; i < 24; i++) { float v = .25f + .75f * Math.abs((float) Math.sin(i * 1.9)); ((LevelView) get("levels")).push(v); ((Orb) get("orb")).push(v); Shadows.shadowOf(Looper.getMainLooper()).idleFor(60, TimeUnit.MILLISECONDS); root.draw(new Canvas(Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888))); }
    }
    @Test @Config(qualifiers = "+night") public void voiceDark() throws Exception { set(ZevKeyboard.class, "voiceAllowed", true); DraftFlow flow = (DraftFlow) get("flow"); flow.bind(connection); flow.start(connection); draw(); speak(); shoot("voice-dark"); assertEquals("listening takes exactly the room of the keys", board.fullHeight(), root.getHeight()); }
    /** Sign-in screens. The stored session is made up; nothing goes over the network. */
    @Test public void account() throws Exception {
        webKey("AIzaTest");
        android.content.Intent open = new android.content.Intent().putExtra(SetupActivity.EXTRA_FOCUS_ACCOUNT, true);
        SetupActivity a = Robolectric.buildActivity(SetupActivity.class, open).setup().get(); assertEquals(SetupActivity.Step.ACCOUNT, a.step); app(a, "app-account");
        press(a, "Имэйлээр бүртгүүлэх"); assertTrue(shows(a.getWindow().getDecorView(), "Бүртгэл үүсгэх")); app(a, "app-register");
        press(a, "Буцах"); press(a, "Бүртгэлтэй юу?  Нэвтрэх"); assertTrue(shows(a.getWindow().getDecorView(), "Имэйлээр нэвтрэх")); app(a, "app-login");
        press(a, "Нууц үгээ мартсан уу?"); assertTrue(shows(a.getWindow().getDecorView(), "Холбоос авах")); app(a, "app-reset");
        press(a, "Буцах"); press(a, "Нэвтрэх"); assertTrue(shows(a.getWindow().getDecorView(), SetupActivity.says("bad_email"))); app(a, "app-account-problem");
    }
    /** With Google allowed on the server its button comes first, by day and by night, and is read as plain words. */
    @Test public void accountWithGoogle() throws Exception {
        webKey("AIzaTest"); Store s = new Store(RuntimeEnvironment.getApplication()); s.set("google", true);
        for (String night : new String[]{"notnight", "night"}) {
            RuntimeEnvironment.setQualifiers("+" + night); SetupActivity a = Robolectric.buildActivity(SetupActivity.class, new android.content.Intent().putExtra(SetupActivity.EXTRA_FOCUS_ACCOUNT, true)).setup().get(); View all = a.getWindow().getDecorView();
            java.util.ArrayList<View> found = new java.util.ArrayList<>(); all.findViewsWithText(found, "Google-ээр үргэлжлүүлэх", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION); assertEquals(1, found.size()); app(a, "app-account-google-" + night);
        }
        RuntimeEnvironment.setQualifiers("+notnight");
    }
    /** How full the month is stays in sight: on the first screen of the app and next to the voice button. */
    @Test public void monthInSight() throws Exception {
        Usage u = new Usage("plus", 42, 4140, 60, Usage.now().plusMonths(1).withDayOfMonth(1).toString()), low = new Usage("free", 91, 160, 60, u.resets), none = new Usage("free", 100, 0, 45, u.resets);
        Store s = new Store(service); assertNull(s.usage()); s.usage(u); assertEquals(u.line(), s.usage().line());
        set(ZevKeyboard.class, "voiceAllowed", true); DraftFlow flow = (DraftFlow) get("flow");
        for (Usage each : new Usage[]{u, low}) { s.usage(each); flow.bind(connection); assertTrue(flow.start(connection)); draw(); speak(); assertTrue(shows(root, each.brief())); shoot(each.low() ? "voice-month-low" : "voice-month"); flow.cancel(); draw(); }
        // Free has a few calls of Zev a month. When they are gone the way to more stands right there, and only then.
        for (String code : new String[]{"plan_required", "quota_exceeded"}) { s.usage(none); flow.bind(connection); assertTrue(flow.start(connection)); assertTrue(flow.refuse(connection, code)); draw(); assertTrue(shows(root, "Plus үзэх")); shoot("more-" + code); flow.cancel(); draw(); }
        assertFalse(shows(root, "Plus үзэх")); low.zev = 3; none.zev = 0;
        webKey("AIzaTest"); s.set("welcomed", true);
        for (Usage each : new Usage[]{u, low, none}) {
            s.usage(each); SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); java.lang.reflect.Method m = SetupActivity.class.getDeclaredMethod("month", android.widget.LinearLayout.class); m.setAccessible(true);
            android.widget.LinearLayout page = new android.widget.LinearLayout(a); page.setOrientation(android.widget.LinearLayout.VERTICAL); page.setBackgroundColor(0xffcfe3fb); page.setPadding(24, 0, 24, 40); a.setContentView(page); m.invoke(a, page);
            assertTrue(shows(page, each.brief()) && shows(page, each.rest()) && shows(page, each.name()) && shows(page, "Plus үзэх") == (each != u)); app(a, "app-month-" + each.percent);
        }
    }
    private static Object page(Class<?> pages, String name) { for (Object o : pages.getEnumConstants()) if (((Enum<?>) o).name().equals(name)) return o; throw new AssertionError(name); }
    /** «Миний тухай»: the question goes to the user's own assistant, the answer comes back by a tap and is kept only when they say so. */
    @Test public void aboutMe() throws Exception { about(""); }
    @Test @Config(qualifiers = "w360dp-h640dp-night-320dpi", fontScale = 1.3f) public void aboutMeSmallDark() throws Exception { about("-small-dark"); }
    private void about(String look) throws Exception {
        webKey("AIzaTest"); Store s = new Store(service); s.set("welcomed", true); s.number("age", 1, true); SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); View all = a.getWindow().getDecorView();
        press(a, "Хэв маяг"); app(a, "app-style" + look); press(a, "Миний тухай"); assertTrue(shows(all, About.WHY) && shows(all, About.WHERE)); assertFalse(shows(all, "Хадгалах") || shows(all, "Устгах") || shows(all, About.PASTE)); app(a, "app-about-empty" + look);
        while (Shadows.shadowOf(a).getNextStartedActivity() != null) { } press(a, "ChatGPT"); assertEquals("https://chatgpt.com/", Shadows.shadowOf(a).getNextStartedActivity().getDataString()); android.content.ClipboardManager board = service.getSystemService(android.content.ClipboardManager.class); assertEquals(About.ASK, board.getPrimaryClip().getItemAt(0).getText().toString());
        assertTrue(shows(all, About.COPIED)); assertFalse(shows(all, "ChatGPT")); app(a, "app-about-asked" + look); press(a, About.PASTE); assertFalse("the question is no answer", shows(all, "Хадгалах"));
        String me = "Хэн бэ: Тэмүүлэн, 10-р ангийн сурагч\nЯаж бичдэг: найздаа товч, багшдаа хүндэтгэлтэй\nСүүлийн үед: робот хийж байгаа"; board.setPrimaryClip(android.content.ClipData.newPlainText("", me)); press(a, About.PASTE); assertTrue(shows(all, me) && shows(all, "Хадгалах")); assertFalse(shows(all, About.PASTE)); app(a, "app-about-new" + look);
        assertNull(About.brought("  ")); assertEquals(me, About.brought(me + "\n")); String longer = About.brought("Нэг өгүүлбэр байна. ".repeat(200)); assertTrue(longer.length() <= About.LONGEST && longer.endsWith("байна."));
    }
    /** Their assistant sent a text through the link: shown, kept only by a tap, and then deleted from the server. */
    @Test public void aboutCame() throws Exception {
        String token = "h." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("{\"email_verified\":true}".getBytes(java.nio.charset.StandardCharsets.UTF_8)) + ".s", me = "Хэн бэ: Тэмүүлэн, 10-р ангийн сурагч"; java.util.List<String> asked = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        java.net.ServerSocket server = new java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"));
        Thread serving = new Thread(() -> { while (!server.isClosed()) try (java.net.Socket x = server.accept()) {
            java.io.InputStream in = x.getInputStream(); StringBuilder h = new StringBuilder(); while (h.indexOf("\r\n\r\n") < 0) { int c = in.read(); if (c < 0) break; h.append((char) c); }
            String what = h.toString().split(" HTTP")[0]; if (what.endsWith("/v1/about")) asked.add(what); byte[] b = (what.equals("GET /v1/about") ? "{\"linked\":true,\"text\":\"" + me + "\",\"at\":1}" : "{}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
            x.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: " + b.length + "\r\nConnection: close\r\n\r\n").getBytes()); x.getOutputStream().write(b);
        } catch (java.io.IOException e) { /* the next one */ } }); serving.setDaemon(true); serving.start();
        android.os.Bundle meta = Shadows.shadowOf(service.getPackageManager()).getInternalMutablePackageInfo(service.getPackageName()).applicationInfo.metaData; String before = meta.getString("ZEV_API_BASE_URL"); meta.putString("ZEV_API_BASE_URL", "http://127.0.0.1:" + server.getLocalPort());
        try {
            webKey("AIzaTest"); Store s = new Store(service); s.set("welcomed", true); s.number("age", 1, true); SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); View all = a.getWindow().getDecorView();
            press(a, "Хэв маяг"); press(a, "Миний тухай"); Field f = SetupActivity.class.getDeclaredField("account"), g = SetupActivity.class.getDeclaredField("stage"), n = SetupActivity.class.getDeclaredField("came"); f.setAccessible(true); g.setAccessible(true); n.setAccessible(true); Account who = new Account("http://127.0.0.1:1", "http://127.0.0.1:1", "AIzaTest", new Account.Vault() { public String load() { return token + "\nr\n" + Long.MAX_VALUE / 2 + "\ntemuge@example.com"; } public boolean save(String x) { return true; } public void clear() {} }); /* without a key store the page forgets who is signed in when it is drawn */
            n.set(a, null); f.set(a, who); ((android.view.ViewGroup) g.get(a)).removeAllViews(); call(a, "home"); waitFor(all, About.CAME); assertTrue(shows(all, me) && shows(all, "Хадгалах") && shows(all, "Болих")); assertEquals("", s.text("about")); app(a, "app-about-came"); assertEquals(java.util.List.of("GET /v1/about"), asked);
            f.set(a, who); press(a, "Болих"); waitFor(all, About.WHY); assertFalse(shows(all, me)); for (int i = 0; i < 150 && asked.size() < 2; i++) Thread.sleep(20); assertEquals("DELETE /v1/about", asked.get(1)); assertEquals("", s.text("about"));
        } finally { meta.putString("ZEV_API_BASE_URL", before); server.close(); }
    }
    /** Home and settings of somebody who is signed in: who, how much is left, the keyboard to try, and the way out. */
    @Test public void signedIn() throws Exception {
        webKey("AIzaTest"); Store s = new Store(service); s.set("welcomed", true); s.number("age", 1, true); s.usage(new Usage("pro", 27, 23640, 60, Usage.now().plusMonths(1).withDayOfMonth(1).toString()));
        String token = "h." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("{\"email_verified\":true}".getBytes(java.nio.charset.StandardCharsets.UTF_8)) + ".s";
        Account me = new Account("http://127.0.0.1:1", "http://127.0.0.1:1", "AIzaTest", new Account.Vault() { public String load() { return token + "\nr\n" + Long.MAX_VALUE / 2 + "\ntemuge@example.com"; } public boolean save(String x) { return true; } public void clear() {} });
        SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); Field f = SetupActivity.class.getDeclaredField("account"), g = SetupActivity.class.getDeclaredField("stage"); f.setAccessible(true); g.setAccessible(true);
        for (int tab : new int[]{0, 3}) { a.step = null; a.tab = tab; f.set(a, me); ((android.view.ViewGroup) g.get(a)).removeAllViews(); call(a, "home"); View all = a.getWindow().getDecorView(); assertTrue(shows(all, "temuge@example.com") && shows(all, "6 цаг 34 мин") && shows(all, "Pro")); assertFalse(shows(all, "Бүртгэлээ устгах")); app(a, tab == 0 ? "app-home-signed" : "app-settings-signed"); }
        java.util.ArrayList<View> rows = new java.util.ArrayList<>(); f.set(a, me); ((android.view.ViewGroup) g.get(a)).removeAllViews(); call(a, "home"); a.getWindow().getDecorView().findViewsWithText(rows, "Бүртгэл нээх", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION); assertTrue(rows.size() == 1 && rows.get(0).hasOnClickListeners());
        Class<?> pages = Class.forName("com.zevqora.zevvoice.SetupActivity$Sub"); java.lang.reflect.Field deep = SetupActivity.class.getDeclaredField("sub"); deep.setAccessible(true); deep.set(a, page(pages, "ACCOUNT")); ((android.view.ViewGroup) g.get(a)).removeAllViews(); call(a, "home");
        View all = a.getWindow().getDecorView(); assertTrue(shows(all, "Бүртгэлээ устгах") && shows(all, "Гарах") && shows(all, "Үгсээ бүх төхөөрөмж дээрээ")); app(a, "app-account-page");
    }
    /** How speech is heard: three ways, the languages on the phone, and what "only offline" changes elsewhere. */
    @Test public void hearing() throws Exception {
        webKey("AIzaTest"); org.robolectric.shadows.ShadowBuild.setSupported64BitAbis(new String[]{"arm64-v8a"}); Store s = new Store(service); s.set("welcomed", true); s.number("age", 1, true); File dir = new File(service.getNoBackupFilesDir(), "voices"); dir.mkdirs();
        SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); View all = a.getWindow().getDecorView(); a.step = null; a.tab = 1; call(a, "show"); assertTrue(shows(all, "Яриа таних горим") && shows(all, "Автомат")); app(a, "app-keyboard-hear"); press(a, "Яриа таних горим");
        for (String t : new String[]{"Автомат", "Хэл татвал илүү зөв танина, интернэтгүй ч ажиллана.", "Зөвхөн офлайн", "Таны яриа төхөөрөмжөөс гарахгүй.", "Үүлэн үйлчилгээ", "Интернэт ашиглан яриаг танина.", "Төхөөрөмж дээрх хэлнүүд", "Монгол", "39 MB", "English, Русский"}) assertTrue(t, shows(all, t)); assertFalse(shows(all, "Автоматаар таних")); app(a, "app-hear");
        press(a, "Зөвхөн офлайн"); assertEquals(Voices.PHONE, s.number("hear", 0)); assertTrue(shows(all, "Офлайн ярихын тулд доороос хэлээ татна уу."));
        for (Voices.Item i : Offline.of(service).items) try (java.io.RandomAccessFile f = new java.io.RandomAccessFile(new File(dir, i.name), "rw")) { f.setLength(i.size); } // as long as the real ones; only what the page says is looked at here
        call(a, "show"); assertTrue(shows(all, "Автоматаар таних") && shows(all, "Бэлэн") && shows(all, "Устгах")); assertFalse(shows(all, "Офлайн ярихын тулд доороос хэлээ татна уу.")); { java.util.ArrayList<View> v = new java.util.ArrayList<>(); all.findViewsWithText(v, "Русский", View.FIND_VIEWS_WITH_TEXT); for (View x : v) if ("Русский".contentEquals(((android.widget.TextView) x).getText())) assertTrue(((View) x.getParent()).performClick()); } assertEquals("ru", s.text("hearLang")); app(a, "app-hear-ready");
        s.set("night", true); a = Robolectric.buildActivity(SetupActivity.class).setup().get(); a.step = null; a.tab = 1; call(a, "show"); press(a, "Яриа таних горим"); app(a, "app-hear-night"); s.set("night", false);
        // Only offline: nothing to agree to, the microphone alone is asked for.
        s.number("agreed", 2, true); Shadows.shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(android.Manifest.permission.RECORD_AUDIO); a = Robolectric.buildActivity(SetupActivity.class, new android.content.Intent().putExtra(SetupActivity.EXTRA_FOCUS_MIC, true)).setup().get(); all = a.getWindow().getDecorView(); app(a, "app-hear-microphone"); assertTrue(shows(all, "Зөвхөн товч дарсан үед сонсоно. Дуу чинь утаснаас гарахгүй.")); assertEquals(2, s.number("agreed", 0));
        for (File f : dir.listFiles()) f.delete(); s.number("hear", 0, true); s.text("hearLang", "");
    }
    /** The plans page: closed, open, and the whole way from the button to the plan with a server of our own. */
    @Test public void plans() throws Exception {
        java.util.concurrent.atomic.AtomicBoolean open = new java.util.concurrent.atomic.AtomicBoolean(), paid = new java.util.concurrent.atomic.AtomicBoolean(); String resets = Usage.now().plusMonths(1).withDayOfMonth(1).toString();
        String token = "h." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("{\"email_verified\":true}".getBytes(java.nio.charset.StandardCharsets.UTF_8)) + ".s"; int[] renewed = {0};
        java.net.ServerSocket server = new java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"));
        Thread serving = new Thread(() -> { while (!server.isClosed()) try (java.net.Socket x = server.accept()) {
            java.io.InputStream in = x.getInputStream(); StringBuilder h = new StringBuilder(); while (h.indexOf("\r\n\r\n") < 0) { int c = in.read(); if (c < 0) break; h.append((char) c); }
            java.util.regex.Matcher n = java.util.regex.Pattern.compile("(?i)content-length: (\\d+)").matcher(h); if (n.find()) in.readNBytes(Integer.parseInt(n.group(1))); String p = h.toString().split(" ")[1], plan = paid.get() ? "plus" : "free";
            if (p.equals("/v1/token")) renewed[0]++; byte[] b = (p.equals("/v1/token") ? "{\"id_token\":\"" + token + "\",\"refresh_token\":\"r\",\"expires_in\":\"3600\"}" : p.equals("/v1/config") ? "{\"prices\":" + (open.get() ? "{\"plus\":3900,\"pro\":14900}" : "null") + "}" : p.equals("/v1/checkout") ? "{\"id\":77,\"url\":\"https://byl.mn/h/checkout/77/x\"}" : p.equals("/v1/checkout/77") ? "{\"plan\":" + (paid.get() ? "\"plus\"" : "null") + "}"
                    : p.equals("/v1/account") ? "{\"until\":" + (paid.get() ? "1801000000" : "null") + ",\"usage\":{\"plan\":\"" + plan + "\",\"share\":0.2,\"left_seconds\":700,\"today_seconds\":60,\"resets\":\"" + resets + "\"}}" : "{}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
            x.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: " + b.length + "\r\nConnection: close\r\n\r\n").getBytes()); x.getOutputStream().write(b);
        } catch (java.io.IOException e) { /* the next one */ } }); serving.setDaemon(true); serving.start();
        android.os.Bundle meta = Shadows.shadowOf(service.getPackageManager()).getInternalMutablePackageInfo(service.getPackageName()).applicationInfo.metaData; String before = meta.getString("ZEV_API_BASE_URL"); meta.putString("ZEV_API_BASE_URL", "http://127.0.0.1:" + server.getLocalPort());
        try {
            webKey("AIzaTest"); Store s = new Store(service); s.set("welcomed", true); s.number("age", 1, true); s.usage(new Usage("free", 20, 700, 60, resets));
            SetupActivity a = Robolectric.buildActivity(SetupActivity.class, new android.content.Intent().putExtra(SetupActivity.EXTRA_FOCUS_PLANS, true)).setup().get(); View all = a.getWindow().getDecorView(); waitFor(all, Plans.SHUT);
            assertTrue(shows(all, "Багц") && shows(all, "Нэвтрэх")); assertFalse(shows(all, "Plus авах")); app(a, "app-plans-shut");
            Account me = new Account("http://127.0.0.1:1", "http://127.0.0.1:" + server.getLocalPort(), "AIzaTest", new Account.Vault() { public String load() { return token + "\nr\n" + Long.MAX_VALUE / 2 + "\ntemuge@example.com"; } public boolean save(String x) { return true; } public void clear() {} });
            Field f = SetupActivity.class.getDeclaredField("account"), g = SetupActivity.class.getDeclaredField("stage"); f.setAccessible(true); g.setAccessible(true); open.set(true);
            f.set(a, me); ((android.view.ViewGroup) g.get(a)).removeAllViews(); call(a, "home"); waitFor(all, Plans.OPEN); assertTrue(shows(all, "Plus авах") && shows(all, "Pro авах") && shows(all, "Одоогийн багц")); assertFalse(shows(all, "Төлбөрөө шалгах")); app(a, "app-plans-open");
            press(a, "Plus авах"); android.content.Intent page = null; for (int i = 0; i < 100 && page == null; i++) { Thread.sleep(20); Shadows.shadowOf(Looper.getMainLooper()).idle(); page = Shadows.shadowOf(a).getNextStartedActivity(); }
            assertEquals("https://byl.mn/h/checkout/77/x", page.getDataString()); assertEquals(77, Plans.waiting(s.text("paying"), System.currentTimeMillis()));
            java.lang.reflect.Method back = SetupActivity.class.getDeclaredMethod("settle", boolean.class); back.setAccessible(true); back.invoke(a, true); toast("Төлбөр хараахан ороогүй байна"); assertFalse(s.text("paying").isEmpty());
            paid.set(true); back.invoke(a, false); toast("Plus нээгдлээ. Баярлалаа!"); assertTrue(s.text("paying").isEmpty()); assertEquals("plus", s.usage().plan); assertEquals("a new sign-in token brings the plan", 1, renewed[0]);
            f.set(a, me); ((android.view.ViewGroup) g.get(a)).removeAllViews(); call(a, "home"); waitFor(all, "30 хоног сунгах"); assertTrue(shows(all, "Pro авах") && shows(all, Plans.until(1801000000L))); assertFalse(shows(all, "Plus авах")); app(a, "app-plans-plus");
        } finally { meta.putString("ZEV_API_BASE_URL", before); server.close(); }
    }
    /** Text selected in another app: nothing is asked before a tap, and nothing goes back to that app. */
    @Test public void selectedElsewhere() throws Exception {
        String token = "h." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("{\"email_verified\":true}".getBytes(java.nio.charset.StandardCharsets.UTF_8)) + ".s"; List<String> asked = java.util.Collections.synchronizedList(new ArrayList<>());
        java.net.ServerSocket server = new java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"));
        Thread serving = new Thread(() -> { while (!server.isClosed()) try (java.net.Socket x = server.accept()) {
            java.io.InputStream in = x.getInputStream(); StringBuilder h = new StringBuilder(); while (h.indexOf("\r\n\r\n") < 0) { int c = in.read(); if (c < 0) break; h.append((char) c); }
            java.util.regex.Matcher n = java.util.regex.Pattern.compile("(?i)content-length: (\\d+)").matcher(h); String body = n.find() ? new String(in.readNBytes(Integer.parseInt(n.group(1))), java.nio.charset.StandardCharsets.UTF_8) : ""; asked.add(h.toString().split(" ")[1] + " " + body);
            boolean over = body.contains("\"edit\""); byte[] b = (over ? "{\"error\":{\"code\":\"plan_required\"}}" : "{\"raw_text\":\"x\",\"final_text\":\"Ургамал нарны гэрлээр хоол хийдэг үйл явц.\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
            x.getOutputStream().write(("HTTP/1.1 " + (over ? "402 No" : "200 OK") + "\r\nContent-Type: application/json\r\nContent-Length: " + b.length + "\r\nConnection: close\r\n\r\n").getBytes()); x.getOutputStream().write(b);
        } catch (java.io.IOException e) { /* the next one */ } }); serving.setDaemon(true); serving.start();
        android.os.Bundle meta = Shadows.shadowOf(service.getPackageManager()).getInternalMutablePackageInfo(service.getPackageName()).applicationInfo.metaData; String before = meta.getString("ZEV_API_BASE_URL"); meta.putString("ZEV_API_BASE_URL", "http://127.0.0.1:" + server.getLocalPort());
        try {
            android.content.Intent menu = new android.content.Intent(android.content.Intent.ACTION_PROCESS_TEXT).setType("text/plain").putExtra(android.content.Intent.EXTRA_PROCESS_TEXT, "Photosynthesis is how plants eat light.");
            ReadActivity a = Robolectric.buildActivity(ReadActivity.class, menu).setup().get(); View all = a.getWindow().getDecorView(); new Store(service).number("agreed", 2, true);
            read(a, "read-choose"); tapOn(all, "Тайлбарлах"); assertTrue(shows(all, "Эхлээд апп дотор зөвшөөрөл өгнө үү") && shows(all, "Апп нээх")); tapOn(all, "Хаах"); assertTrue(a.isFinishing()); new Store(service).number("agreed", 1, true);
            a = Robolectric.buildActivity(ReadActivity.class, menu).setup().get(); all = a.getWindow().getDecorView(); tapOn(all, "Орчуулах"); assertTrue("not signed in", shows(all, "Нэвтрэх шаардлагатай")); assertTrue(asked.isEmpty());
            Account me = new Account("http://127.0.0.1:1", "http://127.0.0.1:" + server.getLocalPort(), "AIzaTest", new Account.Vault() { public String load() { return token + "\nr\n" + Long.MAX_VALUE / 2 + "\ntemuge@example.com"; } public boolean save(String x) { return true; } public void clear() {} });
            Field f = ReadActivity.class.getDeclaredField("account"); f.setAccessible(true); a = Robolectric.buildActivity(ReadActivity.class, menu).setup().get(); all = a.getWindow().getDecorView(); f.set(a, me); assertTrue("not before a tap", asked.isEmpty());
            tapOn(all, "Тайлбарлах"); waitFor(all, "Ургамал нарны гэрлээр хоол хийдэг үйл явц."); assertEquals(1, asked.size()); assertTrue(asked.get(0), asked.get(0).startsWith("/v1/text {\"task\":\"explain\",\"text\":\"Photosynthesis")); read(a, "read-answer");
            tapOn(all, "Хуулах"); assertTrue(a.isFinishing()); assertNull("nothing goes back", Shadows.shadowOf(a).getResultIntent()); assertEquals("Ургамал нарны гэрлээр хоол хийдэг үйл явц.", service.getSystemService(android.content.ClipboardManager.class).getPrimaryClip().getItemAt(0).getText().toString());
            a = Robolectric.buildActivity(ReadActivity.class, menu).setup().get(); all = a.getWindow().getDecorView(); f.set(a, me); tapOn(all, "Асуух"); ((android.widget.EditText) field(all)).setText("Энэ юу гэсэн үг вэ?"); read(a, "read-ask"); tapOn(all, "Асуух"); waitFor(all, "Энэ сарын үнэгүй «Зэв ээ» дууслаа"); assertTrue(shows(all, "Багц харах")); read(a, "read-plan");
            String longer = "а".repeat(2001); a = Robolectric.buildActivity(ReadActivity.class, new android.content.Intent(menu).putExtra(android.content.Intent.EXTRA_PROCESS_TEXT, longer)).setup().get(); all = a.getWindow().getDecorView(); f.set(a, me); int so = asked.size(); tapOn(all, "Орчуулах"); assertTrue(shows(all, "Хэт урт байна. 2000 тэмдэгт хүртэл сонгоорой")); assertEquals(so, asked.size());
        } finally { meta.putString("ZEV_API_BASE_URL", before); server.close(); }
    }
    private static void tapOn(View all, String caption) { ArrayList<View> found = new ArrayList<>(); all.findViewsWithText(found, caption, View.FIND_VIEWS_WITH_TEXT); for (View v : found) if (v instanceof android.widget.Button && caption.contentEquals(((android.widget.Button) v).getText())) { v.performClick(); return; } fail(caption); }
    private void read(ReadActivity a, String name) throws Exception { settle(); View old = root; root = a.getWindow().getDecorView(); shoot(name); root = old; }
    private static View field(View v) { if (v instanceof android.widget.EditText) return v; if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) { View f = field(((android.view.ViewGroup) v).getChildAt(i)); if (f != null) return f; } return null; }
    private void toast(String text) throws Exception { for (int i = 0; i < 150 && !text.equals(org.robolectric.shadows.ShadowToast.getTextOfLatestToast()); i++) { Thread.sleep(20); Shadows.shadowOf(Looper.getMainLooper()).idle(); } assertEquals(text, org.robolectric.shadows.ShadowToast.getTextOfLatestToast()); }
    private static void waitFor(View all, String text) throws Exception { for (int i = 0; i < 150 && !shows(all, text); i++) { Thread.sleep(20); Shadows.shadowOf(Looper.getMainLooper()).idle(); } assertTrue(text, shows(all, text)); }
    /** The key this build carries. Tests set it themselves, so they pass with and without app/web-key.txt. */
    private static void webKey(String key) {
        android.app.Application app = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(app.getPackageManager()).getInternalMutablePackageInfo(app.getPackageName()).applicationInfo.metaData.putString("ZEV_FIREBASE_KEY", key);
    }
    private static boolean shows(View v, String text) {
        if (v instanceof android.widget.TextView && text.contentEquals(((android.widget.TextView) v).getText())) return true;
        if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) if (shows(((android.view.ViewGroup) v).getChildAt(i), text)) return true;
        return false;
    }
    /** The end of a long page, for a picture. */
    private void low(SetupActivity a) throws Exception { app(a, "app-home-low"); java.util.ArrayDeque<android.view.View> all = new java.util.ArrayDeque<>(); all.add(a.getWindow().getDecorView()); while (!all.isEmpty()) { android.view.View v = all.poll(); if (v instanceof android.widget.ScrollView) v.scrollTo(0, 1200); if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) all.add(((android.view.ViewGroup) v).getChildAt(i)); } }
    /** First run: one screen per step, and it moves on by itself when the system grants what was asked. Then the three main screens. */
    @Test public void firstRun() throws Exception {
        webKey("");
        org.robolectric.android.controller.ActivityController<SetupActivity> c = Robolectric.buildActivity(SetupActivity.class).setup(); SetupActivity a = c.get();
        assertEquals(SetupActivity.Step.WELCOME, a.step); app(a, "app-welcome"); press(a, "Эхлэх"); assertEquals(SetupActivity.Step.AGE, a.step); app(a, "app-age"); press(a, "13–17"); assertEquals(1, new Store(a).number("age", 0));
        assertEquals(SetupActivity.Step.LEARN, a.step); app(a, "app-learn"); assertFalse("nothing is learned before they said so", new Store(a).flag("learn", false)); press(a, "Үргэлжлүүлэх"); assertTrue("it is on when they only go on", new Store(a).flag("learn", false)); assertEquals(SetupActivity.Step.ENABLE, a.step); app(a, "app-enable");
        for (SetupActivity.Step s : new SetupActivity.Step[]{SetupActivity.Step.SELECT, SetupActivity.Step.MIC, SetupActivity.Step.TRY}) { next(a); app(a, "app-" + s.name().toLowerCase()); assertEquals(s, a.step); if (s == SetupActivity.Step.MIC) {
            Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.RECORD_AUDIO); c.pause().resume(); assertEquals("no account in this build, so straight to trying", SetupActivity.Step.TRY, a.step); break; } }
        app(a, "app-try"); press(a, "Бэлэн боллоо"); assertNull(a.step); app(a, "app-home"); assertNull("not on mobile data by itself", SetupActivity.Getting.pack);
        if (Offline.fits()) { assertTrue(shows(a.getWindow().getDecorView(), "Wi-Fi дээр монгол хэл өөрөө татагдана.")); assertTrue(SetupActivity.Getting.wanted(new Store(a)));
            SetupActivity.Getting.pack = "mn"; SetupActivity.Getting.all = 100; SetupActivity.Getting.done = 40; press(a, "Гар"); press(a, "Нүүр"); assertTrue(shows(a.getWindow().getDecorView(), "Татаж байна… 40%")); low(a); app(a, "app-home-coming"); SetupActivity.Getting.pack = null; press(a, "Гар"); press(a, "Нүүр"); low(a); app(a, "app-home-waits");
            press(a, "Үгүй"); assertFalse("a no is a no, on Wi-Fi too", SetupActivity.Getting.wanted(new Store(a))); assertFalse(shows(a.getWindow().getDecorView(), "Wi-Fi дээр монгол хэл өөрөө татагдана.")); }
        assertTrue(shows(a.getWindow().getDecorView(), "Гараа шалгах"));
        assertTrue("the first page shows how, without a tap", shows(a.getWindow().getDecorView(), "Товч дараад ярина")); press(a, "Яаж ашиглах вэ?"); assertTrue(shows(a.getWindow().getDecorView(), "3 / 5")); press(a, "Дараах"); assertTrue(shows(a.getWindow().getDecorView(), "4 / 5")); app(a, "app-guide-copied"); press(a, "Дараах"); app(a, "app-guide"); press(a, "Ойлголоо"); assertFalse(shows(a.getWindow().getDecorView(), "5 / 5"));
        press(a, "Гар"); assertEquals(1, a.tab); app(a, "app-keyboard"); for (String s : new String[]{"Товч ба байрлал", "Бичих", "Ярих", "Дуу, чичиргээ"}) { press(a, s); app(a, "app-" + s.length() + "-" + s.charAt(0)); a.onBackPressed(); }
        press(a, "Хэв маяг"); assertEquals(2, a.tab); app(a, "app-style");
        press(a, "Тохиргоо"); assertEquals(3, a.tab); app(a, "app-settings"); press(a, "Нууцлал"); app(a, "app-privacy");
        press(a, "Нүүр"); assertEquals(0, a.tab);
        assertNull("set-up is shown once", Robolectric.buildActivity(SetupActivity.class).setup().get().step);
    }
    /** Like an iPhone's or a Samsung's keyboard, by day and night. */
    @Test public void makes() throws Exception { likeOthers(""); }
    @Test @Config(qualifiers = "+night") public void makesDark() throws Exception { likeOthers("-dark"); }
    private void likeOthers(String when) throws Exception {
        Store s = new Store(service);
        for (int i = 1; i < 3; i++) {
            s.number("make", i, true); again(); ZevUi look = (ZevUi) get("ui"); for (int[] p : new int[][]{{look.fg, look.key}, {look.fg, look.control}, {look.fg, look.bg}, {look.onAccent, look.accent}}) assertTrue(i + when, Skin.contrast(Skin.light(p[0]), Skin.light(p[1])) >= 4.5f);
            set(ZevKeyboard.class, "voiceAllowed", true); type("маргааш "); shoot("make-" + i + when); board.page = Keys.Page.EN; board.relayout(); shoot("make-" + i + "-en" + when); board.page = Keys.Page.NUMBERS; board.relayout(); shoot("make-" + i + "-numbers" + when); field.setText("");
        }
        s.number("make", 0, true);
    }
    /** Every theme is readable, and so are letters on the worst spot of any picture. */
    @Test public void looks() throws Exception {
        Store s = new Store(service);
        for (int i = 1; i < Skin.ALL.length; i++) {
            Skin.Theme t = Skin.ALL[i]; int[][] pairs = {{t.fg, t.key}, {t.fg, t.side}, {t.fg, t.top}, {t.fg, t.bottom}, {t.on, t.accent}, {t.accent, t.key}};
            for (int[] p : pairs) { float c = Skin.contrast(Skin.light(p[0]), Skin.light(p[1])); assertTrue(t.name + " " + Integer.toHexString(p[0]) + " on " + Integer.toHexString(p[1]) + " " + c, c >= 4.5f); }
            s.number("theme", i, true); again(); type("сайн"); settle(); shoot("theme-" + i); field.setText("");
        }
        s.number("theme", 0, true); assertTrue(Skin.needed(0, true) > .5f && Skin.needed(0, false) > .5f && Skin.needed(.7f, true) == 0);
        Bitmap sun = Bitmap.createBitmap(600, 900, Bitmap.Config.ARGB_8888); Canvas c = new Canvas(sun); android.graphics.Paint paint = new android.graphics.Paint();
        paint.setShader(new android.graphics.LinearGradient(0, 0, 600, 900, new int[]{0xffff7a18, 0xffaf002d, 0xff319197}, null, android.graphics.Shader.TileMode.CLAMP)); c.drawPaint(paint); paint.setShader(null); paint.setColor(0xffffffff); c.drawCircle(420, 300, 120, paint);
        Skin.keep(service, sun); again(); assertTrue("dark keys on a dark picture", Skin.of(service).darkKeys); type("маргааш"); shoot("photo-dark"); field.setText("");
        s.number("solid", 0, true); assertTrue("letters stay readable", Skin.of(service).solid >= Skin.needed(.2f, true));
        sun.eraseColor(0xfff4e9d8); Skin.keep(service, sun); s.set("flat", true); s.number("shape", 1, true); again(); assertFalse(Skin.of(service).darkKeys); type("би"); shoot("photo-light"); field.setText(""); s.set("flat", false);
        Skin.forget(service); assertNull(Skin.of(service).photo);
        for (int how : new int[]{Keys.SPLIT, Keys.LEFT, Keys.RIGHT}) { s.number("layout", how, true); again(); type("сайн уу"); assertEquals("Сайн уу", text()); shoot("layout-" + how); field.setText(""); }
        s.number("theme", 7, true); SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); a.step = null; a.tab = 1; call(a, "show"); press(a, "Загвар"); app(a, "app-look");
        Field f = SetupActivity.class.getDeclaredField("preview"); f.setAccessible(true); View old = root; root = (View) f.get(a); shoot("app-look-card"); root = old;
    }
    /** Correction off on the English keyboard: the strip has no switch, so the words must not shift. */
    @Test public void correctionOff() throws Exception {
        new Store(service).set("correct", false); again(); tap(at(Keys.Kind.LANGUAGE, null)); type("sain"); shoot("en-correct-off");
        Field f = KeyboardView.class.getDeclaredField("stripNames"); f.setAccessible(true); assertEquals("Ярьж бичих", ((java.util.List<?>) f.get(board)).get(0)); type(" bna "); assertEquals("Sain bna ", text());
    }
    private void again() throws Exception { service.onStartInputView(info(), false); if (get("root") != null) root = (View) (get("loose") != null ? get("loose") : get("root")); board = (KeyboardView) get("board"); layout(); }
    private EditorInfo info() { EditorInfo i = new EditorInfo(); i.inputType = field.getInputType(); i.packageName = "chat"; i.fieldId = 1; return i; }
    /** Text on glass can be read wherever the card lies, day and night. */
    @Test public void glass() {
        for (boolean night : new boolean[]{false, true}) {
            new Store(RuntimeEnvironment.getApplication()).set(night ? "night" : "day", true); new Store(RuntimeEnvironment.getApplication()).set(night ? "day" : "night", false); ZevUi ui = new ZevUi(RuntimeEnvironment.getApplication()); assertEquals(night, ui.dark);
            Bitmap b = android.graphics.BitmapFactory.decodeResource(ui.c.getResources(), R.drawable.glass_day).copy(Bitmap.Config.ARGB_8888, true); if (night) b.eraseColor(ui.bg); float k = (night ? Glass.NIGHT : Glass.DAY) / 255f, worst = 99;
            for (int x = 0; x < b.getWidth(); x += 3) for (int y = 0; y < b.getHeight(); y += 3) { int out = 0xff; for (int s = 16; s >= 0; s -= 8) out = out << 8 | Math.round((ui.panel >> s & 255) * k + (b.getPixel(x, y) >> s & 255) * (1 - k)); for (int text : new int[]{ui.fg, ui.muted, ui.link}) worst = Math.min(worst, Skin.contrast(Skin.light(text), Skin.light(out))); for (int text : new int[]{ui.fg, ui.muted}) worst = Math.min(worst, Skin.contrast(Skin.light(text), Skin.light(b.getPixel(x, y)))); }
            assertTrue("night " + night + " " + worst, worst >= 4.5f); System.out.println("glass, night " + night + ": " + worst);
        }
        new Store(RuntimeEnvironment.getApplication()).set("day", false); new Store(RuntimeEnvironment.getApplication()).set("night", false);
    }
    /** The theme chosen in the settings wins over the phone's, in the app and on the keyboard. */
    @Test public void theme() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication(); Store s = new Store(app); assertFalse(new ZevUi(app).dark);
        s.set("night", true); assertTrue(new ZevUi(app).dark); service.onStartInputView(new EditorInfo(), false); assertTrue(((ZevUi) get("ui")).dark);
        SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); a.step = null; a.tab = 3; call(a, "show"); app(a, "app-settings-night-chosen");
        s.set("night", false); s.set("day", true); assertFalse(new ZevUi(app).dark);
    }
    @Test @Config(qualifiers = "+night") public void appDark() throws Exception { SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); app(a, "app-welcome-dark"); a.step = null; a.tab = 3; call(a, "show"); app(a, "app-settings-dark"); a.tab = 0; call(a, "show"); app(a, "app-home-dark"); }
    @Test @Config(qualifiers = "w320dp-h568dp-320dpi") public void appSmall() throws Exception { SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); app(a, "app-welcome-small"); a.step = SetupActivity.Step.MIC; call(a, "show"); app(a, "app-mic-small"); }
    private void call(SetupActivity a, String name) throws Exception { java.lang.reflect.Method m = SetupActivity.class.getDeclaredMethod(name); m.setAccessible(true); m.invoke(a); }
    private void next(SetupActivity a) throws Exception { call(a, "next"); }
    private void settle() { Shadows.shadowOf(Looper.getMainLooper()).idleFor(1200, TimeUnit.MILLISECONDS); }
    private void press(SetupActivity a, String text) { java.util.ArrayList<View> found = new java.util.ArrayList<>(); a.getWindow().getDecorView().findViewsWithText(found, text, View.FIND_VIEWS_WITH_TEXT); View hit = null; for (int i = 0; i < found.size(); i++) for (int up = 0; up < 2 && !found.get(i).isClickable() && found.get(i).getParent() instanceof android.widget.LinearLayout; up++) found.set(i, (View) found.get(i).getParent()); for (View v : found) if (v.isClickable()) { hit = v; if (v instanceof android.widget.Button && text.contentEquals(((android.widget.Button) v).getText())) break; } assertNotNull(text, hit); assertTrue(hit.performClick()); }
    private void app(SetupActivity a, String name) throws Exception { settle(); View old = root; root = a.getWindow().getDecorView(); shoot(name); root = old; }
}
