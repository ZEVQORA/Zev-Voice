package com.zevqora.zevvoice;

/** Main-thread state. A new binding invalidates even a reused connection. */
final class DraftFlow {
    enum State { IDLE, RECORDING_DEMO, PROCESSING_DEMO, READY, ERROR }
    State state = State.IDLE;
    String draft = "", original = "", error = "", warning = "";
    private long active;
    private Object connection;
    private boolean inserting;

    void bind(Object target) { cancel(); connection = target; }
    boolean matches(Object target) { return target != null && connection == target; }
    void cancel() {
        active++;
        state = State.IDLE;
        draft = original = error = warning = "";
    }
    boolean start(Object target) {
        if (!matches(target) || state != State.IDLE || inserting) return false;
        active++;
        state = State.RECORDING_DEMO;
        return true;
    }
    long process() {
        if (state != State.RECORDING_DEMO) return -1;
        state = State.PROCESSING_DEMO;
        return active;
    }
    boolean current(long id) { return connection != null && id == active && state == State.PROCESSING_DEMO; }
    private static boolean blank(String text) {
        return text == null || text.codePoints().allMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c));
    }
    boolean receive(long id, Object target, String raw, String cleaned, String code) {
        if (!current(id)) return false;
        if (!matches(target)) { bind(null); return false; }
        if ("permission_denied".equals(code) || "no_network".equals(code) ||
                "timeout".equals(code) || "busy".equals(code) || "engine_not_ready".equals(code))
            return fail(id, code);
        if (blank(raw) && blank(cleaned)) return fail(id, code == null || "mock_output".equals(code) ? "empty_result" : code);
        original = blank(raw) ? cleaned : raw;
        draft = blank(cleaned) ? original : cleaned;
        if (blank(cleaned)) warning = code != null && code.startsWith("translation_")
                ? "Орчуулга боломжгүй. Эх бичвэр" : "Найруулга боломжгүй. Эх бичвэр";
        state = State.READY;
        return true;
    }
    boolean fail(long id, String code) {
        if (!current(id)) return false;
        switch (code == null ? "" : code) {
            case "permission_denied": error = "Микрофоны зөвшөөрөл алга"; break;
            case "no_network": error = "Сүлжээний холболт алга"; break;
            case "no_speech_recognized": case "audio_empty": case "empty_result": error = "Бичвэр олдсонгүй"; break;
            case "timeout": error = "Хүлээх хугацаа дууслаа"; break;
            case "busy": error = "Сервер завгүй. Түр хүлээнэ үү"; break;
            case "not_ready": case "engine_not_ready": error = "Таних систем бэлэн биш"; break;
            case "audio_too_long": error = "Бичлэг 30 секундээс урт байна"; break;
            case "audio_too_large": error = "Бичлэг хэт том байна"; break;
            case "unsupported_audio_format": error = "Аудионы формат тохирохгүй байна"; break;
            default: error = "Бичвэр бэлтгэж чадсангүй";
        }
        state = State.ERROR;
        return true;
    }
    void append(String text) { if (state == State.READY) draft += text; }
    void restore() { if (state == State.READY) draft = original; }
    void erase() {
        if (state == State.READY && !draft.isEmpty())
            draft = draft.substring(0, draft.offsetByCodePoints(draft.length(), -1));
    }
    interface Insert { boolean commit(String text); }
    boolean insert(Object target, Insert destination) {
        if (inserting || state != State.READY || blank(draft)) return false;
        if (!matches(target)) { bind(null); return false; }
        long session = active;
        inserting = true;
        try {
            if (!destination.commit(draft)) return false;
            if (active == session) cancel();
            return true;
        } finally { inserting = false; }
    }
}
