package com.zevqora.zevvoice;

import android.view.inputmethod.InputConnection;

/** The words in the app's own text box while they are being said, as the phone's own dictation does it. They are provisional
 *  until finish() or out(). The user owns the field: when it is not as this left it, nothing more is written there. */
final class LiveField {
    private static final int LOOK = 40;
    private InputConnection ic; private final String head, tail;
    /** The space between what was there and the words. */
    final String gap;
    private String shown = "", asked = ""; private boolean loose; // loose: the app no longer knows which words are provisional

    private LiveField(InputConnection ic, String head, String tail) { this.ic = ic; this.head = head; this.tail = tail; gap = head.isEmpty() || Character.isWhitespace(head.charAt(head.length() - 1)) ? "" : " "; }
    /** Null when text is selected or the field does not say what is in it. */
    static LiveField begin(InputConnection ic) {
        CharSequence b = ic.getTextBeforeCursor(LOOK, 0), a = ic.getTextAfterCursor(LOOK, 0), s = ic.getSelectedText(0);
        return b == null || a == null || s != null && s.length() > 0 ? null : new LiveField(ic, b.toString(), a.toString());
    }
    int length() { return shown.length(); }

    /** Everything is where it was left: the cursor, what is around it, and the words. An app that does not answer is not a user who wrote. */
    boolean stands() { return stands(ic, true); }
    private boolean stands(InputConnection in, boolean silent) {
        CharSequence b = in.getTextBeforeCursor(LOOK + shown.length(), 0), a = in.getTextAfterCursor(LOOK, 0), s = in.getSelectedText(0); if (b == null || a == null) return silent;
        if (s != null && s.length() > 0 || !tail.contentEquals(a) || b.length() != head.length() + shown.length() || !b.toString().startsWith(head)) return false;
        shown = b.toString().substring(head.length()); return true; // as long, but in the app's own letters: “ for ", or capitals
    }
    /** The app started the same field again under us. True when it is really the same, words and all. */
    boolean carry(InputConnection in) { if (shown.isEmpty() || !stands(in, false)) return false; ic = in; loose = true; return true; }

    /** The next version takes the place of the last. False: this field does not take words this way, and they were taken out. */
    boolean write(String text) {
        String now = gap + text; if (now.equals(asked)) return true; boolean first = shown.isEmpty(); asked = now;
        if (put(now, false, first)) return true; out(); return false;
    }
    /** The final words take the place of the provisional ones, for good. */
    boolean finish(String whole) { boolean done = put(whole, true, false); shown = asked = ""; return done; }
    /** The field as it was before the first word. */
    void out() {
        if (stands() && !shown.isEmpty()) {
            ic.beginBatchEdit(); if (loose) ic.deleteSurroundingText(shown.length(), 0); else ic.setComposingText("", 1); ic.endBatchEdit();
            CharSequence b = ic.getTextBeforeCursor(LOOK + shown.length(), 0); if (!loose && b != null && b.toString().endsWith(head + shown)) ic.deleteSurroundingText(shown.length(), 0);
        }
        shown = asked = ""; ic.finishComposingText();
    }
    /** What stands there is the user's now. */
    void leave() { ic.finishComposingText(); }

    private boolean set(String text, boolean good, int drop) {
        ic.beginBatchEdit(); if (drop > 0) { ic.finishComposingText(); ic.deleteSurroundingText(drop, 0); } boolean done = good ? ic.commitText(text, 1) : ic.setComposingText(text, 1); ic.endBatchEdit(); return done;
    }
    private boolean put(String now, boolean good, boolean first) {
        String old = shown; if (!set(now, good, loose ? old.length() : 0)) return false; loose = false; shown = now;
        for (int turn = 0; ; turn++) {
            CharSequence read = ic.getTextBeforeCursor(LOOK + old.length() + now.length(), 0); if (read == null) return !first; String b = read.toString(); if (ends(b, now)) return true;
            int at = head.length() < LOOK ? b.startsWith(head) ? 0 : -1 : b.lastIndexOf(head); String rest = at < 0 ? "" : b.substring(at + head.length());
            // The app forgot which words were provisional, so the new ones came behind the old ones: never twice.
            if (turn == 0 && !old.isEmpty() && rest.startsWith(old) && (rest.equals(old) || !now.startsWith(rest)) && now.startsWith(rest.substring(old.length()))) { if (!set(now, good, rest.length())) return false; continue; }
            if (rest.isEmpty()) { shown = ""; return good; }
            shown = rest; return good || now.startsWith(rest) || rest.length() == now.length(); // the field is full, or writes in its own letters
        }
    }
    private boolean ends(String b, String words) { return head.length() < LOOK ? b.equals(head + words) : b.endsWith(head + words); }
}
