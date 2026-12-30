package com.zevqora.zevvoice;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * How this user spells Mongolian in Latin letters: х as h or kh, ө as u or o, "bna" or "baina",
 * capitals and final full stops. Learned only from words typed with this keyboard, only after opt-in,
 * kept only on the phone. It holds spellings and counts, never sentences.
 */
final class Style {
    private static final int MAX_WORDS = 600, SURE = 3;
    private final Map<String, Map<String, Integer>> units = new HashMap<>(), words = new HashMap<>();
    int sentences, lowered, unstopped;
    /** Short forms of chats that no dictionary has, shared/forms.txt. Only these, emoji and the number of words are counted. */
    private static final java.util.Set<String> FORMS = new java.util.HashSet<>(java.util.Arrays.asList(("бна бнаа бнуу бгаа бгаан бгаам бсан бсын бхгүй бхдаа бдаг бдгүй бж бх шд шдэ шдээ шдтээ гж гсэн гсээ гээд гдэг тгд тгээд тгвэл тгээ тгсэн мдку мдэхку мдхгүй мдхүү чдку хйку бку зза зэ ок окей нтр снуу сну брлаа бярлаа баярлаа ямр яаж яахвэ ккк хаха хахаха хэхэ").split(" ")));
    private final Map<String, Map<String, Integer>> chat = new HashMap<>();
    /** Where to begin before enough was learned: 0 nowhere, 1-4 by the age the user chose. It stays on the phone. */
    int start;
    private static final String[][] BEGIN = {{}, {"6", "бна шд гж", "😂 😭 🔥 ❤️"}, {"8", "бна гж", "😂 ❤️ 👍"}, {"10", "", "🙂 👍"}, {"14", "", "🙏 👍 😊"}};
    private boolean learned() { return sentences >= 5; }
    private boolean small() { return learned() ? lowered * 10 >= sentences * 7 : start == 1 || start == 2; }
    private boolean open() { return learned() ? unstopped * 10 >= sentences * 7 : start >= 1 && start <= 3; }

    private void observeChat(String text) {
        int n = 0; for (String w : text.split("\\s+")) if (w.codePoints().anyMatch(Character::isLetterOrDigit)) n++;
        add(chat, "n", String.valueOf(Math.min(40, n)), 1);
        for (String w : text.toLowerCase(java.util.Locale.ROOT).split("[^\\p{L}]+")) if (FORMS.contains(w)) add(chat, "f", w, 1);
        text.codePoints().forEach(c -> {
            if (c >= 0x1F300 && c <= 0x1FAFF && !(c >= 0x1F3FB && c <= 0x1F3FF)) add(chat, "e", new String(Character.toChars(c)), 1);
            else if (c >= 0x2600 && c <= 0x27BF || c == 0x2B50) add(chat, "e", new String(Character.toChars(c)) + "\uFE0F", 1);
        });
    }
    private List<String> often(String kind, int most) {
        List<Map.Entry<String, Integer>> all = new ArrayList<>(chat.getOrDefault(kind, new HashMap<>()).entrySet()); all.removeIf(e -> e.getValue() < 2);
        all.sort((a, b) -> !a.getValue().equals(b.getValue()) ? b.getValue() - a.getValue() : a.getKey().compareTo(b.getKey()));
        List<String> out = new ArrayList<>(); for (Map.Entry<String, Integer> e : all) if (out.size() < most) out.add(e.getKey()); return out;
    }
    private int length() {
        Map<Integer, Integer> all = new java.util.TreeMap<>(); int total = 0, seen = 0;
        for (Map.Entry<String, Integer> e : chat.getOrDefault("n", new HashMap<>()).entrySet()) { all.put(Integer.parseInt(e.getKey()), e.getValue()); total += e.getValue(); }
        for (Map.Entry<Integer, Integer> e : all.entrySet()) if ((seen += e.getValue()) * 2 >= total) return Math.max(1, e.getKey()); return 0;
    }
    /** How this person writes in chats, for a reply in their name: these few choices, never a message. Null: nothing is known. */
    String manner() {
        String[] begin = BEGIN[start]; if (!learned() && start == 0) return null;
        List<String> forms = learned() ? often("f", 8) : begin[1].isEmpty() ? List.of() : List.of(begin[1].split(" ")), emoji = learned() ? often("e", 4) : List.of(begin[2].split(" "));
        int words = learned() ? length() : Integer.parseInt(begin[0]);
        return "{\"small\":" + small() + ",\"open\":" + open() + (words > 0 ? ",\"length\":" + words : "") + ",\"forms\":" + list(forms) + ",\"emoji\":" + list(emoji) + "}";
    }
    private static String list(List<String> all) { return all.isEmpty() ? "[]" : "[\"" + String.join("\",\"", all) + "\"]"; }

    private static int sum(Map<String, Integer> m) { int n = 0; if (m != null) for (int v : m.values()) n += v; return n; }
    private static String top(Map<String, Integer> m) {
        String best = null; int n = -1;
        for (Map.Entry<String, Integer> e : m.entrySet())
            if (e.getValue() > n || e.getValue() == n && e.getKey().compareTo(best) < 0) { best = e.getKey(); n = e.getValue(); }
        return best;
    }
    private static void add(Map<String, Map<String, Integer>> to, String a, String b, int n) {
        Map<String, Integer> m = to.get(a);
        if (m == null) to.put(a, m = new HashMap<>());
        Integer had = m.get(b); m.put(b, (had == null ? 0 : had) + n);
    }

