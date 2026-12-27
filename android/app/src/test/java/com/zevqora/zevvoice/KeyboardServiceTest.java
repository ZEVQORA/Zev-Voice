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
            field.setText("за "); select(3, 3); heard[0] = "Зэв ээ, Монголын хамгийн өндөр уул юу вэ?"; say(url, "", null); assertEquals("за ", text()); assertTrue(asked[0], asked[0].endsWith("\"talk\":[]}")); shoot("zev-answer");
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
    /** What was copied: into the field, answered or turned into Mongolian. Nothing is sent before a tap. */
    @Test public void whatWasCopied() throws Exception {
        java.util.List<String> asked = java.util.Collections.synchronizedList(new java.util.ArrayList<>()); String[] code = {null}; java.nio.charset.Charset utf = java.nio.charset.StandardCharsets.UTF_8; java.net.ServerSocket s = new java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"));
        Thread serving = new Thread(() -> { while (!s.isClosed()) try (java.net.Socket x = s.accept()) {
            java.io.InputStream in = x.getInputStream(); StringBuilder head = new StringBuilder(); while (head.indexOf("\r\n\r\n") < 0) { int c = in.read(); if (c < 0) break; head.append((char) c); }
            java.util.regex.Matcher n = java.util.regex.Pattern.compile("(?i)content-length: (\\d+)").matcher(head); String body = n.find() ? new String(in.readNBytes(Integer.parseInt(n.group(1))), utf) : ""; asked.add(body);
            byte[] b = (code[0] != null ? "{\"error\":{\"code\":\"" + code[0] + "\"}}" : "{\"raw_text\":\"\",\"final_text\":\"" + (body.contains("mongolian") ? "Хурал маргааш 10 цагт." : body.contains("Монголын") ? "Алтай Таван Богд уулын Хүйтэн оргил, 4374 метр." : "Хараад хэлье.") + "\",\"new_text\":true,\"answer\":true,\"warnings\":[]}").getBytes(utf);
            x.getOutputStream().write(("HTTP/1.1 " + (code[0] != null ? 402 : 200) + " X\r\nContent-Length: " + b.length + "\r\nConnection: close\r\n\r\n").getBytes(utf)); x.getOutputStream().write(b);
        } catch (java.io.IOException | RuntimeException e) { } }); serving.setDaemon(true); serving.start();
        try {
            open("http://127.0.0.1:" + s.getLocalPort()); assertEquals(java.util.Arrays.asList("Зэвээс асуух", "Хуулсан"), tools()); shoot("clip-tools");
            type("са"); assertEquals("words come first", java.util.Collections.emptyList(), tools()); field.setText("");
            copy(android.content.ClipData.newPlainText("", "Монголын хамгийн өндөр уул юу вэ?")); assertEquals("Хариулах", tools().get(1)); assertTrue(tools().get(0), tools().get(0).startsWith("Монголын хам")); shoot("clip-fresh"); assertTrue("nothing leaves the phone by itself", asked.isEmpty());
            tool(1); assertNotNull(get("reading")); shoot("clip-reading"); read(); assertEquals("", text()); assertTrue(asked.get(0), asked.get(0).startsWith("{\"task\":\"reply\",\"text\":\"Монголын хамгийн өндөр уул юу вэ?\"")); shoot("clip-answer");
            click("Оруулах"); assertEquals("Алтай Таван Богд уулын Хүйтэн оргил, 4374 метр.", text()); call("takeBack"); assertEquals("", text());
            copy(android.content.ClipData.newPlainText("", "The meeting is at 10 am tomorrow")); assertEquals(java.util.Arrays.asList("Монголоор", "Хариулах"), tools()); shoot("clip-foreign"); tool(0); read(); assertTrue(asked.get(1), asked.get(1).startsWith("{\"task\":\"mongolian\"")); assertEquals("Хурал маргааш 10 цагт.", get("answer")); click("Хаах");
            copy(android.content.ClipData.newPlainText("", "Маргааш уулзах уу?")); tool(0); assertEquals("one tap puts it in", "Маргааш уулзах уу?", text()); field.setText(""); draw(); assertEquals("and it is not offered again", "Зэвээс асуух", tools().get(0));
            tool(1); shoot("clip-list"); assertNull("not the keys", named(root, "Тогтоох")); click("⋯"); shoot("clip-open"); click("Хариулах"); read(); assertEquals("Хараад хэлье.", get("answer")); assertNotNull(named(root, "Өөрөөр хэлэх")); click("Хаах");
            tool(1); click("Монголын хамгийн өндөр уул юу вэ?"); assertEquals("Монголын хамгийн өндөр уул юу вэ?", text()); field.setText("");
            android.content.ClipData secret = android.content.ClipData.newPlainText("", "нууц үг 123"); android.os.PersistableBundle b = new android.os.PersistableBundle(); b.putBoolean("android.content.extra.IS_SENSITIVE", true); secret.getDescription().setExtras(b); copy(secret); assertEquals("a password is left alone", "Зэвээс асуух", tools().get(0)); tool(1); assertNull(named(root, "нууц үг 123")); click("Буцах");
            // A picture, chosen or copied.
            Bitmap page = Bitmap.createBitmap(3000, 2000, Bitmap.Config.ARGB_8888); page.eraseColor(0xffffffff); java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream(); page.compress(Bitmap.CompressFormat.PNG, 100, png); android.net.Uri uri = android.net.Uri.parse("content://test/shot.png");
            Shadows.shadowOf(service.getContentResolver()).registerInputStreamSupplier(uri, () -> new java.io.ByteArrayInputStream(png.toByteArray())); String jpeg = PickActivity.read(service, uri); assertTrue(jpeg.startsWith("/9j/")); byte[] small = android.util.Base64.decode(jpeg, 0); Bitmap back = android.graphics.BitmapFactory.decodeByteArray(small, 0, small.length); assertEquals(1600, back.getWidth()); assertEquals(1067, back.getHeight());
            ZevKeyboard.chosen(jpeg); draw(); assertEquals(java.util.Arrays.asList("Зургийг орчуулах", "Зурагт хариулах"), tools()); shoot("clip-picture"); tool(1); read(); String last = asked.get(asked.size() - 1); assertTrue(last.startsWith("{\"task\":\"reply\",\"text\":\"\",\"image\":\"/9j/")); click("Хаах"); assertEquals("used once", "Зэвээс асуух", tools().get(0));
            copy(new android.content.ClipData("", new String[]{"image/png"}, new android.content.ClipData.Item(uri))); assertEquals("Зургийг орчуулах", tools().get(0)); tool(0); read(); last = asked.get(asked.size() - 1); assertTrue(last.startsWith("{\"task\":\"edit\",\"text\":\"\",\"instruction\":\"Энэ зурган")); click("Хаах");
            code[0] = "plan_required"; tool(1); click("Хариулах"); read(); assertEquals("plan_required", ((DraftFlow) get("flow")).errorCode); assertNotNull(named(root, "Plus үзэх")); call("cancel"); code[0] = null;
            new Store(service).set("copied", false); copy(android.content.ClipData.newPlainText("", "санахгүй")); assertEquals("can be turned off", "Зэвээс асуух", tools().get(0)); new Store(service).set("copied", true);
        } finally { s.close(); }
    }
    @Test @Config(qualifiers = "+night") public void clipListDark() throws Exception { open("http://127.0.0.1:9"); copy(android.content.ClipData.newPlainText("", "Can you send the file before Friday?")); copy(android.content.ClipData.newPlainText("", "Маргааш хэдэн цагт завтай вэ? Кофе уух уу?")); set(ZevKeyboard.class, "clipSeen", System.currentTimeMillis() + 1); field.setText("за "); draw(); shoot("clip-tools-dark"); tool(1); click("⋯"); shoot("clip-list-dark"); }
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
        Words w = new Words(); w.add("клауд", "Claude"); w.add("", "Тэнүүн"); new Store(service).secret("words", w.encode()); SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); a.step = null; a.tab = 2; call(a, "show"); press(a, "Миний үгс"); app(a, "app-words"); press(a, "‹  Хэв маяг"); assertTrue(shows(a.getWindow().getDecorView(), "Товч үг")); press(a, "Таны бичдэгээр"); app(a, "app-own");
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
        press(a, "Имэйлээр бүртгүүлэх"); assertTrue(shows(a.getWindow().getDecorView(), "Бүртгэл үүсгэх")); app(a, "app-register");
        press(a, "‹   Буцах"); press(a, "Нэвтрэх"); assertTrue(shows(a.getWindow().getDecorView(), "Имэйлээр нэвтрэх")); app(a, "app-login");
        press(a, "Нууц үгээ мартсан уу?"); assertTrue(shows(a.getWindow().getDecorView(), "Холбоос авах")); app(a, "app-reset");
        press(a, "‹   Буцах"); press(a, "Нэвтрэх"); assertTrue(shows(a.getWindow().getDecorView(), SetupActivity.says("bad_email"))); app(a, "app-account-problem");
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
    /** Home and settings of somebody who is signed in: who, how much is left, the keyboard to try, and the way out. */
    @Test public void signedIn() throws Exception {
        webKey("AIzaTest"); Store s = new Store(service); s.set("welcomed", true); s.number("age", 1, true); s.usage(new Usage("pro", 27, 23640, 60, Usage.now().plusMonths(1).withDayOfMonth(1).toString()));
        String token = "h." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("{\"email_verified\":true}".getBytes(java.nio.charset.StandardCharsets.UTF_8)) + ".s";
        Account me = new Account("http://127.0.0.1:1", "http://127.0.0.1:1", "AIzaTest", new Account.Vault() { public String load() { return token + "\nr\n" + Long.MAX_VALUE / 2 + "\ntemuge@example.com"; } public boolean save(String x) { return true; } public void clear() {} });
        SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); Field f = SetupActivity.class.getDeclaredField("account"), g = SetupActivity.class.getDeclaredField("stage"); f.setAccessible(true); g.setAccessible(true);
        for (int tab : new int[]{0, 3}) { a.step = null; a.tab = tab; f.set(a, me); ((android.view.ViewGroup) g.get(a)).removeAllViews(); call(a, "home"); View all = a.getWindow().getDecorView(); assertTrue(shows(all, "temuge@example.com") && shows(all, "6 цаг 34 мин") && shows(all, "Pro")); assertFalse(shows(all, "Бүртгэлээ устгах")); app(a, tab == 0 ? "app-home-signed" : "app-settings-signed"); }
        java.util.ArrayList<View> rows = new java.util.ArrayList<>(); f.set(a, me); ((android.view.ViewGroup) g.get(a)).removeAllViews(); call(a, "home"); a.getWindow().getDecorView().findViewsWithText(rows, "Бүртгэл нээх", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION); assertTrue(rows.size() == 1 && rows.get(0).hasOnClickListeners());
        Class<?> pages = Class.forName("com.zevqora.zevvoice.SetupActivity$Sub"); java.lang.reflect.Field deep = SetupActivity.class.getDeclaredField("sub"); deep.setAccessible(true); deep.set(a, pages.getEnumConstants()[8]); ((android.view.ViewGroup) g.get(a)).removeAllViews(); call(a, "home");
        View all = a.getWindow().getDecorView(); assertTrue(shows(all, "Бүртгэлээ устгах") && shows(all, "Гарах") && shows(all, "Үгсээ бүх төхөөрөмж дээрээ")); app(a, "app-account-page");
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
    /** First run: one screen per step, and it moves on by itself when the system grants what was asked. Then the three main screens. */
    @Test public void firstRun() throws Exception {
        webKey("");
        org.robolectric.android.controller.ActivityController<SetupActivity> c = Robolectric.buildActivity(SetupActivity.class).setup(); SetupActivity a = c.get();
        assertEquals(SetupActivity.Step.WELCOME, a.step); app(a, "app-welcome"); press(a, "Эхлэх"); assertEquals(SetupActivity.Step.AGE, a.step); app(a, "app-age"); press(a, "13–17"); assertEquals(1, new Store(a).number("age", 0)); assertEquals(SetupActivity.Step.ENABLE, a.step); app(a, "app-enable");
        for (SetupActivity.Step s : new SetupActivity.Step[]{SetupActivity.Step.SELECT, SetupActivity.Step.MIC, SetupActivity.Step.TRY}) { next(a); if (s == SetupActivity.Step.MIC) app(a, "app-mic"); assertEquals(s, a.step); if (s == SetupActivity.Step.MIC) {
            Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.RECORD_AUDIO); c.pause().resume(); assertEquals("no account in this build, so straight to trying", SetupActivity.Step.TRY, a.step); break; } }
        app(a, "app-try"); press(a, "Бэлэн боллоо"); assertNull(a.step); app(a, "app-home");
        assertTrue(shows(a.getWindow().getDecorView(), "Гараа шалгах"));
        press(a, "Яаж ашиглах вэ?"); assertTrue(shows(a.getWindow().getDecorView(), "1 / 6")); for (int i = 0; i < 3; i++) press(a, "Дараах"); assertTrue(shows(a.getWindow().getDecorView(), "4 / 6")); app(a, "app-guide"); press(a, "Дараах"); app(a, "app-guide-copied"); press(a, "Дараах"); press(a, "Ойлголоо"); assertFalse(shows(a.getWindow().getDecorView(), "5 / 5"));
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
    /** A new version: only ours, only newer, only with a fingerprint. */
    @Test public void updates() throws Exception {
        String sha = "ab".repeat(32), good = "{\"version\":\"9.1\",\"code\":99,\"url\":\"/downloads/Zev-Voice-9.1-Android.apk\",\"sha256\":\"" + sha + "\"}"; Updater u = Updater.read(good, 16);
        assertEquals("https://zev-voice.vercel.app/downloads/Zev-Voice-9.1-Android.apk", u.url); assertEquals(sha, u.sha256); assertNull(Updater.read(good, 99));
        for (String bad : new String[]{good.replace("/downloads", "https://evil.mn/downloads"), good.replace("-Android.apk", ".exe"), good.replace(sha, "ab"), good.replace("9.1\",\"code", "x\",\"code"), "{}", "[]"}) assertNull(bad, Updater.read(bad, 16));
        SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); a.step = null; a.tab = 0; java.lang.reflect.Field f = SetupActivity.class.getDeclaredField("updates"); f.setAccessible(true); f.set(a, u); call(a, "show"); app(a, "app-update");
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
        s.number("theme", 7, true); SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); a.step = null; a.tab = 1; call(a, "show"); press(a, "Загвар"); app(a, "app-look");
        Field f = SetupActivity.class.getDeclaredField("preview"); f.setAccessible(true); View old = root; root = (View) f.get(a); shoot("app-look-card"); root = old;
    }
    /** Correction off on the English keyboard: the strip has no switch, so the words must not shift. */
    @Test public void correctionOff() throws Exception {
        new Store(service).set("correct", false); again(); tap(at(Keys.Kind.LANGUAGE, null)); type("sain"); shoot("en-correct-off");
        Field f = KeyboardView.class.getDeclaredField("stripNames"); f.setAccessible(true); assertEquals("Ярьж бичих", ((java.util.List<?>) f.get(board)).get(0)); type(" bna "); assertEquals("Sain bna ", text());
    }
    private void again() throws Exception { service.onStartInputView(info(), false); if (get("root") != null) root = (View) get("root"); board = (KeyboardView) get("board"); layout(); }
    private EditorInfo info() { EditorInfo i = new EditorInfo(); i.inputType = field.getInputType(); i.packageName = "chat"; i.fieldId = 1; return i; }
    /** Text on glass can be read wherever the card lies, day and night. */
    @Test public void glass() {
        for (boolean night : new boolean[]{false, true}) {
            new Store(RuntimeEnvironment.getApplication()).set(night ? "night" : "day", true); new Store(RuntimeEnvironment.getApplication()).set(night ? "day" : "night", false); ZevUi ui = new ZevUi(RuntimeEnvironment.getApplication()); assertEquals(night, ui.dark);
            Bitmap b = android.graphics.BitmapFactory.decodeResource(ui.c.getResources(), night ? R.drawable.glass_night : R.drawable.glass_day); float k = (night ? Glass.NIGHT : Glass.DAY) / 255f, worst = 99;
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
    private void press(SetupActivity a, String text) { java.util.ArrayList<View> found = new java.util.ArrayList<>(); a.getWindow().getDecorView().findViewsWithText(found, text, View.FIND_VIEWS_WITH_TEXT); View hit = null; for (int i = 0; i < found.size(); i++) if (!found.get(i).isClickable() && found.get(i).getParent() instanceof android.widget.LinearLayout && ((View) found.get(i).getParent()).isClickable()) found.set(i, (View) found.get(i).getParent()); for (View v : found) if (v.isClickable()) { hit = v; if (v instanceof android.widget.Button && text.contentEquals(((android.widget.Button) v).getText())) break; } assertNotNull(text, hit); assertTrue(hit.performClick()); }
    private void app(SetupActivity a, String name) throws Exception { settle(); View old = root; root = a.getWindow().getDecorView(); shoot(name); root = old; }
}
