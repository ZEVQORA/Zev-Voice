package com.zevqora.zevvoice;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** "3*4500=" in the field: the answer is offered beside the keys. On the phone, exact, and only offered. Sums.swift is the same. */
final class Sums {
    private static final String NUMBER = "(?:\\d{1,3}(?:'\\d{3})+|\\d{1,12})(?:\\.\\d{1,6})?%?", SIGN = " ?[-+*/−–×÷xXхХ] ?";
    private static final Pattern ROW = Pattern.compile("(?:^|[\\s(])(" + NUMBER + "(?:" + SIGN + NUMBER + "){1,9}) ?= ?$"), PART = Pattern.compile(NUMBER + "|[-+*/−–×÷xXхХ]");
    private static final MathContext EXACT = new MathContext(34);
    private static final BigDecimal HUNDRED = new BigDecimal(100), MOST = new BigDecimal("1000000000000000");

    /** What the text before the cursor comes to, or null. */
    static String of(String before) {
        int end = before.length(); if (end < 4 || before.charAt(end - 1) != '=' && !before.endsWith("= ")) return null; // every key asks
        Matcher m = ROW.matcher(before); if (!m.find()) return null;
        List<BigDecimal> values = new ArrayList<>(); List<Character> signs = new ArrayList<>(); String row = m.group(1); Matcher p = PART.matcher(row); boolean share = false;
        while (p.find()) {
            String s = p.group(); char c = s.charAt(0);
            if (!Character.isDigit(c)) { signs.add(c == '+' ? '+' : "-−–".indexOf(c) >= 0 ? '-' : "/÷".indexOf(c) >= 0 ? '/' : '*'); continue; }
            boolean percent = s.endsWith("%"); BigDecimal v = new BigDecimal(s.replace("'", "").replace("%", "")); if (percent) v = v.divide(HUNDRED, EXACT);
            if (percent && (values.isEmpty() || "+-".indexOf(signs.get(signs.size() - 1)) >= 0)) share = true; // "150000-20%": twenty per cent of what stands before it
            values.add(v);
        }
        if (share) {
            if (values.size() != 2 || row.indexOf('%') != row.length() - 1 || "+-".indexOf(signs.get(0)) < 0) return null;
            values.set(1, values.get(0).multiply(values.get(1), EXACT));
        }
        for (String now : new String[]{"*/", "+-"}) for (int i = 0; i < signs.size(); ) {
            char s = signs.get(i); if (now.indexOf(s) < 0) { i++; continue; }
            BigDecimal a = values.get(i), b = values.remove(i + 1); signs.remove(i);
            if (s == '/' && b.signum() == 0) return null;
            values.set(i, s == '*' ? a.multiply(b, EXACT) : s == '/' ? a.divide(b, EXACT) : s == '+' ? a.add(b, EXACT) : a.subtract(b, EXACT));
        }
        BigDecimal v = values.get(0).setScale(4, RoundingMode.HALF_EVEN); if (v.abs().compareTo(MOST) >= 0) return null;
        String out = v.signum() == 0 ? "0" : v.stripTrailingZeros().toPlainString();
        return row.indexOf('\'') < 0 ? out : group(out);
    }
    /** 31800: "31'800", when that is how they wrote the others. */
    private static String group(String n) {
        int dot = n.indexOf('.'), end = dot < 0 ? n.length() : dot, start = n.startsWith("-") ? 1 : 0; StringBuilder b = new StringBuilder(n);
        for (int i = end - 3; i > start; i -= 3) b.insert(i, '\'');
        return b.toString();
    }
}
