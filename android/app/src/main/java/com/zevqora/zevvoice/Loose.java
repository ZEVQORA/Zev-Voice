package com.zevqora.zevvoice;

import android.annotation.SuppressLint;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

/** The keyboard off its place at the bottom: smaller, over the app, and moved by the bar under the keys. The app behind keeps its full height. */
final class Loose extends FrameLayout {
    private final LinearLayout card; private final Store store; private final ZevUi ui;
    Loose(ZevUi ui, Store store, LinearLayout card, Runnable dock) {
        super(ui.c); this.ui = ui; this.store = store; this.card = card;
        card.setClipToOutline(true); card.setElevation(ui.dp(12)); card.setOutlineProvider(new ViewOutlineProvider() { @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), ui.dp(ZevUi.CARD)); } });
        card.addView(new Bar(dock), new LinearLayout.LayoutParams(-1, ui.dp(32))); addView(card, new LayoutParams(-1, -2));
    }
    @Override protected void onMeasure(int w, int h) {
        int wide = MeasureSpec.getSize(w), high = MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED ? 0 : MeasureSpec.getSize(h); if (high == 0) high = Math.round(getResources().getDisplayMetrics().heightPixels * .86f);
        card.measure(MeasureSpec.makeMeasureSpec(Math.min(Math.round(wide * .84f), ui.dp(420)), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        setMeasuredDimension(wide, Math.max(high, card.getMeasuredHeight()));
    }
    private int roomX() { return Math.max(0, getWidth() - card.getMeasuredWidth()); }
    private int roomY() { return Math.max(0, getHeight() - getPaddingBottom() - card.getMeasuredHeight()); }
    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) { card.layout(0, 0, card.getMeasuredWidth(), card.getMeasuredHeight()); place(store.number("looseX", 500) / 1000f * roomX(), store.number("looseY", 940) / 1000f * roomY()); }
    private void place(float x, float y) { card.setTranslationX(Math.max(0, Math.min(roomX(), x))); card.setTranslationY(Math.max(0, Math.min(roomY(), y))); }
    /** Only here does a touch belong to the keyboard. */
    Rect where() { int x = Math.round(card.getTranslationX()), y = Math.round(card.getTranslationY()); return new Rect(x, y, x + card.getWidth(), y + card.getHeight()); }

    /** Pull it to move the keyboard; the arrow at its end puts it back. */
    private final class Bar extends FrameLayout {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); private float x0, y0, fromX, fromY;
        Bar(Runnable dock) {
            super(ui.c); setWillNotDraw(false); setContentDescription("Гарыг чирж байрлуулах");
            View back = new View(ui.c) { @Override protected void onDraw(Canvas c) { float x = getWidth() / 2f, y = getHeight() / 2f - ui.dp(3), k = ui.dp(5); p.setColor(ui.muted); p.setStrokeWidth(ui.dp(2)); p.setStrokeCap(Paint.Cap.ROUND); c.drawLine(x - k, y - k / 2, x, y + k / 2, p); c.drawLine(x, y + k / 2, x + k, y - k / 2, p); c.drawLine(x - k, y + k * 1.5f, x + k, y + k * 1.5f, p); } };
            back.setContentDescription("Гарыг доор нь буцаах"); back.setOnClickListener(v -> dock.run()); addView(back, new LayoutParams(ui.dp(52), -1, android.view.Gravity.END));
        }
        @Override protected void onDraw(Canvas c) { p.setColor(ui.muted); p.setAlpha(150); float x = getWidth() / 2f, y = getHeight() / 2f - ui.dp(3); c.drawRoundRect(x - ui.dp(24), y - ui.dp(2), x + ui.dp(24), y + ui.dp(2), ui.dp(2), ui.dp(2), p); p.setAlpha(255); }
        @SuppressLint("ClickableViewAccessibility") @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: x0 = e.getRawX(); y0 = e.getRawY(); fromX = card.getTranslationX(); fromY = card.getTranslationY(); return true;
                case MotionEvent.ACTION_MOVE: place(fromX + e.getRawX() - x0, fromY + e.getRawY() - y0); return true;
                case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
                    if (roomX() > 0) store.number("looseX", Math.round(1000 * card.getTranslationX() / roomX()), true); if (roomY() > 0) store.number("looseY", Math.round(1000 * card.getTranslationY() / roomY()), true); Loose.this.requestLayout(); return true;
                default: return false;
            }
        }
    }
}
