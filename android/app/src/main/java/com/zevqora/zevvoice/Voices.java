package com.zevqora.zevvoice;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * The languages this phone can hear by itself: which are here, how one comes and goes, and when the phone listens instead of
 * the server. The list is shared/voices.tsv; a file is taken only when it is exactly the one named there (store.rs).
 */
final class Voices {
    /** The one switch: false, and the app is as it was before. */
    static final boolean ON = true;
    static final int AUTO = 0, PHONE = 1, CLOUD = 2;
    /** Named for the user. More packs can be added to voices.tsv without a change here. */
    static String name(String code) { switch (code) { case "mn": return "Монгол"; case "en": return "English"; case "ru": return "Русский"; default: return code; } }

    /**
     * Who listens. The phone when the user said so; by itself only when the server cannot: it writes English words inside
     * Mongolian better, 35 of 37 against 18 (docs/hybrid-benchmark.md).
     */
    static boolean phone(int mode, boolean ready, boolean server, boolean online, boolean trouble) { return mode == PHONE || mode == AUTO && ready && (!server || !online || trouble); }

    static final class Item { final String pack, name, sha; final String[] langs; final long bytes, size; Item(String[] c) { pack = c[0]; langs = c[1].equals("-") ? new String[0] : c[1].split(","); name = c[2]; bytes = Long.parseLong(c[3]); sha = c[4]; size = Long.parseLong(c[5]); } }
    final List<Item> items = new ArrayList<>(); String base = "";
    final File dir;
    Voices(File dir, Reader list) throws IOException {
        this.dir = dir;
        try (BufferedReader r = new BufferedReader(list)) { for (String l; (l = r.readLine()) != null; ) { if (l.startsWith("# https://")) base = l.substring(2).trim(); else if (!l.startsWith("#") && !l.isEmpty()) items.add(new Item(l.split("\t"))); } }
    }
    List<String> packs() { List<String> all = new ArrayList<>(); for (Item i : items) if (!all.contains(i.pack)) all.add(i.pack); return all; }
    List<Item> missing(String pack) { List<Item> all = new ArrayList<>(); for (Item i : items) if (i.pack.equals(pack) && new File(dir, i.name).length() != i.size) all.add(i); return all; }
    boolean ready(String pack) { return packs().contains(pack) && missing(pack).isEmpty(); }
    /** The codes that can be heard now, Mongolian first. */
    List<String> langs() { List<String> all = new ArrayList<>(); for (Item i : items) if (i.langs.length > 0 && ready(i.pack)) java.util.Collections.addAll(all, i.langs); return all; }
    String title(String pack) { StringBuilder b = new StringBuilder(); for (Item i : items) if (i.pack.equals(pack)) for (String l : i.langs) b.append(b.length() == 0 ? "" : ", ").append(name(l)); return b.toString(); }
    /** What is still to come, in bytes. */
    long size(String pack) { long n = 0; for (Item i : missing(pack)) n += i.bytes; return n; }
    static String megabytes(long bytes) { return Math.max(1, Math.round(bytes / 1e6)) + " MB"; }

    interface Put { String install(String dir, String name, String got); }
    interface Shown { void at(long done, long all); }
    private volatile boolean stop; private volatile HttpURLConnection open;
    void cancel() { stop = true; HttpURLConnection c = open; if (c != null) new Thread(c::disconnect, "zev-cancel").start(); }

    /** Fetches a pack, off the main thread. What came stays, so the next try goes on from there. Null when it is here, or why not. */
    String fetch(String pack, Put put, Shown shown) {
        stop = false; List<Item> need = missing(pack); long all = 0, before = 0; for (Item i : need) all += i.bytes; long most = 0; for (Item i : need) most += i.bytes + i.size;
        if (!dir.isDirectory() && !dir.mkdirs()) return "no_space"; if (dir.getUsableSpace() < most + (20L << 20)) return "no_space";
        for (Item i : need) {
            File part = new File(dir, i.name + ".part"); long start = before; String wrong = null;
            for (int again = 0; again < 3; again++) { wrong = get(i, part, n -> shown.at(start + n, sum(need))); if (wrong == null || stop || "no_space".equals(wrong)) break; try { Thread.sleep(1000L << again); } catch (InterruptedException e) { return "canceled"; } }
            if (stop) return "canceled"; if (wrong != null) return wrong;
            wrong = put.install(dir.getPath(), i.name, part.getPath()); if (wrong != null) return wrong.equals("no space") ? "no_space" : "wrong_file";
            before += i.bytes; shown.at(before, all);
        }
        return null;
    }
    private static long sum(List<Item> need) { long n = 0; for (Item i : need) n += i.bytes; return n; }
    private String get(Item i, File part, java.util.function.LongConsumer shown) {
        long have = part.length(); if (have == i.bytes) return null; if (have > i.bytes) { part.delete(); have = 0; }
        HttpURLConnection c = null;
        try {
            c = open = (HttpURLConnection) new URL(base + i.name + ".gz").openConnection(); c.setConnectTimeout(15_000); c.setReadTimeout(20_000); c.setUseCaches(false);
            c.setRequestProperty("Accept-Encoding", "identity"); if (have > 0) c.setRequestProperty("Range", "bytes=" + have + "-"); // no name, no account: only the file is asked for
            int status = c.getResponseCode(); if (status != 200 && status != 206) return status >= 500 || status == 429 ? "busy" : "wrong_file"; boolean on = status == 206; if (!on) have = 0;
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(part, on)) {
                byte[] b = new byte[1 << 16]; long told = have;
                for (int n; (n = in.read(b)) > 0; ) { if (stop) return "canceled"; have += n; if (have > i.bytes) { part.delete(); return "wrong_file"; } try { out.write(b, 0, n); } catch (IOException e) { return "no_space"; } if (have - told > 200_000 || have == i.bytes) { told = have; shown.accept(have); } }
            }
            return have == i.bytes ? null : "no_network";
        } catch (IOException e) { return "no_network"; } finally { open = null; if (c != null) c.disconnect(); }
    }
    /** Takes a pack off the phone, but not what another pack still needs. */
    void remove(String pack) {
        List<String> kept = new ArrayList<>(); for (Item i : items) if (!i.pack.equals(pack) && ready(i.pack)) kept.add(i.name);
        for (Item i : items) if (i.pack.equals(pack) && !kept.contains(i.name)) { new File(dir, i.name).delete(); new File(dir, i.name + ".part").delete(); }
    }
    static String why(String code) {
        switch (code) { case "no_space": return "Утасны зай хүрэлцэхгүй байна"; case "wrong_file": return "Файл бүтэн ирсэнгүй. Дахин оролдоно уу"; case "busy": return "Одоо татаж чадсангүй. Дараа дахин оролдоно уу"; default: return "Интернэт тасарлаа. Үлдсэнээс нь үргэлжлүүлнэ"; }
    }
}
