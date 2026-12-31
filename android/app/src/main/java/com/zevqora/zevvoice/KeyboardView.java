package com.zevqora.zevvoice;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;
import android.view.inputmethod.EditorInfo;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Draws the keys and turns fingers into key presses. Knows nothing about text fields. */
final class KeyboardView extends View {
    interface Listener {
        void key(Keys.Key key, String text);
        void suggestion(String text);
        void mic();
        /** Temuge's face: ask Zev. */
        void temuge();
        void toggleConvert();
        void pickKeyboard();
        void moveCursor(int steps);
        void deleteWord();
        /** The finger slid over the letters of a word. */
        void slid(Glide.Way way);
        /** The line over the emoji: looks for one by a word. Then a found one, or the cross. */
        void hunt(); void found(String emoji); void hunted();
        /** A key went down. Low for space, delete, return and the other side keys. */
        void tapped(boolean low);
    }
    private static final int STRIP = 52;
    private final ZevUi ui;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF(); private final Path path = new Path();
    private final Mark mark = new Mark();
    private final Typeface regular, medium;
    /** Whose keyboard it looks like, Keys.ZEV and so on. */
    private final int make;
    // Motion: when each thing last changed. Presses act at once; only the drawing follows.
    private long opened, turned, heard, toolsAt; private String toolNames = ""; private boolean moving; private float fade = 1, lift;
    private String turnedTo = ""; private String[] words = {}; private long[] wordsAt = {};
    private static final class Gone { final Keys.Key key; final long at; Gone(Keys.Key k, long at) { key = k; this.at = at; } }
    private final List<Gone> gone = new ArrayList<>();

    private List<Keys.Key> keys = Collections.emptyList();
    private List<Typist.Suggestion> suggestions = Collections.emptyList();
    Keys.Page page = Keys.Page.MN;
    /** How far the emoji are scrolled, and the finger that scrolls them. */
    private float scroll; private final android.widget.OverScroller roll; private android.view.VelocityTracker speed; private int grabbed = -1; private float grabX, grabY, lastY; private boolean moved; private Keys.Key held; private final Paint gray = new Paint(Paint.ANTI_ALIAS_FLAG);
    int layout; // Keys.SPLIT, LEFT, RIGHT or 0
    boolean idle = true; // nobody types: room for the choice between Latin and Cyrillic. While somebody types the words have the whole strip
    boolean convertible = true; // false: automatic correction is off in the settings
    boolean shift, capsLock, english, convert, micOn, stripVisible, haptics = true, password, sliding;
    /** askOn: Temuge stands at the left of the idle tools. asks: the keys write into Zev's line, which has the strip's place, and Return asks. */
    boolean askOn, asks; /** The row of what is saved for this field stands in the strip's place. */
    boolean filled; Keys.Field field = Keys.Field.TEXT; int action; // what Return does in this field, 0: a new line (ZevKeyboard.action)

    /** The word an emoji is looked for by, while the keys write into it, and what was found. Null: nothing is looked for. */
    String hunt; List<String> found = Collections.emptyList();
    /** Something the keyboard can do when there is no word to suggest: at most two, beside the voice key. */
    static final class Tool { final String text, hint; final boolean clip; final Runnable run; Tool(String text, String hint, boolean clip, Runnable run) { this.text = text; this.hint = hint; this.clip = clip; this.run = run; } }
    private List<Tool> tools = Collections.emptyList();

    private static final class Touch { Keys.Key key; float x0, y0, x; Trail trail; boolean dragging, repeated, used; int choice = -1; boolean open; long since = SystemClock.uptimeMillis(); Runnable timer; }
    /** The way of a finger that slides over a word: drawn while it is on, and for a moment after. */
    private static final class Trail {
        float[] x = new float[64], y = new float[64]; int n; boolean on; long ended;
        void add(float a, float b) { if (n > 0 && Math.hypot(a - x[n - 1], b - y[n - 1]) < 1) return; if (n == x.length) { if (n > 4000) return; x = java.util.Arrays.copyOf(x, n * 2); y = java.util.Arrays.copyOf(y, n * 2); } x[n] = a; y[n++] = b; }
    }
    private Trail left; // the last one, fading
    private final android.util.SparseArray<Touch> touches = new android.util.SparseArray<>();
    private final List<RectF> stripBoxes = new ArrayList<>(); private final List<Runnable> stripActions = new ArrayList<>(); private final List<String> stripNames = new ArrayList<>();
    private int stripDown = -1, hovered = -1;

    KeyboardView(Context c, ZevUi ui, Listener listener) {
        super(c); this.ui = ui; this.listener = listener; make = ui.skin == null ? Keys.ZEV : ui.skin.make;
        // The phone's own font, also when its owner put in another one; the brand's or a bold one for those who choose it.
        int font = ui.skin == null ? 0 : ui.skin.font; regular = font == 1 ? ui.regular : Typeface.create(Typeface.DEFAULT, font == 2 ? Typeface.BOLD : Typeface.NORMAL);
        medium = font == 1 ? ui.medium : font == 2 ? regular : android.os.Build.VERSION.SDK_INT >= 28 ? Typeface.create(Typeface.DEFAULT, 500, false) : Typeface.create("sans-serif-medium", Typeface.NORMAL);
        roll = new android.widget.OverScroller(c);
        text.setTextAlign(Paint.Align.CENTER);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }
    private float d(float v) { return v * getResources().getDisplayMetrics().density; }
    private boolean landscape() { return getResources().getConfiguration().screenWidthDp > getResources().getConfiguration().screenHeightDp; }
    /** 0 low, 1 usual, 2 tall: the user's choice. */
    int tall = 1; private static final float[] TALL = {.88f, 1, 1.13f};
    /** Of four rows. Samsung's has a row of numbers more, in a little more room. */
    private float rowHeight() { return d(landscape() ? 42 : 50) * TALL[Math.max(0, Math.min(2, tall))] * (make != Keys.SAMSUNG ? 1 : landscape() ? 1.13f : 1.06f); }
    private float stripHeight() { return stripVisible ? d(STRIP) : asks || filled ? 0 : d(6); }

