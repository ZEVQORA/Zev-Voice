package com.zevqora.zevvoice;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** What the user asks of Zev that needs no server: "Зэв ээ, буцаа". Same as orders.rs and Orders.swift: all three run
 *  shared/orders.tsv. Only a whole instruction counts; anything more goes to the server. */
final class Orders {
    enum Kind { UNDO, CLEAR, LATIN, CYRILLIC, REMEMBER }
    final Kind kind; final String say, write;
    private Orders(Kind kind, String say, String write) { this.kind = kind; this.say = say; this.write = write; }
    private static final Set<String> IT = set("үүнийг энийг одоо нь please this it");
    private static final Set<String> POLITE = set("өгөөч өгөөрэй аа уу please");
    private static final Set<String> UNDO = set("буцаа буцаагаач буцаагаарай буцааж буцаачих буцаагаад болиулаач undo");
    private static final Set<String> DELETE = set("устга устгаач устгаарай устгаж устгачих устгаад арилга арилгаач арилгаарай арилгаж арилгачих арилгаад delete clear");
    private static final Set<String> ALL = set("бүгдийг бүх бичвэрийг юмыг everything all");
    private static final Set<String> MAKE = set("болго болгооч болгоорой болгож болгочих болгоод бич бичээч бичээрэй бичиж бичээд хөрвүүл хөрвүүлээч хөрвүүлээрэй хөрвүүлж хөрвүүлээд");
    private static final Set<String> LATIN = set("латин латинаар латиноор latin");
    private static final Set<String> CYRILLIC = set("кирилл кирил кириллээр кирилээр крилл криллээр cyrillic");
    private static final Set<String> KEEP = set("сана санаарай санаач тогтоо тогтоогоорой тогтоогооч хадгал хадгалаарай хадгалаач");
    private static Set<String> set(String s) { return new HashSet<>(Arrays.asList(s.split(" "))); }

    /** Is it about what the user copied? Only then is the clipboard read. Same as orders.rs and Orders.swift: shared/copied.tsv. */
    static boolean copied(String told) {
        List<String> w = new ArrayList<>(); for (String x : told.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) if (!x.isEmpty()) w.add(x);
        for (String x : w) if (!x.matches("энэ|миний|үүнийг|энийг")) { if (x.startsWith("хуулс")) return true; break; }
        for (int i = 0; i < w.size(); i++) {
            if (w.get(i).matches("(скриншот|скрийншот|screenshot).*")) return true;
            if (w.get(i).matches("(зураг|зурга|зурги).*") && (i > 0 && w.get(i - 1).equals("энэ") || i + 1 < w.size() && w.get(i + 1).matches("(дээр|дах|доторх|орчуул|унш|тайлбарла).*"))) return true;
        }
        return false;
    }
    static Orders of(String told) {
        List<String> w = new ArrayList<>(); for (String x : told.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) if (!x.isEmpty()) w.add(x);
        if (w.isEmpty()) return null; if (KEEP.contains(w.get(w.size() - 1))) return remember(told);
        boolean last = w.get(0).equals("саяныхыг"); if (last) w.remove(0);
        while (!w.isEmpty() && IT.contains(w.get(0))) w.remove(0); while (!w.isEmpty() && POLITE.contains(w.get(w.size() - 1))) w.remove(w.size() - 1);
        if (w.size() == 1 && (UNDO.contains(w.get(0)) || last && DELETE.contains(w.get(0)))) return new Orders(Kind.UNDO, null, null);
        int deletes = 0; boolean only = true; for (String x : w) { if (DELETE.contains(x)) deletes++; else if (!ALL.contains(x) && !x.equals("нь")) only = false; }
        if (deletes == 1 && only) return new Orders(Kind.CLEAR, null, null);
        w.removeIf(x -> x.equals("үсгээр")); if (w.size() != 2 || !MAKE.contains(w.get(1))) return null;
        return LATIN.contains(w.get(0)) ? new Orders(Kind.LATIN, null, null) : CYRILLIC.contains(w.get(0)) ? new Orders(Kind.CYRILLIC, null, null) : null;
    }
    /** "миний дугаар бол 99112233 гэж сана": the first words are what is said for short. */
    private static Orders remember(String told) {
        String[] w = told.trim().split("\\s+"), s = told.trim().toLowerCase(Locale.ROOT).split("\\s+"); int end = w.length - 2; if (end < 0 || !s[end].matches("(гэж|гэдгийг),?")) return null;
        for (int i = 1; i < end; i++) {
            boolean two = s[i].equals("гэдэг") && s[i + 1].equals("нь"); if (!two && !s[i].equals("бол") && !s[i].equals("гэхэд") && !s[i].equals("гэвэл")) continue;
            int from = i + (two ? 2 : 1); if (from > end) return null;
            String write = String.join(" ", Arrays.copyOfRange(w, from, end)), say = String.join(" ", Arrays.copyOfRange(s, 0, i)).replaceAll("^[^\\p{L}\\p{N}]+|[^\\p{L}\\p{N}]+$", "");
            return write.isEmpty() || say.isEmpty() || say.codePointCount(0, say.length()) > 60 ? null : new Orders(Kind.REMEMBER, say, write);
        }
        return null;
    }
}
