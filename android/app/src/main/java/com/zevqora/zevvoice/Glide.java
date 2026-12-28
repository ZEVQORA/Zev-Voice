package com.zevqora.zevvoice;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Which word a finger wrote by sliding over the letters without lifting. On the phone, from the word list alone; the way of
 * the finger is used once and kept nowhere. Same as Glide.swift, shared/glide.tsv must pass in both.
 * Everything is measured in key widths, so it does not matter how large the phone or whose layout it is.
 */
final class Glide {
    static final class Found { final int word; final double score; Found(int word, double score) { this.word = word; this.score = score; } }
    /** Where the finger went, and the keys it went over: `letters`, each with its middle in `kx`, `ky`. `unit`: how wide a key is. */
    static final class Way {
        final float[] x, y, kx, ky; final int n; final String letters; final float unit;
        Way(float[] x, float[] y, int n, String letters, float[] kx, float[] ky, float unit) { this.x = x; this.y = y; this.n = n; this.letters = letters; this.kx = kx; this.ky = ky; this.unit = unit; }
    }
    private static final int POINTS = 32;
    /** How far the finger may begin or end from the first and the last letter; how much a miss costs against how common the word is.
     *  Fitted on 1,200 swipes of people from swipe.futo.org (MIT, English) and on Mongolian sentences slid by a made-up finger that misses as much as they did. */
    static final double NEAR = 2.2, WAY = 12, LETTERS = 7, ENDS = .8, COMMON = .14, LONGER = .25;

    private final String[] paths; private final int[] common;
    /** Words by their first and last letter. */
    private final java.util.HashMap<Integer, int[]> ends = new java.util.HashMap<>();

    /** `paths`: the letters of each word as they are on the keys. `common`: how often it is used, Lexicon's scale. */
    Glide(String[] paths, int[] common) {
        this.paths = new String[paths.length]; this.common = common;
        java.util.HashMap<Integer, int[]> size = new java.util.HashMap<>();
        for (int i = 0; i < paths.length; i++) {
            String p = this.paths[i] = once(paths[i]); if (p.length() < 2) continue;
            int[] n = size.get(pair(p)); if (n == null) size.put(pair(p), n = new int[1]); n[0]++;
        }
        for (int i = 0; i < paths.length; i++) {
            String p = this.paths[i]; if (p.length() < 2) continue;
            int[] n = size.get(pair(p)), at = ends.get(pair(p)); if (at == null) ends.put(pair(p), at = new int[n[0]]); at[at.length - n[0]--] = i;
        }
    }
    private static int pair(String p) { return p.charAt(0) << 16 | p.charAt(p.length() - 1); }
    /** The finger stays where it is for a double letter: "байгаа" is written like "байга". */
    static String once(String w) {
        StringBuilder b = new StringBuilder(); for (int i = 0; i < w.length(); i++) if (b.length() == 0 || b.charAt(b.length() - 1) != w.charAt(i)) b.append(w.charAt(i)); return b.toString();
    }

