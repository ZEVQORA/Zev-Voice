package com.zevqora.zevvoice;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** "миний хаяг" is said, the whole address goes in. The texts stay on the phone: unlike the user's own words they are never
 *  sent to the recognizer. Same as snippets.rs and Snippets.swift: all three run shared/snippets.tsv. */
final class Snippets {
    static final int MOST = 100;
    /** Where a snippet will stand while the rest of the text gets the user's style. No text has these characters. */
    private static final char FIRST = 0xE000;
    final List<String[]> all = new ArrayList<>();

    static Snippets decode(String s) {
        Snippets x = new Snippets(); if (s != null) for (String line : s.split("\n")) { String[] p = line.split("\t", -1); if (p.length == 2) x.add(p[0], open(p[1])); } return x;
    }
    String encode() { StringBuilder b = new StringBuilder(); for (String[] p : all) b.append(p[0]).append('\t').append(shut(p[1])).append('\n'); return b.toString(); }
    private static String shut(String s) { return s.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t"); }
    private static String open(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) { char c = s.charAt(i); if (c != '\\' || i + 1 == s.length()) { b.append(c); continue; } char n = s.charAt(++i); b.append(n == 'n' ? '\n' : n == 't' ? '\t' : n); }
        return b.toString();
    }
    /** The same words again replace what they said before. */
    boolean add(String say, String write) {
        String a = say == null ? "" : say.trim().replaceAll("\\s+", " "), b = write == null ? "" : write.replace("\r", "").trim();
        if (b.isEmpty() || a.codePointCount(0, a.length()) > 60 || b.codePointCount(0, b.length()) > 1000 || !a.codePoints().anyMatch(Character::isLetterOrDigit)) return false;
        all.removeIf(p -> p[0].equalsIgnoreCase(a)); if (all.size() >= MOST) return false; all.add(new String[]{a, b}); return true;
    }

    /** Puts a mark where each snippet was said, as whole words and whatever the capitals. The longest one first. */
    String mark(String text) {
        if (text == null || all.isEmpty()) return text;
        List<Integer> order = new ArrayList<>(); for (int i = 0; i < all.size(); i++) order.add(i);
        order.sort((x, y) -> all.get(y)[0].length() - all.get(x)[0].length());
        for (int i : order) {
            StringBuilder find = new StringBuilder(); for (String w : all.get(i)[0].split(" ")) find.append(find.length() == 0 ? "" : "\\s+").append(Pattern.quote(w));
            text = Pattern.compile("(?<![\\p{L}\\p{N}])" + find + "(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(text).replaceAll(Matcher.quoteReplacement(String.valueOf((char) (FIRST + i))));
        }
        // Nothing else was said: no full stop after an address or an account number.
        String said = text.replaceAll("[^\\p{L}\\p{N}\\x{E000}-\\x{E063}]", "");
        return said.length() == 1 && said.charAt(0) >= FIRST && said.charAt(0) < FIRST + MOST ? said : text;
    }
    /** The texts themselves in place of the marks. */
    String fill(String text) {
        if (text == null || all.isEmpty()) return text;
        StringBuilder b = new StringBuilder(); for (char c : text.toCharArray()) if (c >= FIRST && c < FIRST + all.size()) b.append(all.get(c - FIRST)[1]); else b.append(c);
        return b.toString();
    }
}
