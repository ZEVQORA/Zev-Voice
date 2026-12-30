package com.zevqora.zevvoice;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;

/**
 * Clear glass: the land behind it is a picture that is out of focus already, so nothing is blurred while the user scrolls and
 * old phones stay smooth. The panel's own colour is strong enough that text on it can be read on any spot (tested).
 * At night nothing is out of focus: one even colour behind, and panels that nothing shines through.
 */
final class Glass extends Drawable {
    static final int DAY = 0x9c, NIGHT = 0xff;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG); private final RectF r = new RectF();
    private final ZevUi ui; private final float round, thin; private final int lit, rest;
    Glass(ZevUi ui, int radius) {
        this.ui = ui; round = ui.dp(radius); thin = Math.max(1, ui.dp(1)); p.setColor((ui.dark ? NIGHT : DAY) << 24 | ui.panel & 0xffffff); edge.setStyle(Paint.Style.STROKE); edge.setStrokeWidth(thin); lit = ui.dark ? 0x99ffffff : 0xf2ffffff; rest = ui.dark ? 0x24ffffff : 0x59ffffff;
    }
    @Override protected void onBoundsChange(Rect b) { r.set(b); r.inset(thin / 2, thin / 2); edge.setShader(new LinearGradient(0, r.top, 0, Math.min(r.bottom, r.top + 3 * round), lit, rest, Shader.TileMode.CLAMP)); } // light falls on the upper edge
    @Override public void draw(Canvas c) { c.drawRoundRect(r, round, round, p); c.drawRoundRect(r, round, round, edge); }
    @Override public void setAlpha(int a) {}
    @Override public void setColorFilter(ColorFilter f) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    /** The land, out of focus, filling the screen without being stretched. */
    static final class Land extends Drawable {
        private final Bitmap b; private final int night; private final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG); private final RectF to = new RectF();
        Land(ZevUi ui) { night = ui.bg; b = ui.dark ? null : BitmapFactory.decodeResource(ui.c.getResources(), R.drawable.glass_day); }
        @Override public void draw(Canvas c) {
            if (b == null) { c.drawColor(night); return; }
            Rect r = getBounds(); float k = Math.max(r.width() / (float) b.getWidth(), r.height() / (float) b.getHeight()), w = b.getWidth() * k, h = b.getHeight() * k;
            to.set(r.centerX() - w / 2, r.centerY() - h / 2, r.centerX() + w / 2, r.centerY() + h / 2); c.save(); c.clipRect(r); c.drawBitmap(b, null, to, p); c.restore();
        }
        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    /** The sharp land on top, melting into the one behind it; at night its ground has the colour of the page and nothing melts. `from` and `to`: where, as a part of its height. */
    static final class Melting extends ImageView {
        private final Paint mask = new Paint(); private final float from, to; private final boolean night;
        Melting(ZevUi ui, float from, float to) {
            super(ui.c); this.from = from; this.to = to; night = ui.dark; mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
            setImageResource(ui.dark ? R.drawable.sky_night : R.drawable.steppe); setScaleType(night ? ScaleType.MATRIX : ScaleType.CENTER_CROP); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh) { super.onSizeChanged(w, h, ow, oh); if (night) { android.graphics.drawable.Drawable d = getDrawable(); float k = 1.15f * Math.max(w / (float) d.getIntrinsicWidth(), h / (float) d.getIntrinsicHeight()); android.graphics.Matrix m = new android.graphics.Matrix(); m.setScale(k, k); m.postTranslate(w - d.getIntrinsicWidth() * k, h - d.getIntrinsicHeight() * k); setImageMatrix(m); } // the ger, low on the right
            mask.setShader(new LinearGradient(0, h * from, 0, h * to, 0xff000000, 0, Shader.TileMode.CLAMP)); }
        @Override protected void onDraw(Canvas c) { if (night) { super.onDraw(c); return; } int s = c.saveLayer(0, 0, getWidth(), getHeight(), null); super.onDraw(c); c.drawRect(0, 0, getWidth(), getHeight(), mask); c.restoreToCount(s); }
    }
}
