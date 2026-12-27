package com.zevqora.zevvoice;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.IntentSender;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.function.IntConsumer;

/** A new version from our own site, for as long as the app is not in Google Play. The file goes straight into Android's
 *  installer, never into a folder, and only when its fingerprint is right. Android itself refuses a file that is not signed
 *  with our key. Nothing is installed until the user taps the button. */
final class Updater {
    static final String SITE = "https://zev-voice.vercel.app", PLANS = SITE + "/pricing", DONE = "com.zevqora.zevvoice.UPDATED";
    private static final long MOST = 60_000_000;
    final int code; final String version, url, sha256;
    private Updater(int code, String version, String url, String sha256) { this.code = code; this.version = version; this.url = url; this.sha256 = sha256; }

    /** Null: nothing newer than `installed`, or not a file of ours. */
    static Updater read(String json, long installed) {
        Map<String, Object> m = Json.object(Json.parse(json)); Object code = m == null ? null : m.get("code"); if (!(code instanceof Number) || ((Number) code).longValue() <= installed) return null;
        String version = Json.string(m, "version"), url = Json.string(m, "url"), sha = Json.string(m, "sha256");
        if (version == null || !version.matches("[0-9.]{1,12}") || url == null || !url.matches("/downloads/Zev-Voice-[0-9.]+-Android\\.apk") || sha == null || !sha.matches("[0-9a-f]{64}")) return null;
        return new Updater(((Number) code).intValue(), version, SITE + url, sha);
    }
    private static HttpURLConnection open(String url) throws IOException { HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection(); c.setConnectTimeout(10_000); c.setReadTimeout(20_000); c.setInstanceFollowRedirects(false); return c; }
    static long installed(Context c) { try { android.content.pm.PackageInfo p = c.getPackageManager().getPackageInfo(c.getPackageName(), 0); return Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode; } catch (android.content.pm.PackageManager.NameNotFoundException e) { return Long.MAX_VALUE; } }
    /** Asks our site, once an hour at most. Off the main thread. It says nothing about who asks. */
    static Updater look(Context c, Store store) {
        if (c.getPackageName().equals("com.zevqora.zevvoice.preview017")) return null; // A separate install, never offer the main APK.
        if (store.number("lookedForNew", 0) != Lists.hour()) {
            HttpURLConnection h = null;
            try {
                h = open(SITE + "/updates/android.json"); if (h.getResponseCode() != 200) return null;
                ByteArrayOutputStream b = new ByteArrayOutputStream(); byte[] part = new byte[4096]; try (InputStream in = h.getInputStream()) { for (int n; (n = in.read(part)) > 0 && b.size() < 20_000; ) b.write(part, 0, n); }
                String json = new String(b.toByteArray(), StandardCharsets.UTF_8); read(json, 0); store.text("newVersion", json); store.number("lookedForNew", Lists.hour(), false);
            } catch (IOException | RuntimeException e) { return null; } finally { if (h != null) h.disconnect(); }
        }
        try { return read(store.text("newVersion"), installed(c)); } catch (RuntimeException e) { return null; }
    }

    static boolean allowed(Context c) { return c.getPackageManager().canRequestPackageInstalls(); }
    static void allow(Activity a) { a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName()))); }

    /** Off the main thread. `percent` hears how far it is. Null when Android took the file over, otherwise what went wrong. */
    String install(Context c, IntConsumer percent) {
        PackageInstaller all = c.getPackageManager().getPackageInstaller(); int id = -1; HttpURLConnection h = null;
        try {
            PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL); p.setAppPackageName(c.getPackageName());
            if (Build.VERSION.SDK_INT >= 31) p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED); // the tap was the answer
            id = all.createSession(p); h = open(url); if (h.getResponseCode() != 200) throw new IOException("status");
            long size = h.getContentLengthLong(), got = 0; MessageDigest hash = MessageDigest.getInstance("SHA-256");
            try (PackageInstaller.Session s = all.openSession(id)) {
                try (InputStream in = h.getInputStream(); OutputStream out = s.openWrite("zev", 0, size > 0 ? size : -1)) {
                    byte[] part = new byte[65_536]; for (int n, last = -1; (n = in.read(part)) > 0; ) { got += n; if (got > MOST) throw new IOException("size"); hash.update(part, 0, n); out.write(part, 0, n); int now = size > 0 ? (int) (got * 100 / size) : 0; if (now != last) percent.accept(last = now); }
                    s.fsync(out);
                }
                StringBuilder hex = new StringBuilder(); for (byte b : hash.digest()) hex.append(String.format("%02x", b)); if (!hex.toString().equals(sha256)) throw new IOException("changed");
                Intent done = new Intent(DONE).setPackage(c.getPackageName()); IntentSender to = PendingIntent.getBroadcast(c, id, done, PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0)).getIntentSender();
                s.commit(to); id = -1; return null;
            }
        } catch (IOException | RuntimeException | java.security.NoSuchAlgorithmException e) { return "Татаж чадсангүй. Интернэтээ шалгаад дахин оролдоорой"; }
        finally { if (h != null) h.disconnect(); if (id >= 0) try { all.abandonSession(id); } catch (RuntimeException ignored) { } }
    }
    /** What Android says: it asks the user, or it did not work. When it did, this app is closed and new. */
    static BroadcastReceiver listen(Activity a, Runnable failed) {
        BroadcastReceiver r = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) {
            int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) { Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT); if (ask != null) a.startActivity(ask); } else if (status != PackageInstaller.STATUS_SUCCESS) failed.run();
        } };
        if (Build.VERSION.SDK_INT >= 33) a.registerReceiver(r, new IntentFilter(DONE), Context.RECEIVER_NOT_EXPORTED); else a.registerReceiver(r, new IntentFilter(DONE)); return r;
    }
}
