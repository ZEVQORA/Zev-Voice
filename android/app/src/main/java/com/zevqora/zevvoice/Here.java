package com.zevqora.zevvoice;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Parcel;
import java.util.ArrayDeque;

/** The way to OfflineService. What is said before it is there waits in memory, so that the first word is not lost. */
final class Here implements ServiceConnection {
    private final Context app; private IBinder to; private boolean bound; private String wanted;
    Here(Context c) { app = c.getApplicationContext(); }

    synchronized void open() { if (!bound) bound = app.bindService(new Intent(app, OfflineService.class), this, Context.BIND_AUTO_CREATE | Context.BIND_IMPORTANT); }
    /** Ready before the first word. */
    void warm(String lang) { IBinder b; synchronized (this) { wanted = lang; b = to; } open(); if (b != null) ready(b, lang); }
    private static void ready(IBinder b, String lang) { new Thread(() -> call(b, OfflineService.WARM, in -> in.writeString(lang), Parcel::readInt), "zev-warm").start(); }
    synchronized void close() { if (bound) app.unbindService(this); bound = false; to = null; wanted = null; notifyAll(); }
    @Override public void onServiceConnected(ComponentName n, IBinder b) { String lang; synchronized (this) { to = b; lang = wanted; notifyAll(); } if (lang != null) ready(b, lang); }
    @Override public synchronized void onServiceDisconnected(ComponentName n) { to = null; } // Android starts it again and connects
    @Override public synchronized void onBindingDied(ComponentName n) { close(); }
    private synchronized IBinder connected(long ms) { long end = android.os.SystemClock.uptimeMillis() + ms, left; while (to == null && (left = end - android.os.SystemClock.uptimeMillis()) > 0) try { wait(left); } catch (InterruptedException e) { return null; } return to; }
    private synchronized IBinder now() { return to; }

    private interface In { void put(Parcel p); } private interface Out<T> { T get(Parcel p); }
    /** Null: the service is gone. */
    private static <T> T call(IBinder b, int what, In in, Out<T> out) {
        Parcel a = Parcel.obtain(), r = Parcel.obtain(); try { in.put(a); return b.transact(what, a, r, 0) ? out.get(r) : null; } catch (android.os.RemoteException | RuntimeException e) { return null; } finally { a.recycle(); r.recycle(); }
    }
    String install(String name, String got) { open(); IBinder b = connected(10_000); if (b == null) return "not here"; String[] said = {"not here"}; call(b, OfflineService.INSTALL, in -> { in.writeString(name); in.writeString(got); }, o -> said[0] = o.readString()); return said[0]; }

    /** One dictation heard here. */
    Speech.Near take(String lang, String words) { open(); return new Take(lang, words); }
    private final class Take implements Speech.Near {
        private final String lang, words; private final ArrayDeque<byte[]> early = new ArrayDeque<>(); private IBinder at; private long id; private volatile boolean canceled;
        Take(String lang, String words) { this.lang = lang; this.words = words; }
        /** False: not connected yet. */
        private boolean started(IBinder b) { if (id != 0) return true; if (b == null) return false; Long n = call(b, OfflineService.START, in -> { in.writeString(lang); in.writeString(words); }, Parcel::readLong); at = b; id = n == null || n == 0 ? -1 : n; return true; }
        private void give() { for (byte[] p; (p = early.poll()) != null; ) { byte[] one = p; if (id > 0) call(at, OfflineService.PUSH, in -> { in.writeLong(id); in.writeByteArray(one); }, o -> 0); } }
        @Override public synchronized void hear(byte[] pcm, int length) { if (canceled) return; early.add(java.util.Arrays.copyOf(pcm, length)); if (started(now())) give(); }
        @Override public AsrClient.Result answer() {
            IBinder b = connected(10_000); synchronized (this) { if (canceled) return result(null, "canceled"); if (!started(b)) return result(null, "engine_error"); if (id < 0) return result(null, "voice_file"); give(); }
            String[] said = {null}; call(at, OfflineService.FINISH, in -> in.writeLong(id), o -> said[0] = o.readString()); String s = said[0];
            if (canceled) return result(null, "canceled"); if (s == null) return result(null, "engine_error"); if (s.startsWith("+")) { s = s.substring(1).trim(); return s.isEmpty() ? result(null, "no_speech_recognized") : result(s, null); }
            return result(null, s.equals("-model") ? "voice_file" : "canceled");
        }
        private AsrClient.Result result(String text, String code) { return new AsrClient.Result(text == null ? 0 : 200, text, text, code); }
        @Override public void cancel() { canceled = true; new Thread(() -> { IBinder b; long n; synchronized (Take.this) { b = at; n = id; early.clear(); } if (b != null && n > 0) call(b, OfflineService.CANCEL, in -> in.writeLong(n), o -> 0); }, "zev-cancel").start(); }
    }
}
