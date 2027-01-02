package com.zevqora.zevvoice;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * POST {base}/v1/transcribe and /v1/text per docs/api-contract.md.
 * Plain java.net so it is the same code in the app and in JVM tests. Never logs audio or text.
 */
final class AsrClient {
    /** raw/cleaned/code map onto DraftFlow.receive; on errors raw and cleaned are null. */
    static final class Result {
        final String raw, cleaned, code;
        final int status;
        /** Only for an edit: a new text such as a reply, not a change of the given one. */
        final boolean fresh;
        /** Zev's own answer to the person: shown, never put into the field by itself. */
        final boolean answer;
        /** Only for a reply to a message: other replies the person can pick instead. */
        List<String> others = Collections.emptyList();
        Result(int status, String raw, String cleaned, String code) { this(status, raw, cleaned, code, false); }
        Result(int status, String raw, String cleaned, String code, boolean fresh) { this(status, raw, cleaned, code, fresh, false); }
        Result(int status, String raw, String cleaned, String code, boolean fresh, boolean answer) {
            this.status = status; this.raw = raw; this.cleaned = cleaned; this.code = code; this.fresh = fresh; this.answer = answer;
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

    /** Which app asks, "android/0.22": the platform and our own version, nothing else about the phone. Empty: not said. */
    static volatile String app = "";
    static void app(String version) { java.util.regex.Matcher m = java.util.regex.Pattern.compile("[0-9]+(\\.[0-9]+)*").matcher(version == null ? "" : version); app = m.lookingAt() ? "android/" + m.group() : "android"; }
    private final String base;
    private final int connectMs, readMs;
    private final boolean allowMock;
    private final Account account; // null: a development server without sign-in
    private volatile HttpURLConnection active;
    private volatile boolean canceled;
    /** The user's own names, one a line: a hint. Sent only to a server that says it takes them. */
    String words = "";
    /** Mail and documents: the text comes back tidied as well. */
    boolean tidy;
    /** How the user writes in chats, Style.manner(). Goes only with a request to write or change a text. */
    String manner;
    /** Who the user is, as they told Zev on «Миний тухай». Asked for only when Zev writes, off the main thread. */
    java.util.function.Supplier<String> about = () -> null;
    /** What the person and Zev said before: pairs of question and answer. Null where an answer cannot be shown. */
    List<String[]> talk;
    private String talk() {
        if (talk == null) return ""; StringBuilder b = new StringBuilder(",\"talk\":["); for (String[] t : talk) b.append(b.charAt(b.length() - 1) == '[' ? "" : ",").append("{\"asked\":").append(Account.quote(t[0])).append(",\"answered\":").append(Account.quote(t[1])).append('}'); return b.append(']').toString();
    }
    private static volatile boolean takesWords, live;
    /** The words so far, while the user still speaks. For the screen only. */
    java.util.function.Consumer<String> show = t -> {};
    private volatile WebSocket socket;
    private String hint() { return takesWords ? words : ""; }
    /** What the last answer said about the month. Null until one did. */
    volatile Usage usage;

    /** readMs must exceed the server's 20 s processing limit so 504 arrives as 504. */
    AsrClient(String baseUrl, int connectMs, int readMs, boolean allowMock, Account account) {
        this.account = account;
        String b = baseUrl.trim();
        this.base = b.endsWith("/") ? b.substring(0, b.length() - 1) : b;
        this.connectMs = connectMs; this.readMs = readMs; this.allowMock = allowMock;
    }

    /**
     * Sends the sound while the user is still speaking, so that almost nothing is left to send after the last word.
     * The form gets its end only from finish(): a cancelled recording never looks complete to the server.
     */
    final class Live {
        private final byte[] end = new byte[0];
        private final LinkedBlockingQueue<byte[]> pieces = new LinkedBlockingQueue<>();
        private final FutureTask<Result> work = new FutureTask<>(this::run); private volatile java.util.function.Supplier<String> own;

        Live() { new Thread(work, "zev-live").start(); }
        void add(byte[] pcm, int length) { if (length > 0) pieces.add(java.util.Arrays.copyOf(pcm, length)); }
        /** Ends the recording and waits for the answer. Null: this way did not work, send the whole recording as usual. */
        Result finish() { return finish(null); }
        /** `own`: waits for what the phone heard of the same sound. The server joins the two (app/ears.py). */
        Result finish(java.util.function.Supplier<String> own) {
            this.own = own; pieces.add(end);
            try { return work.get(readMs + connectMs, TimeUnit.MILLISECONDS); }
            catch (InterruptedException | ExecutionException | TimeoutException e) { return null; }
        }
        void cancel() { markCanceled(); work.cancel(true); new Thread(AsrClient.this::disconnectActive, "zev-cancel").start(); }

        /** The sound out and the words back over one connection. Null: it did not work, and `taken` has the sound for the ordinary way. */
        private Result listen(String token, java.util.ArrayDeque<byte[]> taken) throws InterruptedException {
            FutureTask<Result> answer = null;
            try (WebSocket s = new WebSocket(base + "/v1/live", "Bearer " + token, app, 4000, readMs)) {
                socket = s; if (canceled) return null;
                s.send("{\"style\":\"" + (tidy ? "natural" : "raw") + "\",\"output_language\":\"mn\",\"words\":" + Account.quote(hint()) + "}");
                answer = new FutureTask<>(() -> {
                    for (String m; (m = s.receive()) != null; ) {
                        Map<String, Object> body = Json.object(Json.parse(m)); String partial = Json.string(body, "partial");
                        if (partial != null) { if (!canceled) show.accept(partial); continue; }
                        Object status = body == null ? null : body.get("status"); if (!(status instanceof Number)) continue;
                        heard(Usage.read(m)); return ((Number) status).intValue() == 200 ? parse(200, m, allowMock) : null; // a refusal is asked again the ordinary way, which says why
                    }
                    return null;
                });
                new Thread(answer, "zev-words").start();
                while (true) { byte[] p = pieces.take(); taken.add(p); if (canceled) return null; if (p == end) { over(s); break; } s.send(p); }
                return answer.get(12, TimeUnit.SECONDS);
            } catch (IOException | RuntimeException | ExecutionException | TimeoutException e) { return null; }
            finally { socket = null; }
        }
        private void over(WebSocket s) throws IOException {
            java.util.function.Supplier<String> mine = own; s.send(mine == null ? "{\"end\":true}" : "{\"end\":true,\"own\":true}"); if (mine == null) return;
            new Thread(() -> { String t = mine.get(); try { s.send("{\"own\":" + Account.quote(t == null ? "" : t) + "}"); } catch (IOException | RuntimeException answered) { } }, "zev-own").start();
        }
        private Result run() throws InterruptedException {
            HttpURLConnection c = null; boolean whole = false, asked = false;
            try {
                String token = account == null ? null : account.token();
                if (canceled || account != null && token == null) return null;
                if (!streams(token) || canceled) return null; // an older server: the connection is open now, which already helps
                java.util.ArrayDeque<byte[]> taken = new java.util.ArrayDeque<>();
                if (live) { Result r = listen(token, taken); if (r != null || canceled) return r; }
                String boundary = "zev" + UUID.randomUUID().toString().replace("-", "");
                byte[] form = multipart(boundary, Wav.header(-1), hint(), tidy); int tail = ("\r\n--" + boundary + "--\r\n").length();
                active = c = open("/v1/transcribe", token); c.setDoOutput(true); c.setRequestMethod("POST");
                c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary); c.setChunkedStreamingMode(4096);
                OutputStream out = c.getOutputStream(); out.write(form, 0, form.length - tail); // not in a try: closing it would end the form
                for (byte[] piece; (piece = taken.isEmpty() ? pieces.take() : taken.poll()) != end; ) { if (canceled) return null; out.write(piece); out.flush(); }
                if (canceled) return null;
                out.write(form, form.length - tail, tail); out.close(); asked = true;
                int status = c.getResponseCode(); InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
                String text = in == null ? "" : read(in); whole = true; heard(Usage.read(text));
                Result r = parse(status, text, allowMock);
                return status >= 400 && AGAIN.contains(String.valueOf(r.code)) ? null : r;
            } catch (SocketTimeoutException e) {
                return asked ? new Result(0, null, null, "timeout") : null;
            } catch (IOException | RuntimeException e) {
                return null;
            } finally {
                if (c != null) { active = null; if (!whole) c.disconnect(); }
            }
        }
    }
    private static final List<String> AGAIN = List.of("unauthorized", "invalid_request", "audio_too_long", "audio_empty", "unsupported_audio_format");