    /** Grows with everything that was learned: what was worked out before that is worked out again. */
    int version;
    private static final double[] PLAIN = {};
    private final Map<String, double[]> eases = new HashMap<>();
    /** Cost multipliers of a unit's spellings, in the order of Translit.UNITS: this user's habits become cheap, other
     *  spellings stay possible. Null: nothing is known. Kept, because one key press asks thousands of times. */
    double[] eases(String unit) {
        double[] e = eases.get(unit); if (e != null) return e == PLAIN ? null : e;
        Map<String, Integer> m = units.get(unit); int n = sum(m); String[] sp = Translit.UNITS.get(unit); e = PLAIN;
        if (n >= SURE && sp != null) {
            e = new double[sp.length / 2];
            for (int i = 0; i < e.length; i++) { Integer k = m.get(sp[2 * i]); e[i] = k == null ? 1.1 : k * 2 >= n ? .4 : .8; }
        }
        eases.put(unit, e); return e == PLAIN ? null : e;
    }
    /** Spelling to use when writing this unit in Latin. */
    String write(String unit) {
        Map<String, Integer> m = units.get(unit);
        return sum(m) >= SURE ? top(m) : Translit.standard(unit);
    }
    /** The user's own habitual spelling of a whole word, or null. */
    String spelling(String cyrillic) {
        Map<String, Integer> m = words.get(cyrillic);
        if (m == null) return null;
        String t = top(m); int n = sum(m);
        return m.get(t) >= 2 && m.get(t) * 10 >= n * 6 ? t : null;
    }
    /** Words this user spells in their own way, beginning with these letters: what is meant, and their spelling. */
    Map<String, String> own(String begun) {
        Map<String, String> out = new java.util.TreeMap<>();
        for (String w : words.keySet()) { String t = spelling(w); if (t != null && t.length() > begun.length() && t.startsWith(begun)) out.put(w, t); }
        return out;
    }
    /** Bonus for a reading this user has picked before for the same typed letters. */
    double chosen(String latin, String cyrillic) {
        Map<String, Integer> m = words.get(cyrillic); Integer n = m == null ? null : m.get(latin);
        return n == null ? 0 : Math.min(60, 20 * n);
    }
    /** The user typed `latin` and it stood for `cyrillic`. */
    void observe(String latin, String cyrillic) {
        if (!Translit.latinWord(latin) || !Translit.hasCyrillic(cyrillic) || cyrillic.indexOf(' ') >= 0 || latin.length() > 24) return;
        List<String> parts = Translit.units(cyrillic);
        String[] used = new String[parts.size()]; version++; eases.clear();
        double cost = Translit.align(latin, parts, used);
        // Heavy abbreviations ("bna") teach the word, not the letters.
        if (cost <= 6 + 3 * parts.size())
            for (int i = 0; i < used.length; i++) if (used[i] != null) add(units, parts.get(i), used[i], 1);
        add(words, cyrillic, latin, 1);
        if (words.size() > MAX_WORDS) {
            String rare = null; int least = Integer.MAX_VALUE;
            for (Map.Entry<String, Map<String, Integer>> e : words.entrySet())
                if (!e.getKey().equals(cyrillic) && sum(e.getValue()) < least) { least = sum(e.getValue()); rare = e.getKey(); }
            words.remove(rare);
        }
    }
    /** One finished message: only its capital and full stop are counted. */
    void observeMessage(String text) {
        String t = text.trim();
        if (t.length() < 4 || !Character.isLetter(t.charAt(0))) return;
        sentences++; version++;
        if (Character.isLowerCase(t.charAt(0))) lowered++;
        if (".!?…".indexOf(t.charAt(t.length() - 1)) < 0) unstopped++;
        observeChat(t);
    }
    /** Dictated text in the user's chat habits. Words, numbers and question marks are never changed. */
    String finish(String text) {
        String t = text;
        if (small()) {
            StringBuilder b = new StringBuilder(t); boolean start = true;
            for (int i = 0; i < b.length(); i++) {
                char c = b.charAt(i);
                if (start && Character.isLetter(c)) {
                    boolean acronym = i + 1 < b.length() && Character.isUpperCase(b.charAt(i + 1));
                    if (!acronym) b.setCharAt(i, Character.toLowerCase(c));
                    start = false;
                } else if (".!?\n".indexOf(c) >= 0) start = true;
                else if (!Character.isWhitespace(c)) start = false;
            }
            t = b.toString();
        }
        if (open() && t.endsWith(".") && !t.endsWith("..")) t = t.substring(0, t.length() - 1);
        return t;
    }
    int learnedWords() { return words.size(); }

    String encode() {
        StringBuilder b = new StringBuilder("s\t" + sentences + "\t" + lowered + "\t" + unstopped + "\n");
        for (Object[] g : new Object[][]{{"u", units}, {"w", words}, {"m", chat}}) {
            @SuppressWarnings("unchecked") Map<String, Map<String, Integer>> m = (Map<String, Map<String, Integer>>) g[1];
            for (String a : new ArrayList<>(m.keySet())) for (Map.Entry<String, Integer> e : m.get(a).entrySet())
                b.append(g[0]).append('\t').append(a).append('\t').append(e.getKey()).append('\t').append(e.getValue()).append('\n');
        }
        return b.toString();
    }
    static Style decode(String text) {
        Style s = new Style();
        if (text != null) for (String line : text.split("\n")) {
            String[] p = line.split("\t", -1);
            if (p.length != 4) continue;
            try {
                int n = Integer.parseInt(p[3]);
                if (p[0].equals("s")) { s.sentences = Integer.parseInt(p[1]); s.lowered = Integer.parseInt(p[2]); s.unstopped = n; }
                else add(p[0].equals("u") ? s.units : p[0].equals("m") ? s.chat : s.words, p[1], p[2], n);
            } catch (NumberFormatException ignored) { }
        }
        return s;
    }
}
