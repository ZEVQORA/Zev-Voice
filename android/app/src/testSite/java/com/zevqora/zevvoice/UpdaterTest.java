package com.zevqora.zevvoice;

import static org.junit.Assert.*;

import android.view.View;
import java.util.ArrayList;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The build from our own site: it puts in a new version of itself. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w393dp-h851dp-420dpi")
public class UpdaterTest {
    /** A new version: only ours, only newer, only with a fingerprint. */
    @Test public void updates() throws Exception {
        String sha = "ab".repeat(32), good = "{\"version\":\"9.1\",\"code\":99,\"url\":\"/downloads/Zev-Voice-9.1-Android.apk\",\"sha256\":\"" + sha + "\"}"; Updater u = Updater.read(good, 16);
        assertEquals("https://zev-voice.vercel.app/downloads/Zev-Voice-9.1-Android.apk", u.url); assertEquals(sha, u.sha256); assertNull(Updater.read(good, 99));
        for (String bad : new String[]{good.replace("/downloads", "https://evil.mn/downloads"), good.replace("-Android.apk", ".exe"), good.replace(sha, "ab"), good.replace("9.1\",\"code", "x\",\"code"), "{}", "[]"}) assertNull(bad, Updater.read(bad, 16));
        SetupActivity a = Robolectric.buildActivity(SetupActivity.class).setup().get(); a.step = null; a.tab = 0; java.lang.reflect.Field f = SetupActivity.class.getDeclaredField("updates"); f.setAccessible(true); f.set(a, u);
        java.lang.reflect.Method m = SetupActivity.class.getDeclaredMethod("show"); m.setAccessible(true); m.invoke(a);
        ArrayList<View> found = new ArrayList<>(); a.getWindow().getDecorView().findViewsWithText(found, "9.1", View.FIND_VIEWS_WITH_TEXT); assertFalse("the card says which version", found.isEmpty());
        assertFalse(Channel.STORE);
    }
}