    /** The full height with the top strip; the voice stage takes the same room, so nothing jumps. */
    int fullHeight() { return Math.round(d(STRIP) + 4 * rowHeight() + d(4)); }
    /** The strip's place to the pixel, for the row in which the user writes to Zev. */
    int stripRoom() { return fullHeight() - Math.round(4 * rowHeight() + d(4)); }
    /** The keys are back after the voice stage: their letters roll in. */
    void back() { turned = SystemClock.uptimeMillis(); invalidate(); }
    /** What was said is in the field: the voice key shows a tick for a moment. */
    void heard() { heard = SystemClock.uptimeMillis(); invalidate(); }
    /** The keyboard came up: the voice mark speaks itself in. */
    void appear() { opened = SystemClock.uptimeMillis(); invalidate(); }
    private float at(long since, long ms, android.view.animation.Interpolator curve) {
        long now = SystemClock.uptimeMillis(); if (now - since >= ms || !ZevUi.motion()) return 1;
        moving = true; return ZevUi.at(since, now, ms, curve);
    }
    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), Math.round(stripHeight() + 4 * rowHeight() + d(4))); }
    @Override protected void onSizeChanged(int w, int h, int a, int b) { relayout(); }
    void relayout() {
        String now = page.name(); if (!now.equals(turnedTo)) { if (!turnedTo.isEmpty()) turned = SystemClock.uptimeMillis(); turnedTo = now; gone.clear(); }
        if (getWidth() > 0) keys = Keys.layout(page, Math.round(scroll), getWidth(), stripHeight(), rowHeight(), make, field);
        if (layout != 0 && getWidth() > 0) keys = Keys.arrange(keys, layout, getWidth());
        buildStrip(); invalidate();
    }
    /** Opens the emoji at a group, or goes there. */
    void emoji(int group) {
        float to = Math.min(Keys.tops(getWidth(), rowHeight())[group], Keys.farthest(getWidth(), rowHeight())); roll.forceFinished(true);
        if (page != Keys.Page.EMOJI || !ZevUi.motion()) { page = Keys.Page.EMOJI; scroll = to; relayout(); return; }
        // From far away only the last part is seen.
        if (Math.abs(to - scroll) > 4 * rowHeight()) scroll = to + Math.signum(scroll - to) * 2 * rowHeight();
        roll.startScroll(0, Math.round(scroll), 0, Math.round(to - scroll), 260); relayout();
    }
    private boolean grid(float y) { return page == Keys.Page.EMOJI && y >= stripHeight() && y < stripHeight() + 3 * rowHeight(); }
    private void scrollTo(float y) { scroll = Math.max(0, Math.min(Keys.farthest(getWidth(), rowHeight()), y)); relayout(); }
    @Override public void computeScroll() { if (page == Keys.Page.EMOJI && roll.computeScrollOffset()) { scrollTo(roll.getCurrY()); postInvalidateOnAnimation(); } }
    void show(List<Typist.Suggestion> s, List<Tool> t) { suggestions = s; tools = s.isEmpty() ? t : Collections.<Tool>emptyList(); buildStrip(); invalidate(); }
    void stop() { for (int i = 0; i < touches.size(); i++) handler.removeCallbacks(touches.valueAt(i).timer); touches.clear(); gone.clear(); left = null; stripDown = grabbed = -1; held = null; invalidate(); }

    // ---- top strip ----

    private void buildStrip() {
        stripBoxes.clear(); stripActions.clear(); stripNames.clear();
        if (!stripVisible || getWidth() == 0) return;
        float h = d(STRIP), left = d(7), right = getWidth() - d(6);
        if (hunt != null) {
            slot(right - d(42), right, h, () -> listener.hunted(), "Хайлтыг хаах"); right -= d(44); left = Math.max(d(126), getWidth() * .3f);
            int n = Math.min(found.size(), (int) ((right - left) / d(39))); float w = (right - left) / Math.max(n, 1); for (int i = 0; i < n; i++) { String e = found.get(i); slot(left + i * w, left + (i + 1) * w, h, () -> listener.found(e), e); }
            return;
        }
        if (page == Keys.Page.EMOJI) { if (micOn) { slot(right - d(48), right, h, () -> listener.mic(), "Ярьж бичих"); right -= d(50); } slot(left, right, h, () -> listener.hunt(), "Эможи хайх"); return; }
        if (askOn) { slot(d(4), d(46), h, () -> listener.temuge(), "Зэвээс асуух"); left = d(47); }
        if (toggle()) { slot(left, left + d(64), h, () -> listener.toggleConvert(), convert ? "Кирилл болгож байна. Латинаар үлдээх" : "Латинаар үлдээж байна. Кирилл болгох"); left += d(68); }
        if (micOn) { slot(right - d(48), right, h, () -> listener.mic(), "Ярьж бичих"); right -= d(50); }
        StringBuilder names = new StringBuilder(); for (Tool t : tools) names.append(t.text).append('\n'); if (!toolNames.contentEquals(names)) { toolNames = names.toString(); toolsAt = SystemClock.uptimeMillis(); }
        int n = suggestions.size(); String[] fresh = new String[n]; long[] when = new long[n];
        for (int i = 0; i < n; i++) { fresh[i] = suggestions.get(i).text; when[i] = i < words.length && words[i].equals(fresh[i]) ? wordsAt[i] : SystemClock.uptimeMillis(); }
        words = fresh; wordsAt = when;
        for (int i = 0; i < n; i++) {
            String s = suggestions.get(i).text; float w = (right - left) / n;
            slot(left + i * w, left + (i + 1) * w, h, () -> listener.suggestion(s), s);
        }
        for (int i = 0; i < tools.size(); i++) { float w = (right - left) / tools.size(); slot(left + i * w, left + (i + 1) * w, h, tools.get(i).run, tools.get(i).hint); }
    }
    private boolean toggle() { return english && convertible && (convert || idle) && tools.isEmpty(); }
    private void slot(float a, float b, float h, Runnable run, String name) { stripBoxes.add(new RectF(a, 0, b, h)); stripActions.add(run); stripNames.add(name); }

    private void drawStrip(Canvas c) {
        float mid = d(STRIP) / 2;
        box.set(d(4), d(4), getWidth() - d(4), d(STRIP - 3)); if (make == Keys.ZEV) round(c, box, 18, ui.panel); // one white pill, as on the site
        if (hunt != null) {
            float end = stripBoxes.size() > 1 ? stripBoxes.get(1).left - d(4) : Math.max(d(122), getWidth() * .3f - d(4)); box.set(d(9), d(9), end, d(STRIP - 8)); round(c, box, 13, ui.soft); c.save(); c.scale(.8f, .8f, d(24), mid); search(c, d(24), mid); c.restore();
            float room = end - d(48); text.setTypeface(regular); text.setTextSize(d(15)); String s = hunt.isEmpty() ? "Хайх үг" : hunt; while (s.length() > 1 && text.measureText(s) > room) s = s.substring(1); // the end of a long word is what is written now
            text.setTextAlign(Paint.Align.LEFT); text.setColor(ui.fg); text.setAlpha(hunt.isEmpty() ? 150 : 255); c.drawText(s, d(38), mid - (text.ascent() + text.descent()) / 2, text); float caret = d(38) + (hunt.isEmpty() ? -d(3) : text.measureText(s) + d(1.5f)); text.setAlpha(255); text.setTextAlign(Paint.Align.CENTER);
            paint.setColor(ui.voice); c.drawRoundRect(caret, mid - d(9), caret + d(2), mid + d(9), d(1), d(1), paint);
            for (int i = 0; i < stripBoxes.size(); i++) { RectF r = stripBoxes.get(i); if (i == stripDown) { box.set(r.left + d(1), d(9), r.right - d(1), d(STRIP - 8)); round(c, box, 13, ui.control); } if (i == 0) { stroke(); float x = r.centerX(), k = d(5.5f); c.drawLine(x - k, mid - k, x + k, mid + k, paint); c.drawLine(x - k, mid + k, x + k, mid - k, paint); paint.setStyle(Paint.Style.FILL); } else label(c, found.get(i - 1), r.centerX(), mid, 25, ui.fg, regular, r.width() - d(2)); }
            if (stripBoxes.size() == 1) label(c, "Олдсонгүй", (end + stripBoxes.get(0).left) / 2, mid, 14.5f, ui.muted, regular, stripBoxes.get(0).left - end - d(8));
            return;
        }
        if (page == Keys.Page.EMOJI) {
            int at = micOn ? 1 : 0; RectF r = stripBoxes.get(at); box.set(d(9), d(9), r.right - d(2), d(STRIP - 8)); round(c, box, 13, stripDown == at ? ui.control : ui.soft);
            c.save(); c.scale(.8f, .8f, d(26), mid); search(c, d(26), mid); c.restore(); text.setTextAlign(Paint.Align.LEFT); label(c, "Эможи хайх", d(42), mid, 15, ui.fg, regular, r.width() - d(60)); text.setTextAlign(Paint.Align.CENTER);
            if (micOn) { r = stripBoxes.get(0); paint.setColor(ui.voice); float press = stripDown == 0 ? .86f : 1, x = r.right - d(22); c.drawCircle(x, mid, d(19.5f) * press, paint); paint.setColor(0xffffffff); mark.draw(c, paint, x, mid, d(21) * press, 1, 1, 1); }
            return;
        }
        int face = askOn ? 1 : 0, lead = face + (toggle() ? 1 : 0); // Temuge, the letters, the voice key, then the words
        for (int i = 0; i < stripBoxes.size(); i++) {
            RectF r = stripBoxes.get(i); int s = i - lead - (micOn ? 1 : 0);
            if (askOn && i == 0) Temuge.face(ui, c, d(26), mid, d(15.5f) * (i == stripDown ? .9f : 1));
            else if (i == face && lead > face) {
                box.set(r.left + d(1), d(10), r.right - d(3), d(STRIP - 9)); round(c, box, 12, i == stripDown ? ui.control : convert ? ui.accent : ui.soft);
                label(c, convert ? "Кирилл" : "Латин", r.centerX() - d(1), mid, 13, i != stripDown && convert ? ui.onAccent : ui.fg, medium, r.width() - d(12));
            } else if (micOn && i == lead) {
                float press = i == stripDown ? .86f : 1; paint.setColor(ui.voice);
                if (i == stripDown) { paint.setAlpha(56); c.drawCircle(r.right - d(22), mid, d(23), paint); paint.setAlpha(255); }
                c.drawCircle(r.right - d(22), mid, d(19.5f) * press, paint); paint.setColor(0xffffffff);
                float done = at(heard, 1100, new android.view.animation.LinearInterpolator()), x = r.right - d(22);
                if (done < 1) { float draws = Math.min(1, done / .28f), size = done < .82f ? 1 : (1 - done) / .18f; stroke(); paint.setColor(0xffffffff); paint.setStrokeWidth(d(2.6f)); path.reset(); path.moveTo(x - d(7) * size, mid + d(.5f)); path.lineTo(x - d(7) * size + d(5) * size * Math.min(1, draws * 2.6f), mid + d(.5f) + d(5) * size * Math.min(1, draws * 2.6f)); if (draws > .385f) { float k = (draws - .385f) / .615f; path.lineTo(x - d(2) * size + d(9.5f) * size * k, mid + d(.5f) + d(5) * size - d(10.5f) * size * k); } c.drawPath(path, paint); paint.setStyle(Paint.Style.FILL); }
                else mark.draw(c, paint, x, mid, d(21) * press, at(opened + 60, 640, ZevUi.VOICE), at(opened + 130, 640, ZevUi.VOICE), at(opened + 200, 640, ZevUi.VOICE));
            } else if (!tools.isEmpty()) {
                Tool t = tools.get(s); float in = at(toolsAt + 45L * s, 260, ZevUi.OUT); int layer = in < 1 ? c.saveLayerAlpha(r.left, 0, r.right, d(STRIP), Math.round(255 * Math.max(0, in))) : c.save(); c.translate(0, (1 - in) * d(8)); box.set(r.left + d(2), d(9), r.right - d(2), d(STRIP - 8)); round(c, box, 13, i == stripDown ? ui.control : ui.soft); float x = r.centerX();
                if (t.clip) { text.setTypeface(medium); text.setTextSize(d(14.5f)); float w = Math.min(text.measureText(t.text), r.width() - d(42)); clipboard(c, x - w / 2 - d(5), mid); x += d(10); }
                label(c, t.text, x, mid, 14.5f, ui.fg, medium, r.width() - d(t.clip ? 42 : 18)); c.restoreToCount(layer);
            } else {
                Typist.Suggestion g = suggestions.get(s); float in = at(wordsAt[s], 170, ZevUi.OUT);
                if (g.primary || i == stripDown) { box.set(r.left + d(2), d(9), r.right - d(2), d(STRIP - 8)); round(c, box, 13, i == stripDown ? ui.control : ui.soft); }
                fade = .35f + .65f * in; lift = (1 - in) * d(3); label(c, g.text, r.centerX(), mid, 16.5f, ui.fg, g.primary ? medium : regular, r.width() - d(14)); fade = 1; lift = 0;
                if (s > 0 && !g.primary && !suggestions.get(s - 1).primary) { paint.setColor(ui.line); c.drawRect(r.left, d(18), r.left + d(1), d(STRIP - 17), paint); }
            }
        }
    }

    // ---- drawing ----

    private static final android.graphics.ColorFilter GRAY; static { android.graphics.ColorMatrix m = new android.graphics.ColorMatrix(); m.setSaturation(0); GRAY = new android.graphics.ColorMatrixColorFilter(m); }

    private void round(Canvas c, RectF r, float radius, int color) { paint.setColor(color); c.drawRoundRect(r, d(radius), d(radius), paint); }
    private void label(Canvas c, String s, float x, float y, float size, int color, Typeface face, float max) {
        text.setTypeface(face); text.setColor(color); if (fade < 1) text.setAlpha(Math.round(255 * Math.max(0, fade))); text.setTextSize(d(size));
        float w = text.measureText(s); if (w > max) text.setTextSize(Math.max(d(10), d(size) * max / w));
        if (text.measureText(s) > max * 1.05f) { while (s.length() > 2 && text.measureText(s + "…") > max) s = s.substring(0, s.length() - 1); s += "…"; }
        c.drawText(s, x, y + lift - (text.ascent() + text.descent()) / 2, text);
    }
    private void body(Keys.Key k) {
        float x = d(make == Keys.IPHONE && page != Keys.Page.MN ? 3 : make == Keys.SAMSUNG ? 2.2f : 2.6f), y = d(make == Keys.IPHONE ? 5.5f : make == Keys.SAMSUNG ? 3.4f : 4.5f) * (landscape() ? 1 : .93f);
        box.set(k.left + k.before + x, k.top + y, k.right - k.after - x, k.bottom - y);
    }
    @Override protected void onDraw(Canvas c) {
        if (ui.skin == null || ui.skin.background() == null) c.drawColor(ui.bg); // otherwise the view behind draws the picture
        moving = false;
        if (stripVisible) drawStrip(c);
        boolean tracking = false;
        for (int i = 0; i < touches.size(); i++) tracking |= touches.valueAt(i).dragging;
        if (page == Keys.Page.EMOJI) { c.save(); c.clipRect(0, stripHeight(), getWidth(), stripHeight() + 3 * rowHeight()); }
        int group = page == Keys.Page.EMOJI ? Keys.group(scroll, getWidth(), rowHeight()) : 0; boolean cut = page == Keys.Page.EMOJI;
        for (Keys.Key k : keys) {
            if (page == Keys.Page.EMOJI && k.kind == Keys.Kind.TEXT) {
                float x = (k.left + k.right) / 2, big = Math.min(k.right - k.left, rowHeight() * .84f); if (k == held) { box.set(x - big / 2, k.mid - big / 2, x + big / 2, k.mid + big / 2); round(c, box, 12, ui.control); }
                label(c, k.text, x, k.mid, k.text.codePointCount(0, k.text.length()) > 3 && k.text.indexOf('\u200d') < 0 && k.right - k.left > big ? 17 : 28, ui.fg, regular, k.right - k.left - d(4)); continue;
            }
            if (cut) { c.restore(); cut = false; }
            if (page == Keys.Page.EMOJI && k.kind == Keys.Kind.EMOJI) { // the groups: small and gray, the one in sight on a key of its own
                float x = (k.left + k.right) / 2, y = (k.top + k.bottom) / 2, big = Math.min(d(32), k.right - k.left); boolean on = Keys.ICONS[group].equals(k.text);
                if (on) { box.set(x - big / 2, y - d(16), x + big / 2, y + d(16)); round(c, box, 10, ui.key); }
                gray.setTextAlign(Paint.Align.CENTER); gray.setTextSize(d(16)); gray.setColor(ui.fg); gray.setAlpha(on ? 255 : 150); gray.setColorFilter(GRAY); c.drawText(k.text, x, y - (gray.ascent() + gray.descent()) / 2, gray); continue;
            }
            boolean down = false;
            for (int i = 0; i < touches.size(); i++) down |= touches.valueAt(i).key == k && !slides(touches.valueAt(i));
            boolean plain = k.kind == Keys.Kind.TEXT || k.kind == Keys.Kind.SPACE, active = k.kind == Keys.Kind.SHIFT && (shift || capsLock);
            boolean bare = ui.skin != null && ui.skin.flat && k.kind == Keys.Kind.TEXT && !down; // only letters, no boxes
            if (!bare && ui.edge != 0) { body(k); box.offset(0, d(1)); round(c, box, ui.radius, ui.edge); }          // hard lower edge
            body(k); if (down && !popup(k)) box.inset(d(1), d(1));
            if (!bare) round(c, box, ui.radius, down && !popup(k) ? (plain ? ui.control : ui.key) : plain || active ? ui.key : ui.control);
            if (make == Keys.ZEV) for (Gone g : gone) if (g.key == k) { float f = at(g.at, 260, ZevUi.OUT); if (f < 1) { paint.setColor(ui.voice); paint.setAlpha(Math.round(70 * (1 - f))); c.drawRoundRect(box, d(ui.radius), d(ui.radius), paint); paint.setAlpha(255); } } // the touch melts away
            if (tracking) continue; // spacebar trackpad: blank keys
            fade = make != Keys.ZEV ? 1 : at(turned + Math.round(70 * k.left / getWidth()), 240, ZevUi.OUT); lift = (1 - fade) * d(7); fade = .2f + .8f * fade; // letters roll in when the page or language turns
            float x = box.centerX(), y = box.centerY(), max = box.width() - d(2);
            switch (k.kind) {
                case TEXT: label(c, k.shown(shift || capsLock), x, y - d(shift || capsLock ? 0 : 1), (page == Keys.Page.MN || make == Keys.SAMSUNG ? 21 : 23) - (landscape() ? 0 : 1), ui.fg, regular, max + d(3)); break;
                case SPACE: label(c, page == Keys.Page.MN ? "Монгол" : page == Keys.Page.EN ? "English" : "зай", x, y, 15, ui.fg, regular, max); break;
                case RETURN: if (asks) label(c, "Асуух", x, y, 15, ui.fg, medium, max - d(4)); else if (action == EditorInfo.IME_ACTION_SEARCH) search(c, x, y); else if (action == EditorInfo.IME_ACTION_DONE) tick(c, x, y); else if (action != 0) onward(c, x, y); else enter(c, x, y); break;
                case EMOJI: smile(c, x, y); break;
                case PAGE: label(c, k.text.equals("АБВ") ? english ? "ABC" : k.text : make != Keys.SAMSUNG ? k.text : k.text.equals("#+=") ? "1/2" : page == Keys.Page.MORE ? "2/2" : "!#1", x, y, 15, ui.fg, regular, max); break;
                case LANGUAGE: label(c, latin() ? "МН" : "EN", x, y, 15, ui.fg, medium, max); break;
                case SHIFT: arrow(c, x, y, active); break;
                case DELETE: eraser(c, x, y);
            }
        }
        fade = 1; lift = 0;
        for (int i = 0; i < touches.size(); i++) if (slides(touches.valueAt(i))) trail(c, touches.valueAt(i).trail, 1); else popups(c, touches.valueAt(i));
        if (left != null) { float f = at(left.ended, 240, ZevUi.OUT); if (f < 1) trail(c, left, 1 - f); else left = null; }
        gone.removeIf(g -> SystemClock.uptimeMillis() - g.at > 260);
        if (moving) postInvalidateOnAnimation();
    }
    boolean latin() { return page == Keys.Page.EN || page != Keys.Page.MN && english; }
    private void stroke() { paint.setColor(ui.fg); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(d(1.6f)); paint.setStrokeJoin(Paint.Join.ROUND); paint.setStrokeCap(Paint.Cap.ROUND); }
    private void enter(Canvas c, float x, float y) {
        float w = d(8), h = d(5); stroke(); path.reset(); path.moveTo(x + w, y - h); path.lineTo(x + w, y + d(1)); path.lineTo(x - w, y + d(1));
        path.moveTo(x - w + d(4), y - d(3)); path.lineTo(x - w, y + d(1)); path.lineTo(x - w + d(4), y + d(5)); c.drawPath(path, paint); paint.setStyle(Paint.Style.FILL);
    }
    private void search(Canvas c, float x, float y) { stroke(); c.drawCircle(x - d(1.5f), y - d(1.5f), d(6), paint); c.drawLine(x + d(3), y + d(3), x + d(7.5f), y + d(7.5f), paint); paint.setStyle(Paint.Style.FILL); }
    private void tick(Canvas c, float x, float y) { stroke(); path.reset(); path.moveTo(x - d(7), y); path.lineTo(x - d(2), y + d(5)); path.lineTo(x + d(7.5f), y - d(5)); c.drawPath(path, paint); paint.setStyle(Paint.Style.FILL); }
    private void onward(Canvas c, float x, float y) { stroke(); path.reset(); path.moveTo(x - d(8), y); path.lineTo(x + d(8), y); path.moveTo(x + d(3), y - d(5)); path.lineTo(x + d(8), y); path.lineTo(x + d(3), y + d(5)); c.drawPath(path, paint); paint.setStyle(Paint.Style.FILL); }
    private void clipboard(Canvas c, float x, float y) {
        stroke(); paint.setStrokeWidth(d(1.5f)); box.set(x - d(5.5f), y - d(6), x + d(5.5f), y + d(7.5f)); c.drawRoundRect(box, d(2.5f), d(2.5f), paint);
        paint.setStyle(Paint.Style.FILL); box.set(x - d(3), y - d(8), x + d(3), y - d(4.5f)); c.drawRoundRect(box, d(1.5f), d(1.5f), paint);
    }
    private void smile(Canvas c, float x, float y) {
        float fit = Math.min(1, box.width() * .42f / d(9)); c.save(); c.scale(fit, fit, x, y); stroke(); c.drawCircle(x, y, d(9), paint); box.set(x - d(5), y - d(4.5f), x + d(5), y + d(5)); c.drawArc(box, 20, 140, false, paint);
        paint.setStyle(Paint.Style.FILL); c.drawCircle(x - d(3), y - d(2.5f), d(1.2f), paint); c.drawCircle(x + d(3), y - d(2.5f), d(1.2f), paint); c.restore();
    }
    private void arrow(Canvas c, float x, float y, boolean filled) {
        float s = Math.min(d(8.5f), box.width() * .42f); path.reset(); path.moveTo(x, y - s); path.lineTo(x + s, y + d(.5f)); path.lineTo(x + s * .48f, y + d(.5f)); path.lineTo(x + s * .48f, y + s * .8f);
        path.lineTo(x - s * .48f, y + s * .8f); path.lineTo(x - s * .48f, y + d(.5f)); path.lineTo(x - s, y + d(.5f)); path.close();
        paint.setColor(ui.fg); paint.setStrokeWidth(d(1.6f)); paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStyle(filled ? Paint.Style.FILL_AND_STROKE : Paint.Style.STROKE); c.drawPath(path, paint); paint.setStyle(Paint.Style.FILL);
        if (capsLock) c.drawRect(x - s * .5f, y + s * 1.12f, x + s * .5f, y + s * 1.32f, paint);
    }
    private void eraser(Canvas c, float x, float y) {
        float w = Math.min(d(10), box.width() * .42f), h = w * .7f; path.reset(); path.moveTo(x - w, y); path.lineTo(x - w * .35f, y - h); path.lineTo(x + w, y - h); path.lineTo(x + w, y + h); path.lineTo(x - w * .35f, y + h); path.close();
        paint.setColor(ui.fg); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(d(1.6f)); paint.setStrokeJoin(Paint.Join.ROUND); c.drawPath(path, paint);
        float s = w * .28f, m = x + w * .2f; c.drawLine(m - s, y - s, m + s, y + s, paint); c.drawLine(m - s, y + s, m + s, y - s, paint); paint.setStyle(Paint.Style.FILL);
    }
    private boolean popup(Keys.Key k) { return k.kind == Keys.Kind.TEXT && !password && k.bottom < getHeight() - d(4) - (k.bottom - k.top) / 2; }
    private RectF choices(Touch t) {
        float w = d(38), total = w * t.key.more.length, left = Math.max(d(4), Math.min(getWidth() - d(4) - total, (t.key.left + t.key.right) / 2 - w / 2));
        float bottom = t.key.top + d(1), top = Math.max(0, bottom - d(50)); return new RectF(left, top, left + total, bottom);
    }
    private void popups(Canvas c, Touch t) {
        Keys.Key k = t.key; if (k == null || k.kind != Keys.Kind.TEXT || password) return;
        if (t.open) {
            RectF r = choices(t); float up = at(t.since, 220, ZevUi.VOICE); c.save(); c.scale(.8f + .2f * up, .6f + .4f * up, (k.left + k.right) / 2, r.bottom); shadow(c, r); float w = r.width() / k.more.length;
            for (int i = 0; i < k.more.length; i++) {
                if (i == t.choice) { box.set(r.left + i * w + d(3), r.top + d(4), r.left + (i + 1) * w - d(3), r.bottom - d(4)); round(c, box, 10, ui.accent); }
                String s = shift || capsLock ? k.more[i].toUpperCase(java.util.Locale.ROOT) : k.more[i];
                label(c, s, r.left + (i + .5f) * w, r.centerY(), 22, i == t.choice ? ui.onAccent : ui.fg, regular, w);
            }
            c.restore();
        } else if (popup(k)) {
            float grow = d(8), w = k.seen() + 2 * grow, left = Math.max(d(2), Math.min(getWidth() - d(2) - w, k.left + k.before - grow)), top = Math.max(0, k.top - d(48));
            RectF r = new RectF(left, top, left + w, k.top + d(6)); body(k); round(c, box, ui.radius, ui.bubble);
            float up = at(t.since, 170, ZevUi.VOICE); c.save(); c.scale(.82f + .18f * up, .7f + .3f * up, (k.left + k.right) / 2, r.bottom); shadow(c, r);
            label(c, k.shown(shift || capsLock), r.centerX(), r.centerY() - d(1), 32, ui.fg, regular, w); c.restore();
        }
    }
    private static boolean slides(Touch t) { return t.trail != null && t.trail.on; }
    /** Only the last part of the way, so that a long word does not cover the letters. */
    private void trail(Canvas c, Trail t, float strength) {
        paint.setColor(ui.voice); paint.setStyle(Paint.Style.STROKE); paint.setStrokeCap(Paint.Cap.ROUND); paint.setAlpha(255); int layer = c.saveLayerAlpha(null, Math.round(170 * strength)); // drawn solid, then seen through as one
        float room = d(190), all = 0; int from = t.n - 1; while (from > 0 && all < room) { all += Math.hypot(t.x[from] - t.x[from - 1], t.y[from] - t.y[from - 1]); from--; }
        float gone = 0; for (int i = t.n - 1; i > from; i--) { paint.setStrokeWidth(d(6) * Math.max(.12f, 1 - gone / Math.max(all, 1)) * (.4f + .6f * strength)); c.drawLine(t.x[i], t.y[i], t.x[i - 1], t.y[i - 1], paint); gone += Math.hypot(t.x[i] - t.x[i - 1], t.y[i] - t.y[i - 1]); }
        c.restoreToCount(layer); paint.setStyle(Paint.Style.FILL);
    }
    private void shadow(Canvas c, RectF r) {
        paint.setShadowLayer(d(5), 0, d(2), 0x55000000); round(c, r, 13, ui.bubble); paint.clearShadowLayer();
    }

    // ---- fingers ----

    @Override public boolean onTouchEvent(MotionEvent e) {
        int i = e.getActionIndex(), id = e.getPointerId(i); if (speed != null) speed.addMovement(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: case MotionEvent.ACTION_POINTER_DOWN: down(id, e.getX(i), e.getY(i)); break;
            case MotionEvent.ACTION_MOVE: for (int n = 0; n < e.getPointerCount(); n++) { Touch t = touches.get(e.getPointerId(n)); if (t != null && t.trail != null) for (int h = 0; h < e.getHistorySize(); h++) t.trail.add(e.getHistoricalX(n, h), e.getHistoricalY(n, h)); move(e.getPointerId(n), e.getX(n), e.getY(n)); } break;
            case MotionEvent.ACTION_UP: case MotionEvent.ACTION_POINTER_UP: up(id, e.getX(i), e.getY(i)); break;
            case MotionEvent.ACTION_CANCEL: stop(); break;
        }
        return true;
    }
    private void buzz() { if (haptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); }
    private int strip(float x, float y) { for (int i = 0; i < stripBoxes.size(); i++) if (stripBoxes.get(i).contains(x, y)) return i; return -1; }
    private void down(int id, float x, float y) {
        if (stripVisible && y < d(STRIP)) { stripDown = strip(x, y); invalidate(); return; }
        if (grabbed < 0 && grid(y)) {
            boolean rolling = !roll.isFinished(); roll.forceFinished(true); grabbed = id; grabX = x; grabY = lastY = y; moved = rolling; Keys.Key k = Keys.at(keys, x, y);
            held = !rolling && k != null && k.kind == Keys.Kind.TEXT && k.has(x, y) ? k : null; speed = android.view.VelocityTracker.obtain(); invalidate(); return;
        }
        // Fast typing: the second finger lands before the first lifts. Finish the first key now, in order.
        for (int n = touches.size() - 1; n >= 0; n--) { Touch t = touches.valueAt(n); if (t.key.kind != Keys.Kind.SHIFT && !t.dragging) finish(touches.keyAt(n)); }
        Keys.Key at = Keys.at(keys, x, y); // Shift held down with one finger: every letter is a capital until it is let go
        if (at != null && at.kind == Keys.Kind.TEXT) for (int n = 0; n < touches.size(); n++) if (touches.valueAt(n).key.kind == Keys.Kind.SHIFT) { touches.valueAt(n).used = true; if (!capsLock) shift = true; }
        Touch t = new Touch(); t.key = at; t.x0 = t.x = x; t.y0 = y;
        if (t.key == null) return;
        if (sliding && t.key.kind == Keys.Kind.TEXT && (page == Keys.Page.MN || page == Keys.Page.EN) && Character.isLetter(t.key.text.charAt(0))) { t.trail = new Trail(); t.trail.add(x, y); }
        touches.put(id, t); buzz(); listener.tapped(t.key.kind != Keys.Kind.TEXT);
        switch (t.key.kind) {
            case DELETE: listener.key(t.key, null); t.repeated = true; repeat(id, t, 380, 0); break;
            case SPACE: later(t, 320, () -> { t.dragging = true; buzz(); invalidate(); }); break;
            case LANGUAGE: later(t, 420, () -> { touches.remove(id); buzz(); listener.pickKeyboard(); }); break;
            case TEXT: if (t.key.more.length > 0) later(t, 330, () -> { t.open = true; t.choice = 0; t.since = SystemClock.uptimeMillis(); buzz(); invalidate(); }); break;
            default:
        }
        invalidate();
    }
    private void later(Touch t, long ms, Runnable r) { t.timer = r; handler.postDelayed(r, ms); }
    private void repeat(int id, Touch t, long ms, int count) {
        later(t, ms, () -> {
            if (touches.get(id) != t) return;
            if (count > 18) listener.deleteWord(); else listener.key(t.key, null);
            buzz(); listener.tapped(true); repeat(id, t, count > 18 ? 180 : 55, count + 1);
        });
    }
    private void move(int id, float x, float y) {
        if (id == grabbed) {
            if (!moved && Math.hypot(x - grabX, y - grabY) > android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop()) { moved = true; held = null; lastY = y; }
            if (moved) { scrollTo(scroll + lastY - y); lastY = y; } return;
        }
        Touch t = touches.get(id); if (t == null) { if (stripDown >= 0 && strip(x, y) != stripDown) { stripDown = -1; invalidate(); } return; }
        if (t.open) { RectF r = choices(t); int n = (int) Math.floor((x - r.left) / (r.width() / t.key.more.length)); t.choice = Math.max(0, Math.min(t.key.more.length - 1, n)); invalidate(); return; }
        if (t.key.kind == Keys.Kind.SPACE) {
            if (!t.dragging && Math.abs(x - t.x0) > d(24)) { t.dragging = true; handler.removeCallbacks(t.timer); t.x = x; invalidate(); }
            else if (t.dragging) { int steps = (int) ((x - t.x) / d(9)); if (steps != 0) { t.x += steps * d(9); listener.moveCursor(steps); } }
            return;
        }
        if (t.key.kind == Keys.Kind.DELETE) { // to the left: word after word
            while (t.x - x >= d(28)) { t.x -= d(28); handler.removeCallbacks(t.timer); buzz(); listener.tapped(true); listener.deleteWord(); }
            return;
        }
        if (t.trail != null) {
            t.trail.add(x, y);
            // Farther than a slip to the next key: the finger writes a word.
            if (!t.trail.on && Math.hypot(x - t.x0, y - t.y0) > Math.max(d(40), t.key.seen() * 1.3f)) { t.trail.on = true; handler.removeCallbacks(t.timer); }
            if (t.trail.on) { invalidate(); return; }
        }
        if (t.key.kind != Keys.Kind.TEXT || t.key.has(x, y)) return;
        // Slide to a neighbour before lifting, as on a phone keyboard; small overshoot does not count.
        Keys.Key k = Keys.at(keys, x, y); float slack = d(6);
        if (k == null || k == t.key || k.kind != Keys.Kind.TEXT || (x > t.key.left - slack && x < t.key.right + slack && y > t.key.top - slack && y < t.key.bottom + slack)) return;
        handler.removeCallbacks(t.timer); t.key = k; t.since = SystemClock.uptimeMillis();
        if (k.more.length > 0) later(t, 330, () -> { t.open = true; t.choice = 0; t.since = SystemClock.uptimeMillis(); buzz(); invalidate(); });
        invalidate();
    }
    private void up(int id, float x, float y) {
        if (id == grabbed) {
            Keys.Key k = held; held = null; grabbed = -1;
            if (k != null) { buzz(); listener.tapped(false); listener.key(k, k.text); }
            else if (moved && speed != null) { speed.computeCurrentVelocity(1000); float v = speed.getYVelocity(id); if (Math.abs(v) > d(80)) { roll.fling(0, Math.round(scroll), 0, Math.round(-v), 0, 0, 0, Math.round(Keys.farthest(getWidth(), rowHeight()))); postInvalidateOnAnimation(); } }
            if (speed != null) { speed.recycle(); speed = null; } invalidate(); return;
        }
        Touch t = touches.get(id); if (t != null) { if (t.trail != null) t.trail.add(x, y); finish(id); return; }
        int s = stripDown; stripDown = -1; invalidate();
        if (s >= 0 && s == strip(x, y)) { buzz(); stripActions.get(s).run(); }
    }
    private void finish(int id) {
        Touch t = touches.get(id); if (t == null) return;
        if (slides(t)) { touches.remove(id); handler.removeCallbacks(t.timer); left = t.trail; left.ended = SystemClock.uptimeMillis(); invalidate(); listener.slid(way(t.trail)); return; }
        touches.remove(id); handler.removeCallbacks(t.timer); gone.add(new Gone(t.key, SystemClock.uptimeMillis())); invalidate();
        if (t.dragging || t.repeated || t.used) return;
        String out = t.open ? t.key.more[t.choice] : t.key.text;
        listener.key(t.key, shift || capsLock ? out.toUpperCase(java.util.Locale.ROOT) : out);
    }

    /** The way with the letters under it. A finger misses by the same on a narrow key as on a wide one: a tenth of the row is the measure. */
    private Glide.Way way(Trail t) {
        StringBuilder letters = new StringBuilder(); List<float[]> middle = new ArrayList<>(); float from = getWidth(), to = 0;
        for (Keys.Key k : keys) if (k.kind == Keys.Kind.TEXT && Character.isLetter(k.text.charAt(0))) { float a = k.left + k.before, b = k.right - k.after; letters.append(k.text); middle.add(new float[]{(a + b) / 2, (k.top + k.bottom) / 2}); from = Math.min(from, a); to = Math.max(to, b); }
        float[] kx = new float[middle.size()], ky = new float[kx.length]; for (int i = 0; i < kx.length; i++) { kx[i] = middle.get(i)[0]; ky[i] = middle.get(i)[1]; }
        return new Glide.Way(t.x, t.y, t.n, letters.toString(), kx, ky, Math.min((to - from) / 10, d(48)));
    }

    // ---- TalkBack: every key is its own element ----

    private String name(int i) {
        if (i < stripNames.size()) return stripNames.get(i);
        Keys.Key k = keys.get(i - stripNames.size());
        switch (k.kind) {
            case SHIFT: return capsLock ? "Том үсэг түгжээтэй" : shift ? "Том үсэг идэвхтэй" : "Том үсэг";
            case DELETE: return "Арилгах"; case SPACE: return "Зай"; case RETURN: return hunt != null ? "Эхнийхийг оруулах" : asks ? "Асуух" : action == EditorInfo.IME_ACTION_SEARCH ? "Хайх" : action == EditorInfo.IME_ACTION_DONE ? "Болсон" : action == EditorInfo.IME_ACTION_GO ? "Нээх" : action == EditorInfo.IME_ACTION_PREVIOUS ? "Өмнөх" : action != 0 ? "Дараах" : "Шинэ мөр"; case PAGE: return k.text.equals("АБВ") ? "Үсэг" : "Тоо, тэмдэг";
            case EMOJI: int g = java.util.Arrays.asList(Keys.ICONS).indexOf(k.text); return g < 0 ? "Эможи" : Keys.SAID[g]; case LANGUAGE: return "Хэл солих, " + (latin() ? "англи" : "монгол"); default: return k.shown(shift || capsLock);
        }
    }
    private void press(int i) {
        if (i < stripActions.size()) stripActions.get(i).run();
        else { Keys.Key k = keys.get(i - stripActions.size()); listener.key(k, k.shown(shift || capsLock)); }
    }
    @Override public boolean dispatchHoverEvent(MotionEvent e) {
        if (!getContext().getSystemService(AccessibilityManager.class).isTouchExplorationEnabled()) return super.dispatchHoverEvent(e);
        int now = e.getAction() == MotionEvent.ACTION_HOVER_EXIT ? -1 : stripVisible && e.getY() < d(STRIP) ? strip(e.getX(), e.getY()) : stripNames.size() + keys.indexOf(Keys.at(keys, e.getX(), e.getY()));
        if (now != hovered) { if (hovered >= 0) say(hovered, AccessibilityEvent.TYPE_VIEW_HOVER_EXIT); hovered = now; if (now >= 0) say(now, AccessibilityEvent.TYPE_VIEW_HOVER_ENTER); }
        return true;
    }
    private void say(int i, int type) {
        if (!getContext().getSystemService(AccessibilityManager.class).isEnabled() || getParent() == null) return;
        AccessibilityEvent e = AccessibilityEvent.obtain(type); e.setPackageName(getContext().getPackageName()); e.setClassName("android.inputmethodservice.Keyboard$Key");
        e.setContentDescription(name(i)); e.setSource(this, i); getParent().requestSendAccessibilityEvent(this, e);
    }
    private final AccessibilityNodeProvider nodes = new AccessibilityNodeProvider() {
        @Override public AccessibilityNodeInfo createAccessibilityNodeInfo(int id) {
            int count = stripNames.size() + keys.size();
            if (id == HOST_VIEW_ID) {
                AccessibilityNodeInfo n = AccessibilityNodeInfo.obtain(KeyboardView.this); onInitializeAccessibilityNodeInfo(n);
                for (int i = 0; i < count; i++) n.addChild(KeyboardView.this, i);
                return n;
            }
            if (id < 0 || id >= count) return null;
            AccessibilityNodeInfo n = AccessibilityNodeInfo.obtain(KeyboardView.this, id); n.setPackageName(getContext().getPackageName());
            n.setClassName("android.inputmethodservice.Keyboard$Key"); n.setContentDescription(name(id)); n.setParent(KeyboardView.this); n.setEnabled(true); n.setVisibleToUser(true); n.setClickable(true);
            n.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
            RectF r = new RectF(); if (id < stripBoxes.size()) r.set(stripBoxes.get(id)); else { Keys.Key k = keys.get(id - stripBoxes.size()); r.set(k.left, k.top, k.right, k.bottom); }
            int[] at = new int[2]; getLocationOnScreen(at); Rect s = new Rect(); r.round(s); n.setBoundsInParent(s); s.offset(at[0], at[1]); n.setBoundsInScreen(s);
            return n;
        }
        @Override public boolean performAction(int id, int action, Bundle args) {
            if (action == AccessibilityNodeInfo.ACTION_CLICK && id >= 0 && id < stripNames.size() + keys.size()) { press(id); return true; }
            return false;
        }
    };
    @Override public AccessibilityNodeProvider getAccessibilityNodeProvider() { return nodes; }
}
