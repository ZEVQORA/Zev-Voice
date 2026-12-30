package com.zevqora.zevvoice;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/** Pieces of the site's scenery: the sky behind everything, and Temuge's speech bubble. */
final class Scene {
    private Scene() {}

    /** Morning over the steppe by day, stars at night. Fills the screen from the ground up. */
    static final class Sky extends View {
        private final Bitmap art; private final Matrix m = new Matrix(); private final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG); private float shift; private final boolean night; // then the ger with its light stays in sight, on the right
        Sky(ZevUi ui) { super(ui.c); night = ui.dark; art = BitmapFactory.decodeResource(getResources(), ui.dark ? R.drawable.sky_night : R.drawable.sky_day); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); }
        /** The land moves slower than the page. */
        void scrolled(int y) { shift = Math.min(y * .12f, getHeight() * .05f); invalidate(); }
        @Override protected void onDraw(Canvas c) {
            float k = 1.06f * Math.max(getWidth() / (float) art.getWidth(), getHeight() / (float) art.getHeight());
            m.setScale(k, k); m.postTranslate((getWidth() - art.getWidth() * k) / (night ? 1 : 2), getHeight() - art.getHeight() * k + getHeight() * .05f - shift); c.drawBitmap(art, m, p);
        }
    }

    /** Hears a phrase, then types it, as on the site. A picture of what the app does, not a live result. */
    static final class Bubble extends View {
        private static final String[] SAY = {"Сайн байна уу?", "Маргааш meeting хэдэн цагт вэ?", "Өнөөдөр гоё өдөр байна."};
        private final ZevUi ui; private final Paint box = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG), blue = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF(); private final android.graphics.Path shape = new android.graphics.Path(); private final long born = SystemClock.uptimeMillis();
        Bubble(ZevUi ui) {
            super(ui.c); this.ui = ui; box.setColor(ui.panel); box.setShadowLayer(ui.dp(14), 0, ui.dp(8), 0x38022259);
            text.setColor(ui.fg); text.setTypeface(ui.medium); text.setTextSize(ui.dp(16)); blue.setColor(ZevUi.BLUE); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), ui.dp(76)); }
        @Override protected void onDraw(Canvas c) {
            boolean motion = ZevUi.motion(); long t = SystemClock.uptimeMillis() - born, one = 5400; String s = SAY[motion ? (int) (t / one % SAY.length) : 0]; t %= one;
            boolean hearing = motion && t < 1150; int n = motion ? Math.max(0, Math.min(s.length(), (int) ((t - 1150) / 48))) : s.length();
            float pad = ui.dp(17), wave = ui.dp(34), wide = pad * 2 + wave + text.measureText(s) + ui.dp(6), left = ui.dp(6), top = ui.dp(8), h = ui.dp(54), big = ui.dp(22), small = ui.dp(6), mid = top + h / 2;
            r.set(left, top, left + Math.min(wide, getWidth() - left * 2), top + h); shape.reset(); shape.addRoundRect(r, new float[]{big, big, big, big, big, big, small, small}, android.graphics.Path.Direction.CW); c.drawPath(shape, box);
            for (int i = 0; i < 5; i++) {
                float a = hearing ? .3f + .7f * Math.abs((float) Math.sin(t / 200.0 + i * 1.7)) : .17f, half = ui.dp(11) * a, x = left + pad + i * ui.dp(5.5f);
                c.drawRoundRect(x, mid - half, x + ui.dp(3.3f), mid + half, ui.dp(2), ui.dp(2), blue);
            }
            String shown = s.substring(0, n); float x = left + pad + wave; c.drawText(shown, x, mid - (text.ascent() + text.descent()) / 2, text);
            if (motion && (n < s.length() || t / 530 % 2 == 0)) c.drawRect(x + text.measureText(shown) + ui.dp(2), mid - ui.dp(10), x + text.measureText(shown) + ui.dp(4), mid + ui.dp(10), blue);
            if (motion && isShown()) postInvalidateOnAnimation();
        }
        @Override public void onWindowFocusChanged(boolean focus) { super.onWindowFocusChanged(focus); invalidate(); }
    }

    /** Where you are in the set-up: a small voice wave with one bar per step. */
    static final class Steps extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); private final ZevUi ui; private final int all, now; private final long born = SystemClock.uptimeMillis();
        Steps(ZevUi ui, int all, int now) { super(ui.c); this.ui = ui; this.all = all; this.now = now; setContentDescription("Алхам " + now + ", нийт " + all); }
        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(ui.dp(9) * all, ui.dp(30)); }
        @Override protected void onDraw(Canvas c) {
            float f = ZevUi.motion() ? ZevUi.at(born, SystemClock.uptimeMillis(), 560, ZevUi.VOICE) : 1, mid = getHeight() / 2f;
            for (int i = 1; i <= all; i++) {
                float half = ui.dp(i == now ? 5 + 8 * f : i == now - 1 ? 13 - 8 * f : 5), x = (i - 1) * ui.dp(9) + ui.dp(2);
                p.setColor(i <= now ? ui.accent : ui.muted); p.setAlpha(i <= now ? 255 : 90); c.drawRoundRect(x, mid - half, x + ui.dp(4), mid + half, ui.dp(2), ui.dp(2), p);
            }
            if (f != 1 || SystemClock.uptimeMillis() - born < 560) postInvalidateOnAnimation();
        }
    }
}