    /** Wakes the server, its sign-in keys and its connections. True when it takes sound of unknown length. */
    private boolean streams(String token) throws IOException {
        HttpURLConnection c = open("/v1/warm", token); active = c;
        if (c.getResponseCode() != 200) { InputStream in = c.getErrorStream(); if (in != null) read(in); return false; } // read to the end so the socket is reused
        Map<String, Object> body = Json.object(Json.parse(read(c.getInputStream())));
        heard(Usage.of(body)); takesWords = body != null && Boolean.TRUE.equals(body.get("words")); live = body != null && Boolean.TRUE.equals(body.get("live"));
        return body != null && Boolean.TRUE.equals(body.get("stream"));
    }
    /** Before the first question, so that its answer comes sooner. Nothing the user wrote goes along. */
    void warm() {
        try { String token = account == null ? null : account.token(); if (account == null || token != null) streams(token); } catch (IOException | RuntimeException e) { /* the question itself will say so */ } finally { active = null; }
    }
    private void heard(Usage u) { if (u != null) usage = u; }
    /** What the server offers now: sign-in with Google, the prices. Asked without an account. Null: not known. */
    Map<String, Object> config() {
        HttpURLConnection c = null;
        try { c = open("/v1/config", null); return c.getResponseCode() == 200 ? Json.object(Json.parse(read(c.getInputStream()))) : null; }
        catch (IOException | RuntimeException e) { return null; } finally { if (c != null) c.disconnect(); }
    }
    boolean google() { Map<String, Object> c = config(); return c != null && Boolean.TRUE.equals(c.get("google")); }
    /** A payment page for a plan: [number, address], or null. Only our own payment page and Byl's are ever opened. */
    String[] checkout(String plan) {
        Map<String, Object> r = send("POST", "/v1/checkout", "{\"plan\":\"" + plan + "\"}"); String url = Json.string(r, "url");
        return url == null || !url.startsWith("https://zev-voice.xyz/pay/") && !url.startsWith("https://zev-voice.vercel.app/pay/") && !url.startsWith("https://byl.mn/") || !(r.get("id") instanceof Number) ? null : new String[]{String.valueOf(((Number) r.get("id")).longValue()), url};
    }
    /** The plan that was paid for, "" while it is not paid, null when it cannot be known now. */
    String paid(long number) { Map<String, Object> r = send("POST", "/v1/checkout/" + number, "{}"); String plan = Json.string(r, "plan"); return r == null ? null : plan == null ? "" : plan; }
    /** This device heard so many seconds by itself. False: the server does not know it yet. */
    boolean told(int seconds) { Map<String, Object> r = send("POST", "/v1/heard", "{\"seconds\":" + seconds + "}"); if (r == null) return false; heard(Usage.of(r)); return true; }
    /** Asks how full the month is. Null when it cannot be known now. */
    Usage ask() {
        HttpURLConnection c = null; boolean whole = false;
        try {
            String token = account == null ? null : account.token(); if (token == null) return null;
            c = open("/v1/account", token); int status = c.getResponseCode(); InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
            String text = in == null ? "" : read(in); whole = true; return status == 200 ? Usage.read(text) : null;
        } catch (IOException | RuntimeException e) { return null; }
        finally { if (c != null && !whole) c.disconnect(); }
    }
    private HttpURLConnection open(String path, String token) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(base + path).openConnection();
        c.setConnectTimeout(connectMs); c.setReadTimeout(readMs); c.setUseCaches(false); c.setInstanceFollowRedirects(false);
        if (token != null) c.setRequestProperty("Authorization", "Bearer " + token);
        if (!app.isEmpty()) c.setRequestProperty("X-Zev-App", app); c.setRequestProperty("Accept", "application/json"); return c;
    }

