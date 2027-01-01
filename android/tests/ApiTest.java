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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicInteger;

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

    static String usage(double share, int left, int today) {
        return "{\"usage\":{\"plan\":\"plus\",\"share\":" + share + ",\"left_seconds\":" + left + ",\"today_seconds\":" + today + ",\"resets\":\"2027-01-01\"}}";
    }
    static void month() {
        Usage u = Usage.read(usage(.425, 4140, 60));
        check(u.percent == 42 && u.name().equals("Plus") && !u.low() && u.line().equals("1 цаг 9 минут үлдсэн. 1 сарын 1-нд шинэчлэгдэнэ.") && u.brief().equals("1 цаг 9 мин"), "usage: part of the month");
        check(Usage.read(usage(.9996, 3, 60)).percent == 99, "usage: never says full while something is left");
        Usage full = Usage.read(usage(1, 0, 45)), none = Usage.read(usage(1, 0, 0));
        check(full.percent == 100 && full.low() && full.line().equals("Сарынх дууссан ч өнөөдөр 45 секунд ярьж болно.") && full.brief().equals("45 сек"), "usage: a little is left today");
        check(none.line().equals("Өнөөдрийнх дууссан. Маргааш 1 минут нэмэгдэнэ."), "usage: comes back tomorrow");
        check(Usage.unpack(u.pack(), java.time.LocalDate.of(2026, 12, 31)).line().equals(u.line()) && Usage.unpack(u.pack(), java.time.LocalDate.of(2027, 1, 1)) == null, "usage: kept for its own month only");
        for (String odd : new String[]{"", "{}", "[]", "{\"usage\":null}", "{\"usage\":{\"plan\":\"plus\"}}", "{\"usage\":{\"plan\":\"plus\",\"resets\":\"soon\"}}"}) check(Usage.read(odd) == null, "usage: ignores " + odd);
        Usage free = Usage.read("{\"usage\":{\"plan\":\"free\",\"share\":0.1,\"left_seconds\":800,\"today_seconds\":60,\"zev_left\":3,\"resets\":\"2027-01-01\"}}"), kept = Usage.unpack(free.pack(), java.time.LocalDate.of(2026, 12, 31));
        check(kept.zev == 3 && kept.zevLine().equals("«Зэв ээ» үнэгүй 3 удаа үлдсэн.") && kept.next().equals("Plus") && u.zevLine() == null && u.next().equals("Pro"), "usage: the taste of Zev");
        check(Usage.unpack("free|10|800|60|2027-01-01", java.time.LocalDate.of(2026, 12, 31)).zev == -1, "usage: kept by an older version");
        check(Usage.unpack("", java.time.LocalDate.of(2026, 1, 1)) == null, "usage: nothing kept yet");
    }
    /** A small server that speaks WebSocket: says the words so far, then the whole answer. */
    static void liveWords() throws Exception {
        AsrClient.app("0.22-qa"); check(AsrClient.app.equals("android/0.22"), "only the platform and our version: " + AsrClient.app); AsrClient.app("x\r\nEvil: 1"); check(AsrClient.app.equals("android"), "nothing odd in the header"); AsrClient.app("0.22");
        for (String how : new String[]{"good", "both", "cut", "refused"}) {
            java.net.ServerSocket s = new java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1")); java.nio.charset.Charset utf = StandardCharsets.UTF_8;
            java.io.ByteArrayOutputStream sound = new java.io.ByteArrayOutputStream(); List<String> texts = java.util.Collections.synchronizedList(new java.util.ArrayList<>()); int[] ordinary = {0};
            Thread serving = new Thread(() -> { while (!s.isClosed()) try { java.net.Socket x = s.accept(); new Thread(() -> { try (x) {
                java.io.DataInputStream in = new java.io.DataInputStream(x.getInputStream()); java.io.OutputStream out = x.getOutputStream(); StringBuilder h = new StringBuilder(); while (h.indexOf("\r\n\r\n") < 0) { int c = in.read(); if (c < 0) return; h.append((char) c); }
                if (h.indexOf("/v1/live") > 0) {
                    texts.add(h.toString()); java.util.regex.Matcher k = java.util.regex.Pattern.compile("Sec-WebSocket-Key: (\\S+)").matcher(h); k.find();
                    out.write(("HTTP/1.1 101 X\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + java.util.Base64.getEncoder().encodeToString(java.security.MessageDigest.getInstance("SHA-1").digest((k.group(1) + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(utf))) + "\r\n\r\n").getBytes(utf));
                    while (true) {
                        int kind = in.read() & 15, n = in.read(); if (n < 0) return; n &= 127; if (n == 126) n = in.readUnsignedShort(); else if (n == 127) n = (int) in.readLong(); byte[] m = new byte[4], d = new byte[n]; in.readFully(m); in.readFully(d); for (int q = 0; q < n; q++) d[q] ^= m[q & 3];
                        if (kind == 2) { sound.write(d); if (how.equals("cut")) return; out.write(frame("{\"partial\":\"маргааш\"}")); } else if (kind == 1) { texts.add(new String(d, utf)); if (texts.get(texts.size() - 1).contains(how.equals("both") ? "утас" : "end")) out.write(frame(how.equals("refused") ? "{\"status\":429,\"error\":{\"code\":\"quota_exceeded\"}}" : "{\"status\":200,\"mode\":\"asr\",\"raw_text\":\"Маргааш уулзъя.\",\"final_text\":\"Маргааш уулзъя.\",\"warnings\":[]}")); }
                    }
                }
                boolean warm = h.indexOf("/v1/warm") > 0; if (!warm) { ordinary[0]++; java.util.regex.Matcher n = java.util.regex.Pattern.compile("(?i)content-length: (\\d+)").matcher(h); if (n.find()) in.readNBytes(Integer.parseInt(n.group(1))); else { byte[] tail = new byte[0]; StringBuilder b = new StringBuilder(); while (b.indexOf("\r\n0\r\n\r\n") < 0) { int c = in.read(); if (c < 0) break; b.append((char) c); } } }
                byte[] b = (warm ? "{\"stream\":true,\"words\":true,\"live\":true}" : "{\"mode\":\"asr\",\"raw_text\":\"энгийн\",\"final_text\":\"энгийн\",\"warnings\":[]}").getBytes(utf);
                out.write(("HTTP/1.1 200 X\r\nContent-Length: " + b.length + "\r\nConnection: close\r\n\r\n").getBytes(utf)); out.write(b); out.flush();
            } catch (Exception e) { } }).start(); } catch (java.io.IOException e) { } }); serving.setDaemon(true); serving.start();
            List<String> shown = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
            Speech speech = new Speech(() -> { AsrClient c = new AsrClient("http://127.0.0.1:" + s.getLocalPort(), 2000, 5000, false, null); c.words = "Тэнүүн"; return c; }, shown::add,
                    how.equals("good") ? null : () -> new Speech.Near() { int n; boolean gone; public void hear(byte[] b, int k) { n += k; } public AsrClient.Result answer() { return gone ? new AsrClient.Result(0, null, null, "canceled") : new AsrClient.Result(200, "утас \"" + n, null, null); } public void cancel() { gone = true; } }, how.equals("both") ? Voices.AUTO : Voices.CLOUD);
            byte[] tone = new byte[32_000]; for (int k = 0; k < tone.length / 2; k++) { int v = (int) (Math.sin(k * .17) * 9000); tone[2 * k] = (byte) v; tone[2 * k + 1] = (byte) (v >> 8); }
            for (int k = 0; k < 4; k++) { speech.hear(tone, tone.length); Thread.sleep(60); } check(speech.end(), "somebody spoke"); AsrClient.Result r = speech.answer(); s.close();
            if (how.equals("both")) check("Маргааш уулзъя.".equals(r.raw) && ordinary[0] == 0 && !speech.fell() && texts.subList(2, 4).equals(java.util.Arrays.asList("{\"end\":true,\"own\":true}", "{\"own\":\"утас \\\"128000\"}")), "the phone heard it too and the server got both: " + r.raw + texts);
            else if (how.equals("good")) { check("Маргааш уулзъя.".equals(r.raw) && ordinary[0] == 0, "the live answer is the answer: " + r.raw + " " + ordinary[0]); check(shown.contains("маргааш"), "words while speaking " + shown); check(sound.size() == 4 * tone.length, "all of the sound"); check(texts.get(1).contains("Тэнүүн"), "own words: " + texts); check(texts.get(0).contains("\r\nX-Zev-App: android/0.22\r\n"), "the live connection says which app"); }
            else check("энгийн".equals(r.raw) && ordinary[0] == 1, how + ": the same sound goes the ordinary way: " + r.raw + " " + r.code + " " + ordinary[0]);
        }
    }
    /** Buying: the page is only ever Byl's own, and what was paid comes from the server. */
    static void buying() throws Exception {
        java.util.Map<String, String> says = new java.util.HashMap<>(); AtomicReference<String> sent = new AtomicReference<>(""); HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s.createContext("/", x -> { if (!"android/0.22".equals(x.getRequestHeaders().getFirst("X-Zev-App"))) says.clear(); sent.set(x.getRequestMethod() + " " + x.getRequestURI() + " " + x.getRequestHeaders().getFirst("Authorization") + " " + new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)); String a = says.get(x.getRequestURI().getPath()); byte[] b = (a == null ? "{}" : a).getBytes(StandardCharsets.UTF_8); x.sendResponseHeaders(a == null ? 503 : 200, b.length); try (OutputStream o = x.getResponseBody()) { o.write(b); } }); s.start();
        String token = "h." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("{\"email_verified\":true}".getBytes(StandardCharsets.UTF_8)) + ".s";
        Account me = new Account("http://127.0.0.1:1", "http://127.0.0.1:1", "AIzaTest", new Account.Vault() { public String load() { return token + "\nr\n" + Long.MAX_VALUE / 2 + "\na@b.mn"; } public boolean save(String v) { return true; } public void clear() { } });
        try {
            AsrClient c = new AsrClient("http://127.0.0.1:" + s.getAddress().getPort(), 2000, 5000, false, me);
            check(Plans.prices(c.config()) == null && c.checkout("plus") == null && c.paid(5) == null, "buying: nothing is sold here");
            says.put("/v1/config", "{\"google\":true,\"prices\":null}"); check(Plans.prices(c.config()) == null && c.google(), "buying: not open yet");
            says.put("/v1/config", "{\"prices\":{\"plus\":4900,\"pro\":14900}}"); check(Plans.prices(c.config())[1] == 4900 && !c.google(), "buying: the server says the price");
            says.put("/v1/checkout", "{\"id\":77,\"url\":\"https://zev-voice.vercel.app/pay/77\"}"); String[] page = c.checkout("plus");
            check(page[0].equals("77") && page[1].endsWith("/pay/77") && sent.get().equals("POST /v1/checkout Bearer " + token + " {\"plan\":\"plus\"}"), "buying: a page for this user");
            says.put("/v1/checkout", "{\"id\":77,\"url\":\"https://zev-voice.vercel.app.evil.example/pay/77\"}"); check(c.checkout("plus") == null, "buying: no other address is opened");
            says.put("/v1/checkout/77", "{\"plan\":null}"); check(c.paid(77).isEmpty(), "buying: not paid yet"); says.put("/v1/checkout/77", "{\"plan\":\"plus\"}"); check(c.paid(77).equals("plus"), "buying: paid");
            says.put("/v1/heard", "{\"until\":null," + usage(.5, 4140, 60).substring(1)); check(c.told(75) && c.usage.left == 4140 && sent.get().equals("POST /v1/heard Bearer " + token + " {\"seconds\":75}"), "heard by the phone: the server learns the seconds, nothing else");
            check(!new AsrClient("http://127.0.0.1:1", 500, 500, false, me).told(5), "heard by the phone: kept while the server cannot be asked");
        } finally { s.stop(0); }
        String kept = Plans.begun(77, 1000); check(Plans.waiting(kept, 2000) == 77 && Plans.waiting(kept, 1000 + 172_800_000L) == 0 && Plans.waiting("", 5) == 0, "buying: asked about for two days");
        check(Plans.button(0, 0) == null && Plans.button(1, 0).equals("Plus авах") && Plans.button(1, 1).equals("30 хоног сунгах") && Plans.button(1, 2) == null && Plans.money(14900).equals("14,900₮") && Plans.until(1_800_000_000L).equals("1 сарын 15 хүртэл"), "buying: words of the page");
        check(Usage.read("{\"until\":1800000000," + usage(.5, 60, 60).substring(1)).until == 1_800_000_000L, "buying: when the plan ends");
    }
    static byte[] frame(String s) { byte[] d = s.getBytes(StandardCharsets.UTF_8); java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream(); b.write(0x81); if (d.length < 126) b.write(d.length); else { b.write(126); b.write(d.length >> 8); b.write(d.length); } b.writeBytes(d); return b.toByteArray(); }

    public static void main(String[] args) throws Exception { liveWords(); buying();
        month();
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
                {"422", "audio_too_long", "Бичлэг хэт урт байна"}, {"422", "audio_empty", "Бичвэр олдсонгүй"}};
        for (String[] o : others)
            check(flowWith(call(Integer.parseInt(o[0]), err(o[1], "x"), 0, 5000, seen)).error.equals(o[2]), "http " + o[0] + " " + o[1]);
        check(flowWith(call(502, "<html>bad gateway</html>", 0, 5000, seen)).error.equals("Бичвэр бэлтгэж чадсангүй"), "non-json error");

        check(Json.string(Json.object(Json.parse("{\"a\":[1,true,null,{\"b\":\"\\\"x\\\"\"}]}")), "a") == null
                && "\"x\"".equals(Json.string(Json.object(((java.util.List<?>) Json.object(Json.parse("{\"a\":[{\"b\":\"\\\"x\\\"\"}]}")).get("a")).get(0)), "b")), "json escapes");
        cancellation(wav, ok); live(ok); speech(); words();
        signedOutMeanwhile(); account();
        System.out.println("ApiTest " + passed + "/" + passed);
    }

    /** The sound leaves while the user speaks; an old server gets the whole recording; a cancelled one is never complete. */
    static void live(String ok) throws Exception {
        AtomicReference<byte[]> got = new AtomicReference<>(); CountDownLatch[] first = {new CountDownLatch(1)}, ended = {new CountDownLatch(1)}; boolean[] streams = {true};
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0); s.setExecutor(java.util.concurrent.Executors.newCachedThreadPool(w -> { Thread d = new Thread(w); d.setDaemon(true); return d; }));
        s.createContext("/v1/warm", x -> { byte[] b = (streams[0] ? "{\"stream\":true}" : "{\"error\":{}}").getBytes(); x.sendResponseHeaders(streams[0] ? 200 : 404, b.length); x.getResponseBody().write(b); x.close(); });
        s.createContext("/v1/transcribe", x -> {
            java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream(); byte[] buf = new byte[4096]; boolean whole = false;
            try { for (int n; (n = x.getRequestBody().read(buf)) > 0; ) { all.write(buf, 0, n); if (all.size() > 1600) first[0].countDown(); } whole = true; } catch (java.io.IOException cut) { }
            got.set(all.toByteArray()); ended[0].countDown(); if (!whole) return;
            byte[] b = ok.getBytes(StandardCharsets.UTF_8); x.sendResponseHeaders(200, b.length); x.getResponseBody().write(b); x.close();
        });
        s.start();
        try {
            String url = "http://127.0.0.1:" + s.getAddress().getPort(); byte[] piece = new byte[1600]; java.util.Arrays.fill(piece, (byte) 7);
            AsrClient client = new AsrClient(url, 2000, 3000, false, null); AsrClient.Live l = client.new Live(); l.add(piece, 1600); l.add(piece, 1600);
            check(first[0].await(2, TimeUnit.SECONDS), "sound arrives before the recording ends");
            AsrClient.Result r = l.finish(); String body = new String(got.get(), StandardCharsets.ISO_8859_1);
            check(r != null && r.status == 200 && r.code == null && r.raw != null, "live recording is answered");
            check(body.endsWith("--\r\n") && body.contains("name=\"style\"\r\n\r\nraw") && body.indexOf("RIFF\u00ff\u00ff\u00ff\u00ff") > 0 && body.chars().filter(c -> c == 7).count() == 3200, "live form is whole, length left open");
            first[0] = new CountDownLatch(1); ended[0] = new CountDownLatch(1); got.set(null);
            l = new AsrClient(url, 2000, 3000, false, null).new Live(); l.add(piece, 1600); l.add(piece, 1600); check(first[0].await(2, TimeUnit.SECONDS), "second recording started"); l.cancel();
            check(ended[0].await(3, TimeUnit.SECONDS) && !new String(got.get(), StandardCharsets.ISO_8859_1).endsWith("--\r\n"), "cancelled recording never looks complete");
            streams[0] = false; l = new AsrClient(url, 2000, 3000, false, null).new Live(); l.add(piece, 1600); check(l.finish() == null, "older server: the whole recording is sent as before");
        } finally { s.stop(0); }
    }
    private static byte[] sound(double seconds, double loud) {
        byte[] b = new byte[(int) (seconds * 20) * 1600]; for (int k = 0; k < b.length / 2; k++) { int v = (int) (Math.sin(k * .17) * loud * 32767); b[2 * k] = (byte) v; b[2 * k + 1] = (byte) (v >> 8); } return b;
    }
    /** Five minutes: cut at the pauses, each piece fits the server, and only a piece that failed is sent again. */
    static void speech() throws Exception {
        java.util.List<Double> lengths = java.util.Collections.synchronizedList(new java.util.ArrayList<>()); AtomicInteger asked = new AtomicInteger(); boolean[] broken = {true}; AtomicReference<String> hint = new AtomicReference<>();
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0); s.setExecutor(java.util.concurrent.Executors.newCachedThreadPool(w -> { Thread d = new Thread(w); d.setDaemon(true); return d; }));
        s.createContext("/v1/warm", x -> { byte[] b = "{\"stream\":true,\"words\":true}".getBytes(); x.sendResponseHeaders(200, b.length); x.getResponseBody().write(b); x.close(); });
        s.createContext("/v1/transcribe", x -> {
            byte[] all; try { all = x.getRequestBody().readAllBytes(); } catch (java.io.IOException cut) { return; } String form = new String(all, StandardCharsets.UTF_8); if (!form.endsWith("--\r\n")) return;
            asked.incrementAndGet(); if (form.contains("name=\"words\"")) hint.set(form.substring(form.indexOf("name=\"words\"") + 16).split("\r\n")[0]);
            double seconds = all.length / 32000.0; lengths.add(seconds); boolean second = seconds > 27; // the middle one has no pause in it
            byte[] b = (second && broken[0] ? "{\"error\":{\"code\":\"busy\"}}" : "{\"mode\":\"asr\",\"raw_text\":\"" + (second ? "хоёр" : seconds > 20 ? "нэг" : "гурав") + "\",\"final_text\":null,\"warnings\":[]}").getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(second && broken[0] ? 503 : 200, b.length); x.getResponseBody().write(b); x.close();
        });
        s.start();
        try {
            String url = "http://127.0.0.1:" + s.getAddress().getPort(); java.util.function.Supplier<AsrClient> clients = () -> { AsrClient c = new AsrClient(url, 2000, 5000, false, null); c.words = "Тэнүүн\nZevqora"; return c; };
            Speech talk = new Speech(clients);
            for (byte[] part : new byte[][]{sound(23, .3), sound(1, .001), sound(40, .3)}) for (int at = 0; at < part.length; at += 1600) talk.hear(java.util.Arrays.copyOfRange(part, at, at + 1600), 1600);
            check(talk.end(), "somebody spoke"); AsrClient.Result r = talk.answer();
            check(r.raw == null && "busy".equals(r.code), "never a text with a hole in it: " + r.raw + " " + r.code);
            check(lengths.size() == 3 && lengths.stream().allMatch(n -> n < 29), "three pieces that fit: " + lengths);
            check("Тэнүүн\nZevqora".equals(hint.get()), "own names go along: " + hint.get());
            broken[0] = false; int before = asked.get(); r = talk.answer(); check("нэг хоёр гурав".equals(r.raw) && r.code == null && asked.get() == before + 1, "only the lost piece is sent again: " + r.raw);
            Speech nobody = new Speech(clients); nobody.hear(sound(2, 0), 64000); before = asked.get(); check(!nobody.end() && asked.get() == before, "silence is not sent");
            Speech dropped = new Speech(clients); dropped.hear(sound(2, .3), 64000); dropped.cancel(); Thread.sleep(300); check(!dropped.end() && asked.get() == before, "a cancelled one is not asked");
        } finally { s.stop(0); }
        AsrClient.Result one = new AsrClient.Result(200, "нэг", null, null), out = new AsrClient.Result(429, null, null, "quota_exceeded"), quiet = new AsrClient.Result(200, "", null, "no_speech_recognized");
        AsrClient.Result cut = Speech.whole(java.util.List.of(one, quiet, out)); check("нэг".equals(cut.raw) && "cut".equals(cut.code) && "quota_exceeded".equals(Speech.whole(java.util.List.of(out)).code) && "no_speech_recognized".equals(Speech.whole(java.util.List.of(quiet)).code), "the month ran out in the middle");
        DraftFlow f = new DraftFlow(); f.bind(A); f.start(A); check(f.receive(f.process(), A, cut.raw, cut.cleaned, cut.code) && f.doubtful && f.warning.startsWith("Хязгаар"), "and the user hears about it");
        for (String t : new String[]{"Зэв ээ, үүнийг засаач.", "зэвээ үүнийг засаач.", "Zev ээ: үүнийг засаач.", "Зев э үүнийг засаач."}) check("үүнийг засаач.".equals(Speech.told(t)), "called by name: " + t);
        for (String t : new String[]{"Zev Voice дээр уулзъя", "Зэв маргааш ирнэ", "Зэв ээ.", "Зэвсэг ээ", "Сайн уу, Зэв ээ", "Зэв ээж ирлээ", null}) check(Speech.told(t) == null, "not called: " + t);
    }
    static void words() {
        Words w = new Words(); check(w.add(" клауд ", "Claude") && w.add("болоогүй", "блоогүй") && w.add("", "Тэнүүн") && !w.add("x", " "), "words are kept");
        check("Claude уу? блоогүй, болоогүйгээ. Тэнүүн".equals(w.apply("Клауд уу? Болоогүй, болоогүйгээ. Тэнүүн")), w.apply("Клауд уу? Болоогүй, болоогүйгээ. Тэнүүн"));
        w.add("КЛАУД", "Claude AI"); w = Words.decode(w.encode()); check(w.pairs.size() == 3 && "блоогүй\nТэнүүн\nClaude AI".equals(w.names()), w.names()); check(Words.decode(null).names().isEmpty(), "none");
    }
    static void cancellation(byte[] wav, String ok) throws Exception {
        CountDownLatch refreshing = new CountDownLatch(1), resume = new CountDownLatch(1);
        AtomicInteger uploads = new AtomicInteger();
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s.createContext("/v1/token", x -> {
            try {
                x.getRequestBody().readAllBytes();
                refreshing.countDown();
                if (!resume.await(5, TimeUnit.SECONDS)) return;
                byte[] b = ("{\"id_token\":\"" + token(2, true) + "\",\"refresh_token\":\"ref\",\"expires_in\":\"3600\"}").getBytes(StandardCharsets.UTF_8);
                x.sendResponseHeaders(200, b.length); x.getResponseBody().write(b);
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            finally { x.close(); }
        });
        s.createContext("/v1/transcribe", x -> {
            try {
                x.getRequestBody().readAllBytes(); uploads.incrementAndGet();
                byte[] b = ok.getBytes(StandardCharsets.UTF_8);
                x.sendResponseHeaders(200, b.length); x.getResponseBody().write(b);
            } finally { x.close(); }
        });
        s.start();
        try {
            String base = "http://127.0.0.1:" + s.getAddress().getPort();
            Memory vault = new Memory();
            vault.saved = token(1, true) + "\nref\n0\nqa@example.test";
            Account a = new Account(base, base, "AIzaTest", vault);
            AsrClient queued = new AsrClient(base, 2000, 5000, false, a);
            queued.markCanceled();
            check("canceled".equals(queued.transcribe(wav, null).code)
                    && refreshing.getCount() == 1 && uploads.get() == 0, "queued cancellation skips auth and all audio");

            AsrClient waiting = new AsrClient(base, 2000, 5000, false, a);
            FutureTask<AsrClient.Result> work = new FutureTask<>(() -> waiting.transcribe(wav, null));
            new Thread(work, "test-zev-token-wait").start();
            check(refreshing.await(3, TimeUnit.SECONDS), "voice request reaches the held token refresh");
            FutureTask<Boolean> look = new FutureTask<>(() -> a.signedIn() && "qa@example.test".equals(a.email()) && !a.waiting() && !a.google()); new Thread(look).start();
            check(look.get(1, TimeUnit.SECONDS), "the screen does not wait for a slow network");
            waiting.markCanceled(); waiting.disconnectActive();
            resume.countDown();
            AsrClient.Result result = work.get(5, TimeUnit.SECONDS);
            check("canceled".equals(result.code) && result.raw == null && result.cleaned == null
                    && uploads.get() == 0, "cancellation during token refresh sends zero audio and returns no draft");

            AsrClient control = new AsrClient(base, 2000, 5000, false, a);
            check(control.transcribe(wav, null).status == 200 && uploads.get() == 1, "uncanceled control sends exactly once");
        } finally { resume.countDown(); s.stop(0); }
    }

    /** Signed out while a new token was on its way: it does not bring the person back. */
    static void signedOutMeanwhile() throws Exception {
        CountDownLatch asked = new CountDownLatch(1), go = new CountDownLatch(1); HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s.createContext("/v1/token", x -> { try { x.getRequestBody().readAllBytes(); asked.countDown(); go.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { return; } byte[] b = ("{\"id_token\":\"" + token(3, true) + "\",\"refresh_token\":\"ref\",\"expires_in\":\"3600\"}").getBytes(); x.sendResponseHeaders(200, b.length); x.getResponseBody().write(b); x.close(); });
        s.start();
        try {
            Memory vault = new Memory(); vault.saved = token(1, true) + "\nref\n0\nqa@example.test"; String url = "http://127.0.0.1:" + s.getAddress().getPort(); Account a = new Account(url, url, "AIzaTest", vault);
            FutureTask<String> work = new FutureTask<>(a::token); new Thread(work).start(); check(asked.await(3, TimeUnit.SECONDS), "asks for a new token");
            FutureTask<Void> out = new FutureTask<>(a::signOut, null); new Thread(out).start(); out.get(1, TimeUnit.SECONDS); go.countDown();
            check(work.get(3, TimeUnit.SECONDS) == null && !a.signedIn() && a.email() == null && vault.saved == null, "signed out is signed out");
        } finally { go.countDown(); s.stop(0); }
    }

    static String token(int n, boolean confirmed) { return "h." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(("{\"email_verified\":" + confirmed + ",\"n\":" + n + "}").getBytes(StandardCharsets.UTF_8)) + ".s"; }
    static final class Memory implements Account.Vault { String saved; public String load() { return saved; } public boolean save(String v) { saved = v; return true; } public void clear() { saved = null; } }

    /** Sign-in against a stub with Firebase's response shapes. */
    static void account() throws Exception {
        List<String> seen = java.util.Collections.synchronizedList(new java.util.ArrayList<>()); String[] refuse = {null}; int[] life = {3600}; boolean[] confirmed = {false};
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s.createContext("/", x -> {
            String in = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8), path = x.getRequestURI().toString();
            seen.add(path + " " + in + " " + x.getRequestHeaders().getFirst("Authorization") + " " + x.getRequestHeaders().getFirst("X-Goog-Api-Key"));
            String t = token(seen.size(), confirmed[0]);
            String out = refuse[0] != null ? "{\"error\":{\"code\":400,\"message\":\"" + refuse[0] + "\"}}" : path.equals("/v1/text") ? "{\"raw_text\":\"а\",\"final_text\":\"А.\",\"warnings\":[]}"
                    : path.equals("/v1/token") ? "{\"id_token\":\"" + t + "\",\"refresh_token\":\"ref\",\"expires_in\":\"" + life[0] + "\"}"
                    : path.endsWith("createAuthUri") ? "{\"authUri\":\"https://accounts.google.com/o/oauth2/auth?x=1\",\"sessionId\":\"ses\"}" : path.endsWith("signInWithIdp") ? "{\"email\":\"g@x.mn\",\"idToken\":\"" + t + "\",\"refreshToken\":\"ref\",\"expiresIn\":\"3600\"}"
                    : path.endsWith("sendOobCode") || path.equals("/v1/confirm-email") || path.equals("/v1/reset-password") ? "{\"email\":\"me@x.mn\"}" : "{\"idToken\":\"" + t + "\",\"refreshToken\":\"ref\",\"expiresIn\":\"" + life[0] + "\"}";
            byte[] b = out.getBytes(StandardCharsets.UTF_8); x.sendResponseHeaders(refuse[0] != null ? 400 : 200, b.length); x.getResponseBody().write(b); x.close();
        });
        s.start();
        try {
            Memory vault = new Memory(); String url = "http://127.0.0.1:" + s.getAddress().getPort();
            check(!new Account("", vault).configured() && !new Account("sb_secret_x", vault).configured() && new Account("AIzaTest", vault).configured(), "account needs a Firebase web key");
            Account a = new Account(url, url, "AIzaTest", vault); AsrClient client = new AsrClient(url, 2000, 2000, false, a);
            check("unauthorized".equals(client.rewrite("а", "natural").code) && seen.isEmpty(), "signed out: nothing is sent");
            check("unconfirmed".equals(a.create(" me\"@x.mn ", "пас\\w0rd")) && seen.get(0).startsWith("/v1/accounts:signUp") && seen.get(0).contains("\"me\\\"@x.mn\"") && seen.get(0).endsWith("AIzaTest")
                    && seen.get(1).contains("VERIFY_EMAIL"), "new account: the link is sent");
            check(a.waiting() && !a.signedIn() && !vault.saved.contains("w0rd"), "waits for the link, password is not stored");
            int asked = seen.size(); check(new Account(url, url, "AIzaTest", vault).at(url + "/").sendLink() == null && seen.size() == asked + 1 && seen.get(asked).startsWith("/v1/confirm-email ") && seen.get(asked).contains("Bearer ") && seen.get(asked).endsWith("null"), "our own email first, without Google's key: " + seen);
            refuse[0] = "MAIL"; check(new Account(url, url, "AIzaTest", vault).at(url).sendLink() != null && seen.get(asked + 2).contains("VERIFY_EMAIL"), "then Firebase's"); refuse[0] = null;
            java.io.PrintStream out = System.out, err = System.err; java.io.ByteArrayOutputStream said = new java.io.ByteArrayOutputStream(); System.setOut(new java.io.PrintStream(said, true)); System.setErr(System.out);
            String[] answers = new String[4]; int first = seen.size(); Account nobody = new Account(url, url, "AIzaTest", new Memory()).at(url + "/");
            try {
                answers[0] = nobody.resetPassword(" me@x.mn "); refuse[0] = "MAIL"; answers[1] = nobody.resetPassword("me@x.mn");
                refuse[0] = null; answers[2] = new Account(url, url, "AIzaTest", new Memory()).at("http://127.0.0.1:1").resetPassword("me@x.mn"); answers[3] = a.resetPassword("me@x.mn");
            } finally { System.setOut(out); System.setErr(err); refuse[0] = null; }
            check(answers[0] == null && seen.get(first).equals("/v1/reset-password {\"email\":\"me@x.mn\"} null null") && seen.get(first + 1).startsWith("/v1/reset-password "), "new password: our own email, without a sign-in or Google's key, and Firebase is not asked: " + seen);
            check(answers[1] != null && seen.get(first + 2).startsWith("/v1/accounts:sendOobCode {\"requestType\":\"PASSWORD_RESET\",\"email\":\"me@x.mn\"}"), "refused by ours: Firebase is asked");
            check(answers[2] == null && answers[3] == null && seen.size() == first + 5 && seen.get(first + 3).contains("PASSWORD_RESET") && seen.get(first + 4).contains("PASSWORD_RESET"), "ours out of reach or not known: Firebase");
            check(!said.toString().contains("me@x.mn"), "no address is printed");
            check("unconfirmed".equals(a.confirm()), "link not opened yet"); confirmed[0] = true;
            check(a.confirm() == null && a.signedIn(), "link opened"); seen.clear();
            life[0] = 30; check(a.signIn("me@x.mn", "p") == null, "password accepted");
            life[0] = 3600; AsrClient.Result r = client.rewrite("а", "natural");
            check("А.".equals(r.cleaned) && seen.get(1).startsWith("/v1/token") && seen.get(2).contains("Bearer " + token(2, true)), "expiring token is refreshed before use");
            client.rewrite("а", "natural"); check(seen.size() == 4, "fresh token is reused");
            check(new Account(url, url, "AIzaTest", vault).signedIn(), "session survives a restart");
            for (String[] e : new String[][]{{"INVALID_LOGIN_CREDENTIALS", "wrong_password"}, {"EMAIL_EXISTS", "exists"}, {"WEAK_PASSWORD : Password should be at least 6 characters", "weak_password"}, {"TOO_MANY_ATTEMPTS_TRY_LATER : x", "rate_limited"}, {"API key not valid.", "engine_error"}}) {
                refuse[0] = e[0]; check(e[1].equals(new Account(url, url, "AIzaTest", new Memory()).signIn("me@x.mn", "p")), "refused: " + e[1]); }
            refuse[0] = null; life[0] = 1; a.signIn("me@x.mn", "p"); refuse[0] = "API key not valid.";
            client.rewrite("а", "natural"); check(a.signedIn(), "a server mistake does not sign the user out"); refuse[0] = "TOKEN_EXPIRED";
            check("unauthorized".equals(client.rewrite("а", "natural").code) && !a.signedIn() && vault.saved == null, "revoked session signs out");
            // For good: the password again, then the words on our server, then the account.
            refuse[0] = null; life[0] = 3600; a.signIn("me@x.mn", "p"); refuse[0] = "INVALID_LOGIN_CREDENTIALS"; boolean[] words = {false};
            check("wrong_password".equals(a.delete("x", () -> words[0] = true)) && a.signedIn() && !words[0], "a wrong password deletes nothing");
            refuse[0] = null; seen.clear(); check("not_deleted".equals(a.delete("p", () -> false)) && a.signedIn() && seen.stream().noneMatch(x -> x.contains("accounts:delete")), "the account stays while its words are still there");
            check(a.delete("p", () -> words[0] = true) == null && words[0] && !a.signedIn() && vault.saved == null && seen.get(seen.size() - 1).startsWith("/v1/accounts:delete {\"idToken\":\"h."), "deleted, and signed out here");
            String[] to = a.askGoogle("https://x/auth/google"); check(to != null && to[0].startsWith("https://accounts.google.com/") && to[1].equals("ses") && seen.get(seen.size() - 1).contains("google.com"), "Google's own page is opened");
            check(a.enterGoogle("https://x/auth/google", "state=1&code=2", to[1]) == null && a.signedIn() && "g@x.mn".equals(a.email()) && seen.get(seen.size() - 1).contains("\"requestUri\":\"https://x/auth/google?state=1&code=2\",\"sessionId\":\"ses\""), "back from Google: signed in");
        } finally { s.stop(0); }
        String real = System.getenv("FIREBASE_AUTH_EMULATOR_HOST");
        if (real != null) emulator("http://" + real);
        System.out.println("PASS account");
    }

    /** The same calls against Google's own Auth emulator. */
    static void emulator(String host) throws Exception {
        String id = host + "/identitytoolkit.googleapis.com", me = "t" + System.nanoTime() + "@example.com"; Memory vault = new Memory();
        Account a = new Account(id, host + "/securetoken.googleapis.com", "AIzaTest", vault);
        check("unconfirmed".equals(a.create(me, "password1")) && a.waiting(), "emulator: account made");
        check("exists".equals(new Account(id, host, "AIzaTest", new Memory()).create(me, "password1")) && "wrong_password".equals(new Account(id, host, "AIzaTest", new Memory()).signIn(me, "password2")), "emulator: refusals");
        java.net.http.HttpClient http = java.net.http.HttpClient.newHttpClient(); java.util.function.Function<String, String> get = u -> { try { return http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(u)).build(), java.net.http.HttpResponse.BodyHandlers.ofString()).body(); } catch (Exception e) { throw new RuntimeException(e); } };
        String codes = get.apply(host + "/emulator/v1/projects/demo-zev-voice/oobCodes"); int at = codes.lastIndexOf("\"oobLink\"");
        get.apply(codes.substring(codes.indexOf("http", at), codes.indexOf('"', codes.indexOf("http", at))));
        check(a.confirm() == null && a.signedIn() && new Account(id, host, "AIzaTest", vault).signedIn(), "emulator: link opened");
        check(a.resetPassword(me) == null && a.resetPassword("nobody@example.com") == null, "emulator: reset link");
        System.out.println("PASS account against the Firebase emulator");
    }
}
