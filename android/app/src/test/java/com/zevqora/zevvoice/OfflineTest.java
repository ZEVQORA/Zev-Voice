package com.zevqora.zevvoice;

import static org.junit.Assert.*;

import android.Manifest;
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.os.IBinder;
import android.os.Looper;
import android.text.InputType;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.EditText;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAudioRecord;

/** The whole way of a dictation without the internet: a real sentence into the microphone, the real recogniser, the text in the field. Only Android is simulated. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w393dp-h851dp-420dpi")
public class OfflineTest {
    private final Application app = RuntimeEnvironment.getApplication(); private final List<String> asked = Collections.synchronizedList(new ArrayList<>());
    private ZevKeyboard keyboard; private EditText field; private Store store; private byte[] said; private ProxySelector before; private File dir;

    @Before public void ready() throws Exception {
        // An activity of an earlier test may still wait for its server: what its thread asks is not about this one. All of the keyboard's own threads begin later.
        before = ProxySelector.getDefault(); java.util.Set<Thread> earlier = new java.util.HashSet<>(Thread.getAllStackTraces().keySet()); earlier.remove(Thread.currentThread());
        ProxySelector.setDefault(new ProxySelector() { // every connection of the app asks here first
            @Override public List<Proxy> select(URI u) { if (!earlier.contains(Thread.currentThread())) asked.add(u.getHost() + u.getPath()); return List.of(new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", 1))); } // nobody is there
            @Override public void connectFailed(URI u, SocketAddress a, IOException e) { }
        });
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO);
        dir = new File(app.getNoBackupFilesDir(), "voices"); dir.mkdirs(); for (String f : new String[]{"mn.tzf", "silero_vad.onnx"}) link(f);
        OfflineService service = Robolectric.setupService(OfflineService.class); IBinder b = service.onBind(null);
        Shadows.shadowOf(app).setComponentNameAndServiceForBindService(new ComponentName(app, OfflineService.class), b); Shadows.shadowOf(app).setBindServiceCallsOnServiceConnectedDirectly(true);
        byte[] wav = Files.readAllBytes(new File("../../native/zev-asr/tests/mn.wav").toPath()); said = Arrays.copyOfRange(wav, 44, wav.length); store = new Store(app); store.set("sounds", false);
    }
    @After public void back() { if (keyboard != null) keyboard.onDestroy(); ProxySelector.setDefault(before); }
    private void link(String f) throws IOException { File to = new File(dir, f); if (!to.exists()) Files.createSymbolicLink(to.toPath(), new File(System.getenv("ZEV_MODELS"), f).toPath()); }

    private void open() throws Exception {
        keyboard = Robolectric.setupService(ZevKeyboard.class); field = new EditText(app); field.setInputType(InputType.TYPE_CLASS_TEXT);
        EditorInfo info = new EditorInfo(); info.inputType = InputType.TYPE_CLASS_TEXT; info.packageName = "chat"; info.fieldId = 1;
        InputConnection c = new BaseInputConnection(field, true) { @Override public android.text.Editable getEditable() { return field.getText(); } @Override public boolean performEditorAction(int a) { throw new AssertionError("sent for the user"); } };
        for (String n : new String[]{"mInputConnection", "mStartedInputConnection"}) set(n, c); set("mInputEditorInfo", info); keyboard.onCreateInputView(); keyboard.onStartInputView(info, false); for (String n : new String[]{"mDecorViewVisible", "mIsInputViewShown"}) set(n, true); idle();
    }
    private void set(String n, Object v) throws Exception { Field f = android.inputmethodservice.InputMethodService.class.getDeclaredField(n); f.setAccessible(true); f.set(keyboard, v); }
    private Object get(String n) throws Exception { Field f = ZevKeyboard.class.getDeclaredField(n); f.setAccessible(true); return f.get(keyboard); }
    private void call(String n, Class<?>[] t, Object... a) throws Exception { Method m = ZevKeyboard.class.getDeclaredMethod(n, t); m.setAccessible(true); m.invoke(keyboard, a); }
    private static void idle() { Shadows.shadowOf(Looper.getMainLooper()).idle(); }
    private DraftFlow flow() throws Exception { return (DraftFlow) get("flow"); }
    private void until(java.util.concurrent.Callable<Boolean> done) throws Exception { for (int i = 0; i < 600 && !done.call(); i++) { Thread.sleep(25); idle(); } }
    /** The sentence goes through Android's microphone, as much as `share` of it. */
    private void speak(double share) throws Exception {
        byte[] sound = Arrays.copyOf(said, (int) (said.length * share) / 2 * 2); int[] at = {0};
        ShadowAudioRecord.setSource(new ShadowAudioRecord.AudioRecordSource() { @Override public int readInByteArray(byte[] b, int off, int n, boolean wait) { int k = Math.min(n, sound.length - at[0]); if (k <= 0) { try { Thread.sleep(5); } catch (InterruptedException e) { /* over */ } Arrays.fill(b, off, off + n, (byte) 0); return n; } System.arraycopy(sound, at[0], b, off, k); at[0] += k; return k; } });
        Class<?> ask = Class.forName("com.zevqora.zevvoice.ZevKeyboard$Ask"); call("startVoice", new Class<?>[]{ask}, new Object[]{null}); until(() -> at[0] >= sound.length || flow().state != DraftFlow.State.RECORDING);
    }
    private void stop() throws Exception { call("process", new Class<?>[0]); until(() -> flow().state != DraftFlow.State.PROCESSING && flow().state != DraftFlow.State.RECORDING); }
    private static boolean mongolian(String s) { return s != null && s.startsWith("Пирамид") && s.contains("бүрийн") && s.contains("байдаг"); }

    /** No server, no account, no consent for the server: only the microphone. And nobody is asked for anything. */
    @Test public void onlyHereNothingLeaves() throws Exception {
        store.number("agreed", 2, true); store.number("hear", Voices.PHONE, true); open(); speak(1); assertEquals(DraftFlow.State.RECORDING, flow().state); assertTrue(((Speech) get("speech")).here); stop();
        assertTrue(flow().error + "|" + field.getText(), mongolian(field.getText().toString())); assertEquals("the network was used", List.of(), asked);
        until(() -> !store.text("minutes").isEmpty()); int spent = spent(); assertTrue("seconds " + spent, spent >= 5 && spent <= 8);
    }
    private int spent() { String[] m = store.text("minutes").split("\\|"); return m.length < 6 ? 0 : Integer.parseInt(m[1]); }
    /** The month and the minute of the day are gone: the phone does not listen either, whichever way it is set. */
    @Test public void whenTheTimeIsGoneThePhoneDoesNotListenEither() throws Exception {
        store.heard(Minutes.of("free")); assertFalse(store.room()); store.number("agreed", 1, true); open();
        for (int mode : new int[]{Voices.PHONE, Voices.AUTO}) { store.number("hear", mode, true); speak(.1); assertEquals("quota_exceeded", flow().errorCode); call("cancel", new Class<?>[0]); idle(); }
        assertEquals("", field.getText().toString()); assertEquals(List.of(), asked); assertEquals("nothing more was counted", 900, spent());
    }
    @Test public void withoutTheFileItSaysWhatToDo() throws Exception {
        new File(dir, "mn.tzf").delete(); store.number("hear", Voices.PHONE, true); open(); speak(.1); assertEquals("voice_none", flow().errorCode); assertEquals(List.of(), asked);
    }
    /** Automatic, signed in or not: the server cannot be asked, so the phone does it, once. */
    @Test public void automaticWithoutTheServer() throws Exception {
        store.number("agreed", 1, true); open(); speak(1); stop(); String first = field.getText().toString(); assertTrue(first, mongolian(first)); assertEquals(1, first.split(first.substring(0, 12), -1).length - 1);
    }
    @Test public void cancelledIsForgotten() throws Exception {
        store.number("hear", Voices.PHONE, true); open(); speak(1); call("cancel", new Class<?>[0]); idle(); Thread.sleep(1500); idle(); assertEquals("", field.getText().toString()); assertEquals(DraftFlow.State.IDLE, flow().state);
        speak(1); call("process", new Class<?>[0]); idle(); keyboard.onFinishInputView(true); Thread.sleep(1500); idle(); assertEquals("a late answer came into the field", "", field.getText().toString());
    }
    /** The server is asked, it fails, and the same sound is heard here. Then the phone goes first for a while. */
    @Test public void theServerFellAndTheTextCameOnce() throws Exception {
        List<String> made = new ArrayList<>(); Here here = new Here(app);
        Speech s = new Speech(() -> { made.add("server"); return new AsrClient("https://nowhere.invalid", 500, 500, false, null); }, t -> { }, () -> here.take("", ""), Voices.AUTO);
        for (int i = 0; i < said.length; i += 1600) { byte[] b = Arrays.copyOfRange(said, i, Math.min(said.length, i + 1600)); s.hear(b, b.length); } assertTrue(s.end()); AsrClient.Result r = s.answer(); assertTrue(r.code + r.raw, mongolian(r.raw)); assertEquals(1, made.size()); assertTrue(s.fell()); assertFalse("the spy sees the network", asked.isEmpty());
        Speech asks = new Speech(() -> new AsrClient("https://nowhere.invalid", 500, 500, false, null), t -> { }, () -> here.take("", ""), Voices.CLOUD); asks.hear(said, said.length); asks.end(); assertTrue("only after a tap", Speech.failed(asks.answer())); assertTrue(asks.canNear() && asks.near()); assertEquals(r.raw, asks.answer().raw);
        here.close();
    }
    @Test public void aRecordingIsHeardHere() throws Exception {
        store.number("hear", Voices.PHONE, true); FileSpeech[] f = new FileSpeech[1]; Here here = new Here(app); f[0] = new FileSpeech(wav -> { Speech.Near n = here.take("", ""); byte[] b = Arrays.copyOfRange(wav, 44, wav.length); n.hear(b, b.length); return n.answer(); }, () -> { });
        assertTrue(f[0].hear(said)); f[0].end(); assertNull(f[0].answer()); assertTrue(mongolian(f[0].text())); here.close(); assertEquals(List.of(), asked);
    }
}
