package com.zevqora.zevvoice;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Firebase email and password sign-in over plain HTTPS. Blocking: call it off the main thread. The password is never stored. */
final class Account {
    interface Vault { String load(); boolean save(String session); void clear(); }
    private final String users, tokens, key; private final Vault vault;
    /** Who is signed in. Never changed, only replaced: the screen reads it while another thread waits for Google. */
    private static final class Session {
        final String access, refresh, email; final long expires; final boolean confirmed;
        Session(String access, String refresh, String email, long expires) { this.access = access; this.refresh = refresh; this.email = email; this.expires = expires; confirmed = confirmed(access); }
    }
    private volatile Session session;

    Account(String key, Vault vault) { this("https://identitytoolkit.googleapis.com", "https://securetoken.googleapis.com", key, vault); }
    /** Other addresses are for tests only. */
    Account(String users, String tokens, String key, Vault vault) {
        this.users = users; this.tokens = tokens; this.key = key == null ? "" : key.trim(); this.vault = vault;
        String s = vault.load();
        if (s != null) { String[] p = s.split("\n", -1); if (p.length == 4) try { session = new Session(p[0], p[1], p[3], Long.parseLong(p[2])); } catch (NumberFormatException ignored) { } }
    }
    boolean configured() { return key.startsWith("AIza"); }
    boolean signedIn() { Session s = session; return s != null && s.confirmed; }
    /** Has an account, but the link in the email is not opened yet. The server refuses such accounts. */
    boolean waiting() { Session s = session; return s != null && !s.confirmed; }
    String email() { Session s = session; return s == null ? null : s.email; }

    /** Each returns null on success or an error code. "unconfirmed": the email with the link is on its way. */
    String signIn(String address, String password) { return enter("signInWithPassword", address, password); }
    String create(String address, String password) { return misspelled(address) ? "gmail" : enter("signUp", address, password); }
    /** Gmail misspelled so that no letter can reach it. shared/mail.tsv */
    static boolean misspelled(String address) { return NO_MAIL.contains(address.substring(address.lastIndexOf('@') + 1).trim().toLowerCase(java.util.Locale.ROOT)); }
    private static final java.util.List<String> NO_MAIL = java.util.Arrays.asList("gmail.co", "gmail.cm", "gmail.om", "gmail.con", "gmail.cim", "gmail.comm", "gmail.vom", "gmail.xom", "gmail.mn", "gmai.com", "gmial.com", "gmal.com", "gmaill.com");
    private String enter(String how, String address, String password) {
        Reply r = post(users + "/v1/accounts:" + how, "{\"email\":" + quote(address.trim()) + ",\"password\":" + quote(password) + ",\"returnSecureToken\":true}");
        if (r.status != 200) return r.error();
        if (!keep(r, address.trim())) return "engine_error";
        if (signedIn()) return null;
        String sent = sendLink(); return sent == null ? "unconfirmed" : sent;
    }
    /** Where our server is. It sends the confirmation in our own design; without it Firebase sends its plain one. */
    Account at(String server) { this.server = server == null ? "" : server.trim().replaceAll("/+$", ""); return this; }
    private String server = "";
    String sendLink() {
        String token; try { token = token(); } catch (IOException e) { return "no_network"; }
        if (token == null) return "engine_error";
        if (!server.isEmpty() && post(server + "/v1/confirm-email", "{}", token).status == 200) return null;
        Reply r = post(users + "/v1/accounts:sendOobCode", "{\"requestType\":\"VERIFY_EMAIL\",\"idToken\":" + quote(token) + "}");
        return r.status == 200 ? null : r.error();
    }
    /** For good. Asks for the password again, so that nobody else holding the phone can do it. `words` deletes the own words
     *  on our server; when that fails nothing else is deleted, so that nothing stays behind. */
    String delete(String password, java.util.function.BooleanSupplier words) {
        String address = email(); if (address == null) return "engine_error";
        if (!google()) {
            Reply r = post(users + "/v1/accounts:signInWithPassword", "{\"email\":" + quote(address) + ",\"password\":" + quote(password) + ",\"returnSecureToken\":true}");
            if (r.status != 200) return r.error();
            if (!keep(r, address)) return "engine_error";
        }
        String token; try { token = token(); } catch (IOException e) { return "no_network"; }
        if (token == null || !words.getAsBoolean()) return "not_deleted";
        Reply r = post(users + "/v1/accounts:delete", "{\"idToken\":" + quote(token) + "}");
        if (r.status != 200) return r.says("CREDENTIAL_TOO_OLD_LOGIN_AGAIN") ? "sign_in_again" : r.status == 0 ? "no_network" : "not_deleted";
        signOut(); return null;
    }
    /** Signed in with Google: there is no password to ask for. */
    boolean google() { Session s = session; return s != null && "google.com".equals(Json.string(Json.object(claims(s.access).get("firebase")), "sign_in_provider")); }

