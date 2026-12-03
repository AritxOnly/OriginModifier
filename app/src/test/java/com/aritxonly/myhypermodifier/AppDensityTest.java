package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.res.Configuration;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class AppDensityTest {
    @Test public void migrationAndRemovalAreIndependentPerPackage() {
        SharedPreferences prefs = RuntimeEnvironment.getApplication().getSharedPreferences("density", Context.MODE_PRIVATE);
        prefs.edit().putBoolean(AppDensity.LEGACY, true).commit();
        String bd = "com.aritxonly.bdfun";
        String modifier = "com.aritxonly.originmodifier";
        assertEquals(Map.of(bd, 95), AppDensity.read(prefs));
        AppDensity.save(prefs, modifier, 110);
        assertEquals(Map.of(bd, 95, modifier, 110), AppDensity.read(prefs));
        AppDensity.save(prefs, bd, 0);
        assertEquals(Map.of(modifier, 110), AppDensity.read(prefs));
        AppDensity.save(prefs, modifier, 0);
        assertTrue(AppDensity.read(prefs).isEmpty());
    }

    @Test public void scaleChangesOnlyTheAppsResourceDimensions() {
        Configuration parent = new Configuration();
        parent.densityDpi = 525;
        parent.screenWidthDp = parent.smallestScreenWidthDp = 371;
        Configuration override = new Configuration();
        override.screenHeightDp = 805;
        AppDensity.apply(parent, override, 95);
        assertEquals(499, override.densityDpi);
        assertEquals(390, override.screenWidthDp);
        assertEquals(390, override.smallestScreenWidthDp);
        assertEquals(847, override.screenHeightDp);
        assertEquals(525, parent.densityDpi);
    }

    @Test public void presetCoversNewAppsPreservesManualRulesAndExcludesMessengers() {
        var prefs = RuntimeEnvironment.getApplication().getSharedPreferences("preset", Context.MODE_PRIVATE);
        AppDensity.save(prefs, "com.aritxonly.bdfun", 95);
        prefs.edit().putBoolean(AppDensity.PRESET, true).commit();
        assertEquals(96, AppDensity.effective(prefs, "com.aritxonly.bdfun"));
        assertEquals(96, AppDensity.effective(prefs, "new.app"));
        assertEquals(100, AppDensity.effective(prefs, "com.tencent.mobileqq"));
        assertEquals(100, AppDensity.effective(prefs, "com.tencent.mm"));
        AppDensity.save(prefs, "new.app", 105);
        assertEquals(105, AppDensity.effective(prefs, "new.app"));
        prefs.edit().putBoolean(AppDensity.PRESET, false).commit();
        assertEquals(95, AppDensity.effective(prefs, "com.aritxonly.bdfun"));
        assertEquals(100, AppDensity.effective(prefs, "new.app"));
    }

    @Test public void presetExceptionsCanBeOverriddenAndReset() {
        var prefs = RuntimeEnvironment.getApplication().getSharedPreferences("exceptions", Context.MODE_PRIVATE);
        prefs.edit().putBoolean(AppDensity.PRESET, true).commit();
        for (String pkg : new String[]{"net.partner.vivoapp", "com.ViVo", "vivoclient.app", "com.tencent.mobileqq", "com.tencent.mm"}) {
            assertEquals(100, AppDensity.effective(prefs, pkg));
            AppDensity.save(prefs, pkg, 98);
            assertEquals(98, AppDensity.effective(prefs, pkg));
            AppDensity.save(prefs, pkg, 0);
            assertEquals(100, AppDensity.effective(prefs, pkg));
        }
        assertEquals(96, AppDensity.effective(prefs, "net.partner.vivapp"));
    }

    @Test public void systemPackagesCannotReceiveAnOverride() {
        ApplicationInfo app = new ApplicationInfo();
        app.packageName = "test.example";
        assertTrue(AppDensity.eligible(app));
        app.flags = ApplicationInfo.FLAG_UPDATED_SYSTEM_APP;
        assertFalse(AppDensity.eligible(app));
        app.flags = 0;
        app.packageName = "com.android.systemui";
        assertFalse(AppDensity.eligible(app));
    }
}
