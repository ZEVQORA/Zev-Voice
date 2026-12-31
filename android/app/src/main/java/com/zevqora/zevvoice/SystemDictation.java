package com.zevqora.zevvoice;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import java.util.ArrayList;

/** One manual utterance. Only the standalone beta may select this provider. */
final class SystemDictation implements RecognitionListener {
    interface Sink {
        void level(float amplitude, long ms);
        void waiting();
        void complete(String text, String error);
    }
    static boolean enabled(Context c) { return "com.zevqora.zevvoice.beta".equals(c.getPackageName()); }
    private final Handler main;
    private final Sink sink;
    private SpeechRecognizer speech;
    private boolean closed, waiting;
    private long started;
    private final Runnable limit = this::finish;
    private final Runnable timeout = () -> end(null, "timeout");
    SystemDictation(Handler main, Sink sink) { this.main = main; this.sink = sink; }

    void start(Context context, String language) {
        started = SystemClock.elapsedRealtime();
        try {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) { end(null, "no_recognizer"); return; }
            speech = SpeechRecognizer.createSpeechRecognizer(context);
            speech.setRecognitionListener(this);
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            main.postDelayed(limit, 30000);
            speech.startListening(intent);
        } catch (SecurityException e) { end(null, "permission_denied"); }
          catch (RuntimeException e) { end(null, "no_recognizer"); }
    }
    void finish() {
        if (closed || waiting) return;
        onEndOfSpeech();
        try { if (!closed) speech.stopListening(); }
        catch (RuntimeException e) { end(null, "microphone_unavailable"); }
    }
    public void onEndOfSpeech() {
        if (closed || waiting) return;
        waiting = true;
        main.removeCallbacks(limit);
        main.postDelayed(timeout, 10000);
        sink.waiting();
    }
    void cancel() {
        if (closed) return;
        closed = true;
        main.removeCallbacks(limit);
        main.removeCallbacks(timeout);
        if (speech != null) {
            try { speech.cancel(); } catch (RuntimeException ignored) { }
            try { speech.destroy(); } catch (RuntimeException ignored) { }
            speech = null;
        }
    }
    private void end(String text, String error) {
        if (closed) return;
        cancel();
        sink.complete(text, error);
    }
    public void onResults(Bundle results) {
        ArrayList<String> strings = results == null ? null : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        end(strings == null || strings.isEmpty() ? null : strings.get(0), null);
    }
    public void onError(int e) {
        switch (e) {
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: end(null, "permission_denied"); break;
            case SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE:
            case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED: end(null, "no_language"); break;
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
            case SpeechRecognizer.ERROR_NETWORK: end(null, "no_network"); break;
            case SpeechRecognizer.ERROR_NO_MATCH:
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: end(null, "empty_result"); break;
            default: end(null, "microphone_unavailable");
        }
    }
    public void onRmsChanged(float rms) {
        if (!closed && !waiting) sink.level(Math.min(1f, Math.max(0f, rms/10f)), SystemClock.elapsedRealtime()-started);
    }
    public void onReadyForSpeech(Bundle params) {}
    public void onPartialResults(Bundle results) {}
    public void onEvent(int type, Bundle params) {}
    public void onBeginningOfSpeech() {}
    public void onBufferReceived(byte[] buffer) {}
}
