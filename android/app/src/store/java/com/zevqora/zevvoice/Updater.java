package com.zevqora.zevvoice;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import java.util.function.IntConsumer;

/** Google Play updates the app: this one never looks and cannot install. The one that can is in src/site. */
final class Updater {
    final int code = 0; final String version = "";
    private Updater() { }
    static Updater look(Context c, Store store) { return null; }
    static boolean allowed(Context c) { return false; }
    static void allow(Activity a) { }
    String install(Context c, IntConsumer percent) { return ""; }
    static BroadcastReceiver listen(Activity a, Runnable failed) { return null; }
}
