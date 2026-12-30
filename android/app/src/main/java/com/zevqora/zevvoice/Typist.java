package com.zevqora.zevvoice;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * What a key press does to the text: capitals, suggestions, Latin to Cyrillic, undo, learning.
 * Pure Java. It reads only the active field, only in memory, and never sends anything.
 */
final class Typist {
    interface Editor {
        /** Up to n characters before the cursor, or "" when unknown. */
        String before(int n);
        void replace(int deleteBefore, String text);
        boolean hasSelection();
    }
    static final class Suggestion {
        final String text; final boolean primary;
        Suggestion(String text, boolean primary) { this.text = text; this.primary = primary; }
    }
    private static final int LOOK = 160;

    Lexicon words;                 // null until loaded
    Style style = new Style();
    boolean assist, learning;      // assist: off in password, incognito and non-text fields
    boolean english, convert;      // convert: Latin words become Cyrillic at the space bar
    boolean autoCapital;
    /** The user's choices in the settings. Without `correct` nothing that was typed is ever changed. */
    boolean correct = true, capitals = true, suggest = true;
    private Editor editor;
    private String undoTyped, undoMade, message = "";
    private boolean picked;
    private List<String> others = Collections.emptyList(); // the other words the finger may have slid
    private static final java.util.regex.Pattern QUOTES = java.util.regex.Pattern.compile("['’]"), GAP = java.util.regex.Pattern.compile("[ ,]+$");
    private static String bare(String w) { return QUOTES.matcher(w).replaceAll(""); }

    // What the field said last. Every question to it waits for the other app, so one key press asks once.
    private String seen; private Boolean chosen;
    void bind(Editor e) { editor = e; stale(); forget(); message = ""; }
    /** The field may have changed: the next look asks it again. */
    void stale() { seen = null; chosen = null; }
    void selected(boolean yes) { chosen = yes; }
    private String before(int n) {
        if (editor == null) return "";
        if (seen == null) seen = editor.before(LOOK);
        return seen.length() <= n ? seen : seen.substring(seen.length() - n);
    }
    private void replace(int delete, String text) { editor.replace(delete, text); seen = null; chosen = false; }

    // The words before the current one stay the same while it is typed, and the app reports every key press once more.
    private final java.util.Map<String, List<Lexicon.Word>> known = new java.util.HashMap<>();
    private String shownFor; private List<Suggestion> shown = Collections.emptyList();
    private Object knownStyle, knownWords; private int knownVersion;
    private void current() {
        if (knownStyle == style && knownWords == words && knownVersion == style.version && known.size() < 60) return;
        known.clear(); shownFor = null; knownStyle = style; knownWords = words; knownVersion = style.version;
    }
    private List<Lexicon.Word> alone(String w) {
        current(); List<Lexicon.Word> r = known.get(w); if (r == null) known.put(w, r = words.read(w, null, false, style, 1)); return r;
    }
    void forget() { undoTyped = undoMade = null; picked = false; others = Collections.emptyList(); }

    private static boolean letter(char c) { return Character.isLetter(c) || c == '\'' || c == '’'; }
    private static String lastWord(String s) {
        int i = s.length();
        while (i > 0 && letter(s.charAt(i - 1))) i--;
        return s.substring(i);
    }
    /** The word before the current one inside the same sentence, in Cyrillic when it can be read. */
    private String previous(String before) {
        String head = before.substring(0, before.length() - lastWord(before).length());
        String cut = GAP.matcher(head).replaceAll("");
        String w = lastWord(cut).toLowerCase(Locale.ROOT);
        if (w.isEmpty() || words == null) return null;
        if (Translit.hasCyrillic(w)) return w;
        List<Lexicon.Word> r = alone(w);
        return r.isEmpty() || r.get(0).english ? null : r.get(0).text;
    }
    private boolean englishBefore(String before) {
        String head = before.substring(0, before.length() - lastWord(before).length()).trim();
        String w = lastWord(head);
        if (w.isEmpty() || words == null || Translit.hasCyrillic(w)) return false;
        List<Lexicon.Word> r = alone(w);
        return !r.isEmpty() && r.get(0).english;
    }

    /** Should the next letter be a capital? */
    boolean capital() {
        if (!autoCapital || !assist || !capitals) return false;
        if (style.sentences >= 5 && style.lowered * 10 >= style.sentences * 7) return false; // this user writes in lower case
        String b = before(LOOK), t = b.trim();
        if (t.isEmpty()) return true;
        if (!Character.isWhitespace(b.charAt(b.length() - 1))) return false;
        return b.endsWith("\n") || ".!?…".indexOf(t.charAt(t.length() - 1)) >= 0;
    }

