package com.zevqora.zevvoice;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.FutureTask;
import java.util.function.Supplier;

/**
 * One dictation of up to five minutes. The server takes 30 seconds at a time, so the sound is cut at the pauses and every
 * piece is recognized while the user goes on speaking. A piece that did not get through stays in memory until it does,
 * or until the user goes on: nobody has to say it again. Same as speech.rs and Speech.swift.
 */
final class Speech {
    static final int SECOND = Wav.RATE * 2, FRAME = SECOND / 20, SOFT = 20 * SECOND, HARD = 28 * SECOND;

    private static final class Piece { byte[] wav; FutureTask<AsrClient.Result> work; AsrClient.Result answer; }
    private final Supplier<AsrClient> clients;
    private final List<Piece> pieces = new ArrayList<>(); private final List<AsrClient> open = new ArrayList<>();
    private ByteArrayOutputStream pcm = new ByteArrayOutputStream(SECOND * 10);
    private double[] loud = new double[600]; private int frames;
    private AsrClient client; private AsrClient.Live live;
    private boolean canceled, ended; private volatile Usage usage;

    /** The recogniser on this phone. */
    interface Near { void hear(byte[] pcm, int length); AsrClient.Result answer(); void cancel(); }
    /** How long the server has for the rest once the user has stopped, when the phone could do it too. */
    static final long PATIENCE = 8_000;
    private final Supplier<Near> phone; private final boolean only, rescue; private Near near, ear; private ByteArrayOutputStream whole = new ByteArrayOutputStream(); private boolean loudEnough, asked; private long stopped;
    /** The phone hears it, not the server. */
    volatile boolean here;
    /** Seconds the phone heard that nobody has counted yet. When the server may have counted them, it is not said twice. */
    volatile int cost;
    private String wrong = "";

    /** The words so far, all pieces together. For the screen only; called on any thread. */
    private final java.util.function.Consumer<String> show; private final List<String> said = new ArrayList<>();

    Speech(Supplier<AsrClient> clients) { this(clients, t -> {}); }
    Speech(Supplier<AsrClient> clients, java.util.function.Consumer<String> show) { this(clients, show, null, Voices.CLOUD); }
    /** `phone`: null when it cannot. PHONE: the server is not asked at all, not even to get ready. AUTO: both hear it and the server joins the two; the phone does it alone when the server did not. CLOUD: only after a tap (`near`). */
    Speech(Supplier<AsrClient> clients, java.util.function.Consumer<String> show, Supplier<Near> phone, int mode) {
        this.clients = clients; this.show = show; this.phone = phone; only = here = mode == Voices.PHONE; rescue = phone != null && mode == Voices.AUTO; if (only) near = phone.get(); else next();
    }
    private void said(int n, String text) { String all; synchronized (said) { said.set(n, text); all = String.join(" ", said).trim().replaceAll(" +", " "); } show.accept(all); }
    private void next() { pcm = new ByteArrayOutputStream(SECOND * 10); frames = 0; client = clients.get(); open.add(client); int n; synchronized (said) { n = said.size(); said.add(""); } client.show = t -> said(n, t); live = client.new Live(); ear = rescue ? phone.get() : null; }

