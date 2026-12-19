package com.zevqora.zevvoice;

/** 16 kHz mono 16-bit PCM RIFF/WAVE in memory; the format the backend contract asks for. */
final class Wav {
    static final int RATE = 16000;
    private Wav() {}

    static byte[] pcm16Mono(byte[] pcm, int length) {
        if (length < 0 || length > pcm.length || length % 2 != 0) throw new IllegalArgumentException("pcm length");
        byte[] out = new byte[44 + length];
        put(out, 0, "RIFF"); le32(out, 4, 36 + length); put(out, 8, "WAVE");
        put(out, 12, "fmt "); le32(out, 16, 16); le16(out, 20, 1); le16(out, 22, 1);
        le32(out, 24, RATE); le32(out, 28, RATE * 2); le16(out, 32, 2); le16(out, 34, 16);
        put(out, 36, "data"); le32(out, 40, length);
        System.arraycopy(pcm, 0, out, 44, length);
        return out;
    }

    /** 0..1 loudness of one PCM16 little-endian chunk, for the live waveform. */
    static float level(byte[] pcm, int offset, int length) {
        int n = length / 2;
        if (n <= 0) return 0f;
        double sum = 0;
        for (int k = 0; k < n; k++) {
            int lo = pcm[offset + 2 * k] & 0xff, hi = pcm[offset + 2 * k + 1];
            double v = ((hi << 8) | lo) / 32768.0;
            sum += v * v;
        }
        double rms = Math.sqrt(sum / n);
        return (float) Math.min(1.0, Math.sqrt(rms / 0.25));
    }

    private static void put(byte[] b, int at, String s) { for (int k = 0; k < 4; k++) b[at + k] = (byte) s.charAt(k); }
    private static void le16(byte[] b, int at, int v) { b[at] = (byte) v; b[at + 1] = (byte) (v >> 8); }
    private static void le32(byte[] b, int at, int v) { le16(b, at, v); le16(b, at + 2, v >> 16); }
}
