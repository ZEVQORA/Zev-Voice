package com.zevqora.zevvoice;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A recording from a file, at most ten minutes. It is cut like a dictation (Speech.pause), but all of it is here at once: two
 * pieces are on their way at a time, and what did not get through is sent again when the user asks. A voice in a file never
 * gives orders: this is text only. Same as FileSpeech.swift and file.rs.
 */
final class FileSpeech {
    /** The longest recording in seconds, and the largest file in bytes. */
    static final int MOST = 600; static final long LARGEST = 200L << 20;
    interface Ask { AsrClient.Result ask(byte[] wav); }
    /** Before a piece is tried again because there were too many requests. */
    interface Wait { void sleep() throws InterruptedException; }

    private static final class Piece { byte[] wav; long end; String text; boolean sent; }
    private final Ask ask; private final Wait wait; private final Runnable show;
    private final List<Piece> pieces = new ArrayList<>(); private final List<Thread> working = new ArrayList<>();
    private final byte[] odd = new byte[Speech.FRAME]; private int left;
    private ByteArrayOutputStream pcm = new ByteArrayOutputStream(); private final double[] loud = new double[600]; private int frames;
    private long heard; private volatile boolean canceled;
    /** The first piece that did not get through, and why. Nothing new is sent after it. */
    private int broken = Integer.MAX_VALUE; private String why;

    /** `show`: `text` and `seconds` have changed; called on any thread. */
    FileSpeech(Ask ask, Runnable show) { this(ask, () -> Thread.sleep(5000), show); }
    FileSpeech(Ask ask, Wait wait, Runnable show) { this.ask = ask; this.wait = wait; this.show = show; }

    /** A second more is still ten minutes to whoever looks at the clock. */
    static boolean tooLong(double seconds) { return seconds > MOST + 1; }
    /** The next sound of the file, 16 kHz mono PCM16, as much at a time as there is. False: the recording is too long. */
    synchronized boolean hear(byte[] sound) {
        heard += sound.length; if (tooLong(whole())) return false;
        for (int at = 0; at < sound.length; ) { // frame by frame, so that no piece is longer than the server takes
            int n = Math.min(odd.length - left, sound.length - at); System.arraycopy(sound, at, odd, left, n); left += n; at += n; if (left < odd.length) break;
            pcm.write(odd, 0, left); loud[frames++] = Speech.rms(odd, left); left = 0; if (Speech.pause(loud, frames, pcm.size())) close(heard - (sound.length - at));
        }
        return true;
    }
    private void close(long end) {
        byte[] all = pcm.toByteArray(); pcm = new ByteArrayOutputStream(); frames = 0;
        Piece p = new Piece(); p.end = end; p.wav = Wav.trim(Wav.pcm16Mono(all, all.length - all.length % 2)); if (p.wav == null) p.text = ""; pieces.add(p); // nobody spoke: the server does not hear about it
    }
    /** The file is read to its end. */
    synchronized void end() { pcm.write(odd, 0, left); left = 0; if (pcm.size() > 0) close(heard); }

    /** The whole length in seconds. */
    synchronized double whole() { return heard / 2.0 / Wav.RATE; }
    /** How far the words go, in seconds: up to the first piece that is missing. */
    synchronized double seconds() { long end = 0; for (Piece p : pieces) { if (p.text == null) break; end = p.end; } return end / 2.0 / Wav.RATE; }
    synchronized String text() { StringBuilder b = new StringBuilder(); for (Piece p : pieces) { if (p.text == null) break; if (!p.text.isEmpty()) b.append(b.length() > 0 ? " " : "").append(p.text); } return b.toString(); }

    /** Sends what is missing and waits, off the main thread. Null: `text` is all of it. "cut": the month ran out, `text` is what there is. Otherwise what went wrong. */
    String answer() {
        synchronized (this) { broken = Integer.MAX_VALUE; why = null; for (Piece p : pieces) p.sent = false; }
        Thread other = new Thread(this::work, "zev-piece"); other.start(); work(); try { other.join(); } catch (InterruptedException e) { /* left */ }
        if (canceled) return "canceled"; boolean none = text().isEmpty();
        synchronized (this) { return why == null ? none ? "file_silent" : null : why.equals("quota_exceeded") && !none ? "cut" : why; }
    }
    private void work() {
        synchronized (this) { working.add(Thread.currentThread()); }
        for (int n; (n = next()) >= 0; ) send(n);
        synchronized (this) { working.remove(Thread.currentThread()); }
    }
    private synchronized int next() {
        if (!canceled && why == null) for (int n = 0; n < pieces.size(); n++) { Piece p = pieces.get(n); if (p.text == null && !p.sent) { p.sent = true; return n; } } return -1;
    }
    private void send(int n) {
        byte[] wav; synchronized (this) { wav = pieces.get(n).wav; }
        for (int again = 0; ; again++) {
            AsrClient.Result r; try { r = ask.ask(wav); } catch (RuntimeException e) { r = new AsrClient.Result(0, null, null, "engine_error"); }
            if (canceled) return;
            if (!Speech.failed(r)) { String t = Speech.blank(r.cleaned) || "unexpected_script".equals(r.code) && !Speech.blank(r.raw) ? r.raw : r.cleaned; synchronized (this) { Piece p = pieces.get(n); p.text = t == null ? "" : t.trim(); p.wav = null; } show.run(); return; }
            if ("rate_limited".equals(r.code) && again < 6 && needed(n)) try { wait.sleep(); if (needed(n)) continue; } catch (InterruptedException e) { return; }
            synchronized (this) { if (n < broken) { broken = n; why = r.code; } } return;
        }
    }
    /** Not when a piece before it is missing: the text ends there anyway. */
    private synchronized boolean needed(int n) { return !canceled && n < broken; }
    boolean canceled() { return canceled; }
    /** The page is left: nothing more is sent, nothing is waited for. */
    synchronized void cancel() { canceled = true; for (Thread t : working) t.interrupt(); }

