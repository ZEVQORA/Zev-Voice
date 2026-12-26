package com.zevqora.zevvoice;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

/** A single accessible button. The two wings mirror the newest sixteen meter samples. */
final class VoiceButton extends View {
    private static final int[] IDLE = {5, 9, 16, 10, 26, 14, 32, 52, 22, 41, 69, 30, 18, 42, 20, 10};
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] levels = new float[IDLE.length];
    private final ZevUi ui;
    private final boolean recording;
    private final LinearGradient fill;
    VoiceButton(ZevUi ui, boolean recording) {
        super(ui.c);
        this.ui = ui; this.recording = recording;
        setContentDescription(recording ? "Дуусгах" : "Ярих");
        setFocusable(true);
        ui.springy(this);
        fill = new LinearGradient(0, -50, 0, 50, recording ? 0xffff796a : 0xff3bbbff,
                recording ? 0xffee2855 : 0xff0063f6, Shader.TileMode.CLAMP);
    }
    @Override public CharSequence getAccessibilityClassName() { return android.widget.Button.class.getName(); }
    void push(float amplitude) {
        System.arraycopy(levels, 1, levels, 0, levels.length - 1);
        levels[levels.length - 1] = Math.min(1, Math.max(0, amplitude));
        invalidate();
    }
    @Override protected void onDraw(Canvas c) {
        float unit = getHeight() / 146f;
        c.translate(getWidth() / 2f, getHeight() / 2f);
        c.scale(unit, unit);
        float spacing = Math.min(7, (getWidth() / (2 * unit) - 67) / IDLE.length);
        paint.setShader(null); paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < IDLE.length && spacing > 1; i++) {
            float x = 67 + spacing * (IDLE.length - 1 - i);
            float h = (recording ? 5 + levels[i] * 80 : IDLE[i]) / 2f;
            paint.setColor(ZevUi.BLUE); paint.setAlpha(34 + 11 * i);
            float r = Math.min(1.8f, spacing * .32f);
            c.drawRoundRect(x-r,-h,x+r,h,r,r,paint);
            c.drawRoundRect(-x-r,-h,-x+r,h,r,r,paint);
        }
        paint.setColor(recording ? 0x15ff4050 : 0x142090ff);
        c.drawCircle(0,0,72,paint);
        paint.setColor(recording ? 0x20ff4050 : 0x232090ff);
        c.drawCircle(0,0,63,paint);
        paint.setAlpha(255); paint.setShader(fill);
        c.drawCircle(0,0,53,paint);
        paint.setShader(null); paint.setColor(0xffffffff);
        if (recording) {
            c.drawRoundRect(-15,-15,15,15,6,6,paint);
        } else {
            c.drawRoundRect(-8,-22,8,6,8,8,paint);
            paint.setStrokeWidth(4); paint.setStyle(Paint.Style.STROKE); paint.setStrokeCap(Paint.Cap.ROUND);
            c.drawArc(-15,-16,15,14,0,180,false,paint);
            c.drawLine(0,14,0,21,paint); c.drawLine(-6,21,6,21,paint);
        }
    }
}