    /** Called on the UI thread before any asynchronous disconnect. This client is per request. */
    void markCanceled() { canceled = true; }

    void disconnectActive() {
        HttpURLConnection c = active; WebSocket s = socket;
        if (c != null) c.disconnect(); if (s != null) s.close();
    }

    Result transcribe(byte[] wav, String requestId) {
        if (canceled) return canceledResult();
        String boundary = "zev" + UUID.randomUUID().toString().replace("-", "");
        return post("/v1/transcribe", "multipart/form-data; boundary=" + boundary, multipart(boundary, wav, hint(), tidy), requestId);
    }
    /** task: natural or translate. cleaned is null when the server refused or could not do it. */
    Result rewrite(String text, String task) {
        return post("/v1/text", "application/json", ("{\"task\":\"" + task + "\",\"text\":" + Account.quote(text) + "}").getBytes(StandardCharsets.UTF_8), null);
    }

    /** Is somebody trying to cheat the user with this message? The signs and what to do, in words. */
    Result scam(String text, String picture) {
        return post("/v1/text", "application/json", ("{\"task\":\"scam\",\"text\":" + Account.quote(text == null ? "" : text) + (picture == null ? "" : ",\"image\":\"" + picture + "\"") + "}").getBytes(StandardCharsets.UTF_8), null);
    }

