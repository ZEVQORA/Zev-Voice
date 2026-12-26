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
        Key(Kind kind, String text, String more) { this.kind = kind; this.text = text; this.more = more.isEmpty() ? new String[0] : more.split(" "); }
        boolean has(float x, float y) { return x >= left && x < right && y >= top && y < bottom; }
        float width() { return right - left; }
        String shown(boolean upper) { return upper ? text.toUpperCase(Locale.ROOT) : text; }
    }

    static final String[] MN = {"фцужэнгшүзкъ","йыбөахролдпе","ячёсмитьвю"};
    static final String[] EN = {"qwertyuiop","asdfghjkl","zxcvbnm"};
    private static final String[] NUMBERS = {"1234567890","-/:;()₮&@\"",".,?!'"};
    private static final String[] MORE = {"[]{}#%^*+=","_\\|~<>$€£•",".,?!'"};
    /** Three rows of eight per screen; only emoji that Android 8 already draws. The last row leaves room for delete. */
    static final String[][] EMOJI = {
        {"😂 🤣 😊 😍 😘 😁 😅 😉","😭 😢 😔 😎 🤔 😏 🙄 😴","👍 🙏 👏 💪 🔥 🎉 ❤️"},
        {"😀 😃 😄 😆 😋 😜 🤪 🤗","😇 🙂 🙃 😌 🤩 🤓 🤭 🤫","😳 😱 😨 😰 😓 😩 😤"},
        {"😠 😡 🤬 😒 😑 😐 😬 😷","🤒 🤢 🤮 🤯 💀 👻 🤡 💩","👌 ✌️ 🤞 🤙 👋 🤝 🙌"},
        {"💔 💕 💖 💙 💚 💛 💜 🖤","🌹 🌸 🌞 🌙 ⭐ ✨ ⚡ 🌈","🎂 🎁 🎈 🏆 🎵 📚 💯"},
        {"☕ 🍺 🍕 🍔 🍜 🍖 🍎 🍰","🐴 🐺 🐶 🐱 🐑 🐫 🦅 🐻","🚗 🚌 🏠 💻 📱 💰 ✅"}};
    /** Long press: letter, then the choices. щ has no key of its own; it is only in a few loanwords. */
    static final String[] LONG = {"ш щ","е ё","ь ъ","у ү","о ө","ү у","ө о","и й",
            "q 1","w 2","e 3 é","r 4","t 5","y 6","u 7 ü ү","i 8","o 9 ö ө","p 0","a á","s ş","c ç","n ñ",
            ". , ? ! … :","? ¿","! ¡","- – —","' ’ ‘","\" « » “ ”","₮ $ € ¥","0 °"};

    static List<Key> layout(Page page, int set, float width, float top, float rowHeight) {
        String[] rows = page == Page.MN ? MN : page == Page.EN ? EN : page == Page.NUMBERS ? NUMBERS : MORE;
        List<Key> out = new ArrayList<>();
        if (page == Page.EMOJI) return emoji(set, width, top, rowHeight);
        float unit = width / Math.max(10, rows[0].length());
        for (int r = 0; r < 3; r++) {
            String row = rows[r];
            boolean last = r == 2;
            float side = last ? Math.max(unit, (width - row.length() * (page == Page.NUMBERS || page == Page.MORE ? unit * 1.4f : unit)) / 2) : 0;
            float each = last ? (width - 2 * side) / row.length() : unit;
            float x = last ? side : (width - each * row.length()) / 2;
            if (last) add(out, page == Page.MN || page == Page.EN ? new Key(Kind.SHIFT, "⇧", "") : new Key(Kind.PAGE, page == Page.NUMBERS ? "#+=" : "123", ""), 0, side, top, r, rowHeight);
            for (int i = 0; i < row.length(); i++) {
                String t = row.substring(i, i + 1);
                // The outer keys of a short row take the empty margin, as people expect at the screen edge.
                float a = !last && i == 0 ? 0 : x + i * each, b = !last && i == row.length() - 1 ? width : x + (i + 1) * each;
                add(out, new Key(Kind.TEXT, t, more(t)), a, b, top, r, rowHeight);
            }
            if (last) add(out, new Key(Kind.DELETE, "⌫", ""), width - side, width, top, r, rowHeight);
        }
        boolean letters = page == Page.MN || page == Page.EN;
        Key[] bottom = {new Key(Kind.PAGE, letters ? "123" : "АБВ", ""), new Key(Kind.LANGUAGE, "🌐", ""), new Key(Kind.EMOJI, "😊", ""),
                new Key(Kind.SPACE, " ", ""), new Key(Kind.TEXT, ".", more(".")), new Key(Kind.RETURN, "\n", "")};
        row(out, bottom, new float[]{.13f, .11f, .1f, .4f, .09f, .17f}, width, top, 3, rowHeight);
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
        Key k = new Key(from.kind, from.text, String.join(" ", from.more)); k.left = left; k.right = right; k.top = from.top; k.bottom = from.bottom; out.add(k);
    }
    private static List<Key> emoji(int set, float width, float top, float h) {
        List<Key> out = new ArrayList<>();
        for (int r = 0; r < 3; r++) {
            String[] row = EMOJI[set][r].split(" "); float each = width / 8;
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
