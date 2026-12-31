package com.zevqora.zevvoice;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The user's own words and short phrases on all of their devices, if they turned that on. The server merges what every
 *  device changed; `common` is its last answer, so that what was removed here is removed everywhere. */
final class Lists {
    private Lists() {}
    static String body(Words w, Snippets s, String common) {
        return "{\"words\":" + pairs(w.pairs) + ",\"snippets\":" + pairs(s.all) + (common == null || common.isEmpty() ? "" : ",\"before\":" + common) + "}";
    }
    private static String pairs(List<String[]> all) {
        StringBuilder b = new StringBuilder("["); for (String[] p : all) b.append(b.length() > 1 ? "," : "").append('[').append(Account.quote(p[0])).append(',').append(Account.quote(p[1])).append(']'); return b.append(']').toString();
    }
    private static List<String[]> read(Object v) {
        List<String[]> out = new ArrayList<>(); if (v instanceof List) for (Object one : (List<?>) v) if (one instanceof List && ((List<?>) one).size() == 2) out.add(new String[]{String.valueOf(((List<?>) one).get(0)), String.valueOf(((List<?>) one).get(1))}); return out;
    }
    static Words words(Map<String, Object> answer) { Words w = new Words(); for (String[] p : read(answer.get("words"))) w.add(p[0], p[1]); return w; }
    static Snippets snippets(Map<String, Object> answer) { Snippets s = new Snippets(); for (String[] p : read(answer.get("snippets"))) s.add(p[0], p[1]); return s; }

    /** Off the main thread. False when it did not work; everything here is as it was. */
    static synchronized boolean sync(Store store, java.util.function.Function<String, Map<String, Object>> server) {
        String words = store.secret("words"), short_ = store.secret("snippets");
        Map<String, Object> answer = server.apply(body(Words.decode(words), Snippets.decode(short_), store.secret("common"))); if (answer == null) return false;
        // Changed here in the meantime: the next time takes that along.
        if (!java.util.Objects.equals(words, store.secret("words")) || !java.util.Objects.equals(short_, store.secret("snippets"))) return true;
        Words w = words(answer); Snippets s = snippets(answer);
        if (!store.secret("words", w.encode()) || !store.secret("snippets", s.encode())) return false;
        store.secret("common", body(w, s, null)); store.number("synced", hour(), false); return true;
    }
    static int hour() { return (int) (System.currentTimeMillis() / 3_600_000); }
    static boolean due(Store store) { return store.flag("sync", false) && store.number("synced", 0) != hour(); }
}
