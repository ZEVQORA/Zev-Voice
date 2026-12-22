package com.zevqora.zevvoice;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * JVM tests of the real HTTP client against a loopback stub with the contract's response shapes
 * (docs/api-contract.md, release/backend-v1). No microphone, no Android, no real ASR.
 */
public class ApiTest {
    static int passed;
    static void check(boolean ok, String name) { if (!ok) throw new AssertionError(name); passed++; System.out.println("PASS " + name); }
    static final Object A = new Object();

    static HttpServer server(int status, String body, long delayMs, AtomicReference<byte[]> seen) throws Exception {
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s.createContext("/v1/transcribe", x -> {
            try (InputStream in = x.getRequestBody()) { seen.set(in.readAllBytes()); }
            if (seen.get() != null) x.getResponseHeaders().add("X-Content-Type-Seen", x.getRequestHeaders().getFirst("Content-Type"));
            try { Thread.sleep(delayMs); } catch (InterruptedException ignored) { }
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            x.getResponseHeaders().add("Content-Type", "application/json");
            x.sendResponseHeaders(status, b.length);
            try (OutputStream o = x.getResponseBody()) { o.write(b); }
        });
        s.start();
        return s;
    }
    static AsrClient.Result call(int status, String body, long delayMs, int readMs, AtomicReference<byte[]> seen) throws Exception {
        HttpServer s = server(status, body, delayMs, seen);
        try {
            return new AsrClient("http://127.0.0.1:" + s.getAddress().getPort() + "/", 2000, readMs, false, null)
                    .transcribe(Wav.pcm16Mono(new byte[3200], 3200), null);
        } finally { s.stop(0); }
    }
    /** Run one response through the same DraftFlow the keyboard uses. */
    static DraftFlow flowWith(AsrClient.Result r) {
        DraftFlow f = new DraftFlow();
        f.bind(A); f.start(A);
        f.receive(f.process(), A, r.raw, r.cleaned, r.code);
        return f;
    }
    static String err(String code, String msg) {
        return "{\"request_id\":\"r1\",\"error\":{\"code\":\"" + code + "\",\"message\":\"" + msg + "\"}}";
    }

