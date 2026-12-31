package com.zevqora.zevvoice;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** What the app in front is for, by its package name only. The same list as on the computer: shared/apps.tsv. */
final class Apps {
    enum Kind { OTHER, CHAT, WORK }
    static Kind kind(InputStream list, String name) throws IOException {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(list, StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                int t = line.indexOf('\t'); if (t < 0) continue; String a = line.substring(t + 1);
                if (a.endsWith("*") ? n.startsWith(a.substring(0, a.length() - 1)) : n.equals(a)) return line.startsWith("chat") ? Kind.CHAT : Kind.WORK;
            }
        }
        return Kind.OTHER;
    }
}
