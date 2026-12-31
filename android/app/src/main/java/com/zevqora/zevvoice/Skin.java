package com.zevqora.zevvoice;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;

/**
 * How the keyboard looks: a theme or the user's own picture, the shape of the keys and how see-through they are.
 * The picture is copied, made small and kept in the app's own folder. It never leaves the phone.
 */
final class Skin {
    static final class Theme {
        final String name; final boolean dark; final int top, bottom, key, side, fg, accent, on, voice;
        Theme(String name, boolean dark, int top, int bottom, int key, int side, int fg, int accent, int on, int voice) {
            this.name = name; this.dark = dark; this.top = 0xff000000 | top; this.bottom = 0xff000000 | bottom; this.key = 0xff000000 | key; this.side = 0xff000000 | side;
            this.fg = 0xff000000 | fg; this.accent = 0xff000000 | accent; this.on = 0xff000000 | on; this.voice = 0xff000000 | voice;
        }
    }
    /** Number 0 is the brand's sky, by day or night. Contrast of every pair is checked in KeyboardServiceTest. */
    static final Theme[] ALL = {
        new Theme("Тэнгэр", false, 0xd3e2f6, 0xd3e2f6, 0xffffff, 0xb9cde9, 0x022259, 0x022259, 0xffffff, 0x179bfc),
        new Theme("Нар жаргах", false, 0xffd9b8, 0xf7b6c8, 0xfffaf5, 0xf6d3c4, 0x4a1530, 0x8a1f4d, 0xffffff, 0xe8526f),
        new Theme("Тал нутаг", false, 0xe4f1cf, 0xb9dca6, 0xfbfff4, 0xc8e2b2, 0x173a1c, 0x1d5c2a, 0xffffff, 0x3fa34d),
        new Theme("Говь", false, 0xf6e7c9, 0xe6cb9a, 0xfffcf4, 0xead7b1, 0x47300c, 0x6b4710, 0xffffff, 0xd1932b),
        new Theme("Нил цэцэг", false, 0xe9e0ff, 0xcfc0fb, 0xfdfbff, 0xd8ccf8, 0x2a1760, 0x4b2ba8, 0xffffff, 0x7a5cf0),
        new Theme("Гүн хар", true, 0x000000, 0x000000, 0x1c1c1f, 0x0f0f11, 0xf5f5f7, 0x76c8fc, 0x022259, 0x179bfc),
        new Theme("Туйлын туяа", true, 0x0b1f3a, 0x0c4a4a, 0x16385a, 0x0f2b48, 0xeafff8, 0x6ff0c8, 0x05302a, 0x12b39a),
        new Theme("Шөнийн хот", true, 0x1b1035, 0x43164f, 0x33205c, 0x261747, 0xfff0fb, 0xff9ddb, 0x3a0a36, 0xe0459b),
    };
    /** Laid out and coloured like the keyboards people know, with our own drawings and the phone's own font. */
    static final String[] MAKES = Channel.STORE ? new String[]{"Zev", "Сонгодог", "Тоон мөртэй"} : new String[]{"Zev", "iPhone шиг", "Samsung шиг"}; // the stores take no other maker's name
    /** The letters: the font the phone itself uses, the brand's, or the phone's in bold. */
    static final String[] FONTS = {"Утасных", "Zev", "Тод"};
    static final String[] SHAPES = {"Энгийн", "Дугуй", "Хурц"};
    private static final float[] RADIUS = {8, 17, 3};
    private static final int WIDE = 1080, HIGH = 820;

    final Theme theme; final Bitmap photo; final boolean flat; final float radius; final int make, font;
    /** 0 to 1: how much the picture is dimmed, and how solid the keys on it are. */
    final float dim, solid; final boolean darkKeys;

    private Skin(Theme theme, Bitmap photo, int shape, boolean flat, float dim, float solid, boolean darkKeys, int make, int font) {
        this.make = Math.max(0, Math.min(2, make)); this.font = Math.max(0, Math.min(2, font));
        this.theme = theme; this.photo = photo; this.flat = flat; this.radius = RADIUS[Math.max(0, Math.min(2, shape))]; this.dim = dim; this.darkKeys = darkKeys;
        this.solid = photo == null ? 1 : Math.max(solid, needed(dim, darkKeys));
    }
    /** Changes whenever the keyboard has to be drawn anew. */
    static String signature(Store s) {
        return s.number("theme", 0) + "/" + s.number("photo", 0) + "/" + s.number("shape", 0) + "/" + s.flag("flat", false) + "/" + s.number("dim", 20) + "/" + s.number("solid", 60) + "/" + s.number("layout", 0) + "/" + s.number("tall", 1) + "/" + s.flag("loose", false) + "/" + s.number("make", usual()) + "/" + s.number("font", 0);
    }
    /** Until the user chooses: on a Samsung the keyboard people know from it. */
    static int usual() { return "samsung".equalsIgnoreCase(android.os.Build.MANUFACTURER) ? Keys.SAMSUNG : Keys.ZEV; }
    static Skin of(Context c) {
        Store s = new Store(c); Bitmap photo = null;
        if (s.number("photo", 0) > 0) photo = BitmapFactory.decodeFile(file(c).getPath());
        int n = s.number("theme", 0);
        return new Skin(n > 0 && n < ALL.length ? ALL[n] : null, photo, s.number("shape", 0), s.flag("flat", false), s.number("dim", 20) / 100f, s.number("solid", 60) / 100f, photo != null && s.flag("photoDark", true), s.number("make", usual()), s.number("font", 0));
    }

