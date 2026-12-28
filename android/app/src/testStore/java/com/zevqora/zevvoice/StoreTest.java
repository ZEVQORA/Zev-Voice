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

/** The build for Google Play (-PzevStore): it cannot install anything, sells nothing and says so nowhere. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w393dp-h851dp-420dpi")
public class StoreTest {
    private boolean says(SetupActivity a, String text) { ArrayList<View> found = new ArrayList<>(); a.getWindow().getDecorView().findViewsWithText(found, text, View.FIND_VIEWS_WITH_TEXT); return !found.isEmpty(); }
    private void show(SetupActivity a) throws Exception { java.lang.reflect.Method m = SetupActivity.class.getDeclaredMethod("show"); m.setAccessible(true); m.invoke(a); }
    @Test public void asksForNothingMore() throws Exception {
        String[] all = RuntimeEnvironment.getApplication().getPackageManager().getPackageInfo(RuntimeEnvironment.getApplication().getPackageName(), android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions;
        java.util.List<String> asked = new ArrayList<>(java.util.Arrays.asList(all)); asked.removeIf(p -> p.endsWith("DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")); java.util.Collections.sort(asked);
        assertEquals(java.util.Arrays.asList("android.permission.INTERNET", "android.permission.RECORD_AUDIO"), asked); assertTrue(Channel.STORE);
    }
    @Test public void sellsNothing() throws Exception {
        Store s = new Store(RuntimeEnvironment.getApplication()); s.usage(Usage.read("{\"plan\":\"free\",\"used_ms\":900000,\"limit_ms\":900000,\"left_ms\":0,\"zev\":0}"));
        SetupActivity a = Robolectric.buildActivity(SetupActivity.class, new android.content.Intent().putExtra(SetupActivity.EXTRA_FOCUS_PLANS, true)).setup().get(); a.step = null;
        for (int tab = 0; tab < 4; tab++) { a.tab = tab; show(a); for (String word : new String[]{"үзэх", "Багц", "Plus", "Pro", "₮", "Цуцлалт", "Шинэчлэх"}) assertFalse(tab + " says " + word, says(a, word)); }
        a.step = SetupActivity.Step.AGE; show(a); assertFalse(says(a, "13–17")); assertTrue(says(a, "18–24") && says(a, "40+"));
    }
}
