package com.zevqora.zevvoice;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.net.Uri;
import android.view.View;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.Locale;

/** The user's picture, or the first letter of their address. The picture stays in this app on this phone. */
final class Face extends View {
    private static final int SIDE = 384;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG); private final ZevUi ui; private final Bitmap photo; private final String letter;
    Face(ZevUi ui, String name) {
        super(ui.c); this.ui = ui; photo = file(ui.c).exists() ? BitmapFactory.decodeFile(file(ui.c).getPath()) : null;
        letter = name == null || name.isEmpty() ? "" : name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase(Locale.ROOT); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    private static File file(Context c) { return new File(c.getFilesDir(), "face.webp"); }
    static boolean has(Context c) { return file(c).exists(); }
    static void forget(Context c) { file(c).delete(); }
    /** Cut to a square, small, and without what the camera wrote into it. Not on the main thread. */
    static void keep(Context c, Uri from) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = true;
        try (InputStream in = c.getContentResolver().openInputStream(from)) { BitmapFactory.decodeStream(in, null, o); }
        if (o.outWidth <= 0) throw new IOException("not a picture");
        o.inJustDecodeBounds = false; o.inSampleSize = Math.max(1, Math.min(o.outWidth, o.outHeight) / SIDE);
        Bitmap b; try (InputStream in = c.getContentResolver().openInputStream(from)) { b = BitmapFactory.decodeStream(in, null, o); }
        if (b == null) throw new IOException("not a picture");
        Bitmap out = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888); float k = SIDE / (float) Math.min(b.getWidth(), b.getHeight());
        Matrix m = new Matrix(); m.setScale(k, k); m.postTranslate((SIDE - b.getWidth() * k) / 2, (SIDE - b.getHeight() * k) / 2); new Canvas(out).drawBitmap(b, m, new Paint(Paint.FILTER_BITMAP_FLAG));
        try (OutputStream to = Files.newOutputStream(file(c).toPath())) { out.compress(Bitmap.CompressFormat.WEBP, 88, to); }
    }
    @Override protected void onDraw(Canvas c) {
        float r = Math.min(getWidth(), getHeight()) / 2f, x = getWidth() / 2f, y = getHeight() / 2f;
        if (photo != null) { Matrix m = new Matrix(); float k = 2 * r / photo.getWidth(); m.setScale(k, k); m.postTranslate(x - r, y - r); BitmapShader s = new BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP); s.setLocalMatrix(m); p.setShader(s); c.drawCircle(x, y, r, p); p.setShader(null); return; }
        p.setShader(new LinearGradient(0, y - r, 0, y + r, 0xff3bbbff, 0xff0063f6, Shader.TileMode.CLAMP)); c.drawCircle(x, y, r, p); p.setShader(null); p.setColor(0xffffffff);
        if (letter.isEmpty()) { c.drawCircle(x, y - r * .22f, r * .3f, p); c.save(); c.clipRect(0, 0, getWidth(), y + r * .62f); c.drawOval(x - r * .52f, y + r * .2f, x + r * .52f, y + r * 1.15f, p); c.restore(); return; }
        p.setTypeface(ui.bold); p.setTextSize(r * .95f); p.setTextAlign(Paint.Align.CENTER); c.drawText(letter, x, y - (p.ascent() + p.descent()) / 2, p);
    }
}