    // ---- reading on a picture ----

    /** How solid a key must be so that its letter can be read (4.5 to 1) on the worst spot of any picture. */
    static float needed(float dim, boolean darkKeys) {
        for (float solid = 0; solid < 1; solid += .01f) {
            float left = (1 - dim) * (1 - solid); // of the picture's own light
            // Dark keys, white letters: the worst spot is white. Light keys, navy letters: the worst spot is black.
            if (contrast(darkKeys ? 1 : light(0x022259), gray(darkKeys ? left : 1 - left)) >= 4.5f) return solid;
        }
        return 1;
    }
    private static float gray(float v) { return v <= .04045f ? v / 12.92f : (float) Math.pow((v + .055) / 1.055, 2.4); }
    static float light(int rgb) { return .2126f * gray((rgb >> 16 & 255) / 255f) + .7152f * gray((rgb >> 8 & 255) / 255f) + .0722f * gray((rgb & 255) / 255f); }
    static float contrast(float a, float b) { return (Math.max(a, b) + .05f) / (Math.min(a, b) + .05f); }

    // ---- the picture ----

    private static File file(Context c) { return new File(c.getFilesDir(), "keyboard.jpg"); }
    /** Copies the chosen picture, cut to the keyboard's shape. Not on the main thread. */
    static void keep(Context c, Uri from) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = true;
        try (InputStream in = c.getContentResolver().openInputStream(from)) { BitmapFactory.decodeStream(in, null, o); }
        if (o.outWidth <= 0) throw new IOException("not a picture");
        o.inJustDecodeBounds = false; o.inSampleSize = Math.max(1, Math.min(o.outWidth / WIDE, o.outHeight / HIGH));
        Bitmap b; try (InputStream in = c.getContentResolver().openInputStream(from)) { b = BitmapFactory.decodeStream(in, null, o); }
        if (b == null) throw new IOException("not a picture");
        keep(c, b);
    }
    static void keep(Context c, Bitmap b) throws IOException {
        Bitmap out = Bitmap.createBitmap(WIDE, HIGH, Bitmap.Config.ARGB_8888); cover(new Canvas(out), b, WIDE, HIGH, new Paint(Paint.FILTER_BITMAP_FLAG));
        long sum = 0; for (int y = 10; y < HIGH; y += 40) for (int x = 10; x < WIDE; x += 40) { int p = out.getPixel(x, y); sum += (p >> 16 & 255) + (p >> 8 & 255) + (p & 255); }
        try (OutputStream to = Files.newOutputStream(file(c).toPath())) { out.compress(Bitmap.CompressFormat.JPEG, 88, to); }
        Store s = new Store(c); s.number("photo", s.number("photo", 0) + 1, true); s.set("photoDark", sum / (3f * 21 * 27) < 165);
    }
    static void forget(Context c) { file(c).delete(); new Store(c).number("photo", 0, true); }
    private static void cover(Canvas c, Bitmap b, float w, float h, Paint p) {
        float k = Math.max(w / b.getWidth(), h / b.getHeight()); Matrix m = new Matrix(); m.setScale(k, k); m.postTranslate((w - b.getWidth() * k) / 2, (h - b.getHeight() * k) / 2); c.drawBitmap(b, m, p);
    }

    /** Behind the whole keyboard, the voice stage and the bar of the phone below it. Null: one plain colour. */
    Drawable background() {
        if (photo == null && theme == null) return null;
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        return new Drawable() {
            @Override public void draw(Canvas c) {
                float w = getBounds().width(), h = getBounds().height(); c.save(); c.clipRect(getBounds()); c.translate(getBounds().left, getBounds().top);
                if (photo != null) { paint.setShader(null); paint.setAlpha(255); cover(c, photo, w, h, paint); if (dim > 0) c.drawColor(Math.round(255 * dim) << 24 | (darkKeys ? 0 : 0xffffff)); }
                else { paint.setShader(new LinearGradient(0, 0, w * .35f, h, theme.top, theme.bottom, Shader.TileMode.CLAMP)); c.drawRect(0, 0, w, h, paint); }
                c.restore();
            }
            @Override public void setAlpha(int a) {} @Override public void setColorFilter(ColorFilter f) {}
            @SuppressWarnings("deprecation") @Override public int getOpacity() { return PixelFormat.OPAQUE; }
        };
    }
}
