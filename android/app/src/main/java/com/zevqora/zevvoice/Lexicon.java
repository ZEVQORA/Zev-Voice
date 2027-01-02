package com.zevqora.zevvoice;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Offline word knowledge: frequencies, word pairs, English words and chat abbreviations. Immutable after load. */
final class Lexicon {
    static final class Word {
        final String text; final double score; final boolean english;
        Word(String text, double score, boolean english) { this.text = text; this.score = score; this.english = english; }
    }
    /** 10*ln(1e8): turns a pair score minus a word score back into the same scale. */
    private static final double SCALE = 184;
    private static final java.util.regex.Pattern SPOKEN = java.util.regex.Pattern.compile("(?:k|h|q|kh)?(?:gui|gu|gv|gvi|guu|gue|guee|gvv|ugui)$|(?<=[a-z]{2})[kq]u+$"), ENDING = java.util.regex.Pattern.compile("(?:[dt]|iin|iig|[td]?(?:aas|ees|oos)|aar|eer|oor|tai|tei|toi|ruu|luu|uud)$");
    static double COST = 2.8, ENGLISH = 10, CONTEXT = 26;

    private final Map<String, Integer> mn = new HashMap<>(120_000), en = new HashMap<>(26_000), pairs = new HashMap<>(90_000);
    private final Map<String, String> chat = new HashMap<>();
    /** The same by meaning, as they stand in the file: what is meant, then its short forms, the usual one first. */
    private final List<String[]> shorts = new ArrayList<>();
    private final Map<String, String[]> byKey = new HashMap<>();
    private final Map<String, String[]> after = new HashMap<>();
    private String[] mnSorted = {}, enSorted = {};
    private int[] mnScore = {}, enScore = {}; // of the sorted words: looking up thousands of them held the first letter up

