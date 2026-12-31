package com.zevqora.zevvoice;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.InputConnection;
import android.widget.EditText;

/** The line in which the user writes to Zev. A keyboard cannot type into its own window, so the keys write here through `in`
 *  and the caret is drawn here. What is written stays in memory only. */
final class AskLine extends EditText {
    static final int MOST = 500;
    final InputConnection in; Runnable moved = () -> {};
    private final Paint caret = new Paint(); private long touched; private final float fine;

    AskLine(ZevUi ui) {
        super(ui.c); fine = ui.dp(2); caret.setColor(ui.link);
        setBackground(null); setFocusable(false); setFocusableInTouchMode(false); setCursorVisible(false); setSaveEnabled(false); setLongClickable(false); setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO);
        setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); setMaxLines(3); setFilters(new InputFilter[]{new InputFilter.LengthFilter(MOST)});
        setTypeface(ui.regular); setTextSize(16); setLetterSpacing(-.012f); setTextColor(ui.fg); setHintTextColor(ui.muted); setHint("Зэвээс асуу"); setGravity(Gravity.CENTER_VERTICAL); setPadding(ui.dp(4), ui.dp(15), ui.dp(4), ui.dp(14));
        in = new BaseInputConnection(this, true) { @Override public Editable getEditable() { return getText(); } };
    }
    String text() { return getText().toString(); }
    boolean blank() { return text().trim().isEmpty(); }
    void put(String text) { setText(text); setSelection(getText().length()); }
    void move(int steps) {
        String t = text(); int at = Math.max(0, Math.min(t.length(), getSelectionEnd() + steps)); if (at > 0 && at < t.length() && Character.isLowSurrogate(t.charAt(at))) at += steps > 0 ? 1 : -1; setSelection(at);
    }
    @Override protected void onSelectionChanged(int start, int end) { super.onSelectionChanged(start, end); touched = SystemClock.uptimeMillis(); if (end >= 0) post(() -> { if (getLayout() != null) bringPointIntoView(Math.max(0, getSelectionEnd())); }); invalidate(); }
    @Override public boolean onTouchEvent(MotionEvent e) { if (e.getActionMasked() != MotionEvent.ACTION_CANCEL && getLayout() != null) { setSelection(getOffsetForPosition(e.getX(), e.getY())); moved.run(); } return true; }
    @Override protected void onDraw(Canvas c) {
        super.onDraw(c); if (getLayout() == null) return; long since = SystemClock.uptimeMillis() - touched; boolean motion = ZevUi.motion();
        if (!motion || since / 530 % 2 == 0) { int at = Math.max(0, getSelectionEnd()), row = getLayout().getLineForOffset(at); float x = getCompoundPaddingLeft() + getLayout().getPrimaryHorizontal(at) - (length() == 0 ? 2 * fine : 0), y = getTotalPaddingTop(); c.drawRoundRect(x, y + getLayout().getLineTop(row), x + fine, y + getLayout().getLineBottom(row), fine / 2, fine / 2, caret); }
        if (motion && isShown()) postInvalidateDelayed(530 - since % 530);
    }

    /** The buttons at the two ends of the row: closing, and the voice key as it stands in the strip. */
    static final class Round extends View {
        private final ZevUi ui; private final boolean voice; private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); private final Mark mark = new Mark();
        Round(ZevUi ui, boolean voice, String name) { super(ui.c); this.ui = ui; this.voice = voice; setContentDescription(name); ui.springy(this); }
        @Override public CharSequence getAccessibilityClassName() { return "android.widget.Button"; }
        @Override protected void onDraw(Canvas c) {
            float d = getResources().getDisplayMetrics().density, x = getWidth() / 2f, y = getHeight() - 26 * d, s = 5.5f * d;
            if (voice) { p.setColor(ui.voice); c.drawCircle(x, y, 19.5f * d, p); p.setColor(0xffffffff); mark.draw(c, p, x, y, 21 * d); return; }
            p.setColor(ui.fg); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2 * d); p.setStrokeCap(Paint.Cap.ROUND); c.drawLine(x - s, y - s, x + s, y + s, p); c.drawLine(x + s, y - s, x - s, y + s, p);
        }
    }
}
