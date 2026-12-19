package com.zevqora.zevvoice;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Live microphone level only: bars move with real input, never as decoration. */
final class LevelView extends View {
    private final float[] levels = new float[40];
    private int head;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bar = new RectF();

    LevelView(Context c, int color) {
        super(c);
        paint.setColor(color);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void push(float level) {
        levels[head] = Math.max(0f, Math.min(1f, level));
        head = (head + 1) % levels.length;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        int n = levels.length;
        float slot = w / n, gap = Math.max(1f, slot * 0.35f), mid = h / 2f;
        for (int k = 0; k < n; k++) {
            float v = levels[(head + k) % n];
            float half = Math.max(h * 0.04f, v * h * 0.48f);
            float x = k * slot + gap / 2;
            bar.set(x, mid - half, x + slot - gap, mid + half);
            canvas.drawRoundRect(bar, slot, slot, paint);
        }
    }
}
