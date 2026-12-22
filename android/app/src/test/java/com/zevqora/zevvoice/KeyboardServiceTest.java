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
        DraftFlow flow = (DraftFlow) get("flow"); flow.bind(connection); assertTrue(flow.start(connection)); draw(); shoot("voice-recording");
        assertTrue(flow.receive(flow.process(), connection, "Маргааш арван цагт уулзъя, завтай юу?", "Маргааш арван цагт уулзъя, завтай юу?", null));
        java.lang.reflect.Method m = ZevKeyboard.class.getDeclaredMethod("inMyStyle"); m.setAccessible(true); m.invoke(service);
        assertEquals("Margaash arvan tsagt uulzya, zavtai yuu?", flow.draft); draw(); shoot("voice-latin");
        flow.swap(); assertEquals("Маргааш арван цагт уулзъя, завтай юу?", flow.draft); assertEquals("nothing is inserted by itself", "", text());
    }
    private void draw() throws Exception { java.lang.reflect.Method m = ZevKeyboard.class.getDeclaredMethod("draw"); m.setAccessible(true); m.invoke(service); layout(); }

    @Test public void setupScreen() throws Exception {
        SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); View v = a.getWindow().getDecorView();
        LinearLayout page = (LinearLayout) ((android.view.ViewGroup) ((android.view.ViewGroup) v.findViewById(android.R.id.content)).getChildAt(0)).getChildAt(0);
        int w = v.getWidth(); page.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); page.layout(0, 0, w, page.getMeasuredHeight());
        root = page; shoot("setup"); assertTrue(page.getHeight() > 0);
    }
}
