package com.zevqora.zevvoice;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** A recording from a file: the cutting, the sending and the change to 16 kHz. The answers are made up: nothing here says how well speech is recognized. */
public class FileSpeechTest {
    static void check(boolean ok, String name) { if (!ok) throw new AssertionError(name); }
    static final int RATE = 16000;

    /** Knows a piece by how loud it is, and answers what it is told. */
    static final class Server implements FileSpeech.Ask {
        final List<byte[]> asked = Collections.synchronizedList(new ArrayList<>()); final Map<String, String> broken = new HashMap<>(); final AtomicInteger running = new AtomicInteger(), waits = new AtomicInteger(); int most; String slow = ""; Runnable waited = () -> {};
        @Override public AsrClient.Result ask(byte[] wav) {
            asked.add(wav); String name = name(wav); int now = running.incrementAndGet(); synchronized (this) { most = Math.max(most, now); }
            try { Thread.sleep(slow.contains(name) ? 150 : 3); } catch (InterruptedException e) { /* the page was left */ } finally { running.decrementAndGet(); }
            String code; synchronized (broken) { code = broken.get(name); } return code != null ? new AsrClient.Result(429, null, null, code) : new AsrClient.Result(200, name, null, null);
        }
        void sleep() { waits.incrementAndGet(); waited.run(); }
        List<String> names(int from) { List<String> all = new ArrayList<>(); synchronized (asked) { for (byte[] w : asked.subList(from, asked.size())) all.add(name(w)); } return all; }
    }
    static String name(byte[] wav) { int top = 0; for (int i = 44; i < wav.length; i += 2) top = Math.max(top, Math.abs((short) (wav[i] & 255 | wav[i + 1] << 8))); return String.valueOf("abcdefghij".charAt(Math.max(0, Math.min(9, Math.round(top / 3276.7f) - 1)))); }
    static byte[] tone(double seconds, double loud) { byte[] b = new byte[(int) (seconds * RATE) * 2]; for (int i = 0; i < b.length / 2; i++) { int v = (int) (Math.sin(i * .17) * loud * 32767); b[2 * i] = (byte) v; b[2 * i + 1] = (byte) (v >> 8); } return b; }
    /** Five sentences of 21 seconds, each louder than the one before, with pauses between. */
    static FileSpeech five(Server s) { FileSpeech f = new FileSpeech(s, s::sleep, () -> {}); for (int n = 1; n <= 5; n++) { check(f.hear(tone(21, n / 10.0)), "room"); check(f.hear(tone(.7, .0001)), "room"); } f.end(); return f; }

