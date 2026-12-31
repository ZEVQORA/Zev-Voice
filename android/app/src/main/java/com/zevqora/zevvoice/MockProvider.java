package com.zevqora.zevvoice;

/** Offline fixtures only. Never accesses a microphone, network, or editor. */
final class MockProvider {
    enum Case {
        OK("Хэвийн"), EMPTY("Хоосон"), STAGE("Эхээр"), TIMEOUT("Хугацаа"),
        BUSY("Завгүй"), NOT_READY("Бэлэн бус"), DENIED("Зөвшөөрөл"), OFFLINE("Сүлжээ");
        final String title;
        Case(String title) { this.title = title; }
        Case next() { Case[] list = values(); return list[(ordinal()+1) % list.length]; }
    }
    interface Scheduler {
        void after(long ms, Runnable task);
        void clear();
    }
    interface Callback { void receive(long id, String raw, String cleaned, String code); }
    private final Scheduler scheduler;
    MockProvider(Scheduler scheduler) { this.scheduler = scheduler; }
    private static final String RAW = "Сайн уу 15:30-д уулзъя";
    private static final String CLEAN = "Сайн уу, 15:30-д уулзъя!";
    void cancel() { scheduler.clear(); }
    void process(long id, Case scenario, Callback callback) {
        scheduler.after(2000, () -> {
            switch (scenario) {
                case OK: callback.receive(id, RAW, CLEAN, "mock_output"); break;
                case STAGE: callback.receive(id, RAW, null, "polish_unavailable"); break;
                case EMPTY: callback.receive(id, "", null, "no_speech_recognized"); break;
                case TIMEOUT: callback.receive(id, null, null, "timeout"); break;
                case BUSY: callback.receive(id, null, null, "busy"); break;
                case NOT_READY: callback.receive(id, null, null, "engine_not_ready"); break;
                case DENIED: callback.receive(id, null, null, "permission_denied"); break;
                case OFFLINE: callback.receive(id, null, null, "no_network"); break;
            }
        });
    }
}
