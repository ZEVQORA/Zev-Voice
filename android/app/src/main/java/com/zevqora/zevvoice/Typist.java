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

    void bind(Editor e) { editor = e; forget(); message = ""; }
    void forget() { undoTyped = undoMade = null; picked = false; }

    private static boolean letter(char c) { return Character.isLetter(c) || c == '\'' || c == '’'; }
    private static String lastWord(String s) {
        int i = s.length();
        while (i > 0 && letter(s.charAt(i - 1))) i--;
        return s.substring(i);
    }
    /** The word before the current one inside the same sentence, in Cyrillic when it can be read. */
    private String previous(String before) {
        String head = before.substring(0, before.length() - lastWord(before).length());
        String cut = head.replaceAll("[ ,]+$", "");
        String w = lastWord(cut).toLowerCase(Locale.ROOT);
        if (w.isEmpty() || words == null) return null;
        if (Translit.hasCyrillic(w)) return w;
        List<Lexicon.Word> r = words.read(w, null, false, style, 1);
        return r.isEmpty() || r.get(0).english ? null : r.get(0).text;
    }
    private boolean englishBefore(String before) {
        String head = before.substring(0, before.length() - lastWord(before).length()).trim();
        String w = lastWord(head);
        if (w.isEmpty() || words == null || Translit.hasCyrillic(w)) return false;
        List<Lexicon.Word> r = words.read(w, null, false, style, 1);
        return !r.isEmpty() && r.get(0).english;
    }

    /** Should the next letter be a capital? */
    boolean capital() {
        if (!autoCapital || !assist || !capitals) return false;
        if (style.sentences >= 5 && style.lowered * 10 >= style.sentences * 7) return false; // this user writes in lower case
        String b = editor == null ? "" : editor.before(LOOK), t = b.trim();
        if (t.isEmpty()) return true;
        if (!Character.isWhitespace(b.charAt(b.length() - 1))) return false;
        return b.endsWith("\n") || ".!?…".indexOf(t.charAt(t.length() - 1)) >= 0;
    }

    void type(String text) {
        if (editor == null) return;
        picked = picked && text.length() == 1 && ".,?!:;".contains(text);
        if (picked && editor.before(1).equals(" ")) { editor.replace(1, text + " "); undoTyped = null; note(); return; } // "үг ." -> "үг. "
        boolean ends = text.length() == 1 && ".,?!:;\n".contains(text);
        if (ends) finishWord(text); else { undoTyped = null; editor.replace(0, text); }
        picked = false;
        note();
    }
    /** An emoji or a sign goes in as it is: nothing before it is corrected and it is no word. */
    void sign(String text) { if (editor == null) return; undoTyped = null; picked = false; editor.replace(0, text); note(); }
    /** wasQuick: the previous space came a moment ago, so two spaces make a full stop. */
    void space(boolean wasQuick) {
        if (editor == null) return;
        picked = false;
        String b = editor.before(2);
        if (assist && wasQuick && b.length() == 2 && b.charAt(1) == ' ' && Character.isLetterOrDigit(b.charAt(0))) {
            undoTyped = null; editor.replace(1, ". "); note(); return;
        }
        finishWord(" ");
        note();
    }
    private void finishWord(String tail) {
        undoTyped = null;
        String b = assist && words != null ? editor.before(LOOK) : "", w = lastWord(b);
        if (w.isEmpty() || !Translit.latinWord(w.replaceAll("['’]", "")) || !english) { editor.replace(0, tail); return; }
        List<Lexicon.Word> r = words.read(w, previous(b), englishBefore(b), style, 2);
        if (r.isEmpty() || r.get(0).english) { editor.replace(0, tail); return; }
        String made = Lexicon.caseLike(w, r.get(0).text);
        if (convert && correct) {
            editor.replace(w.length(), made + tail);
            undoTyped = w + tail; undoMade = made + tail;
        } else {
            editor.replace(0, tail);
            boolean sure = r.get(0).score > 60 && (r.size() < 2 || r.get(0).score - r.get(1).score > 15);
            if (learning && sure) style.observe(w.toLowerCase(Locale.ROOT), r.get(0).text);
        }
    }
    /** Returns false when there was a selection or nothing special: the caller deletes one character. */
    boolean delete() {
        picked = false;
        if (undoTyped != null && editor != null && editor.before(undoMade.length()).equals(undoMade)) {
            editor.replace(undoMade.length(), undoTyped); undoTyped = null; return true; // one backspace undoes a conversion
        }
        undoTyped = null;
        return false;
    }

    /** Not in the middle of a word: there is room for something else than suggestions. */
    boolean between() { return assist && editor != null && lastWord(editor.before(LOOK)).isEmpty(); }
    List<Suggestion> suggestions() {
        if (!assist || !suggest || words == null || editor == null || editor.hasSelection()) return Collections.emptyList();
        String b = editor.before(LOOK), w = lastWord(b), prev = previous(b);
        List<Suggestion> out = new ArrayList<>();
        if (w.isEmpty()) {
            if (b.endsWith(" ") && prev != null) for (String n : words.next(prev, 3))
                out.add(new Suggestion(english && !(convert && correct) ? Translit.toLatin(n, style) : n, false));
            return out;
        }
        if (english && Translit.latinWord(w.replaceAll("['’]", ""))) {
            for (Lexicon.Word x : words.read(w, prev, englishBefore(b), style, 3))
                if (!x.english) out.add(new Suggestion(Lexicon.caseLike(w, x.text), convert && correct && out.isEmpty()));
            if (words.isEnglish(w) || out.isEmpty()) for (String c : words.complete(w, null, 2)) out.add(new Suggestion(c, false));
        } else for (String c : words.complete(w, prev, 3)) out.add(new Suggestion(c, false));
        return out.size() > 3 ? out.subList(0, 3) : out;
    }
    void pick(String text) {
        if (editor == null) return;
        String w = lastWord(editor.before(LOOK));
        if (learning && Translit.latinWord(w) && Translit.hasCyrillic(text)) style.observe(w.toLowerCase(Locale.ROOT), text.toLowerCase(Locale.ROOT));
        editor.replace(w.length(), text + " ");
        undoTyped = null; picked = true;
        note();
    }

    /** Latin only for someone who writes Mongolian in Latin: the EN keyboard is open and the field holds no Cyrillic word.
     *  English words in a Cyrillic sentence ("GitHub руу push.") do not count as Latin Mongolian. */
    boolean dictateInLatin() {
        String b = editor == null ? "" : editor.before(LOOK);
        int latin = 0, cyr = 0;
        for (int i = 0; i < b.length(); i++) { char c = b.charAt(i); if (Translit.cyrillic(c)) cyr++; else if (Character.isLetter(c)) latin++; }
        return english && (latin + cyr < 3 ? !(convert && correct) : cyr < 2);
    }
    String dictated(String text) { return style.finish(Translit.toLatin(text, style)); }

    /** A field that empties itself after typing means the message was sent: count its habits, keep none of it. */
    void fieldChanged() {
        if (!learning || !assist || editor == null) { message = ""; return; }
        if (editor.before(LOOK).isEmpty() && !message.isEmpty()) { style.observeMessage(message); message = ""; }
    }
    private void note() {
        if (!learning || !assist) return;
        String b = editor.before(LOOK);
        if (b.length() < LOOK) message = b; // longer messages are skipped: their beginning is out of sight
    }
    void cleared() { message = ""; }
}
