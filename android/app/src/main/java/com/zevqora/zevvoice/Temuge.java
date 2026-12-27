package com.zevqora.zevvoice;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/** Temuge, floating as on the site. Tap for a smile. Decoration only: screen readers skip it. */
final class Temuge extends View {
    enum Pose {
        WINK(R.drawable.temuge_wink), HAPPY(R.drawable.temuge_happy), LISTEN(R.drawable.temuge_listen), THINK(R.drawable.temuge_think);
        final int art; Pose(int art) { this.art = art; }
    }
    private final ZevUi ui; private final Mark mark = new Mark();
    private final Bitmap[] art = new Bitmap[Pose.values().length];
    private final Paint image = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG), blue = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG), spark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private Pose pose = Pose.WINK, old; private long changed = SystemClock.uptimeMillis() - 5000, burst, smileUntil;

    Temuge(ZevUi ui) {
        super(ui.c); this.ui = ui; edge.setColor(0xffffffff); edge.setStyle(Paint.Style.STROKE); edge.setStrokeWidth(14); edge.setStrokeJoin(Paint.Join.ROUND);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setOnClickListener(v -> cheer());
    }
    private static Bitmap face; private static android.graphics.BitmapShader skin; private static final Paint round = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    /** Only the face, in a circle: the button that calls Zev. It never moves. */
    static void face(ZevUi ui, Canvas c, float x, float y, float r) {
        if (face == null) { BitmapFactory.Options o = new BitmapFactory.Options(); o.inSampleSize = 2; o.inScaled = false; Bitmap all = BitmapFactory.decodeResource(ui.c.getResources(), R.drawable.temuge_listen, o); float k = all.getWidth() / 720f; face = Bitmap.createBitmap(all, Math.round(230 * k), Math.round(60 * k), Math.round(286 * k), Math.round(286 * k)); skin = new android.graphics.BitmapShader(face, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP); }
        round.setShader(null); round.setColor(ui.dark ? 0xff2b62ad : 0xffb4dcfd); c.drawCircle(x, y, r, round);
        android.graphics.Matrix m = new android.graphics.Matrix(); float k = 2 * r / face.getWidth(); m.setScale(k, k); m.postTranslate(x - r, y - r); skin.setLocalMatrix(m); round.setShader(skin); c.drawCircle(x, y, r, round);
    }
    void pose(Pose p) { if (p == pose) return; old = pose; pose = p; changed = SystemClock.uptimeMillis(); smileUntil = 0; invalidate(); }
    void cheer() { burst = changed = SystemClock.uptimeMillis(); smileUntil = burst + 1700; invalidate(); }
    private Bitmap art(Pose p) { int i = p.ordinal(); return art[i] == null ? art[i] = BitmapFactory.decodeResource(getResources(), p.art) : art[i]; }

    @Override protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis(); boolean motion = ZevUi.motion(), smiling = now < smileUntil;
        Pose show = smiling ? Pose.HAPPY : pose; Bitmap b = art(show);
        float k = Math.min(getWidth() / (float) b.getWidth(), getHeight() / (b.getHeight() * 1.05f)), w = b.getWidth() * k, h = b.getHeight() * k, x = getWidth() / 2f, y = getHeight() / 2f;
        double t = motion ? now / 7000.0 * 2 * Math.PI : Math.PI / 2;
        float in = motion ? ZevUi.at(changed, now, 560, ZevUi.VOICE) : 1, s = .9f + .1f * in;
        c.save(); c.translate((float) Math.sin(t) * w * .004f, (float) Math.cos(t) * h * .016f); c.rotate((float) Math.sin(t) * .7f, x, y); c.scale(s, 2 - s, x, y + h / 2);
        box.set(x - w / 2, y - h / 2, x + w / 2, y + h / 2); c.drawBitmap(b, null, box, image);
        if (show == Pose.WINK) palm(c, box.left + w * .886f, box.top + h * .445f, h * .2f, motion ? now : 0);
        c.restore();
        if (motion && now - burst < 900) burst(c, x, y, h, (now - burst) / 900f);
        if (motion && isShown()) postInvalidateOnAnimation(); else if (smiling) postInvalidateDelayed(smileUntil - now + 1);
    }
    /** The glowing mark above the open hand. Its bars talk gently. */
    private void palm(Canvas c, float x, float y, float h, long now) {
        if (glow.getShader() == null) {
            glow.setShader(new RadialGradient(0, 0, 1, new int[]{0xf0bef0ff, 0x805ecdff, 0x005ecdff}, new float[]{0, .42f, 1}, Shader.TileMode.CLAMP));
            blue.setShader(new LinearGradient(0, 0, 0, Mark.HEIGHT, 0xff35abff, 0xff0a72e0, Shader.TileMode.CLAMP));
        }
        float g = h * .85f * (1 + (now == 0 ? 0 : .06f * (float) Math.sin(now / 600.0)));
        c.save(); c.translate(x, y); c.scale(g, g); c.drawCircle(0, 0, 1, glow); c.restore();
        float a = now == 0 ? 1 : 1 + .09f * (float) Math.sin(now / 310.0), b = now == 0 ? 1 : 1 + .07f * (float) Math.sin(now / 270.0 + 1.3), d = now == 0 ? 1 : 1 + .1f * (float) Math.sin(now / 350.0 + 2.4);
        mark.draw(c, edge, x, y, h, a, b, d); mark.draw(c, blue, x, y, h, a, b, d);
    }
    private void burst(Canvas c, float x, float y, float h, float f) {
        float e = ZevUi.OUT.getInterpolation(f), fade = f < .6f ? 1 : (1 - f) / .4f;
        for (int i = 0; i < 18; i++) {
            spark.setColor(i % 3 == 0 ? 0xffecbf5c : i % 3 == 1 ? 0xffffffff : ZevUi.BLUE); spark.setAlpha(Math.round(255 * fade));
            float len = ui.dp(9 + i * 7 % 11) * (.2f + .8f * e), r = h * (.34f + .26f * e);
            c.save(); c.rotate(i * 20, x, y); box.set(x - ui.dp(2), y - r - len, x + ui.dp(2), y - r); c.drawRoundRect(box, ui.dp(2), ui.dp(2), spark); c.restore();
        }
    }
    @Override protected void onVisibilityChanged(View v, int visibility) { super.onVisibilityChanged(v, visibility); if (visibility == VISIBLE) invalidate(); }
    @Override public void onWindowFocusChanged(boolean focus) { super.onWindowFocusChanged(focus); invalidate(); }
}
