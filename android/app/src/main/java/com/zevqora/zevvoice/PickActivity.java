package com.zevqora.zevvoice;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** The phone's own picture chooser, opened from the keyboard. Only the one picture the user taps is read, and no permission is needed. */
public final class PickActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state); if (state != null) return;
        Intent pick = Build.VERSION.SDK_INT >= 33 ? new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES) : new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(pick.setType("image/*"), 1); } catch (android.content.ActivityNotFoundException e) { finish(); }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        Uri uri = result == RESULT_OK && data != null ? data.getData() : null; if (uri == null) { finish(); return; }
        new Thread(() -> {
            String picture = read(this, uri);
            runOnUiThread(() -> { if (picture == null) android.widget.Toast.makeText(this, "Зургийг нээж чадсангүй", android.widget.Toast.LENGTH_SHORT).show(); else ZevKeyboard.chosen(picture); finish(); });
        }, "zev-picture").start();
    }
    /** Small enough to send, large enough to read: at most 1600 on the longer side, as JPEG. Null when it is no picture. */
    static String read(Context c, Uri uri) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = true;
            try (InputStream in = c.getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in, null, o); }
            int longer = Math.max(o.outWidth, o.outHeight); if (longer <= 0) return null;
            o.inJustDecodeBounds = false; o.inSampleSize = 1; while (longer / (o.inSampleSize * 2) >= 1600) o.inSampleSize *= 2;
            Bitmap b; try (InputStream in = c.getContentResolver().openInputStream(uri)) { b = BitmapFactory.decodeStream(in, null, o); }
            if (b == null) return null;
            float k = 1600f / Math.max(b.getWidth(), b.getHeight()); if (k < 1) b = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * k)), Math.max(1, Math.round(b.getHeight() * k)), true);
            if (b.hasAlpha()) { Bitmap flat = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888); android.graphics.Canvas paper = new android.graphics.Canvas(flat); paper.drawColor(0xffffffff); paper.drawBitmap(b, 0, 0, null); b = flat; }
            for (int quality = 88; quality >= 40; quality -= 16) { ByteArrayOutputStream out = new ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.JPEG, quality, out); if (out.size() <= 1_450_000) return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP); }
            return null;
        } catch (IOException | RuntimeException | OutOfMemoryError e) { return null; }
    }
}
