package com.zevqora.zevvoice;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

/** One foreground recording. All UI callbacks and state changes run on the main thread.
 * The keyboard owns a different recording, lifecycle and insertion target. */
final class AppDictation {
    interface Screen {
        void meter(float level, long milliseconds);
        void processing();
        void result(String value, String warning);
        void failed(String message);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Recorder recorder = new Recorder(main);
    private final DraftFlow flow = new DraftFlow();
    private final Store store;
    private final Screen screen;
    private Speech speech;
    private SystemDictation system;
    private boolean stopping;
    private long generation;

    AppDictation(Store store, Screen screen) {
        this.store = store;
        this.screen = screen;
    }

    void start(Context context, String base, Account account, boolean debug, boolean english) {
        cancel();
        long ticket = generation;
        flow.bind(screen);
        if (!flow.start(screen)) return;
        if (SystemDictation.enabled(context)) {
            system = new SystemDictation(main, new SystemDictation.Sink() {
                public void level(float amplitude, long ms) {
                    if (ticket == generation) screen.meter(amplitude, ms);
                }
                public void waiting() { if (ticket == generation) screen.processing(); }
                public void complete(String text, String code) {
                    if (ticket == generation) deliver(flow.process(), text, text, code);
                }
            });
            system.start(context, english ? "en-US" : "mn-MN");
            return;
        }
        String names = Words.decode(store.secret("words")).names();
        boolean tidy = store.number("appTone", 0) == 1;
        Speech current = new Speech(() -> {
            AsrClient c = new AsrClient(base, 10_000, 30_000, debug, account);
            c.words = names;
            c.english = english;
            c.tidy = tidy;
            return c;
        });
        speech = current;
        recorder.start(new Recorder.Listener() {
            public void sound(byte[] pcm, int length) { current.hear(pcm, length); }
            public void level(float value, long ms) {
                if (ticket == generation) screen.meter(value, ms);
            }
            public void failed(String code) {
                if (ticket == generation) deliver(flow.process(), null, null, code);
            }
            public void finished() {
                if (ticket != generation) return;
                long id = flow.process();
                screen.processing();
                new Thread(() -> {
                    AsrClient.Result answer = current.end() ? current.answer() : new AsrClient.Result(0, null, null, "empty_result");
                    main.post(() -> {
                        if (ticket != generation || !flow.current(id)) return;
                        store.usage(current.usage());
                        deliver(id, answer.raw, answer.cleaned, answer.code);
                    });
                }, "zev-app-speech").start();
            }
        });
    }

    private void deliver(long id, String raw, String clean, String code) {
        if (!flow.receive(id, screen, raw, clean, code)) return;
        if (flow.state == DraftFlow.State.READY) {
            Snippets snippets = Snippets.decode(store.secret("snippets"));
            String text = Words.decode(store.secret("words")).apply(snippets.mark(flow.draft));
            String warning = code != null && code.startsWith("translation_") ? "Орчуулга боломжгүй. Эх бичвэрийг харууллаа." : flow.warning;
            boolean english = store.flag(system == null ? "appEnglish" : "speechEnglish", false);
            screen.result(AppWriting.format(snippets.fill(text), store.number("appTone", 0),
                    !english && store.flag("appLatin", false)), warning);
        } else screen.failed(flow.error);
        cancel();
    }

    void finish() {
        if (stopping) return;
        stopping = true;
        if (system != null) system.finish(); else recorder.finish();
    }

    void cancel() {
        generation++;
        stopping = false;
        recorder.stopAndDiscard();
        if (speech != null) speech.cancel();
        if (system != null) system.cancel();
        system = null; speech = null;
        flow.bind(null);
    }
}
