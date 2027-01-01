package com.zevqora.zevvoice;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Instrumentation;
import android.os.Bundle;
import android.os.Debug;
import android.os.SystemClock;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;

/**
 * The recogniser on a real Android, through the app's own service and process: a real sentence at the speed it was spoken. For
 * an emulator or a phone, in airplane mode: `sh android/tests/offline.sh`. It answers with the text, the time and the memory.
 */
public final class OfflineOnDevice extends Instrumentation {
    private Bundle args;
    @Override public void onCreate(Bundle b) { super.onCreate(b); args = b; start(); }
    @Override public void onStart() {
        Bundle out = new Bundle(); int code = Activity.RESULT_CANCELED;
        try { out.putString("stream", "\n" + run() + "\n"); code = Activity.RESULT_OK; } catch (Throwable e) { out.putString("stream", "\nfailed: " + e + "\n"); }
        finish(code, out);
    }
    private String run() throws Exception {
        android.content.Context app = getTargetContext(); File from = new File(args.getString("from")), to = new File(app.getNoBackupFilesDir(), "voices"); to.mkdirs();
        if (Offline.online(app)) throw new IllegalStateException("there is a connection");
        try (java.net.Socket s = new java.net.Socket()) { s.connect(new java.net.InetSocketAddress("8.8.8.8", 53), 2000); throw new IllegalStateException("something answers"); } catch (java.io.IOException wanted) { }
        for (Voices.Item i : Offline.of(app).items) { File f = new File(from, i.name); if (f.isFile()) Files.copy(f.toPath(), new File(to, i.name).toPath(), StandardCopyOption.REPLACE_EXISTING); }
        if (!Offline.of(app).ready("mn")) throw new IllegalStateException("the files are not here"); if (!Offline.fits()) throw new IllegalStateException("not for this phone");
        byte[] wav = Files.readAllBytes(new File(from, "mn.wav").toPath()); Here here = new Here(app); StringBuilder all = new StringBuilder();
        for (String lang : new String[]{"mn", ""}) {
            here.warm(lang); SystemClock.sleep(3000); Speech.Near n = here.take(lang, "");
            for (int at = 44; at < wav.length; at += 3200) { byte[] b = Arrays.copyOfRange(wav, at, Math.min(wav.length, at + 3200)); n.hear(b, b.length); SystemClock.sleep(b.length / 32); }
            long stop = SystemClock.elapsedRealtime(); AsrClient.Result r = n.answer(); long took = SystemClock.elapsedRealtime() - stop;
            if (r.raw == null || !r.raw.contains("дүрслэлийг харуулах")) throw new IllegalStateException(lang + ": " + r.code + " " + r.raw);
            all.append(String.format(java.util.Locale.ROOT, "offline %s: %d ms after the last sound, %d MB in its own process, %s: %s%n", lang.isEmpty() ? "any language" : lang, took, memory(app), android.os.Build.SUPPORTED_ABIS[0], r.raw));
        }
        Speech.Near gone = here.take("mn", ""); gone.hear(Arrays.copyOfRange(wav, 44, 64_044), 64_000); gone.cancel(); if (gone.answer().raw != null) throw new IllegalStateException("it was cancelled"); here.close();
        return all + "offline: ok";
    }
    private static int memory(android.content.Context app) {
        ActivityManager m = app.getSystemService(ActivityManager.class);
        for (ActivityManager.RunningAppProcessInfo p : m.getRunningAppProcesses()) if (p.processName.endsWith(":voice")) { Debug.MemoryInfo[] i = m.getProcessMemoryInfo(new int[]{p.pid}); return i[0].getTotalPss() / 1024; }
        return -1;
    }
}
