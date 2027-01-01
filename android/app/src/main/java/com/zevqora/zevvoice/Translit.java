package com.zevqora.zevvoice;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Mongolian Cyrillic <-> the Latin spelling people type in chats ("bi margaash ochno").
 * Pure Java, offline, no Android classes. The Swift port in ios/ must stay in step: both run shared/translit.tsv.
 *
 * Every Cyrillic unit has the Latin spellings people use, each with a cost. A typed word is aligned
 * against dictionary words; the cheapest alignment weighed against how common the word is wins.
 */
final class Translit {
    private Translit() {}

    /** Cyrillic unit -> {latin, cost in tenths}. The first spelling is the default when writing Latin. */
    static final Map<String, String[]> UNITS = new HashMap<>();
    private static void unit(String cyr, String... spellings) { UNITS.put(cyr, spellings); }
    static {
        unit("а", "a", "0"); unit("аа", "aa", "0", "a", "4", "", "14");
        unit("э", "e", "0", "a", "14"); unit("ээ", "ee", "0", "e", "4", "", "14");
        unit("о", "o", "0", "u", "10"); unit("оо", "oo", "0", "o", "4", "u", "14");
        unit("у", "u", "0", "v", "8", "o", "12"); unit("уу", "uu", "0", "u", "4", "vv", "8", "v", "10");
        unit("ө", "u", "3", "o", "3", "ö", "0", "v", "8"); unit("өө", "uu", "3", "oo", "3", "öö", "0", "u", "7", "o", "7", "ö", "4");
        unit("ү", "u", "0", "v", "3", "ü", "0", "y", "7", "e", "14"); unit("үү", "uu", "0", "u", "4", "vv", "3", "v", "6", "üü", "0", "ü", "4");
        unit("и", "i", "0", "y", "10"); unit("ий", "ii", "0", "i", "3", "y", "5", "iy", "4", "ee", "14");
        unit("ы", "y", "2", "ii", "2", "i", "4", "yi", "5"); unit("й", "i", "0", "y", "2", "", "6");
        unit("ь", "i", "3", "", "1", "y", "6"); unit("ъ", "", "0", "i", "4");
        unit("я", "ya", "0", "ia", "5", "y", "8", "a", "12", "i", "10"); unit("яа", "yaa", "0", "ya", "3");
        unit("ё", "yo", "0", "yu", "7", "io", "5", "o", "12"); unit("ёо", "yoo", "0", "yo", "3");
        unit("ю", "yu", "0", "yo", "8", "iu", "6", "u", "10"); unit("юу", "yuu", "0", "yu", "3", "yo", "9");
        unit("е", "ye", "2", "yu", "3", "yo", "4", "e", "3", "y", "8"); unit("еэ", "yee", "0", "ye", "3");
        unit("ж", "j", "0", "zh", "4", "g", "13"); unit("з", "z", "0", "dz", "4", "j", "12");
        unit("ц", "ts", "0", "c", "2", "tz", "4", "s", "12"); unit("ч", "ch", "0", "c", "5", "q", "7");
        unit("ш", "sh", "0", "s", "7", "w", "7"); unit("щ", "sh", "2", "shch", "0");
        unit("х", "h", "0", "kh", "0", "x", "2", "k", "9"); unit("к", "k", "0", "c", "6");
        unit("в", "v", "0", "w", "1", "b", "8"); unit("б", "b", "0", "v", "12"); unit("ф", "f", "0", "ph", "4", "p", "8");
        unit("г", "g", "0"); unit("д", "d", "0"); unit("л", "l", "0"); unit("м", "m", "0"); unit("н", "n", "0");
        unit("п", "p", "0"); unit("р", "r", "0"); unit("с", "s", "0"); unit("т", "t", "0");
    }
    private static final String VOWELS = "аэиоуөүяёюеыйьъ";
    private static final double DROP_VOWEL = 11, SUBSTITUTE = 26, EXTRA = 22, MISSING = 24;

