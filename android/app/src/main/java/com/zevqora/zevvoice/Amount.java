package com.zevqora.zevvoice;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

/** What is left of the month, as a voice wave: the blue bars are still to be spoken. */
final class Amount extends View {
    private static final int N = 34;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); private final ZevUi ui; private float left; private boolean low; private long born = SystemClock.uptimeMillis();
    Amount(ZevUi ui) { super(ui.c); this.ui = ui; setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); }
    void set(Usage u) { left = u == null ? 0 : (100 - u.percent) / 100f; low = u != null && u.low(); born = SystemClock.uptimeMillis(); invalidate(); }
    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), ui.dp(58)); }
    @Override protected void onDraw(Canvas c) {
        float in = ZevUi.motion() ? ZevUi.at(born, SystemClock.uptimeMillis(), 900, ZevUi.OUT) : 1, each = getWidth() / (float) N, wide = Math.min(ui.dp(5), each * .52f), mid = getHeight() / 2f, full = left * in * N;
        for (int i = 0; i < N; i++) {
            float tall = getHeight() * (.16f + .8f * Math.abs((float) (Math.sin(i * .52) * Math.sin(i * .19 + .7)))) / 2, x = i * each + (each - wide) / 2; boolean on = i < full;
            p.setColor(on ? low ? 0xffecbf5c : ZevUi.BLUE : ui.dark ? 0x33ffffff : 0x2e022259); if (!on) tall = Math.max(ui.dp(2.5f), tall * .45f);
            c.drawRoundRect(x, mid - tall, x + wide, mid + tall, wide / 2, wide / 2, p);
        }
        if (in < 1) postInvalidateOnAnimation();
    }
}