    /** The next sound from the microphone. */
    synchronized void hear(byte[] sound, int length) {
        if (canceled || ended || length <= 0) return;
        if (phone != null) { whole.write(sound, 0, length); loudEnough |= rms(sound, length) >= .002; }
        if (only) { near.hear(sound, length); return; }
        pcm.write(sound, 0, length); live.add(sound, length); if (ear != null) ear.hear(sound, length);
        if (frames < loud.length) loud[frames++] = rms(sound, length);
        if (pause(loud, frames, pcm.size())) { close(); next(); }
    }
    static double rms(byte[] b, int n) { double sum = 0; for (int k = 0; k + 1 < n; k += 2) { double v = (short) ((b[k + 1] << 8) | (b[k] & 0xff)) / 32768.0; sum += v * v; } return Math.sqrt(sum / Math.max(1, n / 2)); }
    /** A good place to cut: quiet for a moment compared with the speech before. The longer it lasts, the shorter a pause will do. */
    static boolean pause(double[] loud, int n, int bytes) {
        if (bytes < SOFT || n == 0) return false;
        if (bytes >= HARD) return true;
        int quiet = bytes < SOFT + 4 * SECOND ? 7 : 3; double last = 0;
        for (int i = Math.max(0, n - quiet); i < n; i++) last = Math.max(last, loud[i]);
        double[] sorted = Arrays.copyOf(loud, n); Arrays.sort(sorted);
        return last < sorted[n * 9 / 10] * .15;
    }
    private void close() {
        byte[] all = pcm.toByteArray(), wav = Wav.trim(Wav.pcm16Mono(all, all.length - all.length % 2)); AsrClient c = client; AsrClient.Live l = live; Near e = ear; client = null; live = null; ear = null;
        if (wav == null) { l.cancel(); if (e != null) e.cancel(); return; } // nobody spoke: the server does not hear about it
        Piece p = new Piece(); p.wav = wav; p.work = new FutureTask<>(() -> { AsrClient.Result early = l.finish(e == null ? null : () -> e.answer().raw); if (e != null) e.cancel(); AsrClient.Result r = early != null ? early : c.transcribe(wav, null); usage(c); return r; });
        pieces.add(p); new Thread(p.work, "zev-piece").start();
    }
    private void usage(AsrClient c) { if (c.usage != null) usage = c.usage; }
    Usage usage() { return usage; }

    /** The microphone is closed. False when nobody spoke. */
    synchronized boolean end() { if (!ended && !canceled) { ended = true; stopped = System.nanoTime(); if (only) { if (!loudEnough) near.cancel(); } else close(); } return only ? loudEnough : !pieces.isEmpty(); }

