package com.zevqora.zevvoice;

/** The recogniser on the phone: native/zev-asr, built by android/native.sh. Only OfflineService calls it, in a process of its own. */
final class Offline {
    private static Boolean there;
    /** 64-bit phones only: nothing was measured on older ones. A library that is missing or does not load is the same as none. */
    static synchronized boolean loads() {
        if (there == null) try { String test = System.getProperty("zev.asr"); if (test != null) System.load(test); else System.loadLibrary("zev_asr"); there = true; } catch (LinkageError e) { there = false; }
        return there;
    }
    static boolean fits() { return Voices.ON && (android.os.Build.SUPPORTED_64_BIT_ABIS.length > 0 || System.getProperty("zev.asr") != null); }
    static int threads() { return Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2)); }

    static Voices of(android.content.Context c) {
        java.io.File dir = new java.io.File(c.getNoBackupFilesDir(), "voices"); // 100 MB that can be fetched again do not belong in a backup
        try { return new Voices(dir, new java.io.InputStreamReader(c.getAssets().open("voices.tsv"), java.nio.charset.StandardCharsets.UTF_8)); } catch (java.io.IOException e) { throw new IllegalStateException(e); }
    }
    static boolean online(android.content.Context c) {
        android.net.ConnectivityManager m = c.getSystemService(android.net.ConnectivityManager.class); android.net.Network n = m == null ? null : m.getActiveNetwork(); android.net.NetworkCapabilities k = n == null ? null : m.getNetworkCapabilities(n);
        return k != null && k.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) && k.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }
    static boolean metered(android.content.Context c) { android.net.ConnectivityManager m = c.getSystemService(android.net.ConnectivityManager.class); return m == null || m.isActiveNetworkMetered(); }

    static native boolean warm(String dir, String lang, int threads);
    static native long start(String dir, String lang, String words, int threads);
    static native void push(long id, byte[] pcm, int length);
    static native String finish(long id);
    static native void cancel(long id);
    static native void rest();
    static native String install(String dir, String name, String got);
    private Offline() { }
}