    /** `boost`: more for a word that fits what stands before it, on the scale of `common`. */
    List<Found> read(Way o, java.util.function.IntToDoubleFunction boost, int max) {
        if (o.n < 2 || o.letters.isEmpty()) return new ArrayList<>();
        String letters = o.letters; float[] kx = o.kx, ky = o.ky; float unit = o.unit;
        double[] gx = new double[POINTS], gy = new double[POINTS]; double length = even(o.x, o.y, o.n, unit, gx, gy);
        List<Integer> from = near(gx[0], gy[0], kx, ky, unit), to = near(gx[POINTS - 1], gy[POINTS - 1], kx, ky, unit);
        int[] key = new int[0x530]; Arrays.fill(key, -1); for (int i = 0; i < letters.length(); i++) if (letters.charAt(i) < key.length) key[letters.charAt(i)] = i;
        double[] best = new double[max]; int[] word = new int[max]; int have = 0;
        float[] px = new float[64], py = new float[64]; double[] wx = new double[POINTS], wy = new double[POINTS], row = new double[POINTS];
        for (int a : from) for (int z : to) {
            int[] some = ends.get(letters.charAt(a) << 16 | letters.charAt(z)); if (some == null) continue;
            words:
            for (int w : some) {
                String p = paths[w]; int m = p.length(); if (m > 64) continue;
                double way = 0;
                for (int i = 0; i < m; i++) {
                    char c = p.charAt(i); int k = c < key.length ? key[c] : -1; if (k < 0) continue words;
                    px[i] = kx[k]; py[i] = ky[k]; if (i > 0) way += Math.hypot(px[i] - px[i - 1], py[i] - py[i - 1]);
                }
                way /= unit; if (Math.abs(way - length) > 1.5 + LONGER * Math.max(way, length)) continue;
                double score = (common[w] + (boost == null ? 0 : boost.applyAsDouble(w))) * COMMON;
                if (have == max && score <= best[max - 1]) continue; // even without a miss it would be no better
                even(px, py, m, unit, wx, wy);
                double off = 0; for (int i = 0; i < POINTS; i++) off += square(gx[i] - wx[i], gy[i] - wy[i]);
                score -= WAY * off / POINTS / Math.sqrt(Math.sqrt(m)); if (have == max && score <= best[max - 1]) continue;
                score -= LETTERS * passed(gx, gy, px, py, m, unit, row);
                if (have == max && score <= best[max - 1]) continue;
                if (have < max) have++; int i = have - 1; for (; i > 0 && best[i - 1] < score; i--) { best[i] = best[i - 1]; word[i] = word[i - 1]; }
                best[i] = score; word[i] = w;
            }
        }
        List<Found> out = new ArrayList<>(); for (int i = 0; i < have; i++) out.add(new Found(word[i], best[i])); return out;
    }
    private static double square(double a, double b) { return a * a + b * b; }
    private List<Integer> near(double x, double y, float[] kx, float[] ky, float unit) {
        List<Integer> out = new ArrayList<>(); for (int i = 0; i < kx.length; i++) if (square(x - kx[i] / unit, y - ky[i] / unit) < NEAR * NEAR) out.add(i); return out;
    }
    /** How far the finger passed from the letters, one after the other: the squares together, the two ends for more; a long word has more letters to miss. */
    private static double passed(double[] gx, double[] gy, float[] px, float[] py, int m, float unit, double[] row) {
        for (int i = 0; i < m; i++) {
            double x = px[i] / unit, y = py[i] / unit, before = Double.MAX_VALUE;
            for (int j = 0; j < POINTS; j++) {
                double was = row[j]; if (i == 0) before = j == 0 ? 0 : before; else before = Math.min(before, was);
                row[j] = i == 0 && j > POINTS / 4 ? Double.MAX_VALUE / 4 : before + square(gx[j] - x, gy[j] - y);
            }
        }
        double least = Double.MAX_VALUE; for (int j = POINTS * 3 / 4; j < POINTS; j++) least = Math.min(least, row[j]);
        return (least + ENDS * (square(gx[0] - px[0] / unit, gy[0] - py[0] / unit) + square(gx[POINTS - 1] - px[m - 1] / unit, gy[POINTS - 1] - py[m - 1] / unit))) / Math.sqrt(m);
    }
    /** The same way as POINTS points at equal distances, in key widths. Gives its length. */
    private static double even(float[] x, float[] y, int n, float unit, double[] ox, double[] oy) {
        double all = 0; for (int i = 1; i < n; i++) all += Math.hypot(x[i] - x[i - 1], y[i] - y[i - 1]);
        double step = all / (POINTS - 1), gone = 0; int at = 1;
        for (int k = 0; k < POINTS; k++) {
            double want = k * step;
            while (at < n - 1) { double d = Math.hypot(x[at] - x[at - 1], y[at] - y[at - 1]); if (gone + d >= want) break; gone += d; at++; }
            double d = n < 2 ? 0 : Math.hypot(x[at] - x[at - 1], y[at] - y[at - 1]), t = d == 0 ? 0 : Math.max(0, Math.min(1, (want - gone) / d));
            int a = Math.max(0, at - 1), b = Math.min(n - 1, at);
            ox[k] = (x[a] + (x[b] - x[a]) * t) / unit; oy[k] = (y[a] + (y[b] - y[a]) * t) / unit;
        }
        return all / unit;
    }
}