    /**
     * What a decoder gives, at any rate and with any number of channels, becomes 16 kHz mono while the file is read. What 16 kHz
     * cannot hold is taken out first (80 dB): otherwise it would come back as a noise in the speech.
     */
    static final class Down {
        /** As in Android's AudioFormat. */
        static final int PCM16 = 2, PCM8 = 3, FLOAT = 4, PCM24 = 21, PCM32 = 22;
        final int rate, channels, encoding;
        private final int bytes, up, down, half; private final float[][] taps;
        /** The sound still needed; past[0] is sample number `first` of the file. */
        private float[] past; private int have, phase; private long first, at;

        Down(int rate, int channels, int encoding) {
            bytes = encoding == PCM16 ? 2 : encoding == PCM8 ? 1 : encoding == FLOAT || encoding == PCM32 ? 4 : encoding == PCM24 ? 3 : 0;
            if (rate < 4000 || rate > 192000 || channels < 1 || channels > 64 || bytes == 0) throw new IllegalArgumentException("sound");
            this.rate = rate; this.channels = channels; this.encoding = encoding; int a = rate, b = Wav.RATE; while (b != 0) { int t = a % b; a = b; b = t; }
            up = Wav.RATE / a; down = rate / a; half = rate == Wav.RATE ? 1 : (int) Math.ceil(24 * Math.max(1.0, rate / (double) Wav.RATE)); taps = new float[up][2 * half];
            if (rate == Wav.RATE) taps[0][0] = 1; else for (int p = 0; p < up; p++) {
                double[] t = new double[2 * half]; double sum = 0, cut = .9 * Math.min(1, Wav.RATE / (double) rate);
                for (int k = 0; k < t.length; k++) { double d = k - half + 1 - p / (double) up, x = Math.PI * cut * d, w = d / half; t[k] = (Math.abs(x) < 1e-9 ? 1 : Math.sin(x) / x) * bessel(7.86 * Math.sqrt(Math.max(0, 1 - w * w))); sum += t[k]; }
                for (int k = 0; k < t.length; k++) taps[p][k] = (float) (t[k] / sum);
            }
            have = half - 1; first = -have; past = new float[have + 4096];
        }
        private static double bessel(double x) { double sum = 1, term = 1; for (int k = 1; k < 40; k++) { term *= x / (2 * k) * (x / (2 * k)); sum += term; } return sum; }

        byte[] take(ByteBuffer b) {
            b.order(ByteOrder.LITTLE_ENDIAN); int n = b.remaining() / (bytes * channels), from = b.position(); room(n);
            for (int i = 0; i < n; i++) { float sum = 0; for (int c = 0; c < channels; c++, from += bytes) sum += one(b, from); past[have++] = sum / channels; }
            return out();
        }
        private float one(ByteBuffer b, int i) {
            switch (encoding) {
                case PCM16: return b.getShort(i) / 32768f; case PCM8: return ((b.get(i) & 255) - 128) / 128f; case PCM32: return b.getInt(i) / 2147483648f;
                case PCM24: return (b.get(i + 2) << 16 | (b.get(i + 1) & 255) << 8 | b.get(i) & 255) / 8388608f;
                default: float v = b.getFloat(i); return v != v ? 0 : Math.max(-1, Math.min(1, v));
            }
        }
        /** The file is over: what the filter still holds. */
        byte[] rest() { room(half); Arrays.fill(past, have, have + half, 0); have += half; return out(); }
        private void room(int n) { if (have + n > past.length) past = Arrays.copyOf(past, Math.max(have + n, past.length * 2)); }
        private byte[] out() {
            byte[] out = new byte[2 * (int) ((long) have * up / down + 2)]; int n = 0;
            for (long last = first + have - 1; at + half <= last; n += 2) {
                float[] t = taps[phase]; float sum = 0; int from = (int) (at - first) - half + 1; for (int k = 0; k < t.length; k++) sum += past[from + k] * t[k];
                int v = Math.max(-32768, Math.min(32767, Math.round(sum * 32768))); out[n] = (byte) v; out[n + 1] = (byte) (v >> 8);
                phase += down; at += phase / up; phase %= up;
            }
            int gone = (int) Math.min(have, at - half + 1 - first); if (gone > 0) { have -= gone; System.arraycopy(past, gone, past, 0, have); first += gone; }
            return Arrays.copyOf(out, n);
        }
    }
}
