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

    /** Cost multiplier while reading: this user's habits become cheap, other spellings stay possible. */
    double ease(String unit, String spelling) {
        Map<String, Integer> m = units.get(unit); int n = sum(m);
        if (n < SURE) return 1;
        Integer k = m.get(spelling);
        return k == null ? 1.1 : k * 2 >= n ? .4 : .8;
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
    /** Bonus for a reading this user has picked before for the same typed letters. */
    double chosen(String latin, String cyrillic) {
        Map<String, Integer> m = words.get(cyrillic); Integer n = m == null ? null : m.get(latin);
        return n == null ? 0 : Math.min(60, 20 * n);
    }
    /** The user typed `latin` and it stood for `cyrillic`. */
    void observe(String latin, String cyrillic) {
        if (!Translit.latinWord(latin) || !Translit.hasCyrillic(cyrillic) || cyrillic.indexOf(' ') >= 0 || latin.length() > 24) return;
        List<String> parts = Translit.units(cyrillic);
        String[] used = new String[parts.size()];
        double cost = Translit.align(latin, parts, null, 1e8, used);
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
        sentences++;
        if (Character.isLowerCase(t.charAt(0))) lowered++;
        if (".!?…".indexOf(t.charAt(t.length() - 1)) < 0) unstopped++;
    }
    /** Dictated text in the user's chat habits. Words, numbers and question marks are never changed. */
    String finish(String text) {
        String t = text;
        if (sentences >= 5 && lowered * 10 >= sentences * 7) {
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
        if (sentences >= 5 && unstopped * 10 >= sentences * 7 && t.endsWith(".") && !t.endsWith("..")) t = t.substring(0, t.length() - 1);
        return t;
    }
    int learnedWords() { return words.size(); }

    String encode() {
        StringBuilder b = new StringBuilder("s\t" + sentences + "\t" + lowered + "\t" + unstopped + "\n");
        for (Object[] g : new Object[][]{{"u", units}, {"w", words}}) {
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
                else add(p[0].equals("u") ? s.units : s.words, p[1], p[2], n);
            } catch (NumberFormatException ignored) { }
        }
        return s;
    }
}
