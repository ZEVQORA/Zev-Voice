package com.zevqora.zevvoice;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.content.res.AssetFileDescriptor;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * A voice message or a recording from a file becomes text. The sound is made small on the phone; the file, the sound and the
 * text are in memory only and gone when the page is left. Used on the main thread.
 */
final class Recording {
    enum Step { EMPTY, WORKING, DONE, FAILED }
    Step step = Step.EMPTY;
    /** Up to the first piece that is missing. */
    String text = "";
    String problem = "";
    /** Seconds. The whole length is 0 while the file is still being read. */
    double at, whole;
    /** Only pieces are missing: another try sends just those. */
    boolean again;
    /** The same in a few lines, once asked for, and which of the two is on the page. */
    String gist = ""; boolean brief, making;
    /** Enough to be worth it: about a minute of speech. */
    static final int LONG = 400;
    boolean isLong() { return step == Step.DONE && text.length() >= LONG && text.length() <= 16_000; }
    String shown() { return brief ? gist : text; }
    void shorten(String base, boolean debuggable, Account a) {
        if (making) return; problem = ""; if (brief || !gist.isEmpty()) { brief = !brief; show.run(); return; }
        String all = text; making = true; show.run();
        new Thread(() -> {
            AsrClient.Result r = AsrClient.check(base, debuggable) != null ? null : new AsrClient(base, 10_000, 30_000, debuggable, a).rewrite(all, "gist");
            main.post(() -> {
                if (step != Step.DONE || !all.equals(text)) return; making = false;
                if (r != null && r.cleaned != null) { gist = r.cleaned; brief = true; } else problem = r == null || r.code == null ? "Товчилж чадсангүй. Дахин оролдоорой" : DraftFlow.why(r.code);
                show.run();
            });
        }, "zev-gist").start();
    }
    /** Chosen or shared, and not read yet: it waits for the account or for the yes. */
    Uri file;
    /** The page draws itself. */
    Runnable show = () -> {};
    private final Handler main = new Handler(Looper.getMainLooper()); private final List<AsrClient> open = new ArrayList<>();
    private FileSpeech speech; private Words own; private boolean tidy, plain;
    /** On this phone only: nothing is sent. */
    private volatile boolean only; private Here here; private volatile Speech.Near near; private final Object turn = new Object();
    private AsrClient.Result near(Context app, String lang, byte[] wav) {
        synchronized (turn) { // one after another: together they would only be slower
            Here h; synchronized (open) { if (here == null) here = new Here(app); h = here; } Speech.Near n = near = h.take(lang, own.names());
            for (int at = 44; at < wav.length; at += 32_000) { byte[] b = java.util.Arrays.copyOfRange(wav, at, Math.min(wav.length, at + 32_000)); n.hear(b, b.length); } AsrClient.Result r = n.answer(); near = null; return r;
        }
    }
    private static AsrClient.Result paid(Store store, AsrClient.Result r, byte[] wav) { if (!Speech.blank(r.raw)) store.heard(Minutes.in(wav)); return r; }
    private void away() { Here h; synchronized (open) { h = here; here = null; } if (h != null) h.close(); }
    private volatile java.util.function.Supplier<AsrClient> clients;

    /** Only when the user said yes, is signed in and has the page before them. */
    void start(Context c, String base, boolean debuggable, Account a) {
        Uri from = file; stop(); if (from == null) return; Context app = c.getApplicationContext(); Store store = new Store(app);
        own = Words.decode(store.secret("words")); tidy = store.number("appTone", 0) == 1; plain = store.number("appTone", 0) == 2;
        int mode = store.number("hear", Voices.AUTO); String lang = store.text("hearLang"); boolean spare; only = Offline.fits() && mode == Voices.PHONE; spare = Offline.fits() && mode == Voices.AUTO && !Offline.of(app).langs().isEmpty();
        FileSpeech[] mine = new FileSpeech[1]; speech = mine[0] = new FileSpeech(wav -> {
            if (only) return store.room() ? paid(store, near(app, lang, wav), wav) : new AsrClient.Result(0, null, null, "quota_exceeded"); AsrClient client = client(mine[0]); AsrClient.Result r = client.transcribe(wav, null); synchronized (open) { open.remove(client); } store.usage(client.usage);
            if (!spare || !Speech.failed(r) || "quota_exceeded".equals(r.code) || mine[0].canceled() || !store.room()) return r; AsrClient.Result here = near(app, lang, wav); return Speech.failed(here) ? r : "no_network".equals(r.code) ? paid(store, here, wav) : here;
        }, () -> main.post(this::look));
        run(app, from, base, debuggable, a);
    }
    void retry(String base, boolean debuggable, Account a) { if (again && speech != null) run(null, null, base, debuggable, a); }
    private void run(Context app, Uri from, String base, boolean debuggable, Account a) {
        FileSpeech mine = speech; String names = own.names(), wrong = only ? null : AsrClient.check(base, debuggable); boolean tidied = tidy; step = Step.WORKING; problem = ""; again = false; show.run();
        clients = wrong != null ? null : () -> { AsrClient n = new AsrClient(base, 10_000, 30_000, debuggable, a); n.words = names; n.tidy = tidied; return n; };
        new Thread(() -> {
            String failed = from == null ? null : read(app, from, mine); if (failed == null) failed = wrong;
            if (failed == null && !mine.canceled()) {
                main.post(() -> { if (speech == mine) { whole = mine.whole(); show.run(); } });
                if (!names.isEmpty() && !only) { AsrClient first = client(mine); first.warm(); synchronized (open) { open.remove(first); } } // only a server that says so gets the user's own words
                failed = mine.answer();
            }
            String code = failed; main.post(() -> { if (speech == mine) ended(code); });
        }, "zev-file").start();
    }
    private AsrClient client(FileSpeech mine) { AsrClient c = clients.get(); synchronized (open) { open.add(c); } if (mine.canceled()) c.markCanceled(); return c; }
    private void look() { if (speech == null) return; String t = speech.text(); text = own.apply(plain && t.endsWith(".") && !t.endsWith("..") ? t.substring(0, t.length() - 1) : t); at = speech.seconds(); show.run(); }
    private void ended(String code) {
        look(); away(); boolean cut = "cut".equals(code); again = code != null && !cut && !code.startsWith("file_") && !code.equals("quota_exceeded");
        problem = code == null ? "" : DraftFlow.why(cut ? "quota_exceeded" : code); step = code == null || cut ? Step.DONE : Step.FAILED; if (!again) speech = null; // the sound is not needed any more
        show.run();
    }
    /** Nothing stays. */
    void stop() {
        FileSpeech old = speech; speech = null; file = null; step = Step.EMPTY; text = problem = gist = ""; brief = making = false; at = whole = 0; again = false; if (old == null) return;
        old.cancel(); Speech.Near n = near; if (n != null) n.cancel(); away(); List<AsrClient> all; synchronized (open) { all = new ArrayList<>(open); open.clear(); } for (AsrClient c : all) c.markCanceled();
        if (!all.isEmpty()) new Thread(() -> { for (AsrClient c : all) c.disconnectActive(); }, "zev-cancel").start();
    }

