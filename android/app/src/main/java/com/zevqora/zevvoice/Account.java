package com.zevqora.zevvoice;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Supabase email-code sign-in over plain HTTPS. Blocking: call it off the main thread. No password exists. */
final class Account {
    interface Vault { String load(); boolean save(String session); void clear(); }
    private final String url, key; private final Vault vault;
    private String access, refresh, email; private long expires;

    Account(String url, String key, Vault vault) {
        this.url = url == null ? "" : url.trim().replaceAll("/+$", ""); this.key = key == null ? "" : key.trim(); this.vault = vault;
        String s = vault.load();
        if (s != null) { String[] p = s.split("\n", -1); if (p.length == 4) try { expires = Long.parseLong(p[2]); access = p[0]; refresh = p[1]; email = p[3]; } catch (NumberFormatException ignored) { } }
    }
    boolean configured() { return (url.startsWith("https://") || url.startsWith("http://127.0.0.1:")) && key.startsWith("sb_publishable_"); }
    synchronized boolean signedIn() { return refresh != null; }
    synchronized String email() { return email; }

    /** Each returns null on success or an error code for DraftFlow.text. */
    String sendCode(String address) {
        Reply r = post("/auth/v1/otp", "{\"email\":" + quote(address.trim()) + ",\"create_user\":true}");
        return r.status == 200 ? null : r.error();
    }
    String verify(String address, String code) {
        Reply r = post("/auth/v1/verify", "{\"type\":\"email\",\"email\":" + quote(address.trim()) + ",\"token\":" + quote(code.trim()) + "}");
        if (r.status != 200) return r.status == 401 || r.status == 403 ? "wrong_code" : r.error();
        return keep(r, address.trim()) ? null : "engine_error";
    }
    /** A valid access token, refreshed a minute before it ends. Null: signed out. Throws when the network fails. */
    synchronized String token() throws IOException {
        if (refresh == null) return null;
        if (access != null && System.currentTimeMillis() < expires - 60_000) return access;
        Reply r = post("/auth/v1/token?grant_type=refresh_token", "{\"refresh_token\":" + quote(refresh) + "}");
        if (r.status == 200 && keep(r, email)) return access;
        if (r.status == 400 || r.status == 401 || r.status == 403) { signOut(); return null; } // revoked or already used
        throw new IOException("refresh");
    }
    synchronized void signOut() { access = refresh = email = null; expires = 0; vault.clear(); }

    private synchronized boolean keep(Reply r, String address) {
        String a = Json.string(r.body, "access_token"), f = Json.string(r.body, "refresh_token"); Object in = r.body == null ? null : r.body.get("expires_in");
        if (a == null || f == null || !(in instanceof Double)) return false;
        access = a; refresh = f; email = address; expires = System.currentTimeMillis() + ((Double) in).longValue() * 1000;
        vault.save(a + "\n" + f + "\n" + expires + "\n" + address); // not saved: signed in until the app closes
        return true;
    }
    static String quote(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) if (c == '"' || c == '\\') b.append('\\').append(c); else if (c < 0x20) b.append(String.format("\\u%04x", (int) c)); else b.append(c);
        return b.append('"').toString();
    }
    private static final class Reply {
        final int status; final Map<String, Object> body; Reply(int s, Map<String, Object> b) { status = s; body = b; }
        String error() { return status == 0 ? "no_network" : status == 429 ? "rate_limited" : "engine_error"; }
    }
    private Reply post(String path, String json) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url + path).openConnection();
            c.setConnectTimeout(8000); c.setReadTimeout(12000); c.setInstanceFollowRedirects(false); c.setDoOutput(true); c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", "application/json"); c.setRequestProperty("apikey", key);
            try (OutputStream o = c.getOutputStream()) { o.write(json.getBytes(StandardCharsets.UTF_8)); }
            int status = c.getResponseCode(); InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
            ByteArrayOutputStream b = new ByteArrayOutputStream(); byte[] buf = new byte[4096];
            if (in != null) try (InputStream s = in) { for (int n; (n = s.read(buf)) > 0 && b.size() < 1 << 18; ) b.write(buf, 0, n); }
            Map<String, Object> body = null; try { body = Json.object(Json.parse(new String(b.toByteArray(), StandardCharsets.UTF_8))); } catch (RuntimeException ignored) { }
            return new Reply(status, body);
        } catch (IOException | RuntimeException e) { return new Reply(0, null); }
        finally { if (c != null) c.disconnect(); }
    }
}
