package com.zevqora.zevvoice;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Key positions and long-press letters. Pure Java, so geometry is tested without a phone. */
final class Keys {
    private Keys() {}
    enum Page { MN, EN, NUMBERS, MORE, EMOJI }
    /** An address needs a sign that the letters do not have: @ or /, beside the space bar. */
    enum Field { TEXT, EMAIL, WEB }
    enum Kind { TEXT, SHIFT, DELETE, SPACE, RETURN, PAGE, LANGUAGE, EMOJI }

    static final class Key {
        final Kind kind; final String text; final String[] more;
        /** Touch area; keys share borders, so no tap falls between two keys. */
        float left, top, right, bottom;
        /** Room at the sides that types this key but is not drawn. */
        float before, after;
        Key(Kind kind, String text, String more) { this.kind = kind; this.text = text; this.more = more.isEmpty() ? new String[0] : more.split(" "); }
        /** Where an emoji is drawn, when its row is half out of sight. */
        float mid;
        boolean has(float x, float y) { return x >= left && x < right && y >= top && y < bottom; }
        float width() { return right - left; }
        float seen() { return right - after - left - before; }
        String shown(boolean upper) { return upper ? text.toUpperCase(Locale.ROOT) : text; }
    }

    static final String[] MN = {"фцужэнгшүзкъ","йыбөахролдпе","ячёсмитьвю"};
    static final String[] EN = {"qwertyuiop","asdfghjkl","zxcvbnm"};
    private static final String[] NUMBERS = {"1234567890","-/:;()₮&@\"",".,?!'"};
    private static final String[] MORE = {"[]{}#%^*+=","_\\|~<>$€£•",".,?!'"};
    /** What stands under each key at the bottom of the emoji page: what was used last, the groups of shared/emoji.tsv, and signs put together. */
    static final String[] GROUPS = {"start", "people", "nature", "food", "sport", "travel", "things", "symbols", "flags", "signs"}, ICONS = {"🕘", "😀", "🐻", "🍔", "⚽", "🚗", "💡", "❤️", "🏁", "✦"};
    /** For TalkBack. */
    static final String[] SAID = {"Сүүлд хэрэглэсэн", "Царай, хүн", "Амьтан, байгаль", "Хоол, унд", "Спорт, баяр", "Аялал, газар", "Эд зүйл", "Тэмдэгт", "Далбаа", "Чимэг тэмдэг"};
    static final int SIGNS = 9;
    static String[][] EMOJI = new String[GROUPS.length][0];
    /** `drawn`: whether this phone has a picture for it. An older one leaves the newer emoji out. */
    static String[][] pages(java.io.Reader from, int age, java.util.function.Predicate<String> drawn) throws java.io.IOException {
        List<List<String>> out = new ArrayList<>(); for (String g : GROUPS) out.add(new ArrayList<>());
        java.io.BufferedReader in = new java.io.BufferedReader(from);
        for (String line; (line = in.readLine()) != null; ) {
            String[] p = line.split("\t"); int g = line.startsWith("#") || p.length != 3 ? -1 : java.util.Arrays.asList(GROUPS).indexOf(p[0]);
            if (g >= 0 && (p[1].equals("*") || p[1].contains(String.valueOf(age)))) for (String s : p[2].split(" ")) if (drawn.test(s)) out.get(g).add(s);
        }
        String[][] all = new String[out.size()][]; for (int g = 0; g < all.length; g++) all[g] = out.get(g).toArray(new String[0]); return all;
    }
    static final int RECENT = 32;
    /** The newest first, each once. `used` is what was used, `start` fills up. */
    static String[] recent(List<String> used, String[] start) {
        java.util.LinkedHashSet<String> all = new java.util.LinkedHashSet<>(used); java.util.Collections.addAll(all, start); List<String> l = new ArrayList<>(all); return l.subList(0, Math.min(RECENT, l.size())).toArray(new String[0]);
    }
    /** Long press: letter, then the choices. щ has no key of its own; it is only in a few loanwords. */
    static final String[] LONG = {"ф 1","ц 2","у ү 3","ж 4","э 5","н 6","г 7","ш щ 8","ү у 9","з 0","е ё","ь ъ","о ө","ө о","и й",
            "q 1","w 2","e 3 é","r 4","t 5","y 6","u 7 ü ү","i 8","o 9 ö ө","p 0","a á","s ş","c ç","n ñ",
            ". , ? ! … :","? ¿","! ¡","- – —","' ’ ‘","\" « » “ ”","₮ $ € ¥","0 °"};

