package com.zevqora.zevvoice;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;

import java.io.ByteArrayOutputStream;

/**
 * Microphone to RAM only (16 kHz mono PCM16). Starts only from a user tap; nothing is written to disk.
 * Each recording is its own session, so a stopped one can never deliver into a newer one.
 * Callbacks run on the given main-thread handler.
 */
final class Recorder {
    interface Listener {
        /** The next piece, on the recording thread. */
        void sound(byte[] pcm, int length);
        void level(float value, long elapsedMs);
        void finished(byte[] wav);
        void failed(String code);
    }
    static final long MAX_MS = 29_800; // backend limit is 30 s

    private static final class Session {
        volatile boolean running = true, keep;
    }
    private final Handler main;
    private volatile Session session;

    Recorder(Handler main) { this.main = main; }

    boolean active() { Session s = session; return s != null && s.running; }

    void start(Listener listener) {
        stopAndDiscard();
        int min = AudioRecord.getMinBufferSize(Wav.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) { main.post(() -> listener.failed("microphone_unavailable")); return; }
        final AudioRecord record;
        try {
            record = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, Wav.RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 3200) * 2);
        } catch (SecurityException e) {
            main.post(() -> listener.failed("permission_denied")); return;
        } catch (RuntimeException e) {
            main.post(() -> listener.failed("microphone_unavailable")); return;
        }
        if (record.getState() != AudioRecord.STATE_INITIALIZED) {
            record.release();
            main.post(() -> listener.failed("microphone_unavailable")); return;
        }
        Session s = new Session();
        session = s;
        new Thread(() -> loop(s, record, listener), "zev-recorder").start();
    }

    /** Stop and hand the audio to the listener. */
    void finish() { Session s = session; if (s != null) { s.keep = true; s.running = false; } }

    /** Stop and drop the audio (cancel, field change, screen off). */
    void stopAndDiscard() {
        Session s = session; session = null;
        if (s != null) { s.keep = false; s.running = false; }
    }

    private void loop(Session s, AudioRecord record, Listener listener) {
        ByteArrayOutputStream pcm = new ByteArrayOutputStream(Wav.RATE * 2 * 10);
        byte[] chunk = new byte[1600]; // 50 ms
        long started = System.nanoTime();
        String failure = null;
        try {
            record.startRecording();
            if (record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) failure = "microphone_unavailable";
            while (failure == null && s.running) {
                int n = record.read(chunk, 0, chunk.length);
                if (n < 0) { failure = "microphone_unavailable"; break; }
                pcm.write(chunk, 0, n);
                if (s == session) listener.sound(chunk, n);
                float level = Wav.level(chunk, 0, n);
                long elapsed = (System.nanoTime() - started) / 1_000_000;
                main.post(() -> { if (s == session && s.running) listener.level(level, elapsed); });
                if (elapsed >= MAX_MS) { s.keep = true; s.running = false; }
            }
        } catch (SecurityException e) {
            failure = "permission_denied";
        } catch (RuntimeException e) {
            failure = "microphone_unavailable";
        } finally {
            try { record.stop(); } catch (RuntimeException ignored) { }
            record.release();
        }
        final String code = failure;
        if (code != null) {
            s.running = false; s.keep = false;
            main.post(() -> { if (s == session) { session = null; listener.failed(code); } });
        } else if (s.keep) {
            byte[] bytes = pcm.toByteArray();
            byte[] wav = Wav.pcm16Mono(bytes, bytes.length - (bytes.length % 2));
            main.post(() -> { if (s == session) { session = null; listener.finished(wav); } });
        }
    }
}