    public static void main(String[] args) throws Exception {
        // WAV is exactly what the contract asks for.
        byte[] wav = Wav.pcm16Mono(new byte[]{1, 0, -1, -1}, 4);
        check(new String(wav, 0, 4, StandardCharsets.US_ASCII).equals("RIFF") && new String(wav, 8, 4, StandardCharsets.US_ASCII).equals("WAVE")
                && (wav[22] == 1) && ((wav[24] & 0xff) | (wav[25] & 0xff) << 8) == 16000 && wav[34] == 16 && wav.length == 48,
                "wav header 16 kHz mono PCM16");
        check(Wav.level(new byte[3200], 0, 3200) == 0f && Wav.level(new byte[]{0, 0x40, 0, (byte) 0xc0}, 0, 4) > 0.9f, "level follows signal");

        // Configuration: release is HTTPS only.
        check("not_configured".equals(AsrClient.check("", false)) && "not_configured".equals(AsrClient.check("${zevApiBaseUrl}", true)), "unset base url");
        check("insecure_url".equals(AsrClient.check("http://api.example", false)) && AsrClient.check("https://api.example", false) == null
                && AsrClient.check("http://10.0.2.2:8000", true) == null, "release requires https");

        // Request shape.
        AtomicReference<byte[]> seen = new AtomicReference<>();
        String ok = "{\"request_id\":\"a9\",\"raw_text\":\"сайн уу \\u04e9\\u0434\\u04e9\\u0440\",\"final_text\":\"сайн уу \\u04e9\\u0434\\u04e9\\u0440\","
                + "\"output_language\":\"mn\",\"style\":\"raw\",\"mode\":\"asr\",\"warnings\":[],"
                + "\"audio\":{\"duration_seconds\":0.1,\"sample_rate\":16000,\"channels\":1},\"processing_ms\":14941}";
        AsrClient.Result r = call(200, ok, 0, 5000, seen);
        String sent = new String(seen.get(), StandardCharsets.ISO_8859_1);
        check(sent.contains("name=\"audio\"; filename=\"speech.wav\"") && sent.contains("Content-Type: audio/wav")
                && sent.contains("name=\"output_language\"\r\n\r\nmn\r\n") && sent.contains("name=\"style\"\r\n\r\nraw\r\n")
                && sent.contains("RIFF") && !sent.contains("mock_scenario"), "multipart audio + mn + raw");
        DraftFlow f = flowWith(r);
        check(f.state == DraftFlow.State.READY && f.draft.equals("сайн уу өдөр") && f.warning.isEmpty(), "200 asr uses final_text");

        AsrClient.Result fallback = call(200, ok.replace("\"final_text\":\"сайн уу \\u04e9\\u0434\\u04e9\\u0440\"", "\"final_text\":null")
                .replace("\"warnings\":[]", "\"warnings\":[{\"code\":\"polish_unavailable\",\"message\":\"x\"}]"), 0, 5000, seen);
        f = flowWith(fallback);
        check(f.state == DraftFlow.State.READY && f.draft.equals("сайн уу өдөр") && !f.warning.isEmpty(), "null final_text falls back to raw_text");

        check(flowWith(call(200, ok.replace("\"mode\":\"asr\"", "\"mode\":\"mock\""), 0, 5000, seen)).state == DraftFlow.State.ERROR,
                "release client refuses mock-mode text");

        // The four main states are distinct.
        DraftFlow empty = flowWith(call(200, "{\"request_id\":\"e\",\"raw_text\":\"\",\"final_text\":null,\"output_language\":\"mn\",\"style\":\"raw\","
                + "\"mode\":\"asr\",\"warnings\":[{\"code\":\"no_speech_recognized\",\"message\":\"x\"}],\"audio\":{},\"processing_ms\":5}", 0, 5000, seen));
        check(empty.state == DraftFlow.State.ERROR && empty.error.equals("Бичвэр олдсонгүй") && !DraftFlow.retryable(empty.errorCode), "STATE 1 empty result");

        DraftFlow denied = new DraftFlow(); denied.bind(A);
        check(denied.refuse(A, "permission_denied") && denied.error.equals("Микрофоны зөвшөөрөл алга") && denied.retry(A) < 0, "STATE 2 permission denied");

        int closed; try (ServerSocket probe = new ServerSocket(0)) { closed = probe.getLocalPort(); }
        AsrClient.Result offline = new AsrClient("http://127.0.0.1:" + closed, 1000, 2000, false, null).transcribe(wav, null);
        DraftFlow net = flowWith(offline);
        check("no_network".equals(offline.code) && net.error.equals("Сүлжээний холболт алга") && DraftFlow.retryable(net.errorCode), "STATE 3 network");

        DraftFlow busy = flowWith(call(503, err("busy", "Server is busy, retry shortly"), 0, 5000, seen));
        DraftFlow notReady = flowWith(call(503, err("engine_not_ready", "not ready"), 0, 5000, seen));
        DraftFlow late = flowWith(call(504, err("timeout", "Processing timed out"), 0, 5000, seen));
        DraftFlow slow = flowWith(call(200, ok, 1500, 500, seen));
        check(busy.error.equals("Сервер завгүй. Түр хүлээнэ үү") && notReady.error.equals("Таних систем бэлэн биш")
                && late.error.equals("Хүлээх хугацаа дууслаа") && slow.error.equals("Хүлээх хугацаа дууслаа")
                && DraftFlow.retryable(busy.errorCode) && DraftFlow.retryable(late.errorCode), "STATE 4 503/504 and client timeout");

        // Retry resends with a new id; a late answer for the old id is dropped.
        long first = net.retry(A);
        check(first > 0 && net.state == DraftFlow.State.PROCESSING && !net.receive(first - 1, A, "old", "old", null)
                && net.receive(first, A, "шинэ", "шинэ", null) && net.draft.equals("шинэ"), "retry ignores stale answer");

        String[][] others = {{"413", "audio_too_large", "Бичлэг хэт том байна"}, {"415", "unsupported_audio_format", "Аудионы формат тохирохгүй байна"},
                {"422", "audio_too_long", "Бичлэг 30 секундээс урт байна"}, {"422", "audio_empty", "Бичвэр олдсонгүй"}};
        for (String[] o : others)
            check(flowWith(call(Integer.parseInt(o[0]), err(o[1], "x"), 0, 5000, seen)).error.equals(o[2]), "http " + o[0] + " " + o[1]);
        check(flowWith(call(502, "<html>bad gateway</html>", 0, 5000, seen)).error.equals("Бичвэр бэлтгэж чадсангүй"), "non-json error");

        check(Json.string(Json.object(Json.parse("{\"a\":[1,true,null,{\"b\":\"\\\"x\\\"\"}]}")), "a") == null
                && "\"x\"".equals(Json.string(Json.object(((java.util.List<?>) Json.object(Json.parse("{\"a\":[{\"b\":\"\\\"x\\\"\"}]}")).get("a")).get(0)), "b")), "json escapes");
        System.out.println("ApiTest " + passed + "/" + passed);
    
        account();
    }