    static void cutting() {
        // Nothing to trim in a tone without a pause, so what is sent has to be all of it. In lumps that fit nothing, as a decoder gives them.
        byte[] all = tone(75.3, .3); Server s = new Server(); FileSpeech f = new FileSpeech(s, s::sleep, () -> {});
        for (int i = 0; i < all.length; i += 3554) check(f.hear(java.util.Arrays.copyOfRange(all, i, Math.min(all.length, i + 3554))), "room"); f.end();
        check(f.answer() == null && f.text().equals("c c c"), f.text()); check(Math.abs(f.whole() - 75.3) < .001 && Math.abs(f.seconds() - 75.3) < .001, "length " + f.seconds());
        s.asked.sort((a, b) -> b.length - a.length); int sum = 0; for (byte[] w : s.asked) { check(w.length - 44 <= 28 * RATE * 2, "longer than the server takes"); sum += w.length - 44; } check(sum == all.length, "a sample is lost or comes twice " + sum);
        // Speech with pauses and noise without any: the pieces in the order of the file are the file.
        java.util.Random dice = new java.util.Random(4); ByteArrayOutputStream made = new ByteArrayOutputStream(); for (int i = 0; i < 150 * RATE; i++) { int v = (short) (dice.nextInt() >> 16) / (i > 90 * RATE && i / RATE % 7 == 0 ? 40 : 3); made.write(v); made.write(v >> 8); }
        Server one = new Server(); FileSpeech g = new FileSpeech(one, one::sleep, () -> {}); check(g.hear(made.toByteArray()), "room"); g.end(); check(g.answer() == null, "noise"); String whole = new String(made.toByteArray(), java.nio.charset.StandardCharsets.ISO_8859_1); boolean[] had = new boolean[made.size()];
        for (byte[] w : one.asked) { check(w.length - 44 <= 28 * RATE * 2, "long"); int at = whole.indexOf(new String(w, 44, w.length - 44, java.nio.charset.StandardCharsets.ISO_8859_1)); check(at >= 0, "a piece that is not in the file"); for (int i = at; i < at + w.length - 44; i++) { check(!had[i], "twice"); had[i] = true; } }
        check(one.asked.size() > 5, "pieces"); System.out.println("PASS cut at pauses, no sample lost or sent twice, no piece over 28 s");
    }
    static void order() {
        Server s = new Server(); s.slow = "b"; FileSpeech f = five(s); check(f.answer() == null && f.text().equals("a b c d e"), f.text()); check(s.most == 2, "two at a time, " + s.most); check(s.asked.size() == 5, "once each"); System.out.println("PASS the order of the file, two at a time");
    }
    static void hole() {
        Server s = new Server(); s.slow = "d"; s.broken.put("c", "no_network"); FileSpeech f = five(s); check("no_network".equals(f.answer()), "says why"); check(f.text().equals("a b"), "a hole: " + f.text()); check(Math.abs(f.seconds() - 43.4) < 1, "how far " + f.seconds());
        int before = s.asked.size(); check(!s.names(0).contains("e"), "nothing new after a failure"); s.broken.clear(); check(f.answer() == null && f.text().equals("a b c d e"), f.text());
        List<String> after = s.names(before); check(!after.contains("a") && !after.contains("b") && new HashSet<>(after).size() == after.size(), "only what is missing is sent again " + after); System.out.println("PASS no hole in the text, only the missing pieces are sent again");
    }
    static void tooMany() {
        Server s = new Server(); s.broken.put("b", "rate_limited"); check("rate_limited".equals(five(s).answer()), "gives up"); check(s.waits.get() == 6 && Collections.frequency(s.names(0), "b") == 7, "six more tries, " + s.waits);
        Server soon = new Server(); soon.broken.put("b", "rate_limited"); soon.waited = () -> { if (soon.waits.get() == 2) synchronized (soon.broken) { soon.broken.clear(); } }; FileSpeech f = five(soon); check(f.answer() == null && f.text().equals("a b c d e") && soon.waits.get() == 2, "it passes by itself " + f.text());
        Server over = new Server(); over.broken.put("c", "quota_exceeded"); over.broken.put("d", "quota_exceeded"); FileSpeech cut = five(over); check("cut".equals(cut.answer()) && cut.text().equals("a b") && over.waits.get() == 0, "the month ran out");
        Server none = new Server(); none.broken.put("a", "quota_exceeded"); none.broken.put("b", "quota_exceeded"); check("quota_exceeded".equals(five(none).answer()), "nothing at all"); System.out.println("PASS waits when there are too many requests, never for a month that ran out");
    }
    static void lengths() {
        Server s = new Server(); FileSpeech quiet = new FileSpeech(s, s::sleep, () -> {}); check(quiet.hear(new byte[60 * RATE * 2]), "room"); quiet.end(); check("file_silent".equals(quiet.answer()) && s.asked.isEmpty(), "silence is not sent"); check(DraftFlow.why("file_silent").equals("Яриа олдсонгүй."), "words");
        s.broken.put("b", "no_speech_recognized"); FileSpeech some = five(s); check(some.answer() == null && some.text().equals("a c d e"), "a piece without words is no hole");
        FileSpeech f = new FileSpeech(s, s::sleep, () -> {}); for (int i = 0; i < 10; i++) check(f.hear(new byte[60 * RATE * 2]), "ten minutes"); check(f.hear(new byte[RATE * 2]), "and a second"); check(!f.hear(new byte[2]), "not more"); System.out.println("PASS silence, and ten minutes at most");
    }
    static void leaving() throws Exception {
        Server s = new Server(); s.slow = "abcde"; FileSpeech f = five(s); String[] said = {null}; Thread t = new Thread(() -> said[0] = f.answer()); t.start(); while (s.asked.isEmpty()) Thread.sleep(1); f.cancel(); t.join(2000); check("canceled".equals(said[0]) && s.asked.size() <= 2 && f.text().isEmpty(), "goes on without the page");
        Server busy = new Server(); busy.broken.put("a", "rate_limited"); FileSpeech w = new FileSpeech(busy, () -> { busy.waits.incrementAndGet(); Thread.sleep(60_000); }, () -> {}); w.hear(tone(3, .1)); w.end(); Thread u = new Thread(w::answer); u.start(); while (busy.waits.get() == 0) Thread.sleep(1); w.cancel(); u.join(2000); check(!u.isAlive(), "a wait that nobody needs"); System.out.println("PASS nothing goes on when the page is left");
    }

