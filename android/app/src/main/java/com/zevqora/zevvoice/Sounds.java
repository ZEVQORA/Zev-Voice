package com.zevqora.zevvoice;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;
import java.util.regex.Pattern;

/**
 * An English word written in Mongolian letters is known by how it sounds: "вэйт лист" is "waitlist", "роудмап" is "roadmap".
 * No list of spellings could hold them all, so the letters become sounds and are compared with the sounds of 12,000 words
 * (shared/sounds.tsv, tools/english/sounds.py). A Mongolian word, with or without an ending, is never changed.
 * The Swift, Rust and Python ports must stay in step: all four run shared/heard.tsv.
 */
final class Sounds {
    private static final class Word { final String text, sound; final int common; Word(String t, String s, int c) { text = t; sound = s; common = c; } }
    private static final String CYRILLIC = "абвгдежзийклмнопрстуфхцчшщыэюяёөү", LATIN = "abvgdejziiklmnoprstufhscxxieuaooou", HARD = "dgzvpjx", SOFT = "tksbbcc";
    private static final String NEAR = " bp dt gk sz bv fp xs cj xj cx jz gh kh mn zx vu tc ts ";
    /** Letters and groups of letters that hardly stand in a word of our own. */
    private static final Pattern FOREIGN = Pattern.compile("[кфпщ]|^[вр]|^[бвгджзйклмнпрстфхцчшщ]{2}|эй.|оу|ау|айл|шн|инг|[бвгджзклмнпрстфхцчш][вйлмнр]$");
    private static final int MOST = 17, PAIR = 14, LISTED = 105; // hundredths: 0 is the same sound, 100 nothing alike
    private static final String[] NONE = {};

    private final Map<String, List<Word>> bones = new HashMap<>();
    private final Map<String, String[]> known = new HashMap<>();
    private final ToIntFunction<String> common; // how common a Mongolian word is, below 0: it is none
    private final java.util.function.Predicate<String> begins; // some Mongolian word begins like this

    Sounds(InputStream file, ToIntFunction<String> common, java.util.function.Predicate<String> begins) throws IOException {
        this.common = common; this.begins = begins;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(file, StandardCharsets.UTF_8), 1 << 16)) {
            for (String line; (line = r.readLine()) != null; ) {
                String[] p = line.split("\t"); int n = Integer.parseInt(p[1]);
                for (String s : p[2].split(" ")) { String b = bone(s); List<Word> l = bones.get(b); if (l == null) bones.put(b, l = new ArrayList<>(2)); l.add(new Word(p[0], s, n)); }
            }
        }
    }

    private static void once(StringBuilder b, char c) { if (b.length() == 0 || b.charAt(b.length() - 1) != c) b.append(c); }
    static String sound(String word) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < word.length(); i++) { int at = CYRILLIC.indexOf(word.charAt(i)); if (at >= 0) once(b, LATIN.charAt(at)); }
        return b.toString();
    }
    /** Only the consonants, and those that are easily mixed up as one. */
    private static String bone(String sound) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < sound.length(); i++) { char c = sound.charAt(i); if ("aeiouh".indexOf(c) >= 0) continue; int at = HARD.indexOf(c); once(b, at < 0 ? c : SOFT.charAt(at)); }
        return b.toString();
    }
    private static boolean vowel(char c) { return "aeiou".indexOf(c) >= 0; }
    private static int gap(char c) { return vowel(c) ? 35 : "hrn".indexOf(c) >= 0 ? 50 : 80; }
    static int apart(String a, String b) {
        int[] row = new int[b.length() + 1], next = new int[b.length() + 1];
        for (int j = 0; j < b.length(); j++) row[j + 1] = row[j] + gap(b.charAt(j));
        for (int i = 0; i < a.length(); i++) {
            char x = a.charAt(i); next[0] = row[0] + gap(x);
            for (int j = 0; j < b.length(); j++) {
                char y = b.charAt(j);
                int change = x == y ? 0 : vowel(x) && vowel(y) ? 30 : NEAR.contains(" " + x + y + " ") || NEAR.contains(" " + y + x + " ") ? 45 : 100;
                next[j + 1] = Math.min(row[j] + change, Math.min(row[j + 1] + gap(x), next[j] + gap(y)));
            }
            int[] old = row; row = next; next = old;
        }
        return row[b.length()] * 2 / (a.length() + b.length());
    }

    private String best; // what `nearest` found
    private int nearest(String sound, int most, boolean name) {
        best = null; String b = bone(sound); List<Word> all = sound.length() < 3 || b.length() < 2 ? null : bones.get(b);
        if (all != null) for (Word w : all) {
            if (name && w.common != LISTED) continue;
            int d = apart(sound, w.sound) + (140 - w.common) / 8;
            if (d < most) { most = d; best = w.text; }
        }
        return most;
    }
    /** A Mongolian word, with or without an ending. */
    boolean own(String w) {
        for (int i = w.length(); i > 1; i--) { int n = common.applyAsInt(w.substring(0, i)); if (n >= 0 && (i == w.length() || (i > 3 || n > 70) && Translit.endings(w.substring(i), 2))) return true; }
        return w.length() > 4 && !FOREIGN.matcher(w).find() && begins.test(w.substring(0, 4));
    }

    /** {English word, Mongolian ending}, or null. `name`: a capital inside the sentence, so only a word that was listed by hand. */
    synchronized String[] one(String w, boolean name) {
        String key = name ? "^" + w : w; String[] r = known.get(key);
        if (r == null) { if (known.size() > 2000) known.clear(); known.put(key, r = find(w, name)); }
        return r == NONE ? null : r;
    }
    private String[] find(String w, boolean name) {
        if (own(w)) return NONE;
        int least = 99; String[] r = NONE;
        for (int i = w.length(); i > 2; i--) {
            String stem = w.substring(0, i), end = w.substring(i); int more = end.isEmpty() ? 0 : 2;
            if (more > 0 && (i < 4 || !Translit.endings(end, 3) || own(stem))) continue;
            int d = nearest(sound(stem), MOST - (FOREIGN.matcher(stem).find() ? 0 : 9) - (i < 5 ? 3 : 0) - more, name) + more;
            if (best != null && d < least) { least = d; r = new String[]{best, end}; }
        }
        return r;
    }
    /** Two words that are one in English. */
    synchronized String[] two(String a, String b) {
        String key = a + " " + b; String[] r = known.get(key);
        if (r != null) return r == NONE ? null : r;
        int least = 99; r = NONE;
        if (a.length() > 2 && (!own(a) || !own(b))) for (int i = b.length(); i > 2; i--) {
            String end = b.substring(i); int more = end.isEmpty() ? 0 : 2;
            if (more > 0 && !Translit.endings(end, 3)) continue;
            int d = nearest(sound(a + b.substring(0, i)), PAIR - more, false) + more;
            if (best != null && best.length() > 6 && d < least) { least = d; r = new String[]{best, end}; }
        }
        if (known.size() > 2000) known.clear(); known.put(key, r);
        return r == NONE ? null : r;
    }
}