    /** Waits for the text. Pieces that failed before are sent again. Off the main thread. */
    AsrClient.Result answer() {
        if (only || here) return paid(local());
        AsrClient.Result r = server(); wrong = failed(r) ? r.code : ""; if (!rescue || !failed(r) || "quota_exceeded".equals(r.code)) return r; // the month is gone here as well
        List<AsrClient> late; synchronized (this) { if (canceled) return r; late = new ArrayList<>(open); here = true; } for (AsrClient c : late) c.markCanceled(); new Thread(() -> { for (AsrClient c : late) c.disconnectActive(); }, "zev-cancel").start(); // its answer is not wanted any more
        AsrClient.Result mine = local(); return failed(mine) && !"canceled".equals(mine.code) ? r : paid(mine);
    }
    private synchronized AsrClient.Result paid(AsrClient.Result r) {
        if (blank(r.raw)) return r;
        if (only) { byte[] all = whole.toByteArray(); cost = Minutes.in(Wav.trim(Wav.pcm16Mono(all, all.length - all.length % 2))); }
        else if ("no_network".equals(wrong)) for (Piece p : pieces) if (p.answer == null || failed(p.answer)) cost += Minutes.in(p.wav);
        wrong = ""; return r;
    }
    /** The same sound again, on this phone: the user asked for it after the server did not answer. */
    synchronized boolean near() { if (phone == null) return false; here = true; return true; }
    /** The server was asked and did not answer. */
    boolean fell() { return here && !only; }
    boolean canNear() { return phone != null && !here; }
    private AsrClient.Result local() {
        Near n; synchronized (this) {
            if (canceled) return new AsrClient.Result(0, null, null, "canceled");
            if (near == null || asked) { near = phone.get(); byte[] all = whole.toByteArray(); for (int at = 0; at < all.length; at += 32_000) { byte[] b = Arrays.copyOfRange(all, at, Math.min(all.length, at + 32_000)); near.hear(b, b.length); } }
            asked = true; n = near;
        }
        return n.answer();
    }
    private AsrClient.Result of(Piece p) throws Exception {
        if (!rescue) return p.work.get();
        try { return p.work.get(Math.max(1, PATIENCE - (System.nanoTime() - stopped) / 1_000_000), java.util.concurrent.TimeUnit.MILLISECONDS); } catch (java.util.concurrent.TimeoutException e) { return new AsrClient.Result(0, null, null, "timeout"); }
    }
    private AsrClient.Result server() {
        List<Piece> all; synchronized (this) { all = new ArrayList<>(pieces); }
        for (Piece p : all) {
            if (p.answer == null) try { p.answer = of(p); if (rescue && failed(p.answer)) break; } catch (Exception e) { p.answer = new AsrClient.Result(0, null, null, "engine_error"); }
            else if (failed(p.answer)) { AsrClient c; synchronized (this) { if (canceled) break; c = clients.get(); open.add(c); } p.answer = c.transcribe(p.wav, null); usage(c); if (failed(p.answer)) break; }
        }
        List<AsrClient.Result> answers = new ArrayList<>(); for (Piece p : all) if (p.answer != null) answers.add(p.answer);
        return whole(answers);
    }
    static boolean blank(String s) { return s == null || s.trim().isEmpty(); }
    /** A piece in which nobody spoke is not a failure. */
    static boolean failed(AsrClient.Result r) { return blank(r.raw) && blank(r.cleaned) && r.code != null && !Arrays.asList("no_speech_recognized", "audio_empty", "empty_result", "mock_output").contains(r.code); }
    /** Never a text with a hole in it: the first piece that failed is the answer. Only when the month ran out does what came before it count. */
    static AsrClient.Result whole(List<AsrClient.Result> answers) {
        StringBuilder raw = new StringBuilder(), clean = new StringBuilder(); String code = null;
        for (AsrClient.Result r : answers) {
            if (failed(r)) { if (!"quota_exceeded".equals(r.code) || raw.length() == 0) return new AsrClient.Result(r.status, null, null, r.code); code = "cut"; break; }
            String a = blank(r.raw) ? r.cleaned : r.raw, b = blank(r.cleaned) ? r.raw : r.cleaned; if (blank(a)) continue;
            if (raw.length() > 0) { raw.append(' '); clean.append(' '); }
            raw.append(a.trim()); clean.append(b.trim()); if (r.code != null && code == null) code = r.code;
        }
        return raw.length() == 0 ? new AsrClient.Result(200, null, null, "no_speech_recognized") : new AsrClient.Result(200, raw.toString(), clean.toString(), code);
    }
    void cancel() {
        List<AsrClient> all; AsrClient.Live l; synchronized (this) { canceled = true; all = new ArrayList<>(open); l = live; live = null; if (near != null) near.cancel(); if (ear != null) ear.cancel(); ear = null; whole = new ByteArrayOutputStream(); }
        if (l != null) l.cancel();
        for (AsrClient c : all) c.markCanceled();
        new Thread(() -> { for (AsrClient c : all) c.disconnectActive(); }, "zev-cancel").start();
    }

    /** What the user asks of Zev: "Зэв ээ, үүнийг англиар болго" is "үүнийг англиар болго". Only when called by name with "ээ". */
    static String told(String text) {
        if (text == null) return null;
        java.util.regex.Matcher m = CALLED.matcher(text.trim()); return m.matches() && !m.group(1).isEmpty() ? m.group(1) : null;
    }
    private static final java.util.regex.Pattern CALLED = java.util.regex.Pattern.compile("(?:(?:зэв|зев|zev)[ -](?:э{1,3}|ee)|зэвээ|зевээ|зэвэ|zevээ|zevee)(?![\\p{L}])[^\\p{L}\\p{N}]*(.*)", java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE | java.util.regex.Pattern.DOTALL);
}
