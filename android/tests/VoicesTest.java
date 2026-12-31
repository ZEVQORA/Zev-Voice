package com.zevqora.zevvoice;

import com.sun.net.httpserver.HttpServer;
import java.io.File;
import java.io.StringReader;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** Who listens, and fetching a language: broken off, gone on with, wrong, stopped. The files here are made up; the real ones are in OfflineTest and native/zev-asr/tests. */
final class VoicesTest {
    private static int n; private static void is(Object want, Object got) { n++; if (!String.valueOf(want).equals(String.valueOf(got))) throw new AssertionError("want " + want + ", got " + got); }

    public static void main(String[] args) throws Exception {
        // mode, language here, server may be asked, connection, server just failed or nothing left
        is(false, Voices.phone(Voices.AUTO, true, true, true, false)); is(true, Voices.phone(Voices.AUTO, true, true, false, false)); is(true, Voices.phone(Voices.AUTO, true, false, true, false)); is(true, Voices.phone(Voices.AUTO, true, true, true, true));
        is(false, Voices.phone(Voices.AUTO, false, false, false, true)); is(true, Voices.phone(Voices.PHONE, false, true, true, false)); is(false, Voices.phone(Voices.CLOUD, true, false, false, true));

        File dir = Files.createTempDirectory("voices").toFile(); byte[] big = new byte[700_000], small = new byte[5_000]; new Random(1).nextBytes(big); new Random(2).nextBytes(small);
        List<String> asked = new ArrayList<>(); int[] breaks = {1}; boolean[] bad = {false};
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0); s.setExecutor(java.util.concurrent.Executors.newCachedThreadPool(r -> { Thread t = new Thread(r); t.setDaemon(true); return t; }));
        s.createContext("/", x -> {
            String range = x.getRequestHeaders().getFirst("Range"); asked.add(x.getRequestURI() + (range == null ? "" : " " + range)); for (String h : new String[]{"Authorization", "X-Zev-App", "Cookie"}) if (x.getRequestHeaders().containsKey(h)) asked.add("told " + h);
            byte[] all = x.getRequestURI().getPath().contains("big") ? big : small; int from = range == null ? 0 : Integer.parseInt(range.replaceAll("\\D", "")); if (bad[0]) { all = new byte[all.length + 9]; }
            x.sendResponseHeaders(range == null ? 200 : 206, all.length - from); boolean cut = breaks[0] > 0 && all == big; int to = cut ? 300_000 : all.length; if (cut) breaks[0]--;
            try { x.getResponseBody().write(all, from, to - from); x.getResponseBody().flush(); } catch (java.io.IOException e) { /* the app went away */ } x.close();
        });
        s.start();
        String list = "# https://nobody/\n# note\nmn\tmn\tbig\t700000\ta\t700000\tb\nmn\t-\tshared\t5000\ta\t5000\tb\nen\ten,ru\tother\t5000\ta\t5000\tb\nen\t-\tshared\t5000\ta\t5000\tb\n".replace("https://nobody/", "https://nobody/");
        Voices v = new Voices(dir, new StringReader(list)); is("https://nobody/", v.base); v.base = "http://127.0.0.1:" + s.getAddress().getPort() + "/"; Voices.Put put = (d, name, got) -> new File(got).renameTo(new File(d, name)) ? null : "no space";
        is("[mn, en]", v.packs()); is("[]", v.langs()); is("Монгол", v.title("mn")); is("English, Русский", v.title("en")); is(705_000, v.size("mn")); is("37 MB", Voices.megabytes(36_715_471));

        long[] last = {0, 0}; is(null, v.fetch("mn", put, (done, all) -> { if (done < last[0]) throw new AssertionError("it went back"); last[0] = done; last[1] = all; })); is("705000 705000", last[0] + " " + last[1]);
        is("[/big.gz, /big.gz bytes=300000-, /shared.gz]", asked); is(true, Arrays.equals(big, Files.readAllBytes(new File(dir, "big").toPath()))); is("[mn]", v.langs());
        asked.clear(); is(null, v.fetch("mn", put, (a, b) -> { })); is("[]", asked); is(5_000, v.size("en")); is(null, v.fetch("en", put, (a, b) -> { })); is("[/other.gz]", asked); is("[mn, en, ru]", v.langs());
        v.remove("en"); is("[mn]", v.langs()); is(true, new File(dir, "shared").exists()); v.remove("mn"); is(0, dir.list().length);

        bad[0] = true; is("wrong_file", v.fetch("en", put, (a, b) -> { })); is(0, dir.list().length); bad[0] = false; is("wrong_file", v.fetch("en", (d, name, got) -> { new File(got).delete(); return "wrong file"; }, (a, b) -> { })); is(false, v.ready("en"));
        breaks[0] = 0; is("canceled", v.fetch("mn", put, (done, all) -> v.cancel())); is(false, v.ready("mn")); is(true, new File(dir, "big.part").length() > 0); asked.clear(); is(null, v.fetch("mn", put, (a, b) -> { })); is(true, asked.get(0).contains("bytes=")); is(true, v.ready("mn"));
        s.stop(0); v.remove("mn"); is("no_network", v.fetch("en", put, (a, b) -> { }));

        Voices real = new Voices(dir, new java.io.FileReader(args[0])); is(true, real.base.startsWith("https://huggingface.co/") && real.base.matches(".*/resolve/[0-9a-f]{40}/models/")); is("[mn, en]", real.packs()); is(true, real.size("mn") < 45_000_000);
        System.out.println("PASS: " + n + " offline language checks");
    }
}
