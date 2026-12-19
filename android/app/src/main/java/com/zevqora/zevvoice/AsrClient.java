package com.zevqora.zevvoice;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * POST {base}/v1/transcribe per docs/api-contract.md (backend release/backend-v1).
 * Plain java.net so it is the same code in the app and in JVM tests. Never logs audio or text.
 */
final class AsrClient {
    /** raw/cleaned/code map onto DraftFlow.receive; on errors raw and cleaned are null. */
    static final class Result {
        final String raw, cleaned, code;
        final int status;
        Result(int status, String raw, String cleaned, String code) {
            this.status = status; this.raw = raw; this.cleaned = cleaned; this.code = code;
        }
    }

    /** null when usable, otherwise an error code DraftFlow understands. Release builds accept HTTPS only. */
    static String check(String baseUrl, boolean debuggable) {
        if (baseUrl == null || baseUrl.trim().isEmpty() || baseUrl.contains("${")) return "not_configured";
        String u = baseUrl.trim().toLowerCase(java.util.Locale.ROOT);
        if (u.startsWith("https://")) return null;
        if (debuggable && u.startsWith("http://")) return null;
        return "insecure_url";
    }

    private final String base;
    private final int connectMs, readMs;
    private final boolean allowMock;
    private volatile HttpURLConnection active;

    /** readMs must exceed the server's 20 s processing limit so 504 arrives as 504. */
    AsrClient(String baseUrl, int connectMs, int readMs, boolean allowMock) {
        String b = baseUrl.trim();
        this.base = b.endsWith("/") ? b.substring(0, b.length() - 1) : b;
        this.connectMs = connectMs; this.readMs = readMs; this.allowMock = allowMock;
    }

    void cancel() {
        HttpURLConnection c = active;
        if (c != null) c.disconnect();
    }

    Result transcribe(byte[] wav, String requestId) {
        String boundary = "zev" + UUID.randomUUID().toString().replace("-", "");
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(base + "/v1/transcribe").openConnection();
            active = c;
            c.setConnectTimeout(connectMs);
            c.setReadTimeout(readMs);
            c.setUseCaches(false);
            c.setInstanceFollowRedirects(false);
            c.setDoOutput(true);
            c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            c.setRequestProperty("Accept", "application/json");
            if (requestId != null) c.setRequestProperty("X-Request-ID", requestId);
            byte[] body = multipart(boundary, wav);
            c.setFixedLengthStreamingMode(body.length);
            try (OutputStream out = c.getOutputStream()) { out.write(body); }
            int status = c.getResponseCode();
            InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
            String text = in == null ? "" : read(in);
            return parse(status, text, allowMock);
        } catch (SocketTimeoutException e) {
            return new Result(0, null, null, "timeout");
        } catch (IOException e) {
            return new Result(0, null, null, "no_network");
        } catch (RuntimeException e) {
            return new Result(0, null, null, "engine_error");
        } finally {
            active = null;
            if (c != null) c.disconnect();
        }
    }

    static byte[] multipart(String boundary, byte[] wav) {
        ByteArrayOutputStream b = new ByteArrayOutputStream(wav.length + 512);
        field(b, boundary, "output_language", "mn");
        field(b, boundary, "style", "raw");
        ascii(b, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"audio\"; filename=\"speech.wav\"\r\n"
                + "Content-Type: audio/wav\r\n\r\n");
        b.write(wav, 0, wav.length);
        ascii(b, "\r\n--" + boundary + "--\r\n");
        return b.toByteArray();
    }

    /** A mock-mode server answer is refused unless allowMock (QA/debug only): release never shows fixture text. */
    static Result parse(int status, String text, boolean allowMock) {
        Map<String, Object> body;
        try { body = Json.object(Json.parse(text)); } catch (RuntimeException e) { body = null; }
        if (status == 200 && body != null) {
            String mode = Json.string(body, "mode");
            if (!"asr".equals(mode) && !(allowMock && "mock".equals(mode)))
                return new Result(status, null, null, "engine_error");
            String code = null;
            Object warnings = body.get("warnings");
            if (warnings instanceof List && !((List<?>) warnings).isEmpty())
                code = Json.string(Json.object(((List<?>) warnings).get(0)), "code");
            // final_text when present, otherwise raw_text (contract §5).
            return new Result(status, Json.string(body, "raw_text"), Json.string(body, "final_text"), code);
        }
        String code = body == null ? null : Json.string(Json.object(body.get("error")), "code");
        if (code == null) code = status == 504 ? "timeout" : status == 503 ? "busy" : "engine_error";
        if (status == 401 || status == 403) code = "unauthorized";
        return new Result(status, null, null, code);
    }

    private static void field(ByteArrayOutputStream b, String boundary, String name, String value) {
        ascii(b, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n" + value + "\r\n");
    }
    private static void ascii(ByteArrayOutputStream b, String s) {
        byte[] x = s.getBytes(StandardCharsets.UTF_8); b.write(x, 0, x.length);
    }
    private static String read(InputStream in) throws IOException {
        try (InputStream s = in) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int total = 0, n;
            while ((n = s.read(buf)) > 0) {
                total += n;
                if (total > 1 << 20) throw new IOException("response too large");
                b.write(buf, 0, n);
            }
            return new String(b.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