    /** Does what the user said with a text they chose: changes, translates or answers it, or writes a new one when it is empty. */
    Result edit(String text, String instruction) { return edit(text, instruction, null); }
    /** `picture`: what the user copied or chose, JPEG in base64. Without an instruction: answers it. */
    Result edit(String text, String instruction, String picture) {
        String who = about.get();
        return post("/v1/text", "application/json", ("{\"task\":\"" + (instruction == null ? "reply" : "edit") + "\",\"text\":" + Account.quote(text) + (instruction == null ? "" : ",\"instruction\":" + Account.quote(instruction)) + (picture == null ? "" : ",\"image\":\"" + picture + "\"") + (manner == null ? "" : ",\"manner\":" + manner) + (who == null || who.isEmpty() ? "" : ",\"about\":" + Account.quote(who)) + talk() + "}").getBytes(StandardCharsets.UTF_8), null);
    }

    /** The user's own words with what their other devices changed. Null: it did not work. body null: delete them from the server. */
    Map<String, Object> lists(String body) { return send(body == null ? "DELETE" : "POST", "/v1/words", body); }
    /** What the user's own assistant wrote about them through their link. Empty: nothing is waiting. */
    String came() { Map<String, Object> m = send("GET", "/v1/about", null); return m != null && m.get("text") instanceof String s ? s : ""; }
    /** They read it and kept it or not: it goes from the server. */
    void cameRead() { send("DELETE", "/v1/about", null); }
    /** Sends one answer of Zev to the people who make it, after the user said so. */
    boolean report(String text) { return send("POST", "/v1/report", "{\"text\":" + Account.quote(text.length() > 4000 ? text.substring(0, 4000) : text) + "}") != null; }
    private Map<String, Object> send(String method, String path, String body) {
        HttpURLConnection c = null; boolean whole = false;
        try {
            String token = account == null ? null : account.token(); if (token == null) return null;
            c = open(path, token); c.setRequestMethod(method);
            if (body != null) { byte[] b = body.getBytes(StandardCharsets.UTF_8); c.setDoOutput(true); c.setRequestProperty("Content-Type", "application/json"); c.setFixedLengthStreamingMode(b.length); try (OutputStream out = c.getOutputStream()) { out.write(b); } }
            int status = c.getResponseCode(); InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream(); String text = in == null ? "" : read(in); whole = true;
            return status == 200 ? Json.object(Json.parse(text)) : null;
        } catch (IOException | RuntimeException e) { return null; }
        finally { if (c != null && !whole) c.disconnect(); }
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
            active = c = open(path, token);
            if (canceled) return canceledResult();
            c.setDoOutput(true);
            c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", type);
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
            whole = true; heard(Usage.read(text));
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
        Result r = new Result(200, Json.string(body, "raw_text"), Json.string(body, "final_text"), firstWarning(body), body != null && Boolean.TRUE.equals(body.get("new_text")), body != null && Boolean.TRUE.equals(body.get("answer")));
        if (body != null && body.get("others") instanceof List<?>) { r.others = new ArrayList<>(); for (Object o : (List<?>) body.get("others")) if (o instanceof String && r.others.size() < 2) r.others.add((String) o); }
        return r;
    }
    private static String firstWarning(Map<String, Object> body) {
        Object w = body == null ? null : body.get("warnings");
        return w instanceof List && !((List<?>) w).isEmpty() ? Json.string(Json.object(((List<?>) w).get(0)), "code") : null;
    }

    static byte[] multipart(String boundary, byte[] wav) { return multipart(boundary, wav, ""); }
    static byte[] multipart(String boundary, byte[] wav, String words) { return multipart(boundary, wav, words, false); }
    static byte[] multipart(String boundary, byte[] wav, String words, boolean tidy) {
        ByteArrayOutputStream b = new ByteArrayOutputStream(wav.length + 512);
        field(b, boundary, "output_language", "mn");
        field(b, boundary, "style", tidy ? "natural" : "raw");
        if (!words.isEmpty()) field(b, boundary, "words", words);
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