    /** What another app shares with us: one file, and nothing else of its message is looked at. */
    static boolean shared(Intent i) { return i != null && Intent.ACTION_SEND.equals(i.getAction()) && (i.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0; }
    static Uri stream(Intent i) { try { Object o = i.getParcelableExtra(Intent.EXTRA_STREAM); return o instanceof Uri ? (Uri) o : Uri.EMPTY; } catch (RuntimeException e) { return Uri.EMPTY; } }
    /** Only what another app gives out itself. A path, or anything of our own, would let that app have our files read. */
    static boolean allowed(Context c, Uri u) {
        String from = u.getAuthority(); if (!ContentResolver.SCHEME_CONTENT.equals(u.getScheme()) || from == null) return false;
        from = from.substring(from.lastIndexOf('@') + 1); String us = c.getPackageName(); if (from.equals(us) || from.startsWith(us + ".")) return false;
        ProviderInfo p = c.getPackageManager().resolveContentProvider(from, 0); return p == null || !us.equals(p.packageName);
    }

    /** All of the file as 16 kHz mono, made while it is read. Null, or why not. */
    static String read(Context c, Uri uri, FileSpeech to) {
        if (!allowed(c, uri)) return "file_unreadable";
        MediaExtractor x = new MediaExtractor(); MediaCodec codec = null;
        try (AssetFileDescriptor f = c.getContentResolver().openAssetFileDescriptor(uri, "r")) {
            if (f == null || f.getLength() == 0 || f.getLength() > FileSpeech.LARGEST) return "file_unreadable";
            x.setDataSource(f); MediaFormat format = null;
            for (int i = 0; i < x.getTrackCount() && format == null; i++) { MediaFormat t = x.getTrackFormat(i); String kind = t.getString(MediaFormat.KEY_MIME); if (kind != null && kind.startsWith("audio/")) { format = t; x.selectTrack(i); } }
            if (format == null) return "file_unreadable";
            if (format.containsKey(MediaFormat.KEY_DURATION) && FileSpeech.tooLong(format.getLong(MediaFormat.KEY_DURATION) / 1e6)) return "file_long";
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)); codec.configure(format, null, null, 0); codec.start();
            if (!decode(x, codec, to)) return "file_long";
            to.end(); return to.whole() > 0 ? null : "file_unreadable";
        } catch (IOException | RuntimeException | OutOfMemoryError e) { return "file_unreadable"; }
        finally { if (codec != null) codec.release(); x.release(); }
    }
    /** False: too long. */
    private static boolean decode(MediaExtractor x, MediaCodec codec, FileSpeech to) throws IOException {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo(); FileSpeech.Down down = null; boolean fed = false;
        for (int idle = 0; !to.canceled(); idle++) {
            if (idle > 500) throw new IOException("the decoder does not answer");
            int n = fed ? -1 : codec.dequeueInputBuffer(0); boolean gave = n >= 0;
            if (n >= 0) { idle = 0; int size = x.readSampleData(codec.getInputBuffer(n), 0); fed = size < 0; codec.queueInputBuffer(n, 0, Math.max(0, size), fed ? 0 : x.getSampleTime(), fed ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0); if (!fed) x.advance(); }
            n = codec.dequeueOutputBuffer(info, gave ? 0 : 10_000);
            if (n == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED || n >= 0 && down == null) { // the file says 22 050, the decoder may give 44 100, and it may change its mind
                MediaFormat f = codec.getOutputFormat(); int rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE), channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT), encoding = f.containsKey(MediaFormat.KEY_PCM_ENCODING) ? f.getInteger(MediaFormat.KEY_PCM_ENCODING) : FileSpeech.Down.PCM16;
                if (down == null || down.rate != rate || down.channels != channels || down.encoding != encoding) { if (down != null && !to.hear(down.rest())) return false; down = new FileSpeech.Down(rate, channels, encoding); }
            }
            if (n < 0) continue;
            idle = 0; ByteBuffer b = codec.getOutputBuffer(n); boolean fits = true; if (b != null && info.size > 0) { b.position(info.offset).limit(info.offset + info.size); fits = to.hear(down.take(b)); }
            codec.releaseOutputBuffer(n, false); if (!fits) return false;
            if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return to.hear(down.rest());
        }
        return true;
    }
}
