package com.zevqora.zevvoice;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** The little of RFC 6455 that this app needs: one connection to our own server, text and sound out, text in. */
final class WebSocket implements Closeable {
    private static final int MOST = 1 << 20;
    private final Socket socket; private final InputStream in; private final OutputStream out; private final SecureRandom random = new SecureRandom();

    /** `address` starts with https:// (or http:// in tests). The certificate and the name on it are checked like for any request. */
    WebSocket(String address, String authorization, String app, int connectMs, int readMs) throws IOException {
        URL u = new URL(address); boolean secure = u.getProtocol().equals("https"); int port = u.getPort() > 0 ? u.getPort() : secure ? 443 : 80;
        Socket plain = new Socket(), s = plain;
        try {
            plain.connect(new InetSocketAddress(u.getHost(), port), connectMs); plain.setSoTimeout(readMs); plain.setTcpNoDelay(true);
            if (secure) {
                SSLSocket t = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(plain, u.getHost(), port, true); s = t;
                SSLParameters p = t.getSSLParameters(); p.setEndpointIdentificationAlgorithm("HTTPS"); t.setSSLParameters(p); t.startHandshake();
            }
            in = new BufferedInputStream(s.getInputStream()); out = s.getOutputStream(); socket = s;
            byte[] nonce = new byte[16]; random.nextBytes(nonce); String key = Base64.getEncoder().encodeToString(nonce);
            if ((authorization + app).indexOf('\n') >= 0 || (authorization + app).indexOf('\r') >= 0) throw new IOException("header");
            out.write(("GET " + u.getFile() + " HTTP/1.1\r\nHost: " + u.getHost() + (u.getPort() > 0 ? ":" + port : "") + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Key: " + key + "\r\nAuthorization: " + authorization + (app.isEmpty() ? "" : "\r\nX-Zev-App: " + app) + "\r\n\r\n").getBytes(StandardCharsets.UTF_8)); out.flush();
            String head = head(); String want; try { want = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII))); } catch (java.security.NoSuchAlgorithmException e) { throw new IOException(e); }
            if (!head.startsWith("HTTP/1.1 101") || !head.toLowerCase(Locale.ROOT).contains("sec-websocket-accept: " + want.toLowerCase(Locale.ROOT))) throw new IOException("no websocket");
        } catch (IOException | RuntimeException e) { try { s.close(); } catch (IOException ignored) { } throw e; }
    }
    private String head() throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(); int last = 0;
        for (int c; (c = in.read()) >= 0 && b.size() < 16_384; ) { b.write(c); last = last << 8 | c; if (last == 0x0d0a0d0a) return new String(b.toByteArray(), StandardCharsets.ISO_8859_1); }
        throw new IOException("no answer");
    }

    void send(String text) throws IOException { byte[] b = text.getBytes(StandardCharsets.UTF_8); frame(1, b, b.length); }
    void send(byte[] sound) throws IOException { frame(2, sound, sound.length); }
    /** One whole message. Everything a client sends is masked. */
    private synchronized void frame(int kind, byte[] data, int n) throws IOException {
        ByteArrayOutputStream f = new ByteArrayOutputStream(n + 14); f.write(0x80 | kind);
        if (n < 126) f.write(0x80 | n); else if (n < 65_536) { f.write(0x80 | 126); f.write(n >> 8); f.write(n); } else { f.write(0x80 | 127); for (int k = 56; k >= 0; k -= 8) f.write((int) ((long) n >> k)); }
        byte[] mask = new byte[4]; random.nextBytes(mask); f.write(mask, 0, 4); for (int i = 0; i < n; i++) f.write(data[i] ^ mask[i & 3]);
        f.writeTo(out); out.flush();
    }
    private int one() throws IOException { int c = in.read(); if (c < 0) throw new IOException("closed"); return c; }
    /** The next text, or null when the server is done. */
    String receive() throws IOException {
        ByteArrayOutputStream whole = new ByteArrayOutputStream();
        while (true) {
            int a = one(), b = one(); long n = b & 127; if (n == 126) n = one() << 8 | one(); else if (n == 127) { n = 0; for (int k = 0; k < 8; k++) n = n << 8 | one(); }
            if ((b & 128) != 0 || n < 0 || whole.size() + n > MOST) throw new IOException("frame");
            byte[] data = new byte[(int) n]; for (int got = 0, k; got < n; got += k) if ((k = in.read(data, got, (int) n - got)) < 0) throw new IOException("closed");
            int kind = a & 15; if (kind == 8) return null; if (kind == 9) { frame(10, data, data.length); continue; } if (kind == 10) continue;
            whole.write(data, 0, data.length); if ((a & 128) != 0) return new String(whole.toByteArray(), StandardCharsets.UTF_8);
        }
    }
    @Override public void close() { try { socket.close(); } catch (IOException ignored) { } }
}
