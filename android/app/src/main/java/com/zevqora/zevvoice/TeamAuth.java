package com.zevqora.zevvoice;

import android.content.Context;
import java.net.URL;
import java.net.HttpURLConnection;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Only the signed team variant can bootstrap sign-in from Firebase Hosting.
 * No user data goes to Hosting. The recognition API and auth hosts are fixed in the app.
 */
final class TeamAuth {
    private static final String CACHE = "firebaseClient";
    static boolean enabled(Context c) { return "com.zevqora.zevvoice.team".equals(c.getPackageName()); }
    static String client(Context c, Store store, String builtIn) {
        if (!enabled(c) || (builtIn != null && !builtIn.isEmpty())) return builtIn;
        return store.secret(CACHE);
    }
    static boolean provision(Store store) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection)new URL("https://zev-voice.firebaseapp.com/__/firebase/init.json").openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(6000);
            if (conn.getResponseCode() != 200) return false;
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream stream = conn.getInputStream()) {
                byte[] buf = new byte[2048];
                for (int n; (n=stream.read(buf)) != -1;) {
                    if (bytes.size()+n > 16384) return false;
                    bytes.write(buf,0,n);
                }
            }
            Map<String,Object> obj = Json.object(Json.parse(new String(bytes.toByteArray(),StandardCharsets.UTF_8)));
            String client = Json.string(obj,"apiKey");
            if (!"zev-voice".equals(Json.string(obj,"projectId")) || client == null || !client.matches("AIza[a-zA-Z0-9_-]{35}")) return false;
            return store.secret(CACHE, client);
        } catch (java.io.IOException | RuntimeException ex) { return false; }
        finally { if (conn != null) conn.disconnect(); }
    }
}
