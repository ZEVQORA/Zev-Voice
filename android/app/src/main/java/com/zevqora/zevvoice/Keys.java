package com.zevqora.zevvoice;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Key positions and long-press letters. Pure Java, so geometry is tested without a phone. */
final class Keys {
    private Keys() {}
    enum Page { MN, EN, NUMBERS, MORE, EMOJI }
    enum Kind { TEXT, SHIFT, DELETE, SPACE, RETURN, PAGE, LANGUAGE, EMOJI }

    static final class Key {
        final Kind kind; final String text; final String[] more;
        /** Touch area; keys share borders, so no tap falls between two keys. */
        float left, top, right, bottom;
        /** Room at the sides that types this key but is not drawn. */
        float before, after;
        Key(Kind kind, String text, String more) { this.kind = kind; this.text = text; this.more = more.isEmpty() ? new String[0] : more.split(" "); }
        boolean has(float x, float y) { return x >= left && x < right && y >= top && y < bottom; }
        float width() { return right - left; }
        float seen() { return right - after - left - before; }
        String shown(boolean upper) { return upper ? text.toUpperCase(Locale.ROOT) : text; }
    }

    static final String[] MN = {"фцужэнгшүзкъ","йыбөахролдпе","ячёсмитьвю"};
    static final String[] EN = {"qwertyuiop","asdfghjkl","zxcvbnm"};
    private static final String[] NUMBERS = {"1234567890","-/:;()₮&@\"",".,?!'"};
    private static final String[] MORE = {"[]{}#%^*+=","_\\|~<>$€£•",".,?!'"};
    /** Pages of emoji and signs, three rows each: shared/emoji.tsv, those for the user's age. One page until that is read. */
    static String[][] EMOJI = {{"😂 😊 😍 😅 😭 👍 🙏 🎉", "❤️ 🔥 👏 💪 😎 🤔 🙄 😴", "✅ 💯 👌 👋 🎂 🌹 ☕"}};
    /** `drawn`: whether this phone has a picture for it. An older one leaves the newer emoji out. */
    static String[][] pages(java.io.Reader from, int age, java.util.function.Predicate<String> drawn) throws java.io.IOException {
        List<String[]> out = new ArrayList<>(); java.io.BufferedReader in = new java.io.BufferedReader(from);
        for (String line; (line = in.readLine()) != null; ) {
            String[] p = line.split("\t"); if (line.startsWith("#") || p.length != 4 || !p[0].equals("*") && !p[0].contains(String.valueOf(age))) continue;
            String[] rows = new String[3]; boolean any = true;
            for (int r = 0; r < 3; r++) { StringBuilder b = new StringBuilder(); for (String s : p[r + 1].split(" ")) if (drawn.test(s)) b.append(b.length() == 0 ? "" : " ").append(s); rows[r] = b.toString(); any &= b.length() > 0; }
            if (any) out.add(rows);
        }
        return out.isEmpty() ? EMOJI : out.toArray(new String[0][]);
    }
    /** Long press: letter, then the choices. щ has no key of its own; it is only in a few loanwords. */
    static final String[] LONG = {"ш щ","е ё","ь ъ","у ү","о ө","ү у","ө о","и й",
            "q 1","w 2","e 3 é","r 4","t 5","y 6","u 7 ü ү","i 8","o 9 ö ө","p 0","a á","s ş","c ç","n ñ",
            ". , ? ! … :","? ¿","! ¡","- – —","' ’ ‘","\" « » “ ”","₮ $ € ¥","0 °"};

    /** Whose keyboard it looks and is laid out like. */
    static final int ZEV = 0, IPHONE = 1, SAMSUNG = 2;
    private static final String DIGITS = "1234567890";
    private static final String[] SAMSUNG_NUMBERS = {DIGITS,"+×÷=/_<>[]","!@#₮%^&*()","-'\":;,?"}, SAMSUNG_MORE = {DIGITS,"`~\\|{}€£¥$","°•○●□■♤♡◇♧","☆▪¤《》¡¿"};

