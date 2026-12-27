package com.zevqora.zevvoice;

/** Main-thread state. A new binding invalidates even a reused connection. */
final class DraftFlow {
    enum State { IDLE, RECORDING, PROCESSING, READY, ERROR }
    State state = State.IDLE;
    String draft = "", original = "", styled = "", error = "", warning = "", errorCode = "";
    private long active;
    private Object connection;
    private boolean inserting;
    /** Letters of another script came back: the user should look before it goes in. */
    boolean doubtful;

    /** What was dictated and put into the field last. The keyboard can take exactly this back, and nothing else. */
    static final class Said {
        final String text, gap, original, styled;
        /** What stood here before Zev changed it. It comes back when the user takes the change back. */
        final String instead;
        Said(String gap, String text, String original, String styled) { this(gap, text, original, styled, ""); }
        Said(String gap, String text, String original, String styled, String instead) { this.gap = gap; this.text = text; this.original = original; this.styled = styled; this.instead = instead; }
        String whole() { return gap + text; }
        /** Only while it still stands right before the cursor. */
        boolean stands(CharSequence before) { return before != null && before.toString().endsWith(whole()); }
        Said with(String other) { return new Said(gap, other, original, "", instead); }
        Said swapped() { return new Said(gap, styled, original, text, instead); }
    }
    void bind(Object target) { cancel(); connection = target; }
    /** The same field under a new connection: what is under way goes on. */
    void carry(Object target) { if (connection != null) connection = target; }
    boolean matches(Object target) { return target != null && connection == target; }
    void cancel() {
        active++;
        state = State.IDLE;
        draft = original = styled = error = warning = errorCode = ""; doubtful = false;
    }
    boolean start(Object target) {
        if (!matches(target) || state != State.IDLE || inserting) return false;
        active++;
        state = State.RECORDING;
        return true;
    }
    long process() {
        if (state != State.RECORDING) return -1;
        state = State.PROCESSING;
        return active;
    }
    /** Resend the same audio after a transient error; a new id makes any late answer stale. */
    long retry(Object target) {
        if (state != State.ERROR || !matches(target) || !retryable(errorCode)) return -1;
        active++;
        error = warning = errorCode = "";
        state = State.PROCESSING;
        return active;
    }
    static boolean retryable(String code) {
        switch (code == null ? "" : code) {
            case "no_network": case "timeout": case "busy": case "engine_not_ready": case "not_ready":
            case "engine_error": case "rate_limited": return true;
            default: return false;
        }
    }
    /** Local failure before any request (no permission, microphone busy, server not configured). */
    boolean refuse(Object target, String code) {
        if (!matches(target) || inserting || (state != State.IDLE && state != State.RECORDING)) return false;
        active++;
        state = State.PROCESSING;
        return fail(active, code);
    }
    boolean current(long id) { return connection != null && id == active && state == State.PROCESSING; }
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
        if ("unexpected_script".equals(code)) { warning = "Танигдаагүй үсэг байна. Шалгана уу"; draft = original; doubtful = true; }
        else if ("cut".equals(code)) { warning = "Хязгаар дууслаа. Энд хүртэл бичлээ"; doubtful = true; }
        else if (blank(cleaned)) warning = code != null && code.startsWith("translation_")
                ? "Орчуулга боломжгүй. Эх бичвэр" : "Найруулга боломжгүй. Эх бичвэр";
        state = State.READY;
        return true;
    }
    /** The user spoke to Zev: what it wrote takes the place of what was heard. */
    boolean told(long id, Object target, String text) {
        if (!current(id)) return false;
        if (!matches(target)) { bind(null); return false; }
        original = draft = text; state = State.READY; return true;
    }
    boolean fail(long id, String code) {
        if (!current(id)) return false;
        errorCode = code == null ? "" : code;
        switch (errorCode) {
            case "permission_denied": error = "Микрофоны зөвшөөрөл алга"; break;
            case "no_network": error = "Сүлжээний холболт алга"; break;
            case "no_speech_recognized": case "audio_empty": case "empty_result": error = "Бичвэр олдсонгүй"; break;
            case "timeout": error = "Хүлээх хугацаа дууслаа"; break;
            case "busy": error = "Сервер завгүй. Түр хүлээнэ үү"; break;
            case "not_ready": case "engine_not_ready": error = "Таних систем бэлэн биш"; break;
            case "audio_too_long": error = "Бичлэг хэт урт байна"; break;
            case "audio_too_large": error = "Бичлэг хэт том байна"; break;
            case "unsupported_audio_format": error = "Аудионы формат тохирохгүй байна"; break;
            case "no_recognizer": error = "Утасны яриа таних үйлчилгээг идэвхжүүлнэ үү"; break;
            case "no_language": error = "Утас энэ хэлийг дэмжихгүй байна. Zev Voice тохиргооноос хэлийг солино уу"; break;
            case "microphone_unavailable": error = "Микрофон ашиглах боломжгүй байна"; break;
            case "not_configured": error = "Серверийн хаяг тохируулаагүй"; break;
            case "insecure_url": error = "Зөвхөн HTTPS сервер зөвшөөрнө"; break;
            case "unauthorized": error = "Нэвтрэх шаардлагатай"; break;
            case "rate_limited": error = "Хэт олон хүсэлт. Түр хүлээнэ үү"; break;
            case "quota_exceeded": error = "Өнөөдрийнх дууслаа. Маргааш 1 минут нэмэгдэнэ"; break;
            case "plan_required": error = "Энэ сарын үнэгүй «Зэв ээ» дууслаа"; break;
            case "nothing_copied": error = "Хуулсан зүйл алга. Бичвэр эсвэл зураг хуулаад дахин оролдоно уу"; break;
            case "copied_long": error = "Хуулсан бичвэр хэт урт байна. 2000 тэмдэгт хүртэл байх ёстой"; break;
            case "reply_failed": error = "Хариулж чадсангүй. Дахин оролдоно уу"; break;
            case "no_selection": error = "Эхлээд бичвэрээ сонгоорой"; break;
            case "selection_long": error = "Хэт урт байна. 2000 тэмдэгт хүртэл сонгоорой"; break;
            case "edit_failed": error = "Болсонгүй. Өөрөөр хэлээд үзээрэй"; break;
            default: error = "Бичвэр бэлтгэж чадсангүй";
        }
        state = State.ERROR;
        return true;
    }
    /** The user's snippets take the place of their marks, after everything else is done to the text. */
    void fill(Snippets s) { if (state == State.READY) { draft = s.fill(draft); original = s.fill(original); styled = s.fill(styled); } }
    void append(String text) { if (state == State.READY) draft += text; }
    void restore() { if (state == State.READY) draft = original; }
    /** Show the recognized text in the user's Latin spelling; the Cyrillic stays one tap away. */
    void style(String latin) { if (state == State.READY && !blank(latin) && !latin.equals(draft)) { styled = draft; draft = latin; } }
    void swap() { if (state == State.READY && !styled.isEmpty()) { String t = draft; draft = styled; styled = t; } }
    /** A tidied or translated version the user asked for; original keeps what was recognized. */
    void replace(String text) { if (state == State.READY && !blank(text)) { draft = text; styled = ""; warning = ""; } }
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
