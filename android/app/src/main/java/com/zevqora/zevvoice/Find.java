package com.zevqora.zevvoice;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/** Emoji by a word, Mongolian, English or Mongolian in Latin letters: shared/emojifind.tsv, on the phone. The same as Find.swift. */
final class Find {
    /** `words`: everyday ones, those of its name, others. `sounds`: the same by their sound, made when Latin letters first ask for them. */
    private static final class One { final String emoji; final String[][] words = new String[3][]; String[][] spoken, sounds; One(String e) { emoji = e; } }
    private final List<One> all = new ArrayList<>();

    static Find load(Reader from, Predicate<String> drawn) throws IOException {
        Find f = new Find();
        try (BufferedReader in = new BufferedReader(from)) {
            for (String line; (line = in.readLine()) != null; ) {
                String[] p = line.split("\t", -1); if (line.startsWith("#") || p.length != 4 || !drawn.test(p[0])) continue;
                One o = new One(p[0]); for (int i = 0; i < 3; i++) o.words[i] = p[i + 1].isEmpty() ? new String[0] : p[i + 1].split(" "); f.all.add(o);
            }
        }
        return f;
    }
    /** The best first. A word with an ending that is not in the list is tried without its last letters. */
    List<String> find(String said, int most) {
        String[] q = said.toLowerCase(Locale.ROOT).trim().split("\\s+"); List<String> out = new ArrayList<>(); if (q[0].isEmpty()) return out;
        while (true) {
            List<List<String>> by = new ArrayList<>(); for (int i = 0; i <= 15 * q.length; i++) by.add(new ArrayList<>());
            List<List<String>> sounds = new ArrayList<>(); for (String w : q) sounds.add(w.length() < 3 || Translit.hasCyrillic(w) ? List.of() : Translit.keysOfLatin(w));
            for (One o : all) {
                int score = 0; for (int i = 0; i < q.length && score >= 0; i++) { int s = rank(o, q[i], sounds.get(i)); score = s < 0 ? -1 : score + s; }
                if (score >= 0) by.get(score).add(o.emoji);
            }
            for (List<String> same : by) for (String e : same) if (out.size() < most) out.add(e);
            String last = q[q.length - 1]; if (!out.isEmpty() || last.length() < 4) return out;
            q[q.length - 1] = last.substring(0, last.length() - 1);
        }
    }
    /** 0: the first everyday word of this emoji. 1 to 3: a whole word. 4 to 6: a whole word, spelled in Latin letters. 7 to 9: how a word begins. 10 to 12: how it begins, by its sound. 13 to 15: only the consonants are the same. */
    private static int rank(One o, String w, List<String> sounds) {
        if (o.words[0].length > 0 && o.words[0][0].equals(w)) return 0;
        for (int i = 0; i < 3; i++) for (String x : o.words[i]) if (x.equals(w)) return 1 + i;
        if (!sounds.isEmpty() && o.sounds == null) {
            o.spoken = new String[3][]; o.sounds = new String[3][];
            for (int i = 0; i < 3; i++) { List<String> c = new ArrayList<>(), k = new ArrayList<>(); for (String x : o.words[i]) if (Translit.hasCyrillic(x)) { c.add(x); k.add(Translit.keyOfCyrillic(x)); } o.spoken[i] = c.toArray(new String[0]); o.sounds[i] = k.toArray(new String[0]); }
        }
        if (!sounds.isEmpty()) for (int i = 0; i < 3; i++) for (int k = 0; k < o.sounds[i].length; k++) if (sounds.contains(o.sounds[i][k]) && Translit.cost(w, o.spoken[i][k], null, 10) <= 10) return 4 + i;
        for (int i = 0; i < 3; i++) for (String x : o.words[i]) if (x.startsWith(w)) return 7 + i;
        if (!sounds.isEmpty() && w.length() > 3) for (int i = 0; i < 3; i++) for (String x : o.sounds[i]) for (String s : sounds) if (s.length() > 2 && x.startsWith(s)) return 10 + i;
        if (!sounds.isEmpty()) for (int i = 0; i < 3; i++) for (String x : o.sounds[i]) if (sounds.contains(x)) return 13 + i;
        return -1;
    }
}
