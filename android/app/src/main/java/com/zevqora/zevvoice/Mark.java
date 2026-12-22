package com.zevqora.zevvoice;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/** The Zev mark from site/app/icon.svg as three separate bars, so they can move with a voice. Same numbers as ios Brand.swift. */
final class Mark {
    static final float WIDTH = 211f, HEIGHT = 245.5f;
    /** Each row: first point, then cubic curves of six numbers. */
    private static final float[][] BARS = {
            {0f, 110.2f, 0f, 93.69f, 13.39f, 80.3f, 29.9f, 80.3f, 46.41f, 80.3f, 59.8f, 93.69f, 59.8f, 110.2f, 59.8f, 110.2f, 59.8f, 157.4f, 59.8f, 157.4f, 59.8f, 173.91f, 46.41f, 187.3f, 29.9f, 187.3f, 13.39f, 187.3f, 0f, 173.91f, 0f, 157.4f},
            {74.5f, 31.63f, 74.5f, 14.16f, 88.66f, 0f, 106.13f, 0f, 123.59f, 0f, 137.75f, 14.16f, 137.75f, 31.63f, 137.75f, 31.63f, 137.75f, 158f, 137.75f, 158f, 137.75f, 210f, 90f, 247f, 41f, 245.3f, 35f, 245.2f, 33f, 238f, 39.5f, 234f, 60f, 222f, 74.5f, 200f, 74.5f, 178f},
            {152f, 90.4f, 152f, 74.16f, 165.16f, 61f, 181.4f, 61f, 197.64f, 61f, 210.8f, 74.16f, 210.8f, 90.4f, 210.8f, 90.4f, 210.8f, 157.9f, 210.8f, 157.9f, 210.8f, 174.14f, 197.64f, 187.3f, 181.4f, 187.3f, 165.16f, 187.3f, 152f, 174.14f, 152f, 157.9f},
    };
    /** The height each bar grows from, near the middle of its straight part. */
    private static final float[] MIDDLE = {136, 100, 118};
    private final Path[] bars = new Path[3];

    Mark() {
        for (int i = 0; i < 3; i++) {
            float[] b = BARS[i]; Path p = bars[i] = new Path(); p.moveTo(b[0], b[1]);
            for (int n = 2; n < b.length; n += 6) p.cubicTo(b[n], b[n + 1], b[n + 2], b[n + 3], b[n + 4], b[n + 5]);
            p.close();
        }
    }
    /** Centred on x, y. The scales stretch each bar up and down; 1 is the logo as drawn. */
    void draw(Canvas c, Paint paint, float x, float y, float height, float a, float b, float d) {
        float k = height / HEIGHT;
        for (int i = 0; i < 3; i++) {
            float s = i == 0 ? a : i == 1 ? b : d; if (s <= 0) continue;
            c.save(); c.translate(x - WIDTH * k / 2, y - height / 2); c.scale(k, k); c.scale(1, s, 0, MIDDLE[i]); c.drawPath(bars[i], paint); c.restore();
        }
    }
    void draw(Canvas c, Paint paint, float x, float y, float height) { draw(c, paint, x, y, height, 1, 1, 1); }
}
