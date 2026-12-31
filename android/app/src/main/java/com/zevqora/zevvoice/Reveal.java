package com.zevqora.zevvoice;

import android.os.SystemClock;
import android.text.SpannableString;
import android.text.TextPaint;
import android.text.style.CharacterStyle;
import android.text.style.UpdateAppearance;
import android.widget.TextView;

/** New text appears word by word. The whole text is set once, so screen readers and copying see it complete. */
final class Reveal {
    private Reveal() {}
    private static final class Word extends CharacterStyle implements UpdateAppearance {
        final long at; Word(long at) { this.at = at; }
        @Override public void updateDrawState(TextPaint p) {
            float f = ZevUi.at(at, SystemClock.uptimeMillis(), 320, ZevUi.OUT);
            p.setAlpha(Math.round(p.getAlpha() * f)); p.baselineShift += Math.round((1 - f) * p.getTextSize() * .35f);
        }
    }
    static void show(TextView v, String text) {
        if (!ZevUi.motion()) { v.setText(text); return; }
        SpannableString s = new SpannableString(text); long start = SystemClock.uptimeMillis(), last = start; int from = 0, n = 0;
        while (from < text.length()) {
            int to = text.indexOf(' ', from); to = to < 0 ? text.length() : to + 1;
            last = start + Math.min(n++ * 45L, 700); s.setSpan(new Word(last), from, to, 0); from = to;
        }
        v.setText(s); long end = last + 340; CharSequence mine = v.getText();
        v.postOnAnimation(new Runnable() { @Override public void run() {
            if (v.getText() != mine) return; // replaced meanwhile
            if (SystemClock.uptimeMillis() < end) { v.invalidate(); v.postOnAnimation(this); } else v.setText(text);
        } });
    }
}
