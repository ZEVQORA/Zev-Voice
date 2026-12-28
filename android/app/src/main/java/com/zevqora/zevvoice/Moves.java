package com.zevqora.zevvoice;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

/** How the app moves from one thing to the next. Everything can be touched at once; only the drawing follows. */
final class Moves {
    private Moves() {}

    /** The old page lets go: it fades over the new one, in the overlay, where no finger and no screen reader finds it. */
    static void leave(ZevUi ui, ViewGroup stage, View old, int way) {
        if (!ZevUi.motion() || !stage.isLaidOut() || old.getWidth() == 0) { stage.removeView(old); return; }
        android.view.ViewGroupOverlay over = stage.getOverlay(); over.add(old); old.animate().cancel();
        old.animate().alpha(0).translationX(-way * ui.dp(22)).setStartDelay(0).setDuration(130).setInterpolator(ZevUi.OUT).withLayer().withEndAction(() -> over.remove(old));
    }
    /** The new page arrives piece by piece, from the side it lies on. `way`: 1 deeper or to the right, -1 back, 0 from below. */
    static void enter(ZevUi ui, LinearLayout page, int from, int way) {
        if (!ZevUi.motion()) return;
        for (int i = from, n = 0; i < page.getChildCount(); i++, n++) {
            View v = page.getChildAt(i); int far = ui.dp(20 + 9 * Math.min(n, 6)); v.setAlpha(0); v.setTranslationX(way * far); v.setTranslationY(way == 0 ? far : 0);
            v.animate().alpha(1).translationX(0).translationY(0).setStartDelay(40 + 22 * Math.min(n, 6)).setDuration(420).setInterpolator(ZevUi.OUT);
        }
    }
    /** Buttons and cards above the keys come up one after another. A keyboard that is not on the screen does not move. */
    static void rows(ZevUi ui, ViewGroup panel) {
        if (!ZevUi.motion() || !panel.isAttachedToWindow()) return; int n = 0;
        for (int i = 0; i < panel.getChildCount(); i++) {
            View row = panel.getChildAt(i); ViewGroup many = row instanceof LinearLayout && ((LinearLayout) row).getChildAt(0) instanceof android.widget.Button ? (ViewGroup) row : null;
            for (int k = 0; k < (many == null ? 1 : many.getChildCount()); k++) {
                View v = many == null ? row : many.getChildAt(k); v.setAlpha(0); v.setTranslationY(ui.dp(9));
                v.animate().alpha(1).translationY(0).setStartDelay(26L * Math.min(n++, 6)).setDuration(280).setInterpolator(ZevUi.OUT);
            }
        }
    }

    /** A row in which one thing is chosen. What marks it slides to the next one, its front edge first. */
    static class Slide extends LinearLayout {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); private final RectF from = new RectF(), to = new RectF(); private final float round; private int chosen, was; private long since;
        Slide(ZevUi ui, int color, int radius) { super(ui.c); p.setColor(color); round = ui.dp(radius); setWillNotDraw(false); }
        void choose(int now, int before) { chosen = now; was = before; since = now == before ? 0 : SystemClock.uptimeMillis(); invalidate(); }
        void spot(int i, RectF r) { View v = getChildAt(i); r.set(v.getLeft(), v.getTop(), v.getRight(), v.getBottom()); }
        @Override protected void onDraw(Canvas c) {
            super.onDraw(c); if (chosen < 0 || chosen >= getChildCount()) return; long now = SystemClock.uptimeMillis(); spot(chosen, to);
            if (since != 0 && now - since < 440 && ZevUi.motion() && was >= 0 && was < getChildCount()) {
                spot(was, from); float front = ZevUi.at(since, now, 330, ZevUi.OUT), back = ZevUi.at(since + 60, now, 380, ZevUi.OUT); boolean right = to.left > from.left;
                to.left = from.left + (to.left - from.left) * (right ? back : front); to.right = from.right + (to.right - from.right) * (right ? front : back); postInvalidateOnAnimation();
            }
            c.drawRoundRect(to, round, round, p);
        }
    }

    /** A tick that is drawn by a hand when it has just been chosen. */
    static final class Tick extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); private final Path whole = new Path(), part = new Path(); private final PathMeasure length = new PathMeasure(); private final long born; private final int side;
        Tick(ZevUi ui, int color, int dp, boolean fresh) {
            super(ui.c); side = ui.dp(dp); born = fresh ? SystemClock.uptimeMillis() : 0; p.setColor(color); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(side * .1f); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
            whole.moveTo(side * .18f, side * .54f); whole.lineTo(side * .41f, side * .76f); whole.lineTo(side * .82f, side * .27f); length.setPath(whole, false); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(side, side); }
        @Override protected void onDraw(Canvas c) {
            float f = born == 0 || !ZevUi.motion() ? 1 : ZevUi.at(born, SystemClock.uptimeMillis(), 320, ZevUi.OUT); if (f >= 1) { c.drawPath(whole, p); return; }
            part.reset(); length.getSegment(0, length.getLength() * f, part, true); c.drawPath(part, p); postInvalidateOnAnimation();
        }
    }
}