    static boolean cyrillic(char c) { return c >= 'а' && c <= 'я' || c >= 'А' && c <= 'Я' || "ёөүЁӨҮ".indexOf(c) >= 0; }
    static boolean hasCyrillic(String s) { for (int i = 0; i < s.length(); i++) if (cyrillic(s.charAt(i))) return true; return false; }
    static boolean latinWord(String s) {
        if (s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = Character.toLowerCase(s.charAt(i));
            if (!(c >= 'a' && c <= 'z' || c == 'ö' || c == 'ü')) return false;
        }
        return true;
    }

    // ---- consonant skeletons: spelling variants of one word share a key ----

    static String keyOfCyrillic(String w) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < w.length(); i++) {
            char c = w.charAt(i), k;
            if (VOWELS.indexOf(c) >= 0) continue;
            switch (c) {
                case 'ц': case 'ч': k = 'c'; break;
                case 'ш': case 'щ': case 'с': k = 's'; break;
                case 'х': k = 'h'; break;
                case 'б': case 'в': k = 'v'; break;
                case 'ж': case 'з': k = 'j'; break;
                default: int at = "гдлмнпртфк".indexOf(c); if (at < 0) return ""; k = "gdlmnprtfk".charAt(at);
            }
            b.append(k);
        }
        return b.toString();
    }

    /** All plausible keys: v may be ү or в, k may be х, w may be ш, c may be к, and a cluster like "ts" is ц or т+с. */
    static List<String> keysOfLatin(String s) {
        List<String> keys = new ArrayList<>(); keys.add("");
        for (int i = 0; i < s.length(); i++) {
            String next = s.substring(i);
            String[] options; int len = 1;
            if (next.startsWith("kh")) { options = new String[]{"h"}; len = 2; }
            else if (next.startsWith("sh")) { options = new String[]{"s", "sh"}; len = 2; }
            else if (next.startsWith("ch")) { options = new String[]{"c"}; len = 2; }
            else if (next.startsWith("ts") || next.startsWith("tz")) { options = new String[]{"c", "ts"}; len = 2; }
            else if (next.startsWith("zh") || next.startsWith("dz")) { options = new String[]{"j"}; len = 2; }
            else switch (s.charAt(i)) {
                case 'a': case 'e': case 'i': case 'o': case 'u': case 'y': case 'ö': case 'ü': options = new String[]{""}; break;
                case 'v': options = new String[]{"v", ""}; break;
                case 'w': options = new String[]{"v", "s"}; break;
                case 'b': options = new String[]{"v"}; break;
                case 'c': options = new String[]{"c", "k"}; break;
                case 'q': options = new String[]{"c"}; break;
                case 'z': case 'j': options = new String[]{"j"}; break;
                case 'x': options = new String[]{"h"}; break;
                case 'k': options = new String[]{"k", "h"}; break;
                default: options = new String[]{s.substring(i, i + 1)};
            }
            List<String> grown = new ArrayList<>();
            for (String k : keys) for (String o : options) if (grown.size() < 24) grown.add(k + o);
            keys = grown; i += len - 1;
        }
        return keys;
    }

    // ---- alignment ----

    /** Units of a Cyrillic word: long vowels stay together so "aa" and "a" both fit. */
    static List<String> units(String w) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < w.length(); i++) {
            if (i + 1 < w.length() && UNITS.containsKey(w.substring(i, i + 2))) { out.add(w.substring(i, i + 2)); i++; }
            else out.add(w.substring(i, i + 1));
        }
        return out;
    }

    /** Lowest cost of reading `latin` as `word`; `limit` stops early. Tenths, so 10 = one common shortcut. */
    static double cost(String latin, String word, Style style, double limit) {
        List<String> units = units(word); int m = latin.length(), n = units.size();
        double[] row = new double[m + 1], next = new double[m + 1]; Arrays.fill(row, 1e9); row[0] = 0;
        for (int i = 0; ; i++) {
            String u = i == n ? null : units.get(i); String[] sp = u == null ? null : UNITS.get(u); double[] ease = u == null || style == null ? null : style.eases(u);
            double best = 1e9, miss = u == null ? 0 : VOWELS.indexOf(u.charAt(0)) >= 0 ? (i == 0 ? 20 : DROP_VOWEL) : MISSING;
            Arrays.fill(next, 1e9);
            for (int j = 0; j <= m; j++) {
                double here = row[j];
                if (here >= 1e9) continue;
                if (j < m) row[j + 1] = Math.min(row[j + 1], here + (j > 0 && latin.charAt(j) == latin.charAt(j - 1) ? 8 : EXTRA));
                best = Math.min(best, here);
                if (u == null) continue;
                if (sp != null) for (int k = 0; k < sp.length; k += 2) {
                    if (!latin.startsWith(sp[k], j)) continue;
                    int to = j + sp[k].length(); double c = here + weight(sp[k + 1]) * (ease == null ? 1 : ease[k / 2]);
                    if (c < next[to]) next[to] = c;
                }
                if (here + miss < next[j]) next[j] = here + miss;
                if (j < m && here + SUBSTITUTE < next[j + 1]) next[j + 1] = here + SUBSTITUTE;
            }
            if (best > limit) return 1e9;
            if (u == null) return row[m];
            double[] old = row; row = next; next = old;
        }
    }
    private static int weight(String s) { int n = 0; for (int i = 0; i < s.length(); i++) n = 10 * n + s.charAt(i) - '0'; return n; }

    /** The same, also telling which spelling each unit got (null = typo). Used only while learning. */
    static double align(String latin, List<String> units, String[] used) {
        int m = latin.length(), n = units.size();
        double[][] d = new double[n + 1][m + 1];
        String[][] how = new String[n + 1][m + 1];
        for (double[] row : d) Arrays.fill(row, 1e9);
        d[0][0] = 0;
        for (int i = 0; i <= n; i++) {
            for (int j = 0; j <= m; j++) {
                double here = d[i][j];
                if (here >= 1e9) continue;
                if (j < m) {
                    boolean doubled = j > 0 && latin.charAt(j) == latin.charAt(j - 1);
                    if (here + (doubled ? 8 : EXTRA) < d[i][j + 1]) { d[i][j + 1] = here + (doubled ? 8 : EXTRA); how[i][j + 1] = "+"; }
                }
                if (i == n) continue;
                String u = units.get(i); String[] sp = UNITS.get(u);
                if (sp != null) for (int k = 0; k < sp.length; k += 2) {
                    String s = sp[k];
                    if (!latin.startsWith(s, j)) continue;
                    double c = here + Integer.parseInt(sp[k + 1]);
                    if (c < d[i + 1][j + s.length()]) { d[i + 1][j + s.length()] = c; how[i + 1][j + s.length()] = "=" + s; }
                }
                boolean vowel = VOWELS.indexOf(u.charAt(0)) >= 0;
                double miss = here + (vowel ? (i == 0 ? 20 : DROP_VOWEL) : MISSING);
                if (miss < d[i + 1][j]) { d[i + 1][j] = miss; how[i + 1][j] = "="; }
                if (j < m && here + SUBSTITUTE < d[i + 1][j + 1]) { d[i + 1][j + 1] = here + SUBSTITUTE; how[i + 1][j + 1] = "?"; }
            }
        }
        for (int i = n, j = m; i > 0 || j > 0; ) {
            String h = how[i][j];
            if (h == null) break;
            if (h.equals("+")) j--;
            else if (h.equals("?")) { i--; j--; used[i] = null; }
            else { i--; used[i] = h.substring(1); j -= h.length() - 1; }
        }
        return d[n][m];
    }

    // ---- words outside the dictionary: letter by letter with vowel harmony ----

    static String byRule(String latin) {
        String s = latin.toLowerCase(Locale.ROOT);
        boolean front = s.matches(".*[eöü].*") && !s.matches(".*a.*");
        StringBuilder b = new StringBuilder();
        String[][] map = {{"shch","щ"},{"kh","х"},{"sh","ш"},{"ch","ч"},{"ts","ц"},{"tz","ц"},{"zh","ж"},{"dz","з"},{"ya","я"},{"yo","ё"},
                {"yu","ю"},{"ye","е"},{"ii","ий"},{"a","а"},{"b","б"},{"c","ц"},{"d","д"},{"e","э"},{"f","ф"},{"g","г"},{"h","х"},{"i","и"},{"j","ж"},
                {"k","к"},{"l","л"},{"m","м"},{"n","н"},{"p","п"},{"q","ч"},{"r","р"},{"s","с"},{"t","т"},{"v","в"},{"w","в"},{"x","х"},{"y","й"},{"z","з"},{"ö","ө"},{"ü","ү"}};
        outer:
        for (int i = 0; i < s.length(); ) {
            char c = s.charAt(i);
            if (c == 'o') { b.append(front ? 'ө' : 'о'); i++; continue; }
            if (c == 'u') { b.append(front ? 'ү' : 'у'); i++; continue; }
            if (c == 'i' && i > 0 && "aeouöü".indexOf(s.charAt(i - 1)) >= 0) { b.append('й'); i++; continue; }
            for (String[] r : map) if (s.startsWith(r[0], i)) { b.append(r[1]); i += r[0].length(); continue outer; }
            b.append(c); i++;
        }
        return b.toString();
    }

    // ---- Cyrillic -> Latin in the user's own spelling ----

    /** Cyrillic -> the English word it is, shared/english.tsv: "сервер" is written "server" in Latin letters. Set once, with the word list. */
    static volatile Map<String, String> english = new HashMap<>();
    /** English words with capitals of their own: "iphone" is written "iPhone". */
    static volatile Map<String, String> proper = new HashMap<>();
    /** The English words known by their sound, shared/sounds.tsv. Null until they are read. */
    static volatile Sounds sounds;
    private static final java.util.Set<String> ENDINGS = new java.util.HashSet<>(Arrays.asList(("ууд үүд нууд нүүд чууд чүүд ийн ын йн ийг ыг йг г н д т ад эд од өд ат эт от өт ас эс ос өс аас ээс оос өөс гаас гээс гоос гөөс "
            + "аар ээр оор өөр гаар гээр гоор гөөр тай тэй той гүй руу рүү луу лүү аа ээ оо өө гаа гээ гоо гөө хан хэн хон ч ийнх ынх").split(" ")));

    /** Mongolian endings, at most three after each other ("ууд" + "аас" + "аа"), or a verb made of the word ("тест" + "лэх"). */
    static boolean endings(String rest, int most) {
        if (rest.isEmpty() || most == 3 && rest.length() > 2 && rest.charAt(0) == 'л' && VOWELS.indexOf(rest.charAt(1)) >= 0) return true;
        if (most > 0) for (int i = Math.min(4, rest.length()); i > 0; i--) if (ENDINGS.contains(rest.substring(0, i)) && endings(rest.substring(i), most - 1)) return true;
        return false;
    }
    /** "site" + "iin" is hard to read, so people leave a space after a vowel: "site iin", but "serveriin", "sited". So is
     *  "waitlistd": a "d" or "t" after two consonants stands apart. */
    private static String join(String word, String ending) {
        if (ending.isEmpty()) return word;
        int n = word.length(); char a = ending.charAt(0), z = Character.toLowerCase(word.charAt(n - 1)), y = n > 1 ? Character.toLowerCase(word.charAt(n - 2)) : 'a';
        boolean apart = vowel(z) ? vowel(a) : (a == 'd' || a == 't') && (z == 'd' || z == 't' || !vowel(y));
        return apart ? word + " " + ending : word + ending;
    }
    private static boolean vowel(char c) { return "aeiouy".indexOf(c) >= 0; }
    /** An ending behind an English word. The vowel before a "d" is only there to say it: "листэд" is "list d". */
    private static String behind(String word, String ending, Style style) {
        boolean said = ending.length() == 2 && "аэоө".indexOf(ending.charAt(0)) >= 0 && "дт".indexOf(ending.charAt(1)) >= 0;
        return join(word, letters(said ? ending.substring(1) : ending, style));
    }
    /** Letter by letter, as most people spell it: counted in public Mongolian text in Latin letters, docs/latin.md. */
    private static String letters(String word, Style style) { return letters(word, style, ""); }
    /** The letters people spell in different ways. */
    static final String HABITS = "өүухцчв";
    /** `habits`: how the beginning of the same word was spelled, "өu хkh ". */
    static String letters(String word, Style style, String habits) {
        StringBuilder w = new StringBuilder(); List<String> units = units(word);
        for (int i = 0; i < units.size(); i++) {
            String u = units.get(i);
            if (u.equals("ь") && i + 1 < units.size() && "яёю".indexOf(units.get(i + 1).charAt(0)) >= 0) continue; // "тавья" is "tavya"
            if (u.equals("е") && i > 0 && units.get(i - 1).equals("ээ")) { w.append("ye"); continue; } // "нээе" is "neeye"
            int h = habits.lastIndexOf(u.charAt(0));
            if (h >= 0) { String as = habits.substring(h + 1, habits.indexOf(' ', h)); w.append(as).append(u.length() == 2 ? as : ""); continue; }
            w.append(style == null ? standard(u) : style.write(u));
        }
        return w.toString();
    }
    private static String word(String lower, boolean name, Style style) {
        String own = style == null ? null : style.spelling(lower); if (own != null) return own;
        for (int i = lower.length(); i > 1; i--) {
            String e = english.get(lower.substring(0, i));
            if (e == null || !endings(lower.substring(i), 3)) continue;
            return behind(e, lower.substring(i), style);
        }
        String[] heard = sounds == null ? null : sounds.one(lower, name);
        return heard != null ? behind(heard[0], heard[1], style) : letters(lower, style);
    }

    static String toLatin(String text, Style style) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); ) {
            if (!cyrillic(text.charAt(i))) { out.append(text.charAt(i++)); continue; }
            int j = i, n = out.length();
            while (j < text.length() && cyrillic(text.charAt(j))) j++;
            String word = text.substring(i, j), lower = word.toLowerCase(Locale.ROOT); i = j;
            if (n > 2 && out.charAt(n - 1) == '-' && out.charAt(n - 2) >= 'a' && out.charAt(n - 2) <= 'z' && endings(lower, 3)) { // "sprint-ийн" is "sprintiin", "API-ийн" keeps its line
                int from = Math.max(0, n - 3); String before = out.substring(from, n - 1); out.setLength(from); out.append(behind(before, lower, style)); continue;
            }
            String w = null;
            if (sounds != null && j + 1 < text.length() && text.charAt(j) == ' ' && cyrillic(text.charAt(j + 1))) { // "вэйт лист" is "waitlist"
                int k = j + 1; while (k < text.length() && cyrillic(text.charAt(k))) k++;
                String[] both = sounds.two(lower, text.substring(j + 1, k).toLowerCase(Locale.ROOT));
                if (both != null) { w = behind(both[0], both[1], style); i = k; }
            }
            if (w == null) w = word(lower, Character.isUpperCase(word.charAt(0)) && inside(text, j - word.length()), style);
            if (word.length() > 1 && word.equals(word.toUpperCase(Locale.ROOT))) out.append(w.toUpperCase(Locale.ROOT));
            else if (Character.isUpperCase(word.charAt(0)) && w.equals(w.toLowerCase(Locale.ROOT))) out.append(w.substring(0, 1).toUpperCase(Locale.ROOT)).append(w.substring(1));
            else out.append(w);
        }
        return out.toString();
    }
    /** Not at the beginning of a sentence. */
    private static boolean inside(String text, int at) { while (at > 0 && " \"'«(".indexOf(text.charAt(at - 1)) >= 0) at--; return at > 0 && ".!?\n".indexOf(text.charAt(at - 1)) < 0; }
    /** What a finger slides for a word on the Latin keys: its letters, ө as u, never an English word. */
    static String slid(String word) { return letters(word.replace('ө', 'ү'), null); }

    static String standard(String unit) {
        switch (unit) { case "ө": return "o"; case "өө": return "oo"; case "ы": return "ii"; case "е": return "e"; case "еэ": return "ee"; case "яа": return "ya"; case "юу": return "yu"; case "щ": return "sh"; case "ь": return "i"; default: }
        String[] sp = UNITS.get(unit);
        return sp == null ? unit : sp[0];
    }
}