    void type(String text) {
        if (editor == null) return;
        stale(); others = Collections.emptyList(); picked = picked && text.length() == 1 && ".,?!:;".contains(text);
        if (picked && before(1).equals(" ")) { replace(1, text + " "); undoTyped = null; note(); return; } // "үг ." -> "үг. "
        boolean ends = text.length() == 1 && ".,?!:;\n".contains(text);
        if (ends) finishWord(text); else { undoTyped = null; replace(0, text); }
        picked = false;
        note();
    }
    /** The word is finished by the field's own action (search, next, done): it is made ready as with a space, only without one. */
    void finish() { if (editor == null) return; stale(); picked = false; if (!editor.hasSelection()) finishWord(""); forget(); note(); }
    /** An emoji or a sign goes in as it is: nothing before it is corrected and it is no word. */
    void sign(String text) { if (editor == null) return; undoTyped = null; others = Collections.emptyList(); picked = false; replace(0, text); note(); }
    /** wasQuick: the previous space came a moment ago, so two spaces make a full stop. */
    void space(boolean wasQuick) {
        if (editor == null) return;
        picked = false; stale();
        if (!others.isEmpty() || undoTyped != null && undoTyped.isEmpty()) { boolean there = before(1).equals(" "); forget(); if (there) return; } // a slid word brought its space along
        String b = before(2);
        if (assist && wasQuick && b.length() == 2 && b.charAt(1) == ' ' && Character.isLetterOrDigit(b.charAt(0))) {
            undoTyped = null; replace(1, ". "); note(); return;
        }
        finishWord(" ");
        note();
    }
    private void finishWord(String tail) {
        undoTyped = null;
        String b = assist && words != null ? before(LOOK) : "", w = lastWord(b);
        if (w.isEmpty() || !Translit.latinWord(bare(w)) || !english) { replace(0, tail); return; }
        List<Lexicon.Word> r = words.read(w, previous(b), englishBefore(b), style, 2);
        if (r.isEmpty() || r.get(0).english) { replace(0, tail); return; }
        String made = Lexicon.caseLike(w, r.get(0).text);
        if (convert && correct) {
            replace(w.length(), made + tail);
            undoTyped = w + tail; undoMade = made + tail;
        } else {
            replace(0, tail);
            boolean sure = r.get(0).score > 60 && (r.size() < 2 || r.get(0).score - r.get(1).score > 15);
            if (learning && sure) style.observe(w.toLowerCase(Locale.ROOT), r.get(0).text);
        }
    }
    /** Returns false when there was a selection or nothing special: the caller deletes one character. */
    boolean delete() {
        picked = false; stale(); others = Collections.emptyList();
        if (undoTyped != null && editor != null && before(undoMade.length()).equals(undoMade)) {
            replace(undoMade.length(), undoTyped); undoTyped = null; return true; // one backspace undoes a conversion
        }
        undoTyped = null;
        return false;
    }

