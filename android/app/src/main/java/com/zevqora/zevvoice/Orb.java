package com.zevqora.zevvoice;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/** The round voice button from the site: navy while listening, with a ring and logo bars that follow the voice. */
final class Orb extends View {
    private final ZevUi ui; private final boolean thinking;
    private final Mark mark = new Mark();
    private final Paint face = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG), white = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final long born = SystemClock.uptimeMillis();
    private final float[] shown = new float[3]; private float target, before; private long last;

    Orb(ZevUi ui, boolean thinking) {
        super(ui.c); this.ui = ui; this.thinking = thinking; white.setColor(0xffffffff); ring.setColor(ZevUi.BLUE); ui.springy(this);
    }
    void push(float level) { before = target; target = Math.max(0f, Math.min(1f, level)); invalidate(); }
    @Override public CharSequence getAccessibilityClassName() { return android.widget.Button.class.getName(); }
    @Override protected void onSizeChanged(int w, int h, int a, int b) {
        face.setShader(new LinearGradient(0, h / 2f - ui.dp(36), 0, h / 2f + ui.dp(36), thinking ? 0xff5bb9fb : 0xff0c3f94, thinking ? 0xff0a84f0 : 0xff022259, Shader.TileMode.CLAMP));
        if (ui.dark && !thinking) face.setShader(new LinearGradient(0, h / 2f - ui.dp(36), 0, h / 2f + ui.dp(36), 0xff1f8df2, 0xff0a4fa8, Shader.TileMode.CLAMP));
    }
    @Override protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis(); boolean motion = ZevUi.motion();
        float x = getWidth() / 2f, y = getHeight() / 2f, r = ui.dp(36), in = motion ? ZevUi.at(born, now, 480, ZevUi.VOICE) : 1, ease = motion ? 1 - (float) Math.exp(-(last == 0 ? 16 : now - last) / 70f) : 1;
        float[] want = {before, target, (before + target) / 2}; boolean more = in < 1 || now - born < 480;
        for (int i = 0; i < 3; i++) {
            if (thinking) shown[i] = motion ? .5f + .5f * (float) Math.sin((now - born) / 190f - i * 1.1f) : 0;
            else { shown[i] += (want[i] - shown[i]) * ease; more |= Math.abs(want[i] - shown[i]) > .004f; }
        }
        float loud = thinking ? 0 : shown[1];
        ring.setAlpha(38); c.drawCircle(x, y, (r + ui.dp(7) + loud * ui.dp(9)) * in, ring);
        ring.setAlpha(60); c.drawCircle(x, y, (r + ui.dp(4) + loud * ui.dp(3)) * in, ring);
        c.drawCircle(x, y, r * (.72f + .28f * in), face);
        float k = thinking ? .35f : .5f, base = thinking ? .8f : .82f;
        mark.draw(c, white, x, y, ui.dp(33), base + shown[0] * k, base + shown[1] * k, base + shown[2] * k);
        last = now; if (more || thinking && motion) postInvalidateOnAnimation();
    }
}