    /** A tone through the filter, in uneven lumps. */
    static double[] down(int rate, int channels, int encoding, double hertz, double seconds) {
        FileSpeech.Down d = new FileSpeech.Down(rate, channels, encoding); int n = (int) (rate * seconds), each = encoding == 2 ? 2 : encoding == 3 ? 1 : encoding == 21 ? 3 : 4; ByteBuffer b = ByteBuffer.allocate(n * channels * each).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < n; i++) for (int c = 0; c < channels; c++) { double v = .5 * Math.sin(2 * Math.PI * hertz * i / rate); if (each == 2) b.putShort((short) (v * 32767)); else if (each == 1) b.put((byte) (128 + v * 127)); else if (encoding == 4) b.putFloat((float) v); else if (each == 4) b.putInt((int) (v * Integer.MAX_VALUE)); else { int x = (int) (v * 8388607); b.put((byte) x).put((byte) (x >> 8)).put((byte) (x >> 16)); } }
        ByteArrayOutputStream out = new ByteArrayOutputStream(); int lump = 1021 * channels * each; for (int at = 0; at < b.capacity(); at += lump) { b.limit(Math.min(b.capacity(), at + lump)).position(at); byte[] x = d.take(b); out.write(x, 0, x.length); } byte[] x = d.rest(); out.write(x, 0, x.length);
        double[] s = new double[out.size() / 2]; ByteBuffer all = ByteBuffer.wrap(out.toByteArray()).order(ByteOrder.LITTLE_ENDIAN); for (int i = 0; i < s.length; i++) s[i] = all.getShort(2 * i) / 32768.0; return s;
    }
    /** How strong one tone is, away from the ends, and what is left without it. */
    static double[] strength(double[] s, double hertz) {
        int a = 1600, b = s.length - 1600; double x = 0, y = 0, all = 0; for (int i = a; i < b; i++) { double w = 2 * Math.PI * hertz * i / RATE; x += s[i] * Math.sin(w); y += s[i] * Math.cos(w); } x *= 2.0 / (b - a); y *= 2.0 / (b - a);
        for (int i = a; i < b; i++) { double w = 2 * Math.PI * hertz * i / RATE, r = s[i] - x * Math.sin(w) - y * Math.cos(w); all += r * r; } return new double[]{Math.hypot(x, y), Math.sqrt(2 * all / (b - a)), y};
    }
    static void resampling() {
        for (int[] k : new int[][]{{48000, 1, 2}, {48000, 2, 4}, {44100, 2, 2}, {44100, 6, 2}, {96000, 2, 21}, {32000, 1, 22}, {24000, 1, 2}, {22050, 1, 2}, {11025, 1, 3}, {8000, 1, 2}, {16000, 2, 2}, {12345, 1, 2}}) {
            double[] s = down(k[0], k[1], k[2], 1000, 2), is = strength(s, 1000); String name = k[0] + " Hz, " + k[1] + ", " + k[2]; check(Math.abs(s.length - 2 * RATE) <= 1, name + " length " + s.length);
            check(Math.abs(is[0] - .5) < .006 && is[1] < (k[2] == 3 ? .01 : .001) && Math.abs(is[2]) < .01, name + " the tone stays as it was and where it was: " + is[0] + " " + is[1] + " " + is[2]);
        }
        for (int[] k : new int[][]{{48000, 10000}, {48000, 8100}, {48000, 15000}, {44100, 10000}, {96000, 30000}, {22050, 9000}}) { double[] s = down(k[0], 1, 2, k[1], 1); double top = 0; for (int i = 1600; i < s.length - 1600; i++) top = Math.max(top, Math.abs(s[i])); check(top < .5 / 2000, k[1] + " Hz from " + k[0] + " comes back as noise: " + top); }
        check(strength(down(48000, 1, 2, 6000, 1), 6000)[0] > .49, "speech up to 6 kHz is whole"); // s, sh
        FileSpeech.Down right = new FileSpeech.Down(48000, 2, 2); ByteBuffer b = ByteBuffer.allocate(4 * 4800).order(ByteOrder.LITTLE_ENDIAN); for (int i = 0; i < 4800; i++) b.putShort((short) 0).putShort((short) 8000); b.flip(); byte[] half = right.take(b); check(Math.abs((half[1000] & 255 | half[1001] << 8) - 4000) < 5, "whoever speaks on one side only is heard");
        FileSpeech.Down odd = new FileSpeech.Down(48000, 1, 4); ByteBuffer n = ByteBuffer.allocate(4 * 4800).order(ByteOrder.LITTLE_ENDIAN); for (int i = 0; i < 4800; i++) n.putFloat(i % 3 == 0 ? Float.NaN : 9e9f); n.flip(); check(odd.take(n).length + odd.rest().length == 3200, "nonsense does not stop it");
        for (int[] bad : new int[][]{{0, 1, 2}, {48000, 0, 2}, {48000, 1, 9}, {Integer.MAX_VALUE, 1, 2}}) try { new FileSpeech.Down(bad[0], bad[1], bad[2]); check(false, "taken"); } catch (IllegalArgumentException e) { /* as it should be */ }
        long since = System.nanoTime(); down(48000, 2, 2, 300, 60); System.out.println("PASS 16 kHz mono from every rate: 1 kHz stays, 8.1 to 30 kHz are gone, lengths right (one minute of 48 kHz stereo in " + (System.nanoTime() - since) / 1_000_000 + " ms on this computer)");
    }
    public static void main(String[] args) throws Exception { cutting(); order(); hole(); tooMany(); lengths(); leaving(); resampling(); }
}