    /** Not in the middle of a word: there is room for something else than suggestions. */
    boolean between() { return assist && editor != null && lastWord(before(LOOK)).isEmpty(); }
    List<Suggestion> suggestions() {
        if (!assist || !suggest || words == null || editor == null) return Collections.emptyList();
        if (chosen == null) chosen = editor.hasSelection();
        if (chosen) return Collections.emptyList();
        if (!others.isEmpty() && before(undoMade.length()).equals(undoMade)) { List<Suggestion> o = new ArrayList<>(); for (String w : others) o.add(new Suggestion(w, false)); return o; }
        current(); String b = before(LOOK), look = (english ? "e" : "m") + (convert && correct ? "c" : "-") + b;
        if (!look.equals(shownFor)) { shown = suggestions(b); shownFor = look; }
        return shown;
    }
    private List<Suggestion> suggestions(String b) {
        String w = lastWord(b), prev = previous(b);
        List<Suggestion> out = new ArrayList<>();
        if (w.isEmpty()) {
            String sum = Sums.of(b); if (sum != null) { out.add(new Suggestion(sum, false)); return out; }
            if (b.endsWith(" ") && prev != null) for (String n : words.next(prev, 3))
                out.add(new Suggestion(english && !(convert && correct) ? Translit.toLatin(n, style) : n, false));
            return out;
        }
        if (english && Translit.latinWord(bare(w)) && !(convert && correct)) {
            // Latin letters stay Latin: English words and Mongolian as this person spells it.
            for (String c : words.latin(w, prev, englishBefore(b), style, 3)) out.add(new Suggestion(c, false));
            if (out.size() < 3 && !words.isEnglish(w)) for (Lexicon.Word x : words.read(w, prev, englishBefore(b), style, 1)) { // "medku": "medehgui"
                String t = x.english ? w : Lexicon.caseOf(w, Translit.toLatin(x.text, style)); boolean there = t.equalsIgnoreCase(w); for (Suggestion o : out) there |= o.text.equalsIgnoreCase(t);
                if (!there && x.score > 60 && words.isMongolian(x.text)) out.add(new Suggestion(t, false));
            }
        } else if (english && Translit.latinWord(bare(w))) {
            for (Lexicon.Word x : words.read(w, prev, englishBefore(b), style, 3))
                if (!x.english) out.add(new Suggestion(Lexicon.caseLike(w, x.text), convert && correct && out.isEmpty()));
            if (words.isEnglish(w) || out.isEmpty()) for (String c : words.complete(w, null, 2)) out.add(new Suggestion(c, false));
        } else for (String c : words.complete(w, prev, 3)) out.add(new Suggestion(c, false));
        if (out.isEmpty() || out.size() < 3 && Translit.hasCyrillic(w)) for (String c : words.near(w, prev, 3)) if (out.stream().noneMatch(o -> o.text.equals(c))) out.add(new Suggestion(c, false)); // a slip of the finger
        return out.size() > 3 ? out.subList(0, 3) : out;
    }
    void pick(String text) {
        if (editor == null) return;
        stale();
        if (!others.isEmpty() && before(undoMade.length()).equals(undoMade)) { int n = undoMade.length(); forget(); slid(n, text); picked = true; note(); return; }
        String w = lastWord(before(LOOK));
        if (learning && Translit.latinWord(w) && Translit.hasCyrillic(text)) style.observe(w.toLowerCase(Locale.ROOT), text.toLowerCase(Locale.ROOT));
        replace(w.length(), text + " ");
        undoTyped = null; picked = true;
        note();
    }

    /** A word written by sliding over its letters. It brings its space along; one backspace takes it back, and the strip offers what else it may have been. */
    boolean slide(Glide.Way way, boolean first, boolean all) {
        if (editor == null || words == null || !assist) return false;
        stale(); String b = before(LOOK), w = lastWord(b);
        String prev = previous(w.isEmpty() ? b : b + " "); boolean cyr = convert && correct;
        List<String> found = words.slide(way, english, prev, englishBefore(w.isEmpty() ? b : b + " "), m -> m.charAt(0) != '\n' ? cyr ? m : Translit.toLatin(m, style) : cyr ? words.meant(m.substring(1)) : m.substring(1), 4);
        if (found.isEmpty()) return false;
        List<String> made = new ArrayList<>(); for (String f : found) made.add(all ? f.toUpperCase(Locale.ROOT) : first ? Character.toUpperCase(f.charAt(0)) + f.substring(1) : f);
        forget(); char last = b.isEmpty() ? ' ' : b.charAt(b.length() - 1);
        if (!Character.isWhitespace(last) && "([{«“\"/@#-_".indexOf(last) < 0 && !editor.hasSelection()) replace(0, " ");
        slid(0, made.get(0)); others = new ArrayList<>(made.subList(1, made.size())); picked = true; note(); return true;
    }
    private void slid(int instead, String word) { replace(instead, word + " "); undoTyped = ""; undoMade = word + " "; }

    /** Latin only for someone who writes Mongolian in Latin: the EN keyboard is open and the field holds no Cyrillic word.
     *  English words in a Cyrillic sentence ("GitHub руу push.") do not count as Latin Mongolian. */
    boolean dictateInLatin() {
        stale(); String b = before(LOOK);
        int latin = 0, cyr = 0;
        for (int i = 0; i < b.length(); i++) { char c = b.charAt(i); if (Translit.cyrillic(c)) cyr++; else if (Character.isLetter(c)) latin++; }
        return english && (latin + cyr < 3 ? !(convert && correct) : cyr < 2);
    }
    String dictated(String text) { return style.finish(Translit.toLatin(text, style)); }

    /** A field that empties itself after typing means the message was sent: count its habits, keep none of it. */
    void fieldChanged() {
        if (!learning || !assist || editor == null) { message = ""; return; }
        stale(); if (before(LOOK).isEmpty() && !message.isEmpty()) { style.observeMessage(message); message = ""; }
    }
    private void note() {
        if (!learning || !assist) return;
        String b = before(LOOK);
        if (b.length() < LOOK) message = b; // longer messages are skipped: their beginning is out of sight
    }
    void cleared() { message = ""; stale(); }
}
