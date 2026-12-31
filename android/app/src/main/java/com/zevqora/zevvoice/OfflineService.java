package com.zevqora.zevvoice;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;

/**
 * Holds the recogniser in a process of its own: the keyboard stays small, and whatever happens here, one can go on typing.
 * Only this app can bind to it. Sound and text are in memory only.
 */
public final class OfflineService extends Service {
    static final int WARM = 1, START = 2, PUSH = 3, FINISH = 4, CANCEL = 5, INSTALL = 6;
    private final Binder binder = new Binder() {
        @Override protected boolean onTransact(int what, Parcel in, Parcel out, int flags) throws android.os.RemoteException {
            if (what < WARM || what > INSTALL) return super.onTransact(what, in, out, flags);
            if (getCallingUid() != android.os.Process.myUid()) throw new SecurityException();
            boolean may = Offline.loads(); String dir = new java.io.File(getNoBackupFilesDir(), "voices").getPath();
            switch (what) {
                case WARM: { String lang = in.readString(); boolean ok = may && Offline.warm(dir, lang, Offline.threads()); out.writeInt(ok ? 1 : 0); break; }
                case START: { String lang = in.readString(), words = in.readString(); out.writeLong(may ? Offline.start(dir, lang, words, Offline.threads()) : 0); break; }
                case PUSH: { long id = in.readLong(); byte[] pcm = in.createByteArray(); if (may && pcm != null) Offline.push(id, pcm, pcm.length); break; }
                case FINISH: { long id = in.readLong(); out.writeString(may ? Offline.finish(id) : "-model"); break; }
                case CANCEL: { long id = in.readLong(); if (may) Offline.cancel(id); break; }
                default: { String name = in.readString(), got = in.readString(); out.writeString(may ? Offline.install(dir, name, got) : "not here"); }
            }
            return true;
        }
    };
    @Override public IBinder onBind(Intent i) { return binder; }
    /** Nobody listens any more: the memory goes back, and with it this process. */
    @Override public boolean onUnbind(Intent i) { if (Offline.loads()) Offline.rest(); return false; }
}
