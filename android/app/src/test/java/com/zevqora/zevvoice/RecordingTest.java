package com.zevqora.zevvoice;

import static org.junit.Assert.*;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowMediaCodec;
import org.robolectric.shadows.ShadowMediaExtractor;
import org.robolectric.shadows.util.DataSource;

/**
 * A recording from a file, from the other app's share to the text on the page. The decoder here is a stand-in that hands PCM
 * through, and the server's words are made up: how real files decode and how well speech is recognized needs a phone.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w393dp-h851dp-420dpi")
public class RecordingTest {
    private static final String ROW = "Бичлэгийг бичвэр болгох", ASK = "Дуут мессеж эсвэл бичлэгээ сонгоно уу. 10 минут хүртэл.";
    private static final String[] SAID = {"Сайн байна уу? Маргааш 10 цагт уулзахаар болсон.", "Та ирэхдээ гэрээгээ аваад ирээрэй.", "Дараа нь тайлангаа хамт харъя."};
    private final android.app.Application app = RuntimeEnvironment.getApplication(); private final List<String> asked = Collections.synchronizedList(new ArrayList<>());
    private final java.util.concurrent.atomic.AtomicInteger open = new java.util.concurrent.atomic.AtomicInteger(9); private volatile String failing = "", gist; private java.net.ServerSocket server; private ActivityController<SetupActivity> c; private SetupActivity a;

    /** Another app's files. The name is how long the file is, and that is how the stand-in for the extractor knows it. */
    public static final class Friend extends ContentProvider {
        static int opened;
        @Override public boolean onCreate() { return true; }
        @Override public ParcelFileDescriptor openFile(Uri u, String mode) throws java.io.FileNotFoundException { try { opened++; File f = File.createTempFile("friend", null); f.deleteOnExit(); Files.write(f.toPath(), new byte[Integer.parseInt(u.getLastPathSegment())]); return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY); } catch (java.io.IOException e) { throw new java.io.FileNotFoundException(); } }
        @Override public String getType(Uri u) { return "audio/ogg"; }
        @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
        @Override public Uri insert(Uri u, ContentValues v) { return null; }
        @Override public int delete(Uri u, String s, String[] a) { return 0; }
        @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
    }

    @Before public void prepare() throws Exception {
        Friend.opened = 0; android.content.pm.ProviderInfo friend = new android.content.pm.ProviderInfo(); friend.authority = "org.friend.files"; friend.packageName = "org.friend"; friend.name = Friend.class.getName(); friend.grantUriPermissions = true; Robolectric.buildContentProvider(Friend.class).create(friend);
        server = new java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1")); quiet(() -> { while (!server.isClosed()) { java.net.Socket x = server.accept(); quiet(() -> answer(x)); } });
        android.os.Bundle meta = meta(); meta.putString("ZEV_API_BASE_URL", "http://127.0.0.1:" + server.getLocalPort()); meta.putString("ZEV_FIREBASE_KEY", "AIzaTest");
        Store s = new Store(app); s.set("welcomed", true); s.number("age", 2, true); s.number("agreed", 1, true);
        ShadowMediaCodec.addDecoder("audio/mp4a-latm", new ShadowMediaCodec.CodecConfig(16384, 16384, (in, out) -> out.put(in)));
        sound(1000, 3, 0); sound(2000, 1, 602_000_000L);
    }
    private interface Work { void run() throws Exception; }
    private static void quiet(Work w) { Thread t = new Thread(() -> { try { w.run(); } catch (Exception e) { /* gone */ } }); t.setDaemon(true); t.start(); }
    /** One request. A piece of sound is known by how loud it is; `open` says how many of them get an answer yet. */
    private void answer(java.net.Socket socket) throws Exception {
        try (java.net.Socket x = socket) {
            java.io.InputStream in = new java.io.BufferedInputStream(x.getInputStream()); StringBuilder head = new StringBuilder(); while (head.indexOf("\r\n\r\n") < 0) { int c = in.read(); if (c < 0) return; head.append((char) c); }
            java.util.regex.Matcher length = java.util.regex.Pattern.compile("(?i)content-length: (\\d+)").matcher(head); byte[] body = in.readNBytes(length.find() ? Integer.parseInt(length.group(1)) : 0); String path = head.toString().split(" ")[1], say = "{}"; int status = 200;
            if (path.equals("/v1/transcribe")) {
                int from = new String(body, StandardCharsets.ISO_8859_1).indexOf("RIFF") + 44, top = 0; for (int i = from; i + 1 < body.length - 80; i += 2) top = Math.max(top, Math.abs((short) (body[i] & 255 | body[i + 1] << 8))); int n = Math.max(0, Math.min(2, Math.round(top / 3276.7f) - 1)); asked.add(String.valueOf(n));
                for (int i = 0; i < 4000 && n >= open.get(); i++) Thread.sleep(5);
                if (failing.startsWith(String.valueOf(n))) { status = 429; say = "{\"error\":{\"code\":\"" + failing.substring(1) + "\"}}"; } else say = "{\"mode\":\"asr\",\"raw_text\":\"" + SAID[n] + "\",\"final_text\":null,\"warnings\":[]}";
            } else if (path.equals("/v1/text")) { asked.add(new String(body, StandardCharsets.UTF_8)); say = gist == null ? "{\"error\":{\"code\":\"busy\"}}" : "{\"raw_text\":\"\",\"final_text\":\"" + gist + "\",\"warnings\":[]}"; status = gist == null ? 503 : 200; }
            else asked.add(path);
            byte[] b = say.getBytes(StandardCharsets.UTF_8); x.getOutputStream().write(("HTTP/1.1 " + status + " X\r\nContent-Length: " + b.length + "\r\nConnection: close\r\n\r\n").getBytes()); x.getOutputStream().write(b);
        }
    }
    private android.os.Bundle meta() { return Shadows.shadowOf(app.getPackageManager()).getInternalMutablePackageInfo(app.getPackageName()).applicationInfo.metaData; }
    @After public void close() throws Exception { server.close(); ShadowMediaCodec.clearCodecs(); ShadowMediaExtractor.reset(); }
    /** Sentences of 21 seconds in 44 100 Hz stereo, each louder than the one before, only on the right side. */
    private static void sound(int name, int sentences, long says) {
        int rate = 44100, each = rate * 22; ByteBuffer b = ByteBuffer.allocate(each * sentences * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int n = 0; n < sentences; n++) for (int i = 0; i < each; i++) b.putShort((short) 0).putShort((short) (i < rate * 21 ? Math.sin(i * .06) * (n + 1) * 6553 : 0));
        MediaFormat f = MediaFormat.createAudioFormat("audio/mp4a-latm", rate, 2); f.setLong(MediaFormat.KEY_DURATION, says > 0 ? says : sentences * 22_000_000L);
        ShadowMediaExtractor.addTrack(DataSource.toDataSource("AssetFileDescriptor0" + name), f, b.array());
    }
    private static Uri friend(int name) { return Uri.parse("content://org.friend.files/voice/" + name); }
    private static Intent share(Uri u) { return new Intent(Intent.ACTION_SEND).setType("audio/ogg").putExtra(Intent.EXTRA_STREAM, u); }
    private void open(Intent i) { c = Robolectric.buildActivity(SetupActivity.class, i); a = c.setup().get(); }
    private void idle() { Shadows.shadowOf(Looper.getMainLooper()).idle(); }
    /** Robolectric keeps no secrets, so whoever is signed in is put there by hand. */
    private void signIn() throws Exception {
        String token = "h." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("{\"email_verified\":true}".getBytes(StandardCharsets.UTF_8)) + ".s";
        Account me = new Account("http://127.0.0.1:1", "http://127.0.0.1:1", "AIzaTest", new Account.Vault() { public String load() { return token + "\nr\n" + Long.MAX_VALUE / 2 + "\ntemuge@example.com"; } public boolean save(String x) { return true; } public void clear() {} });
        field("account").set(a, me); ((ViewGroup) field("stage").get(a)).removeAllViews(); java.lang.reflect.Method m = SetupActivity.class.getDeclaredMethod("home"); m.setAccessible(true); m.invoke(a); idle();
    }
    private static Field field(String name) throws Exception { Field f = SetupActivity.class.getDeclaredField(name); f.setAccessible(true); return f; }
    private Recording recording() throws Exception { return (Recording) field("recording").get(a); }
    private static View find(View v, String text) {
        if (v.getVisibility() != View.VISIBLE) return null; if (v instanceof TextView && text.contentEquals(((TextView) v).getText())) return v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) { View f = find(((ViewGroup) v).getChildAt(i), text); if (f != null) return f; } return null;
    }
    private boolean shows(String text) { return find(a.getWindow().getDecorView(), text) != null; }
    private void press(String text) { View v = find(a.getWindow().getDecorView(), text); assertNotNull(text, v); while (!v.isClickable()) v = (View) v.getParent(); assertTrue(v.performClick()); idle(); }
    private void waitFor(String text) throws Exception { for (int i = 0; i < 400 && !shows(text); i++) { Thread.sleep(20); idle(); } assertTrue(text + " " + recording().step + " " + recording().problem + " " + recording().text, shows(text)); }
    private int sent() { int n = 0; synchronized (asked) { for (String s : asked) if (s.length() == 1) n++; } return n; }
    /** The picture, and that no more than three buttons are in sight and none is cut off. */
    private void look(String name) throws Exception {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(1200, TimeUnit.MILLISECONDS); View root = a.getWindow().getDecorView(); int w = app.getResources().getDisplayMetrics().widthPixels, h = app.getResources().getDisplayMetrics().heightPixels;
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h);
        List<Button> all = buttons(root, new ArrayList<>()); all.removeIf(b -> b.getText().toString().equals("Гар")); assertTrue(name + " has " + all.size(), all.size() <= 3); for (Button b : all) assertTrue(b.getText() + " is cut", b.getLayout() != null && b.getLineCount() == 1 && b.getHeight() >= b.getLayout().getHeight() && b.getLayout().getEllipsisCount(0) == 0);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); Canvas canvas = new Canvas(b); canvas.drawColor(new ZevUi(a).bg); root.draw(canvas); File f = new File("build/screens/" + name + ".png"); f.getParentFile().mkdirs(); try (FileOutputStream o = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }
    private static List<Button> buttons(View v, List<Button> all) { if (v.getVisibility() == View.VISIBLE) { if (v instanceof Button) all.add((Button) v); if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) buttons(((ViewGroup) v).getChildAt(i), all); } return all; }

    /** Every state of the page, with a server that is made to be slow and to fail. */
    private void states(String how) throws Exception {
        open(new Intent()); a.tab = 1; signIn(); look("file-row" + how); press(ROW); signIn(); assertTrue(shows(ASK)); look("file-empty" + how);
        press("Файл сонгох"); Intent pick = Shadows.shadowOf(a).getNextStartedActivityForResult().intent; assertEquals(Intent.ACTION_GET_CONTENT, pick.getAction()); assertEquals("audio/*", pick.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)[0]);
        open.set(1); choose(friend(1000)); waitFor("Сонсож байна… 0:21 / 1:06"); assertTrue(shows(SAID[0])); assertFalse("nothing behind the first missing piece", shows(SAID[0] + " " + SAID[1])); look("file-working" + how);
        failing = "1no_network"; open.set(9); waitFor("Сүлжээний холболт алга"); assertTrue(shows(SAID[0]) && shows("Хуулах") && shows("Өөр файл")); look("file-failed" + how);
        int before = sent(); failing = ""; press("Дахин оролдох"); String all = String.join(" ", SAID); waitFor(all); assertTrue("only what was missing", sent() - before <= 2 && !asked.subList(asked.size() - (sent() - before), asked.size()).contains("0")); assertFalse(shows("Дахин оролдох")); look("file-done" + how);
        press("Хуулах"); assertEquals(all, app.getSystemService(android.content.ClipboardManager.class).getPrimaryClip().getItemAt(0).getText().toString()); assertTrue(shows("Хуулсан")); Shadows.shadowOf(Looper.getMainLooper()).idleFor(2100, TimeUnit.MILLISECONDS); assertTrue(shows("Хуулах"));
        choose(friend(7)); waitFor("Энэ файлыг уншиж чадсангүй. Өөр файл сонгоно уу."); assertTrue(shows("Файл сонгох")); look("file-unread" + how);
        int now = sent(); choose(friend(2000)); waitFor("Бичлэг 10 минутаас урт байна. Богино хэсгийг нь сонгоно уу."); assertEquals("nothing is sent", now, sent()); if (how.isEmpty()) look("file-long");
        failing = "1quota_exceeded"; choose(friend(1000)); waitFor(DraftFlow.why("quota_exceeded")); assertTrue(shows(SAID[0]) && shows("Хуулах")); assertFalse(shows("Дахин оролдох")); look("file-month" + how);
        a.onBackPressed(); idle(); assertEquals("", recording().text); assertTrue("back where it was opened", shows("Бичих") && a.tab == 1);
    }
    /** A long one in a few lines after a tap, and back. A short one has no such button. */
    @Test public void shortened() throws Exception {
        String first = SAID[0]; try {
            open(share(friend(1000))); signIn(); waitFor(String.join(" ", SAID)); assertFalse(shows("Гол санааг нь харах"));
            StringBuilder b = new StringBuilder(); while (b.length() < 420) b.append("Маргааш 10 цагт уулзахаар болсон, гэрээгээ аваад ирээрэй. "); SAID[0] = b.toString().trim(); choose(friend(1000)); waitFor(String.join(" ", SAID)); assertTrue(shows("Гол санааг нь харах")); look("file-long-done");
            String all = recording().text; press("Гол санааг нь харах"); waitFor("Гол санааг нь харах"); for (int i = 0; i < 300 && recording().making; i++) { Thread.sleep(10); idle(); } assertFalse("why it did not work", recording().problem.isEmpty()); assertTrue(shows(all));
            gist = "• Маргааш 10 цагт уулзана.\\n\\nХийх зүйл: Гэрээгээ авч ирэх."; press("Гол санааг нь харах"); waitFor("Бүтнээр нь харах"); String few = "• Маргааш 10 цагт уулзана.\n\nХийх зүйл: Гэрээгээ авч ирэх."; assertTrue(shows(few)); look("file-gist"); assertTrue(asked.get(asked.size() - 1).startsWith("{\"task\":\"gist\""));
            press("Хуулах"); assertEquals("what is on the page", few, app.getSystemService(android.content.ClipboardManager.class).getPrimaryClip().getItemAt(0).getText().toString());
            int now = asked.size(); press("Бүтнээр нь харах"); assertTrue(shows(all)); press("Гол санааг нь харах"); assertTrue(shows(few)); assertEquals("asked once", now, asked.size()); press("Өөр файл"); choose(friend(1000)); waitFor(all); assertEquals("", recording().gist);
        } finally { SAID[0] = first; }
    }
    private void choose(Uri u) throws Exception { java.lang.reflect.Method m = SetupActivity.class.getDeclaredMethod("onActivityResult", int.class, int.class, Intent.class); m.setAccessible(true); m.invoke(a, 10, -1, new Intent().setData(u)); signIn(); }
    @Test public void states() throws Exception { states(""); }
    @Test @Config(qualifiers = "+night") public void statesDark() throws Exception { states("-dark"); }
    @Test @Config(qualifiers = "w360dp-h640dp-320dpi", fontScale = 1.3f) public void statesSmall() throws Exception { states("-small"); }

    /** Shared from another app: first the yes, then the account, and only then it is read. */
    @Test public void shared() throws Exception {
        List<android.content.pm.ResolveInfo> who = app.getPackageManager().queryIntentActivities(share(friend(1000)).setPackage(app.getPackageName()), 0); assertEquals(1, who.size()); assertEquals(SetupActivity.class.getName(), who.get(0).activityInfo.name);
        new Store(app).number("agreed", 2, true); open(share(friend(1000))); idle(); assertEquals(SetupActivity.Step.MIC, a.step); assertTrue(shows("Дуу, бичвэрээ илгээхийг зөвшөөрөх үү?")); look("file-agree"); press("Зөвшөөрөх"); assertNull("no microphone is asked for", a.step); assertTrue(ZevKeyboard.agreed(a, new Store(a)));
        assertTrue(shows("Нэвтрэх") && shows(ROW)); look("file-signin"); assertEquals("not read yet", 0, Friend.opened); assertEquals(0, sent()); press("Нэвтрэх"); assertEquals(SetupActivity.Step.ACCOUNT, a.step); a.onBackPressed(); idle(); assertTrue("it waits", shows(ROW) && recording().file != null);
        signIn(); waitFor(String.join(" ", SAID)); assertEquals(1, Friend.opened);
        // No is no: the file is let go.
        new Store(app).number("agreed", 2, true); c.newIntent(share(friend(1000))); idle(); assertEquals(SetupActivity.Step.MIC, a.step); press("Одоо биш"); assertNull(recording().file); assertTrue(shows(ROW)); assertEquals(1, Friend.opened);
    }
    /** Only what another app gives out itself is read: no path, nothing of ours, nothing that is no file. */
    @Test public void refused() throws Exception {
        android.content.pm.ProviderInfo own = new android.content.pm.ProviderInfo(); own.authority = "some.other.name"; own.packageName = app.getPackageName(); own.name = "Own"; Shadows.shadowOf(app.getPackageManager()).addOrUpdateProvider(own); String us = app.getPackageName();
        assertTrue(Recording.allowed(app, friend(1000))); assertTrue(Recording.allowed(app, Uri.parse("content://0@org.friend.files/voice/1")));
        for (String bad : new String[]{"file:///data/data/" + us + "/shared_prefs/zev.xml", "file:///sdcard/a.mp3", "/sdcard/a.mp3", "content:a", "http://org.friend.files/a.mp3", "android.resource://" + us + "/1", "content://" + us + "/a", "content://" + us + ".files/a", "content://0@" + us + ".files/a", "content://some.other.name/a", "content://0@some.other.name/a", ""}) {
            assertFalse(bad, Recording.allowed(app, Uri.parse(bad))); assertEquals("file_unreadable", Recording.read(app, Uri.parse(bad), new FileSpeech(w -> null, () -> {})));
        }
        open(share(Uri.parse("file:///data/data/" + us + "/shared_prefs/zev.xml"))); signIn(); waitFor("Энэ файлыг уншиж чадсангүй. Өөр файл сонгоно уу."); assertEquals(0, sent()); assertEquals(0, Friend.opened);
        c.newIntent(new Intent(Intent.ACTION_SEND).setType("audio/ogg").putExtra(Intent.EXTRA_STREAM, "content://org.friend.files/voice/1000").setData(friend(1000)).putExtra(SetupActivity.EXTRA_FOCUS_PLANS, true)); signIn(); waitFor("Энэ файлыг уншиж чадсангүй. Өөр файл сонгоно уу."); assertEquals("only the stream counts", 0, Friend.opened);
        assertFalse("not again from the list of recent apps", Recording.shared(share(friend(1000)).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)));
        meta().putString("ZEV_FIREBASE_KEY", ""); open(share(friend(1000))); assertFalse("a build without a server has no such page", shows(ROW)); assertNull(recording().file);
    }
    /** The phone is turned while it listens: it goes on. The page is left: it stops, and nothing stays. */
    @Test public void turningAndLeaving() throws Exception {
        open(share(friend(1000))); open.set(1); signIn(); waitFor(SAID[0]); Recording was = recording(); c.recreate(); a = c.get(); idle(); assertSame(was, recording()); assertTrue(shows(SAID[0])); open.set(9); waitFor(String.join(" ", SAID)); assertEquals("once", 3, sent());
        open.set(0); c.newIntent(share(friend(1000))); signIn(); for (int i = 0; i < 400 && sent() < 5; i++) Thread.sleep(10); assertEquals("two at a time", 5, sent()); press("Болих"); assertTrue(shows(ASK) || shows("Нэвтрэх")); open.set(9); Thread.sleep(200); idle(); assertEquals(5, sent()); assertEquals("", recording().text); assertEquals(Recording.Step.EMPTY, recording().step);
    }
    /** What the decoder may do: another rate than the file says, no end, no sound, an exception. */
    @Test public void decoders() throws Exception {
        FileSpeech f = new FileSpeech(w -> new AsrClient.Result(200, "x", null, null), () -> {}); assertNull(Recording.read(app, friend(1000), f)); assertEquals(66, f.whole(), .001); assertNull(f.answer()); assertEquals("x x x", f.text());
        assertEquals("nothing in it", "file_unreadable", Recording.read(app, friend(0), new FileSpeech(w -> null, () -> {})));
        ShadowMediaExtractor.addTrack(DataSource.toDataSource("AssetFileDescriptor0" + 3000), MediaFormat.createAudioFormat("audio/mp4a-latm", 44100, 2), new byte[0]); assertEquals("no sound in it", "file_unreadable", Recording.read(app, friend(3000), new FileSpeech(w -> null, () -> {})));
        ShadowMediaExtractor.addTrack(DataSource.toDataSource("AssetFileDescriptor0" + 4000), MediaFormat.createVideoFormat("video/avc", 100, 100), new byte[9]); assertEquals("only a picture", "file_unreadable", Recording.read(app, friend(4000), new FileSpeech(w -> null, () -> {})));
        ShadowMediaCodec.clearCodecs(); ShadowMediaCodec.addDecoder("audio/mp4a-latm", new ShadowMediaCodec.CodecConfig(16384, 16384, (in, out) -> { throw new IllegalStateException("broken"); })); assertEquals("file_unreadable", Recording.read(app, friend(1000), new FileSpeech(w -> null, () -> {})));
        // No length in the file, and more than ten minutes of sound.
        ShadowMediaCodec.clearCodecs(); ShadowMediaCodec.addDecoder("audio/mp4a-latm", new ShadowMediaCodec.CodecConfig(16384, 16384, (in, out) -> out.put(in))); ShadowMediaExtractor.addTrack(DataSource.toDataSource("AssetFileDescriptor0" + 5000), MediaFormat.createAudioFormat("audio/mp4a-latm", 8000, 1), new byte[603 * 16000]); assertEquals("file_long", Recording.read(app, friend(5000), new FileSpeech(w -> null, () -> {})));
    }
}