    /** Whose keyboard it looks and is laid out like. */
    static final int ZEV = 0, IPHONE = 1, SAMSUNG = 2;
    private static final String DIGITS = "1234567890";
    private static final String[] SAMSUNG_NUMBERS = {DIGITS,"+×÷=/_<>[]","!@#₮%^&*()","-'\":;,?"}, SAMSUNG_MORE = {DIGITS,"`~\\|{}€£¥$","°•○●□■♤♡◇♧","☆▪¤《》¡¿"};

    static List<Key> layout(Page page, int set, float width, float top, float rowHeight) { return layout(page, set, width, top, rowHeight, ZEV, Field.TEXT); }
    /** `rowHeight` is that of four rows; more rows share the same room. */
    static List<Key> layout(Page page, int set, float width, float top, float rowHeight, int make, Field field) {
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
        Key sign = !letters || field == Field.TEXT ? null : new Key(Kind.TEXT, field == Field.EMAIL ? "@" : "/", "");
        if (make == IPHONE && sign != null) row(out, new Key[]{pages, smile, language, space, sign, dot, enter}, new float[]{.125f, .115f, .115f, .24f, .09f, .09f, .225f}, width, top, rows.length, h);
        else if (make == IPHONE) row(out, new Key[]{pages, smile, language, space, enter}, new float[]{.125f, .115f, .115f, .42f, .225f}, width, top, rows.length, h);
        else if (samsung) row(out, new Key[]{pages, smile, language, sign != null ? sign : new Key(Kind.TEXT, ",", more(",")), space, dot, enter}, new float[]{.14f, .1f, .11f, .09f, .33f, .09f, .14f}, width, top, rows.length, h);
        else if (sign != null) row(out, new Key[]{pages, language, smile, space, sign, dot, enter}, new float[]{.13f, .11f, .1f, .31f, .09f, .09f, .17f}, width, top, rows.length, h);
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
    private static int across(int group, float width, float h) { int n = Math.max(7, Math.round(width / (h * .88f))); return group == SIGNS ? n / 2 : n; }
    /** Where each group begins in the whole list, and where the list ends. */
    static float[] tops(float width, float h) {
        float[] at = new float[EMOJI.length + 1]; for (int g = 0; g < EMOJI.length; g++) { int n = across(g, width, h); at[g + 1] = at[g] + (EMOJI[g].length + n - 1) / n * h * .84f + (EMOJI[g].length == 0 ? 0 : h * .2f); } return at;
    }
    static float farthest(float width, float h) { return Math.max(0, tops(width, h)[EMOJI.length] - 3 * h); }
    static int group(float scroll, float width, float h) { float[] at = tops(width, h); int g = 0; for (int i = 0; i < EMOJI.length; i++) if (EMOJI[i].length > 0 && scroll + h * .4f >= at[i]) g = i; return g; }
    /** The part of the list that is in sight, `scroll` below its beginning, over the row of groups. */
    private static List<Key> emoji(int scroll, float width, float top, float h) {
        List<Key> out = new ArrayList<>(); float[] at = tops(width, h); float cell = h * .84f, end = top + 3 * h;
        for (int g = 0; g < EMOJI.length; g++) {
            int n = across(g, width, h); float each = width / n;
            for (int r = Math.max(0, (int) ((scroll - at[g]) / cell)); r * n < EMOJI[g].length; r++) {
                float y = top + at[g] - scroll + r * cell; if (y >= end) break; if (y + cell <= top) continue;
                for (int i = r * n; i < Math.min(EMOJI[g].length, (r + 1) * n); i++) {
                    Key k = new Key(Kind.TEXT, EMOJI[g][i], ""); k.left = i % n * each; k.right = k.left + each; k.top = Math.max(top, y); k.bottom = Math.min(end, y + cell); k.mid = y + cell / 2; out.add(k);
                }
            }
        }
        Key[] foot = new Key[ICONS.length + 2]; float[] share = new float[foot.length]; java.util.Arrays.fill(share, .078f); share[0] = share[foot.length - 1] = .11f;
        foot[0] = new Key(Kind.PAGE, "АБВ", ""); foot[foot.length - 1] = new Key(Kind.DELETE, "⌫", ""); for (int i = 0; i < ICONS.length; i++) foot[i + 1] = new Key(Kind.EMOJI, ICONS[i], "");
        row(out, foot, share, width, top, 3, h); return out;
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
