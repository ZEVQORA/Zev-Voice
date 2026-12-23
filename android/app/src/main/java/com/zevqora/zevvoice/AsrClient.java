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
 * POST {base}/v1/transcribe and /v1/text per docs/api-contract.md.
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
    private final Account account; // null: a development server without sign-in
    private volatile HttpURLConnection active;
    private volatile boolean canceled;

    /** readMs must exceed the server's 20 s processing limit so 504 arrives as 504. */
    AsrClient(String baseUrl, int connectMs, int readMs, boolean allowMock, Account account) {
        this.account = account;
        String b = baseUrl.trim();
        this.base = b.endsWith("/") ? b.substring(0, b.length() - 1) : b;
        this.connectMs = connectMs; this.readMs = readMs; this.allowMock = allowMock;
    }

    /** Opens the connection (and wakes a sleeping server) while the user is still talking. */
    void warm() {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(base + "/healthz").openConnection();
            c.setConnectTimeout(connectMs); c.setReadTimeout(readMs); c.setInstanceFollowRedirects(false);
            if (c.getResponseCode() == 200) read(c.getInputStream()); // read to the end so the socket is reused
        } catch (IOException | RuntimeException ignored) { }
    }

    /** Called on the UI thread before any asynchronous disconnect. This client is per request. */
    void markCanceled() { canceled = true; }

    void disconnectActive() {
        HttpURLConnection c = active;
        if (c != null) c.disconnect();
    }

    Result transcribe(byte[] wav, String requestId) {
        if (canceled) return canceledResult();
        String boundary = "zev" + UUID.randomUUID().toString().replace("-", "");
        return post("/v1/transcribe", "multipart/form-data; boundary=" + boundary, multipart(boundary, wav), requestId);
    }
    /** task: natural or translate. cleaned is null when the server refused or could not do it. */
    Result rewrite(String text, String task) {
        return post("/v1/text", "application/json", ("{\"task\":\"" + task + "\",\"text\":" + Account.quote(text) + "}").getBytes(StandardCharsets.UTF_8), null);
    }

    private static Result canceledResult() { return new Result(0, null, null, "canceled"); }

    private Result post(String path, String type, byte[] body, String requestId) {
        HttpURLConnection c = null;
        boolean whole = false;
        try {
            if (canceled) return canceledResult();
            String token = account == null ? null : account.token();
            if (canceled) return canceledResult();
            if (account != null && token == null) return new Result(401, null, null, "unauthorized");
            c = (HttpURLConnection) new URL(base + path).openConnection();
            active = c;
            if (canceled) return canceledResult();
            c.setConnectTimeout(connectMs);
            c.setReadTimeout(readMs);
            c.setUseCaches(false);
            c.setInstanceFollowRedirects(false);
            c.setDoOutput(true);
            c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", type);
            if (token != null) c.setRequestProperty("Authorization", "Bearer " + token);
            c.setRequestProperty("Accept", "application/json");
            if (requestId != null) c.setRequestProperty("X-Request-ID", requestId);
            c.setFixedLengthStreamingMode(body.length);
            if (canceled) return canceledResult();
            try (OutputStream out = c.getOutputStream()) {
                if (canceled) return canceledResult();
                out.write(body);
            }
            int status = c.getResponseCode();
            InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
            String text = in == null ? "" : read(in);
            if (canceled) return canceledResult();
            whole = true;
            return path.equals("/v1/text") && status == 200 ? parseText(text) : parse(status, text, allowMock);
        } catch (SocketTimeoutException e) {
            return new Result(0, null, null, "timeout");
        } catch (IOException e) {
            return new Result(0, null, null, "no_network");
        } catch (RuntimeException e) {
            return new Result(0, null, null, "engine_error");
        } finally {
            active = null;
            if (c != null && !whole) c.disconnect(); // a finished one stays open for the next request
        }
    }
    private static Result parseText(String text) {
        Map<String, Object> body = Json.object(Json.parse(text));
        return new Result(200, Json.string(body, "raw_text"), Json.string(body, "final_text"), firstWarning(body));
    }
    private static String firstWarning(Map<String, Object> body) {
        Object w = body == null ? null : body.get("warnings");
        return w instanceof List && !((List<?>) w).isEmpty() ? Json.string(Json.object(((List<?>) w).get(0)), "code") : null;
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
            String code = firstWarning(body);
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