    /** Sign-in against a stub with Supabase's response shapes. */
    static void account() throws Exception {
        List<String> seen = java.util.Collections.synchronizedList(new java.util.ArrayList<>()); int[] status = {200}; double[] life = {3600};
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s.createContext("/", x -> {
            String in = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8), path = x.getRequestURI().toString();
            seen.add(path + " " + in + " " + x.getRequestHeaders().getFirst("Authorization"));
            String out = path.equals("/v1/text") ? "{\"raw_text\":\"а\",\"final_text\":\"А.\",\"warnings\":[]}"
                    : "{\"access_token\":\"acc" + seen.size() + "\",\"refresh_token\":\"ref\",\"expires_in\":" + life[0] + "}";
            byte[] b = out.getBytes(StandardCharsets.UTF_8); x.sendResponseHeaders(status[0], b.length); x.getResponseBody().write(b); x.close();
        });
        s.start();
        try {
            String[] saved = {null};
            Account.Vault vault = new Account.Vault() { public String load() { return saved[0]; } public boolean save(String v) { saved[0] = v; return true; } public void clear() { saved[0] = null; } };
            String url = "http://127.0.0.1:" + s.getAddress().getPort();
            check(!new Account("", "", vault).configured() && !new Account("https://p.supabase.co", "sb_secret_x", vault).configured() && !new Account("http://p.supabase.co", "sb_publishable_x", vault).configured(), "account needs https and a publishable key");
            Account a = new Account(url, "sb_publishable_x", vault);
            AsrClient client = new AsrClient(url, 2000, 2000, false, a);
            check("unauthorized".equals(client.rewrite("а", "natural").code) && seen.isEmpty(), "signed out: nothing is sent");
            check(a.sendCode(" me\"@x.mn ") == null && seen.get(0).contains("\"me\\\"@x.mn\""), "code request, quoted email");
            life[0] = 30; check(a.verify("me@x.mn", "123456") == null && a.signedIn(), "code accepted");
            life[0] = 3600; AsrClient.Result r = client.rewrite("а", "natural");
            check("А.".equals(r.cleaned) && seen.get(2).contains("refresh_token") && seen.get(3).endsWith("Bearer acc3"), "expiring token is refreshed before use");
            client.rewrite("а", "natural"); check(seen.size() == 5, "fresh token is reused");
            check(new Account(url, "sb_publishable_x", vault).signedIn(), "session survives a restart");
            life[0] = 1; a.verify("me@x.mn", "123456"); status[0] = 400;
            check("unauthorized".equals(client.rewrite("а", "natural").code) && !a.signedIn() && saved[0] == null, "revoked session signs out");
        } finally { s.stop(0); }
        System.out.println("PASS account");
    }
}
