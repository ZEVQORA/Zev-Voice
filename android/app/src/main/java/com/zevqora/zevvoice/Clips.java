package com.zevqora.zevvoice;

import java.util.ArrayList;
import java.util.List;

/** What the user copied lately. In memory only, for an hour; what they pinned stays, encrypted by the Store. Nothing here is
 *  sent anywhere unless the user taps a button about that one text. */
final class Clips {
    static final int MOST = 20; static final long LIFE = 3_600_000;
    static final class Clip { final String text; final long at; boolean pinned; Clip(String text, long at, boolean pinned) { this.text = text; this.at = at; this.pinned = pinned; } }
    private final List<Clip> all = new ArrayList<>();
    /** A picture the user chose for Zev, JPEG in base64, until it is used or three minutes pass. */
    String picture; long chosen;

    synchronized void add(String text, long now) {
        if (text == null || text.trim().isEmpty() || text.length() > 20_000) return;
        boolean pinned = false; for (Clip c : all) if (c.text.equals(text)) pinned |= c.pinned;
        all.removeIf(c -> c.text.equals(text)); all.add(0, new Clip(text, now, pinned)); tidy(now);
        while (all.size() > 2 * MOST) all.remove(all.size() - 1);
    }
    private void tidy(long now) {
        int[] n = {0}; all.removeIf(c -> !c.pinned && (now - c.at > LIFE || now < c.at - 60_000 || ++n[0] > MOST));
    }
    /** The pinned ones first, then the newest. */
    synchronized List<Clip> list(long now) {
        tidy(now); List<Clip> out = new ArrayList<>(); for (Clip c : all) if (c.pinned) out.add(c); for (Clip c : all) if (!c.pinned) out.add(c); return out;
    }
    /** False when there is no room for one more. */
    synchronized boolean pin(Clip c, boolean on) { if (on && all.stream().filter(x -> x.pinned).count() >= MOST) return false; c.pinned = on; return true; }
    synchronized void drop(Clip c) { all.remove(c); }
    /** Everything that was not pinned. */
    synchronized void forget() { all.removeIf(c -> !c.pinned); picture = null; }

    static final int ANY = 0, DIGITS = 1, ADDRESS = 2;
    /** Whether a copied text can be what a field wants: a number for a field of numbers, one word for an address. */
    static boolean fits(String text, int field) {
        String s = text.trim(); if (s.isEmpty() || field == ANY) return !s.isEmpty();
        boolean digit = false; for (int i = 0; i < s.length(); i++) { char c = s.charAt(i); if (Character.isDigit(c)) digit = true; else if (field == DIGITS ? " +-().,:/".indexOf(c) < 0 : Character.isWhitespace(c)) return false; }
        return field == DIGITS ? digit && s.length() <= 40 : s.indexOf('@') > 0 || s.indexOf('.') > 0;
    }

    /** The pinned ones, one per line. */
    synchronized String encode() { StringBuilder b = new StringBuilder(); for (Clip c : all) if (c.pinned) b.append(c.text.replace("\\", "\\\\").replace("\n", "\\n")).append('\n'); return b.toString(); }
    synchronized void decode(String s) {
        all.removeIf(c -> c.pinned); if (s == null) return;
        for (String line : s.split("\n")) {
            StringBuilder b = new StringBuilder(); for (int i = 0; i < line.length(); i++) { char c = line.charAt(i); if (c == '\\' && i + 1 < line.length()) { char n = line.charAt(++i); b.append(n == 'n' ? '\n' : n); } else b.append(c); }
            if (b.length() > 0) { String t = b.toString(); all.removeIf(c -> c.text.equals(t)); all.add(new Clip(t, 0, true)); }
        }
    }
    /** One line of it, for a button. */
    static String brief(String text, int most) { String s = text.trim().replaceAll("\\s+", " "); return s.length() <= most ? s : s.substring(0, most).trim() + "…"; }
    private static final String[] RISKY = {"://", "www.", ".com", ".mn", "₮", "төгрөг", "мөнгө", "шилжүүл", "зээл", "хожсон", "хожлоо", "хонжвор", "нууц үг", "карт", "банк", "mungu", "mongo ", "shiljuul", "zeel", "password", "bitcoin", "crypto", "крипто", "prize", "loan", "bank"};
    /** Money, a link, a code or an account number in it: worth the button «Залилан шалгах». shared/risky.tsv */
    static boolean risky(String text) {
        String s = text.trim().toLowerCase(java.util.Locale.ROOT); if (s.split("\\s+").length < 4) return false;
        for (String w : RISKY) if (s.contains(w)) return true;
        int run = 0; for (int i = 0; i < s.length(); i++) if ((run = s.charAt(i) >= '0' && s.charAt(i) <= '9' ? run + 1 : 0) == 8) return true; return false;
    }
    /** Written in another language: worth a button that turns it into Mongolian. A link, a code or one word is not. */
    static boolean foreign(String text) {
        String s = text.trim(); if (Translit.hasCyrillic(s) || s.matches("(?i)\\S*(://|www\\.|@)\\S*")) return false;
        int words = 0; for (String w : s.split("[^\\p{L}]+")) if (w.length() > 1) words++; return words > 1 || s.codePoints().anyMatch(c -> Character.isLetter(c) && c > 0x24f);
    }
}
