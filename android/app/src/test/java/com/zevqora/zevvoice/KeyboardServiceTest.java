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
        connection = new BaseInputConnection(field, true) { @Override public android.text.Editable getEditable() { return field.getText(); } };
        set(android.inputmethodservice.InputMethodService.class, "mInputConnection", connection);
        set(android.inputmethodservice.InputMethodService.class, "mStartedInputConnection", connection);
        set(android.inputmethodservice.InputMethodService.class, "mInputEditorInfo", info);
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
        tap(at(Keys.Kind.EMOJI, "😊")); tap(at(Keys.Kind.TEXT, "😂")); tap(at(Keys.Kind.TEXT, "❤️")); assertEquals("😂❤️", text()); shoot("emoji");
        tap(at(Keys.Kind.DELETE, null)); assertEquals("😂", text()); tap(at(Keys.Kind.DELETE, null)); assertEquals("", text());
    }
    @Test public void slidingOnSpaceMovesTheCursor() throws Exception {
        type("сайн"); float[] p = at(Keys.Kind.SPACE, null); float d = root.getResources().getDisplayMetrics().density;
        touch(MotionEvent.ACTION_DOWN, p); touch(MotionEvent.ACTION_MOVE, new float[]{p[0] - 26 * d, p[1]}); touch(MotionEvent.ACTION_MOVE, new float[]{p[0] - 45 * d, p[1]}); touch(MotionEvent.ACTION_UP, new float[]{p[0] - 45 * d, p[1]});
        assertEquals("Сайн", text()); // no space typed
    }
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

    @Test public void passwordGetsPlainKeys() throws Exception {
        open(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, 0);
        assertFalse(board.stripVisible); assertFalse(board.micOn); assertEquals(Keys.Page.EN, board.page);
        type("bna "); assertEquals("bna ", text()); shoot("password");
    }
    @Test public void incognitoLearnsNothing() throws Exception {
        new Store(service).set("learn", true); open(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        type("bna "); assertEquals(0, ((Typist) get("typist")).style.learnedWords());
    }

    /** A dictated Mongolian sentence with the EN keyboard open is shown in Latin; Cyrillic is one tap away. */
    @Test public void dictationPanel() throws Exception {
        tap(at(Keys.Kind.LANGUAGE, null)); set(ZevKeyboard.class, "voiceAllowed", true);
        DraftFlow flow = (DraftFlow) get("flow"); flow.bind(connection); assertTrue(flow.start(connection)); draw(); speak(); shoot("voice-recording");
        long id = flow.process(); draw(); settle(); shoot("voice-thinking");
        assertTrue(flow.receive(id, connection, "Маргааш арван цагт уулзъя, завтай юу?", "Маргааш арван цагт уулзъя, завтай юу?", null));
        java.lang.reflect.Method m = ZevKeyboard.class.getDeclaredMethod("inMyStyle"); m.setAccessible(true); m.invoke(service);
        assertEquals("Margaash arvan tsagt uulzya, zavtai yuu?", flow.draft); draw(); shoot("voice-latin");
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
        press(a, "Нэвтрэх"); assertTrue(shows(a.getWindow().getDecorView(), SetupActivity.says("bad_email"))); app(a, "app-account-problem");
    }
    /** How full the month is stays in sight: on the first screen of the app and next to the voice button. */
    @Test public void monthInSight() throws Exception {
        Usage u = new Usage("plus", 42, 4140, 60, Usage.now().plusMonths(1).withDayOfMonth(1).toString()), low = new Usage("free", 91, 160, 60, u.resets), none = new Usage("free", 100, 0, 45, u.resets);
        Store s = new Store(service); assertNull(s.usage()); s.usage(u); assertEquals(u.line(), s.usage().line());
        set(ZevKeyboard.class, "voiceAllowed", true); DraftFlow flow = (DraftFlow) get("flow");
        for (Usage each : new Usage[]{u, low}) { s.usage(each); flow.bind(connection); assertTrue(flow.start(connection)); draw(); speak(); assertTrue(shows(root, each.brief())); shoot(each.low() ? "voice-month-low" : "voice-month"); flow.cancel(); draw(); }
        webKey("AIzaTest"); s.set("welcomed", true);
        for (Usage each : new Usage[]{u, low, none}) {
            s.usage(each); SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); java.lang.reflect.Method m = SetupActivity.class.getDeclaredMethod("month", android.widget.LinearLayout.class); m.setAccessible(true);
            android.widget.LinearLayout page = new android.widget.LinearLayout(a); page.setOrientation(android.widget.LinearLayout.VERTICAL); page.setBackgroundColor(0xffcfe3fb); page.setPadding(24, 0, 24, 40); a.setContentView(page); m.invoke(a, page);
            assertTrue(shows(page, each.percent + "%") && shows(page, each.line()) && shows(page, each.name())); app(a, "app-month-" + each.percent);
        }
    }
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
    /** First run: one screen per step, and it moves on by itself when the system grants what was asked. Then the three main screens. */
    @Test public void firstRun() throws Exception {
        webKey("");
        org.robolectric.android.controller.ActivityController<SetupActivity> c = Robolectric.buildActivity(SetupActivity.class).setup(); SetupActivity a = c.get();
        assertEquals(SetupActivity.Step.WELCOME, a.step); app(a, "app-welcome"); press(a, "Эхлэх"); assertEquals(SetupActivity.Step.ENABLE, a.step); app(a, "app-enable");
        for (SetupActivity.Step s : new SetupActivity.Step[]{SetupActivity.Step.SELECT, SetupActivity.Step.MIC, SetupActivity.Step.TRY}) { next(a); if (s == SetupActivity.Step.MIC) app(a, "app-mic"); assertEquals(s, a.step); if (s == SetupActivity.Step.MIC) {
            Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.RECORD_AUDIO); c.pause().resume(); assertEquals("no account in this build, so straight to trying", SetupActivity.Step.TRY, a.step); break; } }
        app(a, "app-try"); press(a, "Бэлэн боллоо"); assertNull(a.step); app(a, "app-home");
        press(a, "Хэв маяг"); assertEquals(1, a.tab); app(a, "app-style"); press(a, "Тохиргоо"); app(a, "app-settings");
        assertNull("set-up is shown once", Robolectric.buildActivity(SetupActivity.class).setup().get().step);
    }
    /** Every theme is readable, and so are letters on the worst spot of any picture. */
    @Test public void looks() throws Exception {
        Store s = new Store(service);
        for (int i = 1; i < Skin.ALL.length; i++) {
            Skin.Theme t = Skin.ALL[i]; int[][] pairs = {{t.fg, t.key}, {t.fg, t.side}, {t.fg, t.top}, {t.fg, t.bottom}, {t.on, t.accent}, {t.accent, t.key}};
            for (int[] p : pairs) { float c = Skin.contrast(Skin.light(p[0]), Skin.light(p[1])); assertTrue(t.name + " " + Integer.toHexString(p[0]) + " on " + Integer.toHexString(p[1]) + " " + c, c >= 4.5f); }
            s.number("theme", i, true); again(); type("сайн"); shoot("theme-" + i); field.setText("");
        }
        s.number("theme", 0, true); assertTrue(Skin.needed(0, true) > .5f && Skin.needed(0, false) > .5f && Skin.needed(.7f, true) == 0);
        Bitmap sun = Bitmap.createBitmap(600, 900, Bitmap.Config.ARGB_8888); Canvas c = new Canvas(sun); android.graphics.Paint paint = new android.graphics.Paint();
        paint.setShader(new android.graphics.LinearGradient(0, 0, 600, 900, new int[]{0xffff7a18, 0xffaf002d, 0xff319197}, null, android.graphics.Shader.TileMode.CLAMP)); c.drawPaint(paint); paint.setShader(null); paint.setColor(0xffffffff); c.drawCircle(420, 300, 120, paint);
        Skin.keep(service, sun); again(); assertTrue("dark keys on a dark picture", Skin.of(service).darkKeys); type("маргааш"); shoot("photo-dark"); field.setText("");
        s.number("solid", 0, true); assertTrue("letters stay readable", Skin.of(service).solid >= Skin.needed(.2f, true));
        sun.eraseColor(0xfff4e9d8); Skin.keep(service, sun); s.set("flat", true); s.number("shape", 1, true); again(); assertFalse(Skin.of(service).darkKeys); type("би"); shoot("photo-light"); field.setText(""); s.set("flat", false);
        Skin.forget(service); assertNull(Skin.of(service).photo);
        for (int how : new int[]{Keys.SPLIT, Keys.LEFT, Keys.RIGHT}) { s.number("layout", how, true); again(); type("сайн уу"); assertEquals("Сайн уу", text()); shoot("layout-" + how); field.setText(""); }
        s.number("theme", 7, true); SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); a.step = null; a.tab = 2; call(a, "show"); app(a, "app-look");
        Field f = SetupActivity.class.getDeclaredField("preview"); f.setAccessible(true); View old = root; root = (View) ((View) f.get(a)).getParent(); shoot("app-look-card"); root = old;
    }
    /** Correction off on the English keyboard: the strip has no switch, so the words must not shift. */
    @Test public void correctionOff() throws Exception {
        new Store(service).set("correct", false); again(); tap(at(Keys.Kind.LANGUAGE, null)); type("sain"); shoot("en-correct-off");
        Field f = KeyboardView.class.getDeclaredField("stripNames"); f.setAccessible(true); assertEquals("Ярьж бичих", ((java.util.List<?>) f.get(board)).get(0)); type(" bna "); assertEquals("Sain bna ", text());
    }
    private void again() throws Exception { service.onStartInputView(info(), false); if (get("root") != null) root = (View) get("root"); board = (KeyboardView) get("board"); layout(); }
    private EditorInfo info() { EditorInfo i = new EditorInfo(); i.inputType = field.getInputType(); i.packageName = "chat"; i.fieldId = 1; return i; }
    /** The theme chosen in the settings wins over the phone's, in the app and on the keyboard. */
    @Test public void theme() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication(); Store s = new Store(app); assertFalse(new ZevUi(app).dark);
        s.set("night", true); assertTrue(new ZevUi(app).dark); service.onStartInputView(new EditorInfo(), false); assertTrue(((ZevUi) get("ui")).dark);
        SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); a.step = null; a.tab = 2; call(a, "show"); app(a, "app-settings-night-chosen");
        s.set("night", false); s.set("day", true); assertFalse(new ZevUi(app).dark);
    }
    @Test @Config(qualifiers = "+night") public void appDark() throws Exception { SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); app(a, "app-welcome-dark"); a.step = null; a.tab = 2; call(a, "show"); app(a, "app-settings-dark"); }
    @Test @Config(qualifiers = "w320dp-h568dp-320dpi") public void appSmall() throws Exception { SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); app(a, "app-welcome-small"); a.step = SetupActivity.Step.MIC; call(a, "show"); app(a, "app-mic-small"); }
    private void call(SetupActivity a, String name) throws Exception { java.lang.reflect.Method m = SetupActivity.class.getDeclaredMethod(name); m.setAccessible(true); m.invoke(a); }
    private void next(SetupActivity a) throws Exception { call(a, "next"); }
    private void settle() { Shadows.shadowOf(Looper.getMainLooper()).idleFor(1200, TimeUnit.MILLISECONDS); }
    private void press(SetupActivity a, String text) { java.util.ArrayList<View> found = new java.util.ArrayList<>(); a.getWindow().getDecorView().findViewsWithText(found, text, View.FIND_VIEWS_WITH_TEXT); View hit = null; for (View v : found) if (v.isClickable()) hit = v; assertNotNull(text, hit); assertTrue(hit.performClick()); }
    private void app(SetupActivity a, String name) throws Exception { settle(); View old = root; root = a.getWindow().getDecorView(); shoot(name); root = old; }
}
