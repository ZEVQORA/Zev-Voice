package com.zevqora.zevvoice;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Minimal strict JSON reader for backend responses. Pure Java so it runs in JVM tests. */
final class Json {
    private final String s;
    private int i;
    private Json(String s) { this.s = s; }

    static Object parse(String text) {
        Json p = new Json(text);
        p.ws();
        Object v = p.value();
        p.ws();
        if (p.i != p.s.length()) throw new IllegalArgumentException("trailing data");
        return v;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> object(Object v) { return v instanceof Map ? (Map<String, Object>) v : null; }
    static String string(Map<String, Object> m, String key) {
        Object v = m == null ? null : m.get(key);
        return v instanceof String ? (String) v : null;
    }

    private void ws() { while (i < s.length() && " \t\r\n".indexOf(s.charAt(i)) >= 0) i++; }
    private char peek() { if (i >= s.length()) throw new IllegalArgumentException("end"); return s.charAt(i); }
    private void expect(char c) { if (peek() != c) throw new IllegalArgumentException("expected " + c); i++; }

    private Object value() {
        char c = peek();
        switch (c) {
            case '{': return obj();
            case '[': return arr();
            case '"': return str();
            case 't': word("true"); return Boolean.TRUE;
            case 'f': word("false"); return Boolean.FALSE;
            case 'n': word("null"); return null;
            default: return num();
        }
    }
    private void word(String w) {
        if (!s.startsWith(w, i)) throw new IllegalArgumentException("bad literal");
        i += w.length();
    }
    private Map<String, Object> obj() {
        Map<String, Object> m = new LinkedHashMap<>();
        expect('{'); ws();
        if (peek() == '}') { i++; return m; }
        while (true) {
            ws(); String k = str(); ws(); expect(':'); ws();
            m.put(k, value()); ws();
            if (peek() == ',') { i++; continue; }
            expect('}'); return m;
        }
    }
    private List<Object> arr() {
        List<Object> a = new ArrayList<>();
        expect('['); ws();
        if (peek() == ']') { i++; return a; }
        while (true) {
            ws(); a.add(value()); ws();
            if (peek() == ',') { i++; continue; }
            expect(']'); return a;
        }
    }
    private String str() {
        expect('"');
        StringBuilder b = new StringBuilder();
        while (true) {
            char c = peek(); i++;
            if (c == '"') return b.toString();
            if (c < 0x20) throw new IllegalArgumentException("control char");
            if (c != '\\') { b.append(c); continue; }
            char e = peek(); i++;
            switch (e) {
                case '"': case '\\': case '/': b.append(e); break;
                case 'b': b.append('\b'); break;
                case 'f': b.append('\f'); break;
                case 'n': b.append('\n'); break;
                case 'r': b.append('\r'); break;
                case 't': b.append('\t'); break;
                case 'u':
                    if (i + 4 > s.length()) throw new IllegalArgumentException("bad escape");
                    b.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; break;
                default: throw new IllegalArgumentException("bad escape");
            }
        }
    }
    private Double num() {
        int start = i;
        while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
        if (start == i) throw new IllegalArgumentException("bad value");
        return Double.valueOf(s.substring(start, i));
    }
}