    static List<Key> layout(Page page, int set, float width, float top, float rowHeight) { return layout(page, set, width, top, rowHeight, ZEV); }
    /** `rowHeight` is that of four rows; more rows share the same room. */
    static List<Key> layout(Page page, int set, float width, float top, float rowHeight, int make) {
        List<Key> out = new ArrayList<>(); boolean samsung = make == SAMSUNG, letters = page == Page.MN || page == Page.EN;
        if (page == Page.EMOJI) return emoji(set, width, top, rowHeight);
        String[] own = page == Page.MN ? MN : EN, rows = letters ? samsung ? new String[]{DIGITS, own[0], own[1], own[2]} : own : page == Page.NUMBERS ? samsung ? SAMSUNG_NUMBERS : NUMBERS : samsung ? SAMSUNG_MORE : MORE;
        int end = rows.length - 1; float h = rowHeight * 4 / (rows.length + 1);
        // Mongolian has ten letters beside shift and delete, so twelve keys make a full row and every letter is as wide as the others.
        float unit = page == Page.MN ? width / 12 : width / 10;
        for (int r = 0; r <= end; r++) {
            String row = rows[r]; int n = row.length(); boolean last = r == end, digits = samsung && r == 0;
            float side = last ? Math.max(unit, (width - n * (letters ? unit : samsung ? unit : unit * 1.4f)) / 2) : 0;
            float each = last ? (width - 2 * side) / n : digits ? width / 10 : unit, x = last ? side : (width - each * n) / 2;
            if (last) add(out, letters ? new Key(Kind.SHIFT, "⇧", "") : new Key(Kind.PAGE, page == Page.NUMBERS ? "#+=" : "123", ""), 0, side, top, r, h);
            for (int i = 0; i < n; i++) {
                String t = row.substring(i, i + 1); Key k = new Key(Kind.TEXT, t, digits ? "" : more(t));
                // The outer keys of a short row take the empty margin when touched, but look like the others.
                boolean first = !last && i == 0, final_ = !last && i == n - 1; k.before = first ? x : 0; k.after = final_ ? x : 0;
                add(out, k, first ? 0 : x + i * each, final_ ? width : x + (i + 1) * each, top, r, h);
            }
            if (last) add(out, new Key(Kind.DELETE, "⌫", ""), width - side, width, top, r, h);
        }
        Key pages = new Key(Kind.PAGE, letters ? "123" : "АБВ", ""), language = new Key(Kind.LANGUAGE, "🌐", ""), smile = new Key(Kind.EMOJI, "😊", ""), space = new Key(Kind.SPACE, " ", ""), dot = new Key(Kind.TEXT, ".", more(".")), enter = new Key(Kind.RETURN, "\n", "");
        if (make == IPHONE) row(out, new Key[]{pages, smile, language, space, enter}, new float[]{.125f, .115f, .115f, .42f, .225f}, width, top, rows.length, h);
        else if (samsung) row(out, new Key[]{pages, smile, language, new Key(Kind.TEXT, ",", more(",")), space, dot, enter}, new float[]{.14f, .1f, .11f, .09f, .33f, .09f, .14f}, width, top, rows.length, h);
        else row(out, new Key[]{pages, language, smile, space, dot, enter}, new float[]{.13f, .11f, .1f, .4f, .09f, .17f}, width, top, rows.length, h);
        return out;
    }
    static final int SPLIT = 1, LEFT = 2, RIGHT = 3;
    /** Moves a finished layout: two halves for two thumbs, or everything towards one hand. Touches in the gap go to the nearest key. */
    static List<Key> arrange(List<Key> keys, int how, float width) {
        List<Key> out = new ArrayList<>(); float k = how == SPLIT ? .82f : .8f, gap = width * (1 - k), middle = width / 2;
        for (Key a : keys) {
            if (how == SPLIT && a.kind == Kind.SPACE) { // one under each thumb
                add2(out, a, a.left * k, middle * k); add2(out, a, middle * k + gap, a.right * k + gap); continue;
            }
            float shift = how == RIGHT || how == SPLIT && (a.left + a.right) / 2 > middle ? gap : 0;
            add2(out, a, a.left * k + shift, a.right * k + shift);
        }
        return out;
    }
    private static void add2(List<Key> out, Key from, float left, float right) {
        Key k = new Key(from.kind, from.text, String.join(" ", from.more)); k.left = left; k.right = right; k.top = from.top; k.bottom = from.bottom; float s = (right - left) / from.width(); k.before = from.before * s; k.after = from.after * s; out.add(k);
    }
    private static List<Key> emoji(int set, float width, float top, float h) {
        List<Key> out = new ArrayList<>();
        for (int r = 0; r < 3; r++) {
            String[] row = EMOJI[set % EMOJI.length][r].split(" "); int most = 1; for (String x : EMOJI[set % EMOJI.length]) most = Math.max(most, x.split(" ").length); float each = width / (r == 2 ? row.length + 1 : Math.max(row.length, Math.min(most, 8)));
            for (int i = 0; i < row.length; i++) add(out, new Key(Kind.TEXT, row[i], ""), i * each, (i + 1) * each, top, r, h);
            if (r == 2) add(out, new Key(Kind.DELETE, "⌫", ""), row.length * each, width, top, r, h);
        }
        row(out, new Key[]{new Key(Kind.PAGE, "АБВ", ""), new Key(Kind.EMOJI, "‹", ""), new Key(Kind.SPACE, " ", ""), new Key(Kind.EMOJI, "›", ""), new Key(Kind.RETURN, "\n", "")},
                new float[]{.13f, .13f, .44f, .13f, .17f}, width, top, 3, h);
        return out;
    }
    private static void row(List<Key> out, Key[] keys, float[] share, float width, float top, int row, float h) {
        float x = 0;
        for (int i = 0; i < keys.length; i++) { float end = i == keys.length - 1 ? width : x + share[i] * width; add(out, keys[i], x, end, top, row, h); x = end; }
    }
    private static void add(List<Key> out, Key k, float a, float b, float top, int row, float h) {
        k.left = a; k.right = b; k.top = top + row * h; k.bottom = k.top + h; out.add(k);
    }
    static String more(String t) {
        for (String l : LONG) if (l.startsWith(t + " ")) return l.substring(2);
        return "";
    }
    /** Key at a point; a touch just outside goes to the nearest one. */
    static Key at(List<Key> keys, float x, float y) {
        Key best = null; float d = Float.MAX_VALUE;
        for (Key k : keys) {
            if (k.has(x, y)) return k;
            float dx = Math.max(0, Math.max(k.left - x, x - k.right)), dy = Math.max(0, Math.max(k.top - y, y - k.bottom));
            if (dx * dx + dy * dy < d) { d = dx * dx + dy * dy; best = k; }
        }
        return best;
    }
}