    /** Google's page opens in the browser; it comes back through our site (site/app/auth/google). [address, session], or null.
     *  The session never leaves the phone and Firebase wants it back, so a stolen answer is worth nothing. */
    String[] askGoogle(String page) {
        Reply r = post(users + "/v1/accounts:createAuthUri", "{\"providerId\":\"google.com\",\"continueUri\":" + quote(page) + ",\"oauthScope\":\"email\",\"customParameter\":{\"prompt\":\"select_account\"}}");
        String to = r.either("authUri", "authUri"), session = r.either("sessionId", "sessionId");
        return r.status != 200 || to == null || session == null || !to.startsWith("https://accounts.google.com/") ? null : new String[]{to, session};
    }
    String enterGoogle(String page, String query, String session) {
        Reply r = post(users + "/v1/accounts:signInWithIdp", "{\"requestUri\":" + quote(page + "?" + query) + ",\"sessionId\":" + quote(session) + ",\"returnSecureToken\":true}");
        if (r.status != 200) return r.error(); String address = r.either("email", "email");
        return address == null || !keep(r, address) ? "engine_error" : signedIn() ? null : "engine_error";
    }
    /** Our own email if the server can send it, otherwise Firebase's. Both answer the same for unknown addresses, so nobody
     *  can find out who has an account. */
    String resetPassword(String address) {
        String email = "\"email\":" + quote(address.trim()) + "}";
        if (!server.isEmpty() && post(server + "/v1/reset-password", "{" + email, "").status == 200) return null;
        Reply r = post(users + "/v1/accounts:sendOobCode", "{\"requestType\":\"PASSWORD_RESET\"," + email);
        return r.status == 200 || "wrong_password".equals(r.error()) ? null : r.error();
    }
    /** After the link was opened: only a new token says so. */
    String confirm() {
        try { return token(true) == null ? "engine_error" : signedIn() ? null : "unconfirmed"; } catch (IOException e) { return "no_network"; }
    }
    /** A valid access token, refreshed a minute before it ends. Null: signed out. Throws when the network fails. */
    String token() throws IOException { return token(false); }
    /** One at a time, so that two who need a new one ask once. The screen never waits here. */
    private String token(boolean fresh) throws IOException {
        synchronized (asking) {
            Session s = session; if (s == null) return null;
            if (!fresh && System.currentTimeMillis() < s.expires - 60_000) return s.access;
            Reply r = post(tokens + "/v1/token", "{\"grant_type\":\"refresh_token\",\"refresh_token\":" + quote(s.refresh) + "}");
            synchronized (this) {
                Session now = session; if (now != s) return now == null ? null : now.access; // signed out, or in again, in the meantime
                if (r.status == 200 && keep(r, s.email)) return session.access;
                if (r.says("TOKEN_EXPIRED", "USER_DISABLED", "USER_NOT_FOUND", "INVALID_REFRESH_TOKEN")) { signOut(); return null; }
            }
            throw new IOException("refresh");
        }
    }
    private final Object asking = new Object();
    synchronized void signOut() { session = null; vault.clear(); }

    private synchronized boolean keep(Reply r, String address) {
        String a = r.either("idToken", "id_token"), f = r.either("refreshToken", "refresh_token"), in = r.either("expiresIn", "expires_in");
        if (a == null || f == null || in == null || !in.matches("[0-9]{1,6}")) return false;
        Session s = new Session(a, f, address, System.currentTimeMillis() + Long.parseLong(in) * 1000); session = s;
        vault.save(a + "\n" + f + "\n" + s.expires + "\n" + address); // not saved: signed in until the app closes
        return true;
    }
    /** For the screen only. The server checks the signature. */
    private static boolean confirmed(String token) {
        return Boolean.TRUE.equals(claims(token).get("email_verified"));
    }
    private static Map<String, Object> claims(String token) {
        try { Map<String, Object> m = Json.object(Json.parse(new String(java.util.Base64.getUrlDecoder().decode(token.split("[.]")[1]), StandardCharsets.UTF_8))); return m == null ? Map.of() : m; }
        catch (RuntimeException e) { return Map.of(); }
    }
    static String quote(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) if (c == '"' || c == '\\') b.append('\\').append(c); else if (c < 0x20) b.append(String.format("\\u%04x", (int) c)); else b.append(c);
        return b.append('"').toString();
    }
    private static final class Reply {
        final int status; final Map<String, Object> body; Reply(int s, Map<String, Object> b) { status = s; body = b; }
        String either(String a, String b) { String v = Json.string(body, a); return v != null ? v : Json.string(body, b); }
        /** Firebase puts its code in error.message, sometimes followed by " : details". */
        boolean says(String... codes) {
            Object e = body == null ? null : body.get("error"); String m = e instanceof Map ? Json.string(Json.object(e), "message") : null;
            if (m != null) for (String c : codes) if (m.equals(c) || m.startsWith(c + " ")) return true;
            return false;
        }
        String error() {
            return status == 0 ? "no_network" : says("INVALID_LOGIN_CREDENTIALS", "INVALID_PASSWORD", "EMAIL_NOT_FOUND") ? "wrong_password"
                    : says("EMAIL_EXISTS") ? "exists" : says("WEAK_PASSWORD", "PASSWORD_DOES_NOT_MEET_REQUIREMENTS") ? "weak_password" : says("INVALID_EMAIL") ? "bad_email"
                    : status == 429 || says("TOO_MANY_ATTEMPTS_TRY_LATER", "RESET_PASSWORD_EXCEED_LIMIT", "QUOTA_EXCEEDED") ? "rate_limited" : "engine_error";
        }
    }
    private Reply post(String url, String json) { return post(url, json, null); }
    /** With a token it goes to our own server, "" when nobody is signed in; without one to Google. Ours takes its time over a letter. */
    private Reply post(String url, String json, String token) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000); c.setReadTimeout(token == null ? 12000 : 28000); c.setInstanceFollowRedirects(false); c.setDoOutput(true); c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", "application/json"); if (token == null) c.setRequestProperty("X-Goog-Api-Key", key); else if (!token.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + token); if (token != null && !AsrClient.app.isEmpty()) c.setRequestProperty("X-Zev-App", AsrClient.app);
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
