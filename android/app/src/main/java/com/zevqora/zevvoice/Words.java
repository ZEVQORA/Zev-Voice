package com.zevqora.zevvoice;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The user's own names and terms: what is heard, and how this user writes it. Same as style.rs and Words.swift. */
final class Words {
    static final int MOST = 200;
    final List<String[]> pairs = new ArrayList<>();

    static Words decode(String s) {
        Words w = new Words(); if (s != null) for (String line : s.split("\n")) { String[] p = line.split("\t", -1); if (p.length == 2) w.add(p[0], p[1]); } return w;
    }
    String encode() { StringBuilder b = new StringBuilder(); for (String[] p : pairs) b.append(p[0]).append('\t').append(p[1]).append('\n'); return b.toString(); }
    /** The same word again replaces what it said before. */
    boolean add(String heard, String write) {
        String a = clean(heard), b = clean(write); if (b.isEmpty()) return false; if (a.isEmpty()) a = b;
        if (a.length() > 100 || b.length() > 200) return false; String key = a;
        pairs.removeIf(p -> p[0].equalsIgnoreCase(key)); if (pairs.size() >= MOST) return false; pairs.add(new String[]{a, b}); return true;
    }
    private static String clean(String s) { return s == null ? "" : s.trim().replaceAll("\\s+", " "); }

    /** Whole words only, whatever the capitals. */
    String apply(String text) {
        if (text == null) return null;
        for (String[] p : pairs) if (!p[0].equals(p[1]))
            text = Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(p[0]) + "(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(text).replaceAll(Matcher.quoteReplacement(p[1]));
        return text;
    }
    /** A hint for the recognizer, one a line. Long replacements are no words. */
    String names() {
        Set<String> all = new LinkedHashSet<>(); for (String[] p : pairs) if (p[1].codePointCount(0, p[1].length()) <= 60 && all.size() < 100) all.add(p[1]);
        return String.join("\n", all);
    }
}
