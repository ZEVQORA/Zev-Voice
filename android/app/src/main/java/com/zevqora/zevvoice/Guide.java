package com.zevqora.zevvoice;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/** Shows how it is done, as a small film: a drawn phone, a finger, and what happens. A picture, not a live result. */
final class Guide extends View {
    /** Title and explanation of each scene. The app shows them below the picture. */
    static final String[][] SCENES = {
            {"Гараа асаана", "Тохиргооны жагсаалтаас «Zev Voice»-ыг асаа. Нэг л удаа хийнэ."},
            {"Zev гараа сонгоно", "Бичих үедээ гарны жагсаалтаас «Zev Voice»-ыг сонго."},
            {"Товч дараад ярина", "Цэнхэр товч дараад ярь, дахин дарахад бичвэр орно. Илгээхийг чи өөрөө дарна."},
            {"Зэвээс асууна", "«Зэвээс асуух» дараад «англиар орчуул» гэж хэл. «Зэв ээ, …» гэж эхэлж ярьсан ч болно. Free-д сар бүр 5 удаа."},
            {"Хуулаад хариу авна", "Асуулт, мессеж, screenshot хуулаад «Хариулах» дар. Уншаад «Оруулах» дарж байж талбарт орно."},
            {"Тэмдэг, эможи хэлнэ", "«Шинэ мөр», «асуултын тэмдэг», «зүрхэн эможи» гэхэд тэмдэг нь орно."}};
    private static final long LONG = 5200;
    private final ZevUi ui; private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), t = new Paint(Paint.ANTI_ALIAS_FLAG); private final RectF r = new RectF(); private final Path clip = new Path(); private final Mark mark = new Mark();
    private int scene; private long born = SystemClock.uptimeMillis();
    Guide(ZevUi ui) { super(ui.c); this.ui = ui; setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); }
    void show(int n) { scene = n; born = SystemClock.uptimeMillis(); invalidate(); }

    private float u; // one unit: the phone is 100 wide
    private static float ease(float a) { a = Math.max(0, Math.min(1, a)); return a * a * (3 - 2 * a); }
    private static float part(float now, float from, float to) { return ease((now - from) / (to - from)); }
    private void box(Canvas c, float x, float y, float w, float h, float round, int color) { p.setStyle(Paint.Style.FILL); p.setColor(color); r.set(x * u, y * u, (x + w) * u, (y + h) * u); c.drawRoundRect(r, round * u, round * u, p); }
    private void say(Canvas c, String s, float x, float y, float size, int color, boolean strong) { t.setColor(color); t.setTypeface(strong ? ui.bold : ui.medium); t.setTextSize(size * u); c.drawText(s, x * u, y * u, t); }
    private void finger(Canvas c, float x, float y, float press) {
        p.setStyle(Paint.Style.FILL); p.setColor(0x33179bfc); if (press > 0) c.drawCircle(x * u, y * u, (5 + 6 * press) * u, p);
        p.setColor(0xddffffff); c.drawCircle(x * u, y * u, 4.4f * u, p); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.1f * u); p.setColor(0xff022259); c.drawCircle(x * u, y * u, 4.4f * u, p);
    }
    /** A switch that turns on as `on` goes to 1. */
    private void toggle(Canvas c, float x, float y, float on) { box(c, x, y, 13, 7.4f, 3.7f, on > .5f ? ZevUi.BLUE : 0xffb8c6db); p.setColor(0xffffffff); c.drawCircle((x + 3.7f + 5.6f * on) * u, (y + 3.7f) * u, 2.8f * u, p); }

    @Override protected void onDraw(Canvas c) {
        boolean motion = ZevUi.motion(); float now = motion ? (SystemClock.uptimeMillis() - born) % LONG / 1000f : 4.2f;
        u = Math.min(getHeight() / 132f, getWidth() / 112f); c.save(); c.translate((getWidth() - 100 * u) / 2, (getHeight() - 126 * u) / 2);
        int ink = 0xff022259, dim = 0xff5a7199, paper = 0xfff2f7fc;
        box(c, -1.6f, -1.6f, 103.2f, 129.2f, 13.6f, 0xff0b1a33); box(c, 0, 0, 100, 126, 12, paper);
        clip.reset(); r.set(0, 0, 100 * u, 126 * u); clip.addRoundRect(r, 12 * u, 12 * u, Path.Direction.CW); c.clipPath(clip);
        if (scene == 0) {
            say(c, "Гарууд", 8, 17, 8, ink, true);
            String[] names = {"Системийн гар", "Zev Voice", "Дуу бичлэг"}; float on = part(now, 1.7f, 2.05f);
            for (int i = 0; i < 3; i++) { box(c, 6, 25 + i * 21, 88, 18, 5, 0xffffffff); say(c, names[i], 12, 36.6f + i * 21, 5.8f, ink, i == 1); toggle(c, 77, 30.3f + i * 21, i == 0 ? 1 : i == 1 ? on : 0); }
            box(c, 5.200f, 45.2f, 89.6f, 19.6f, 5.600f, 0x22179bfc);
            float go = part(now, .5f, 1.5f); finger(c, 50 + 33 * go, 100 - 46 * go, now > 1.6f && now < 2.2f ? 1 : 0);
            if (now > 2.5f) { box(c, 20, 98, 60, 15, 7.5f, ink); say(c, "✓  Асаалаа", 32, 107.8f, 6, 0xffffffff, true); }
        } else if (scene == 1) {
            box(c, 8, 12, 60, 14, 6, 0xffffffff); say(c, "Сайн уу?", 13, 21, 6, ink, false); keys(c, 70, false, 0);
            float up = part(now, .5f, 1); box(c, 4, 126 - 78 * up, 92, 90, 9, 0xffffffff); say(c, "Гараа сонго", 11, 126 - 78 * up + 13, 7, ink, true);
            String[] names = {"Системийн гар", "Zev Voice"}; boolean done = now > 2.4f;
            for (int i = 0; i < 2; i++) { float y = 126 - 78 * up + 20 + i * 19; box(c, 9, y, 82, 16, 5, i == 1 ? 0x22179bfc : paper); say(c, names[i], 15, y + 10.2f, 6, ink, i == 1); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.2f * u); p.setColor(ZevUi.BLUE); c.drawCircle(83 * u, (y + 8) * u, 3.2f * u, p); if (done == (i == 1)) { p.setStyle(Paint.Style.FILL); c.drawCircle(83 * u, (y + 8) * u, 1.8f * u, p); } }
            float go = part(now, 1.2f, 2.2f); finger(c, 40 + 38 * go, 118 - 23 * go, now > 2.25f && now < 2.8f ? 1 : 0);
        } else {
            boolean copied = scene == 4, hearing = !copied && now > 1.2f && now < 3.1f; String before = scene == 3 ? "Маргааш уулзъя" : "", after = scene == 2 ? "Маргааш 10 цагт уулзъя." : scene == 3 ? "See you tomorrow" : copied ? "Хүйтэн оргил, 4374 м" : "Чи ирэх үү? ❤️";
            String said = scene == 2 ? "«Маргааш арван цагт уулзъя»" : scene == 3 ? "«Англиар орчуул»" : copied ? "Хамгийн өндөр уул аль вэ?" : "«…асуултын тэмдэг, зүрхэн эможи»";
            box(c, 6, 10, 88, 26, 6, 0xffffffff); String shown = now > 3.4f ? after.substring(0, after.offsetByCodePoints(0, Math.round(after.codePointCount(0, after.length()) * part(now, 3.4f, 4)))) : before;
            say(c, shown.isEmpty() ? "Мессеж бичих" : shown, 11, 25, 6.2f, shown.isEmpty() ? dim : ink, !shown.isEmpty());
            if (now > .9f && now < 3.4f) { float a = part(now, .9f, 1.2f); t.setTextSize(5 * u); float w = t.measureText(said) / u + 10; box(c, 50 - w / 2, 48 - 4 * a, w, 13, 6.5f, ink); say(c, said, 55 - w / 2, 56.4f - 4 * a, 5, 0xffffffff, false); }
            keys(c, 70, hearing, now); if (!hearing) { if (scene == 3) { pill(c, 6, "Зэвээс асуух", now > 1 && now < 1.4f); pill(c, 43, "Хуулсан", false); } else if (copied) { pill(c, 6, "Хамгийн өнд…", false); pill(c, 43, "Хариулах", now > 1 && now < 1.4f); } }
            float to = scene == 3 && now < 2 ? 23 : copied ? 60 : 88; if (scene == 3 && now >= 2) to = 23 + 65 * part(now, 2, 2.9f);
            finger(c, now < 1 ? 60 + (to - 60) * part(now, .3f, 1) : to, now < 1 ? 100 - 24 * part(now, .3f, 1) : 76, now > 1 && now < 1.4f || !copied && now > 3 && now < 3.4f ? 1 : 0);
        }
        c.restore(); if (motion && isShown()) postInvalidateOnAnimation();
    }
    private void pill(Canvas c, float x, String s, boolean down) { box(c, x, 73.2f, 35, 6.8f, 3.4f, down ? 0xffb9cde9 : 0xffe8f1fe); t.setTypeface(ui.medium); t.setTextSize(4.2f * u); say(c, s, x + 17.5f - t.measureText(s) / u / 2, 78.1f, 4.2f, 0xff022259, false); }
    /** Our keyboard, simplified. While it hears, the letters give way to a wave. */
    private void keys(Canvas c, float top, boolean hearing, float now) {
        box(c, 0, top, 100, 60, 0, 0xffd3e2f6); box(c, 3, top + 2, 94, 9, 4.5f, 0xffffffff);
        p.setStyle(Paint.Style.FILL); p.setColor(ZevUi.BLUE); c.drawCircle(88 * u, (top + 6.5f) * u, 5.4f * u, p); p.setColor(0xffffffff);
        for (int i = -1; i <= 1; i++) { float h = i == 0 ? 3 : 1.7f; r.set((87.4f + i * 2.3f) * u, (top + 6.5f - h) * u, (88.6f + i * 2.3f) * u, (top + 6.5f + h) * u); c.drawRoundRect(r, .6f * u, .6f * u, p); }
        if (hearing) { say(c, "Сонсож байна", 9, top + 8.4f, 4.6f, 0xff022259, false); for (int i = 0; i < 26; i++) { float h = 2 + 13 * Math.abs((float) (Math.sin(now * 7 + i * .9) * Math.sin(i * .35 + now * 2))); box(c, 10 + i * 3.1f, top + 34 - h, 1.7f, h * 2, .8f, ZevUi.BLUE); } return; }
        for (int row = 0; row < 4; row++) for (int i = 0; i < (row == 3 ? 3 : 10); i++) { float w = row == 3 ? i == 1 ? 50 : 20 : 8.4f, x = row == 3 ? i == 0 ? 3 : i == 1 ? 25 : 77 : 3 + i * 9.5f; box(c, x, top + 14 + row * 10.4f, w, 8.4f, 1.8f, 0xffffffff); }
    }
}