    static Lexicon load(InputStream words, InputStream chatWords, InputStream english, InputStream sounds) throws IOException {
        Lexicon x = new Lexicon();
        Map<String, List<String>> keys = new HashMap<>(), next = new HashMap<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(words, StandardCharsets.UTF_8), 1 << 16)) {
            for (String line; (line = r.readLine()) != null; ) {
                int a = line.indexOf('\t'), z = line.lastIndexOf('\t');
                String w = line.substring(a + 1, z); int score = Integer.parseInt(line.substring(z + 1));
                switch (line.charAt(0)) {
                    case 'm': x.mn.put(w, score); push(keys, Translit.keyOfCyrillic(w), w); break;
                    case 'e': x.en.put(w, score); break;
                    default: x.pairs.put(w, score); int t = w.indexOf('\t'); push(next, w.substring(0, t), w.substring(t + 1));
                }
            }
        }
        for (Map.Entry<String, List<String>> e : keys.entrySet()) x.byKey.put(e.getKey(), e.getValue().toArray(new String[0]));
        for (Map.Entry<String, List<String>> e : next.entrySet()) x.after.put(e.getKey(), e.getValue().toArray(new String[0]));
        x.mnSorted = x.mn.keySet().toArray(new String[0]); Arrays.sort(x.mnSorted);
        x.enSorted = x.en.keySet().toArray(new String[0]); Arrays.sort(x.enSorted);
        x.mnScore = scores(x.mnSorted, x.mn); x.enScore = scores(x.enSorted, x.en);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(chatWords, StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                String[] p = line.split("\t");
                if (p.length == 2 && !line.startsWith("#")) { x.shorts.add((p[0] + "\t" + p[1].replace(' ', '\t')).split("\t")); for (String s : p[1].split(" ")) x.chat.put(s, p[0]); }
            }
        }
        Map<String, String> known = new HashMap<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(english, StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) if (!line.startsWith("#")) { String[] p = line.split("\t"); for (String s : p[1].split(" ")) known.put(s, p[0]); }
        }
        Translit.english = known; Map<String, String> proper = new HashMap<>();
        for (String w : known.values()) if (!w.equals(w.toLowerCase(Locale.ROOT))) proper.put(w.toLowerCase(Locale.ROOT), w);
        Translit.proper = proper;
        Translit.sounds = new Sounds(sounds, w -> x.mn.getOrDefault(w, -1), w -> { int at = Arrays.binarySearch(x.mnSorted, w); if (at < 0) at = -at - 1; return at < x.mnSorted.length && x.mnSorted[at].startsWith(w); });
        return x;
    }
    private static int[] scores(String[] words, Map<String, Integer> of) { int[] s = new int[words.length]; for (int i = 0; i < s.length; i++) s[i] = of.get(words[i]); return s; }
    private static void push(Map<String, List<String>> to, String k, String v) {
        List<String> l = to.get(k); if (l == null) to.put(k, l = new ArrayList<>()); l.add(v);
    }

    private double language(String word, String previous) {
        Integer own = mn.get(word); double s = own == null ? 40 : own;
        if (own == null && word.indexOf(' ') > 0) { s = 999; for (String w : word.split(" ")) s = Math.min(s, mn.getOrDefault(w, 40)); } // "шүү дээ" is as common as its rarer word
        if (previous != null) {
            Integer pair = pairs.get(previous + "\t" + word), before = mn.get(previous);
            if (pair != null && before != null) s = Math.max(s, pair - before + SCALE - 12);
        }
        return s;
    }

    /** Best readings of a word typed in Latin letters, most likely first. `previous` is the Cyrillic word before it. */
    List<Word> read(String typed, String previous, boolean englishBefore, Style style, int max) {
        String s = typed.toLowerCase(Locale.ROOT).replace("'", "");
        Map<String, Double> found = new LinkedHashMap<>();
        if (!Translit.latinWord(s)) return Collections.emptyList();
        String known = chat.get(s);
        if ("=".equals(known) || "=".equals(chat.get(stem(s)))) return Collections.singletonList(new Word(typed, 200, true));
        if (known != null) found.put(known, language(known, previous) + 25);
        collect(found, s, 0, previous, style);
        // "medku", "bolkgui", "irehgu": spoken forms of -хгүй
        String no = SPOKEN.matcher(s).replaceFirst("hgui");
        if (!no.equals(s) && s.length() > 3) collect(found, no, 6, previous, style);
        if (known == null && found.isEmpty() && s.length() > 1) found.put(Translit.byRule(s), 0d);
        List<Word> out = new ArrayList<>();
        for (Map.Entry<String, Double> e : found.entrySet())
            out.add(new Word(e.getKey(), e.getValue() + (style == null ? 0 : style.chosen(s, e.getKey())), false));
        Integer e = en.get(typed.toLowerCase(Locale.ROOT));
        if (e != null) out.add(new Word(typed, e - ENGLISH + (englishBefore ? CONTEXT : previous != null ? -CONTEXT : 0), true));
        Collections.sort(out, (a, b) -> Double.compare(b.score, a.score));
        return out.size() > max ? new ArrayList<>(out.subList(0, max)) : out;
    }
    /** "githubd", "slackaar": a name with a Mongolian ending stays a name. */
    private static String stem(String s) {
        String w = ENDING.matcher(s).replaceFirst("");
        return w.length() > 4 ? w : s;
    }
    private void collect(Map<String, Double> found, String s, double extra, String previous, Style style) {
        double limit = 14 + 7 * s.length();
        for (String key : Translit.keysOfLatin(s)) {
            String[] bucket = byKey.get(key);
            if (bucket != null) for (String w : bucket) {
                if (w.length() > 2 * s.length() + 3) continue;
                double c = Translit.cost(s, w, style, limit);
                if (c > limit) continue;
                double total = language(w, previous) - COST * (c + extra);
                Double had = found.get(w);
                if (had == null || had < total) found.put(w, total);
            }
        }
    }

    /** Whole text, word by word with context. English words, numbers and symbols stay as typed. */
    String toCyrillic(String text, Style style) {
        StringBuilder out = new StringBuilder(); String previous = null; boolean english = false;
        for (int i = 0; i < text.length(); ) {
            int j = i;
            while (j < text.length() && (Character.isLetter(text.charAt(j)) || text.charAt(j) == '\'')) j++;
            if (j == i) { if (".!?\n".indexOf(text.charAt(i)) >= 0) { previous = null; english = false; } out.append(text.charAt(i++)); continue; }
            String w = text.substring(i, j); i = j;
            List<Word> r = read(w, previous, english, style, 1);
            if (r.isEmpty() || r.get(0).english) { out.append(w); english = !r.isEmpty(); if (Translit.hasCyrillic(w)) previous = w.toLowerCase(Locale.ROOT); continue; }
            String c = r.get(0).text;
            out.append(caseLike(w, c)); previous = c.substring(c.lastIndexOf(' ') + 1); english = false;
        }
        return out.toString();
    }
    /** Mongolian typed in Latin letters, in Cyrillic: the server changes that without spoiling words. Null: it is English or
     *  Cyrillic already. At least half of the words have to be Mongolian ones. */
    String mongolian(String text) {
        String made = toCyrillic(text, null); int latin = 0, now = 0;
        for (String w : text.split("[^\\p{L}]+")) if (Translit.hasCyrillic(w)) return null; else if (w.length() > 1) latin++;
        for (String w : made.split("[^\\p{L}]+")) if (w.length() > 1 && Translit.hasCyrillic(w)) now++;
        return now > 0 && now * 2 >= latin ? made : null;
    }
    static String caseLike(String typed, String word) {
        if (typed.isEmpty() || word.isEmpty() || !Character.isUpperCase(typed.charAt(0))) return word;
        if (typed.length() > 1 && typed.equals(typed.toUpperCase(Locale.ROOT))) return word.toUpperCase(Locale.ROOT);
        return Character.toUpperCase(word.charAt(0)) + word.substring(1);
    }

    /** Completions of a word typed in its own script (Cyrillic, or English on the EN layout). */
    List<String> complete(String prefix, String previous, int max) {
        String p = prefix.toLowerCase(Locale.ROOT); boolean cyr = Translit.hasCyrillic(p);
        String[] all = cyr ? mnSorted : enSorted; int[] score = cyr ? mnScore : enScore;
        int at = Arrays.binarySearch(all, p); if (at < 0) at = -at - 1;
        // Only the best few are kept: a first letter begins thousands of words.
        int[] best = new int[max], from = new int[max]; double[] most = new double[max]; int n = 0;
        for (int i = at; i < all.length && all[i].startsWith(p); i++)
            if (all[i].length() != p.length()) n = keep(best, most, from, n, i, score[i] - 2.5 * (all[i].length() - p.length()), 0);
        // Only a word that is known to follow the one before can be worth more than that.
        if (cyr && previous != null && mn.containsKey(previous)) for (String w : after.getOrDefault(previous, NONE)) {
            if (!w.startsWith(p) || w.length() == p.length()) continue;
            int i = Arrays.binarySearch(all, w); if (i >= 0) n = keep(best, most, from, n, i, language(w, previous) - 2.5 * (w.length() - p.length()), 0);
        }
        List<String> out = new ArrayList<>();
        for (int i = 0; i < n; i++) out.add(caseLike(prefix, all[best[i]]));
        return out;
    }
    private static final String[] NONE = {};
    /** Known words one slip away from a word that is not known: a letter beside the right one, two that changed places, one too few or too many. Offered, never put in by itself. */
    List<String> near(String typed, String previous, int max) {
        String s = typed.toLowerCase(Locale.ROOT); boolean cyr = Translit.hasCyrillic(s); Map<String, Integer> known = cyr ? mn : en; int n = s.length();
        if (n < 4 || known.containsKey(s) || !s.chars().allMatch(Character::isLetter)) return Collections.emptyList();
        String[] rows = cyr ? Keys.MN : Keys.EN; Map<String, Double> found = new HashMap<>(); String letters = String.join("", rows);
        for (int i = 0; i <= n; i++) {
            String a = s.substring(0, i), b = s.substring(i); double first = i == 0 ? 15 : 0; char here = i < n ? b.charAt(0) : 0, last = i > 0 ? s.charAt(i - 1) : 0;
            if (i < n) found.merge(a + b.substring(1), first + (here == last ? 5 : 14), Math::min);
            if (i + 1 < n) found.merge(a + b.charAt(1) + here + b.substring(2), first + 5, Math::min);
            for (int k = 0; k < letters.length(); k++) {
                char c = letters.charAt(k); found.merge(a + c + b, first + (c == last || c == here ? 5 : 12), Math::min);
                if (i < n) found.merge(a + c + b.substring(1), first + (beside(rows, c, here) ? 8 : 20), Math::min);
            }
        }
        List<Word> out = new ArrayList<>();
        for (Map.Entry<String, Double> e : found.entrySet()) { Integer often = known.get(e.getKey()); if (often != null && often - e.getValue() > 25) out.add(new Word(e.getKey(), (cyr ? language(e.getKey(), previous) : often) - e.getValue(), !cyr)); }
        Collections.sort(out, (x, y) -> x.score != y.score ? Double.compare(y.score, x.score) : x.text.compareTo(y.text)); List<String> say = new ArrayList<>();
        for (Word w : out) if (say.size() < max) say.add(caseOf(typed, cyr ? w.text : Translit.proper.getOrDefault(w.text, w.text))); return say;
    }
    private static boolean beside(String[] rows, char a, char b) {
        double[] p = spot(rows, a), q = spot(rows, b); return p != null && q != null && Math.abs(p[0] - q[0]) <= 1 && Math.abs(p[1] - q[1]) <= 1;
    }
    private static double[] spot(String[] rows, char c) { for (int r = 0; r < rows.length; r++) { int i = rows[r].indexOf(c); if (i >= 0) return new double[]{i - rows[r].length() / 2.0, r}; } return null; }
    /** Puts word i in its place among the best, once; of two equal ones the first in the alphabet comes first. `way`: how it was found. */
    private static int keep(int[] best, double[] most, int[] from, int n, int i, double s, int way) {
        for (int k = 0; k < n; k++) if (best[k] == i) { if (most[k] >= s) return n; for (; k + 1 < n; k++) { best[k] = best[k + 1]; most[k] = most[k + 1]; from[k] = from[k + 1]; } n--; }
        int k = n; while (k > 0 && (most[k - 1] < s || most[k - 1] == s && best[k - 1] > i)) k--;
        if (k == best.length) return n;
        if (n < best.length) n++;
        for (int j = n - 1; j > k; j--) { best[j] = best[j - 1]; most[j] = most[j - 1]; from[j] = from[j - 1]; }
        best[k] = i; most[k] = s; from[k] = way; return n;
    }

    // ---- what a word begun in Latin letters may become, in Latin letters ----

    /** Mongolian words that begin with what was typed: their place among the sorted ones, how many of their letters are typed, what is missing of the last
     *  spelling ("s" of "sh"), and how ө, ү, у, х and the like were spelled so far: "unu" goes on as "unuudur", "xu" as "xuuxed". */
    private static final class Way {
        final int from, to, letters; final double cost; final String rest, habits;
        Way(int from, int to, int letters, double cost, String rest, String habits) { this.from = from; this.to = to; this.letters = letters; this.cost = cost; this.rest = rest; this.habits = habits; }
    }
    private int place(String w) { int i = Arrays.binarySearch(mnSorted, w); return i < 0 ? -i - 1 : i; }
    private void ways(String s, int at, String word, int from, int to, double cost, boolean silent, String habits, Style style, List<Way> out) {
        if (at == s.length()) { out.add(new Way(from, to, word.length(), cost, "", habits)); return; }
        if (out.size() > 400) return;
        for (Map.Entry<String, String[]> u : Translit.UNITS.entrySet()) {
            if (word.isEmpty() && "ыьъ".contains(u.getKey())) continue; // no word begins with these
            String[] sp = u.getValue(); int a = -1, b = -1; double[] eases = style == null ? null : style.eases(u.getKey());
            for (int k = 0; k + 1 < sp.length; k += 2) {
                String t = sp[k]; double c = Integer.parseInt(sp[k + 1]); if (c > 9 || t.isEmpty() && (silent || c > 6)) continue;
                boolean whole = s.startsWith(t, at), part = !whole && t.startsWith(s.substring(at)); if (!whole && !part) continue;
                c = cost + c * (eases == null ? 1 : eases[k / 2]); if (c > 10 + 3 * s.length()) continue;
                if (a < 0) { a = place(word + u.getKey()); b = place(word + u.getKey() + '\uffff'); } if (a >= b) break;
                char first = u.getKey().charAt(0); boolean twice = u.getKey().length() == 2 && u.getKey().charAt(1) == first;
                String h = t.isEmpty() || Translit.HABITS.indexOf(first) < 0 ? habits : habits + first + (twice ? t.substring(0, 1) : t) + ' ';
                if (part) out.add(new Way(a, b, word.length() + u.getKey().length(), c + 1, t.substring(s.length() - at), h));
                else ways(s, at + t.length(), word + u.getKey(), a, b, c, t.isEmpty(), h, style, out);
            }
        }
    }
    /** English words, and Mongolian ones as this person spells them. Nothing in Cyrillic. */
    List<String> latin(String typed, String previous, boolean englishBefore, Style style, int max) {
        String s = typed.toLowerCase(Locale.ROOT); if (!Translit.latinWord(s)) return complete(typed, null, max);
        List<Way> ways = new ArrayList<>(); ways(s, 0, "", 0, mnSorted.length, 0, false, "", style, ways);
        ways.sort((a, b) -> a.cost != b.cost ? Double.compare(a.cost, b.cost) : a.letters != b.letters ? b.letters - a.letters : (a.habits + a.rest).compareTo(b.habits + b.rest));
        int room = max * 3, n = 0; int[] best = new int[room], from = new int[room]; double[] most = new double[room];
        for (int w = 0; w < ways.size(); w++) {
            Way y = ways.get(w);
            for (int i = y.from; i < y.to; i++) { int more = mnSorted[i].length() - y.letters; if (more > 0 || !y.rest.isEmpty()) n = keep(best, most, from, n, i, mnScore[i] - 2.5 * more - COST * y.cost, w); }
        }
        if (previous != null && mn.containsKey(previous)) for (String next : after.getOrDefault(previous, NONE)) {
            int i = Arrays.binarySearch(mnSorted, next); if (i < 0) continue;
            for (int w = 0; w < ways.size(); w++) { Way y = ways.get(w); int more = next.length() - y.letters; if (i >= y.from && i < y.to && (more > 0 || !y.rest.isEmpty())) n = keep(best, most, from, n, i, language(next, previous) - 2.5 * more - COST * y.cost, w); }
        }
        List<Word> all = new ArrayList<>();
        for (int k = 0; k < n; k++) {
            Way y = ways.get(from[k]); String w = mnSorted[best[k]], full = Translit.toLatin(w, style); // what was typed stays as it was typed
            all.add(new Word(full.toLowerCase(Locale.ROOT).startsWith(s) ? full : s + y.rest + Translit.letters(w.substring(y.letters), style, y.habits), most[k], false));
        }
        // "bn": short forms that are no spelling of the whole word.
        if (s.length() > 1) for (String[] one : shorts) if (!"=".equals(one[0])) for (int k = 1; k < one.length; k++)
            if (one[k].startsWith(s) && one[k].length() > s.length() && !(one[0].equals(chat.get(s)) && one[k].substring(s.length()).replace(s.substring(s.length() - 1), "").isEmpty())) { if (!Translit.toLatin(one[0], style).startsWith(s)) all.add(new Word(one[k], language(one[0], previous) - 2.5 * (one[k].length() - s.length()), false)); break; }
        if (style != null) for (Map.Entry<String, String> own : style.own(s).entrySet()) all.add(new Word(own.getValue(), language(own.getKey(), previous) + 20, false));
        double foreign = englishBefore ? CONTEXT : previous != null ? -CONTEXT : 0; int at = Arrays.binarySearch(enSorted, s); if (at < 0) at = -at - 1; n = 0;
        for (int i = at; i < enSorted.length && enSorted[i].startsWith(s); i++) if (enSorted[i].length() > s.length()) n = keep(best, most, from, n, i, enScore[i] - ENGLISH + foreign - 2.5 * (enSorted[i].length() - s.length()), 0);
        for (int k = 0; k < n; k++) all.add(new Word(Translit.proper.getOrDefault(enSorted[best[k]], enSorted[best[k]]), most[k], true));
        Collections.sort(all, (a, b) -> a.score != b.score ? Double.compare(b.score, a.score) : a.text.compareTo(b.text));
        List<Word> out = new ArrayList<>(); java.util.Set<String> seen = new java.util.HashSet<>(); seen.add(s);
        for (Word w : all) {
            if (out.size() < max ? !seen.add(w.text.toLowerCase(Locale.ROOT)) : w.english || seen.contains(w.text.toLowerCase(Locale.ROOT))) continue;
            if (out.size() < max) { out.add(w); continue; }
            // Only English so far, and a Mongolian word is nearly as likely: it gets the last place.
            boolean only = true; for (Word o : out) only &= o.english; if (only && w.score > out.get(max - 1).score - 12) out.set(max - 1, w); break;
        }
        List<String> say = new ArrayList<>(); for (Word w : out) say.add(caseOf(typed, w.text)); return say;
    }
    /** "iPhone" keeps its own capitals. */
    static String caseOf(String typed, String word) { return word.equals(word.toLowerCase(Locale.ROOT)) ? caseLike(typed, word) : word; }
    List<String> next(String previous, int max) {
        String[] n = previous == null ? null : after.get(previous.toLowerCase(Locale.ROOT));
        return n == null ? Collections.<String>emptyList() : Arrays.asList(n).subList(0, Math.min(max, n.length));
    }

    // ---- sliding over the letters (Glide) ----

    private volatile Glide cyrillic, latin; private String[] short_ = {};
    /** Makes the ways of all words. It takes a moment, so not on the main thread; until then sliding writes nothing. */
    void slides() {
        String[] c = new String[mnSorted.length]; for (int i = 0; i < c.length; i++) c[i] = mnSorted[i].replace('щ', 'ш'); // no key of its own
        cyrillic = new Glide(c, mnScore);
        short_ = chat.keySet().stream().filter(k -> !"=".equals(chat.get(k)) && Translit.latinWord(k)).sorted().toArray(String[]::new);
        int m = mnSorted.length, e = enSorted.length; String[] l = new String[m + e + short_.length]; int[] s = new int[l.length];
        for (int i = 0; i < m; i++) { l[i] = Translit.slid(mnSorted[i]); s[i] = mnScore[i]; }
        for (int i = 0; i < e; i++) { l[m + i] = enSorted[i]; s[m + i] = enScore[i] - (int) ENGLISH; }
        for (int i = 0; i < short_.length; i++) { l[m + e + i] = short_[i]; s[m + e + i] = mn.getOrDefault(chat.get(short_[i]), 60) + 10; } // "bna"
        latin = new Glide(l, s);
    }
    boolean slidable() { return latin != null; }
    /** Words the finger may have written, most likely first. `made` turns a Mongolian word on the Latin keys into what is to be written. */
    List<String> slide(Glide.Way way, boolean english, String previous, boolean englishBefore, java.util.function.UnaryOperator<String> made, int max) {
        Glide g = english ? latin : cyrillic; if (g == null) return Collections.emptyList();
        Map<Integer, Double> follow = new HashMap<>(); int m = mnSorted.length, e = enSorted.length;
        if (previous != null && mn.containsKey(previous)) for (String w : after.getOrDefault(previous, NONE)) {
            int i = Arrays.binarySearch(mnSorted, w); if (i >= 0) follow.put(i, language(w, previous) - mnScore[i]);
        }
        List<String> out = new ArrayList<>();
        for (Glide.Found f : g.read(way, i -> follow.getOrDefault(i, 0d) + (!english || i < m || i >= m + e ? 0 : englishBefore ? CONTEXT : previous != null ? -CONTEXT : 0), max * 2)) {
            String w = !english ? mnSorted[f.word] : f.word < m ? made.apply(mnSorted[f.word]) : f.word < m + e ? enSorted[f.word - m] : made.apply("\n" + short_[f.word - m - e]);
            if (!out.contains(w) && out.size() < max) out.add(w);
        }
        return out;
    }
    /** What a chat spelling stands for: "bna" is "байна". */
    String meant(String chatWord) { return chat.get(chatWord); }
    boolean isEnglish(String w) { return en.containsKey(w.toLowerCase(Locale.ROOT)); }
    boolean isMongolian(String w) { return mn.containsKey(w.toLowerCase(Locale.ROOT)); }
}
