package com.zevqora.zevvoice;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Settings, the learned spelling habits and the session. App-private and excluded from backup;
 * habits and session are encrypted with a key that never leaves the phone's Keystore.
 */
final class Store {
    private static final String KEY = "zev-store";
    private final SharedPreferences prefs;
    Store(Context c) { prefs = c.getApplicationContext().getSharedPreferences("zev", Context.MODE_PRIVATE); }

    boolean flag(String name, boolean otherwise) { return prefs.getBoolean(name, otherwise); }
    /** Whether the user was ever asked. */
    boolean has(String name) { return prefs.contains(name); }
    void set(String name, boolean value) { prefs.edit().putBoolean(name, value).apply(); }
    /** Nothing private: that goes into `secret`. */
    String text(String name) { return prefs.getString(name, ""); }
    void text(String name, String value) { prefs.edit().putString(name, value).apply(); }
    int number(String name, int otherwise) { return prefs.getInt(name, otherwise); }
    void number(String name, int value, boolean now) { SharedPreferences.Editor e = prefs.edit().putInt(name, value); if (now) e.commit(); else e.apply(); }
    /** The month's use, kept only so that the screen has something to show at once. */
    Usage usage() { Usage u = Usage.unpack(prefs.getString("usage", ""), Usage.now()); return u == null ? null : minutes().shown(Usage.now(), u); }
    void usage(Usage u) { if (u == null) return; Usage old = Usage.unpack(prefs.getString("usage", ""), Usage.now()); if (u.until == 0 && old != null && old.plan.equals(u.plan)) u.until = old.until; prefs.edit().putString("usage", u.pack()).apply(); }
    /** What this device heard by itself. The keyboard and the app both count. */
    private Minutes minutes() { return Minutes.unpack(prefs.getString("minutes", "")); }
    void heard(int seconds) { if (seconds > 0) synchronized (Minutes.class) { Minutes m = minutes(); m.heard(Usage.now(), seconds); prefs.edit().putString("minutes", m.pack()).commit(); } }
    private void told(int seconds) { synchronized (Minutes.class) { Minutes m = minutes(); m.told(Usage.now(), seconds); prefs.edit().putString("minutes", m.pack()).commit(); } }
    /** There is time left to speak on this device. */
    boolean room() { return minutes().room(Usage.now(), Usage.last(prefs.getString("usage", ""))); }
    /** Tells the server what it does not know yet: how many seconds, nothing else. Off the main thread. */
    void tell(java.util.function.Supplier<AsrClient> clients) {
        synchronized (Store.class) { // once, whoever asks
            for (int n; (n = Math.min(3600, minutes().owed(Usage.now()))) > 0; ) { AsrClient c = clients.get(); if (!c.told(n)) return; told(n); usage(c.usage); }
        }
    }
    void remove(String name) { prefs.edit().remove(name).commit(); }

    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore"); ks.load(null);
        if (ks.containsAlias(KEY)) return (SecretKey) ks.getKey(KEY, null);
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return g.generateKey();
    }
    /** False when it could not be encrypted; it is then not stored at all. */
    synchronized boolean secret(String name, String value) {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key());
            byte[] body = c.doFinal(value.getBytes(StandardCharsets.UTF_8)), iv = c.getIV();
            prefs.edit().putString(name, Base64.encodeToString(ByteBuffer.allocate(1 + iv.length + body.length).put((byte) iv.length).put(iv).put(body).array(), Base64.NO_WRAP)).commit();
            return true;
        } catch (Exception e) { return false; }
    }
    synchronized String secret(String name) {
        try {
            String s = prefs.getString(name, null); if (s == null) return null;
            ByteBuffer b = ByteBuffer.wrap(Base64.decode(s, Base64.NO_WRAP)); byte[] iv = new byte[b.get()]; b.get(iv); byte[] body = new byte[b.remaining()]; b.get(body);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
            return new String(c.doFinal(body), StandardCharsets.UTF_8);
        } catch (Exception e) { return null; }
    }
}
