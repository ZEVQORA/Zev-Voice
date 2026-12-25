package com.zevqora.zevvoice;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/** The voice wave. While listening, bars move with real microphone input only. While waiting for the text, three dots hop. */
final class LevelView extends View {
    private static final int HALF = 20;
    private final float[] target = new float[HALF], shown = new float[HALF];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bar = new RectF();
    private final boolean thinking; private final int color;
    private final long born = SystemClock.uptimeMillis();
    private long last;

    LevelView(ZevUi ui, boolean thinking) {
        super(ui.c); this.thinking = thinking; this.color = ui.voice;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    /** The newest sound is in the middle and travels outwards. */
    void push(float level) {
        System.arraycopy(target, 0, target, 1, HALF - 1);
        target[0] = Math.max(0f, Math.min(1f, level)); invalidate();
    }
    @Override protected void onSizeChanged(int w, int h, int a, int b) {
        if (color != ZevUi.BLUE) { paint.setColor(color); return; } // a theme with its own colour
        paint.setShader(new LinearGradient(0, 0, w, 0, new int[]{0xff5bb9fb, 0xff179bfc, 0xff0b74db}, null, Shader.TileMode.CLAMP));
    }
    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), d = getResources().getDisplayMetrics().density, mid = h / 2; if (w <= 0 || h <= 0) return;
        long now = SystemClock.uptimeMillis(); boolean motion = ZevUi.motion(), more = false;
        if (thinking) {
            for (int i = 0; i < 3; i++) {
                float t = ((now - born) / 1200f - i * .1f) % 1f, hop = motion && t > 0 && t < .6f ? (float) Math.sin(t / .6f * Math.PI) : 0, r = d * 5;
                c.drawCircle(w / 2 + (i - 1) * d * 20, mid - hop * d * 13, r, paint);
            }
            more = motion;
        } else {
            float step = Math.min(w / (2 * HALF), d * 9), thick = Math.max(d * 2, step * .5f), ease = motion ? 1 - (float) Math.exp(-(last == 0 ? 16 : now - last) / 55f) : 1;
            for (int i = 0; i < HALF; i++) {
                shown[i] += (target[i] - shown[i]) * ease; more |= Math.abs(target[i] - shown[i]) > .004f;
                float half = Math.max(thick / 2, shown[i] * (1 - i / (HALF * 1.35f)) * h * .5f), x = (i + .5f) * step;
                for (int side = -1; side <= 1; side += 2) { bar.set(w / 2 + side * x - thick / 2, mid - half, w / 2 + side * x + thick / 2, mid + half); c.drawRoundRect(bar, thick, thick, paint); }
            }
        }
        last = now; if (more) postInvalidateOnAnimation();
    }
}
