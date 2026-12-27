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
 */
final class Glass extends Drawable {
    static final int DAY = 0xc2, NIGHT = 0xb3;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG), shine = new Paint(Paint.ANTI_ALIAS_FLAG); private final RectF r = new RectF();
    private final ZevUi ui; private final float round, thin;
    Glass(ZevUi ui, int radius) {
        this.ui = ui; round = ui.dp(radius); thin = Math.max(1, ui.dp(1)); p.setColor((ui.dark ? NIGHT : DAY) << 24 | ui.panel & 0xffffff); edge.setStyle(Paint.Style.STROKE); edge.setStrokeWidth(thin);
    }
    @Override protected void onBoundsChange(Rect b) {
        r.set(b); r.inset(thin / 2, thin / 2);
        edge.setShader(new LinearGradient(r.left, r.top, r.right, r.bottom, ui.dark ? new int[]{0x40ffffff, 0x14ffffff, 0x1fffffff} : new int[]{0xffffffff, 0x80ffffff, 0x66ffffff}, null, Shader.TileMode.CLAMP));
        shine.setShader(new LinearGradient(0, r.top, 0, r.top + Math.min(r.height(), ui.dp(90)), ui.dark ? 0x0fffffff : 0x4dffffff, 0, Shader.TileMode.CLAMP));
    }
    @Override public void draw(Canvas c) { c.drawRoundRect(r, round, round, p); c.drawRoundRect(r, round, round, shine); c.drawRoundRect(r, round, round, edge); }
    @Override public void setAlpha(int a) {}
    @Override public void setColorFilter(ColorFilter f) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    /** The land, out of focus, filling the screen without being stretched. */
    static final class Land extends Drawable {
        private final Bitmap b; private final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG); private final RectF to = new RectF();
        Land(ZevUi ui) { b = BitmapFactory.decodeResource(ui.c.getResources(), ui.dark ? R.drawable.glass_night : R.drawable.glass_day); }
        @Override public void draw(Canvas c) {
            Rect r = getBounds(); float k = Math.max(r.width() / (float) b.getWidth(), r.height() / (float) b.getHeight()), w = b.getWidth() * k, h = b.getHeight() * k;
            to.set(r.centerX() - w / 2, r.centerY() - h / 2, r.centerX() + w / 2, r.centerY() + h / 2); c.save(); c.clipRect(r); c.drawBitmap(b, null, to, p); c.restore();
        }
        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    /** The sharp land on top, melting into the one behind it. `from` and `to`: where, as a part of its height. */
    static final class Melting extends ImageView {
        private final Paint mask = new Paint(); private final float from, to;
        Melting(ZevUi ui, float from, float to) {
            super(ui.c); this.from = from; this.to = to; mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
            setImageResource(ui.dark ? R.drawable.sky_night : R.drawable.steppe); setScaleType(ScaleType.CENTER_CROP); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh) { super.onSizeChanged(w, h, ow, oh); mask.setShader(new LinearGradient(0, h * from, 0, h * to, 0xff000000, 0, Shader.TileMode.CLAMP)); }
        @Override protected void onDraw(Canvas c) { int s = c.saveLayer(0, 0, getWidth(), getHeight(), null); super.onDraw(c); c.drawRect(0, 0, getWidth(), getHeight(), mask); c.restoreToCount(s); }
    }
}
