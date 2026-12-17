package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class DesktopRadiusSettingsTest {
    private SharedPreferences prefs;

    @Before public void setup() {
        prefs = RuntimeEnvironment.getApplication().getSharedPreferences("desktop-radius", Context.MODE_PRIVATE);
        prefs.edit().clear().commit();
    }

    @Test public void switchingModesAndLeavingThePresetRestoresIndependentValues() {
        prefs.edit().putInt("desktop_icon", 23).putInt("desktop_folder", 12)
                .putInt("desktop_widget", 8).putInt("desktop_search", 9).putInt("desktop_menu", 6).commit();
        var independent = DesktopRadiusSettings.read(prefs, true);
        assertEquals(23, independent.iconPercent());
        assertEquals(-1f, independent.radiusPx(2.75f), 0f);
        prefs.edit().putBoolean(DesktopRadiusSettings.ENABLED, true)
                .putFloat(DesktopRadiusSettings.RADIUS_DP, 21.375f).commit();
        var unified = DesktopRadiusSettings.read(prefs, true);
        assertEquals(58.78125f, unified.radiusPx(2.75f), 0.00001f);
        assertEquals(6, unified.menuDp());
        assertEquals(12, unified.folderDp());
        assertEquals(independent, DesktopRadiusSettings.independent(prefs));
        assertTrue(unified.iconChangedFrom(independent));
        assertEquals(DesktopRadiusSettings.STOCK, DesktopRadiusSettings.read(prefs, false));
        assertEquals(unified, DesktopRadiusSettings.read(prefs, true));
        prefs.edit().putBoolean(DesktopRadiusSettings.ENABLED, false).commit();
        assertEquals(independent, DesktopRadiusSettings.read(prefs, true));
    }

    @Test public void sliderEndpointsAreDpAndFollowTheDisplayDensity() {
        assertEquals(DesktopRadiusSettings.STOCK, DesktopRadiusSettings.read(prefs, true));
        prefs.edit().putBoolean(DesktopRadiusSettings.ENABLED, true).commit();
        assertEquals(14f, DesktopRadiusSettings.read(prefs, true).unifiedDp(), 0f);
        prefs.edit().putFloat(DesktopRadiusSettings.RADIUS_DP, 0f).commit();
        assertEquals(0f, DesktopRadiusSettings.read(prefs, true).radiusPx(3f), 0f);
        prefs.edit().putFloat(DesktopRadiusSettings.RADIUS_DP, 32f).commit();
        var max = DesktopRadiusSettings.read(prefs, true);
        assertEquals(88f, max.radiusPx(2.75f), 0f);
        assertEquals(96f, max.radiusPx(3f), 0f);
        assertEquals(-1f, max.radiusPx(Float.NaN), 0f);
        prefs.edit().putFloat(DesktopRadiusSettings.RADIUS_DP, 48f).commit();
        assertEquals(32f, DesktopRadiusSettings.readDp(prefs), 0f);
    }

    @Test public void olderFractionUsesThePreviousRangeUntilAnAbsoluteValueIsSaved() {
        prefs.edit().putFloat("desktop_unified_fraction", 1f).commit();
        assertEquals(14f, DesktopRadiusSettings.readDp(prefs), 0f);
        prefs.edit().putFloat("desktop_unified_fraction", .375f).commit();
        assertEquals(5.25f, DesktopRadiusSettings.readDp(prefs), 0f);
        prefs.edit().putFloat(DesktopRadiusSettings.RADIUS_DP, 0f).commit();
        assertEquals(0f, DesktopRadiusSettings.readDp(prefs), 0f);
        prefs.edit().putFloat(DesktopRadiusSettings.RADIUS_DP, 31.125f).commit();
        assertEquals(31.125f, DesktopRadiusSettings.readDp(prefs), 0f);
    }

    @Test public void smallFolderUsesMeasuredDockThenTheActiveDesktopSettings() {
        prefs.edit().putInt("desktop_folder", 14).putInt("desktop_icon", 32).commit();
        var settings = DesktopRadiusSettings.read(prefs, true);
        assertEquals(new SmallFolderShape(0f, -1, true), settings.folderCover(0f, 3f));
        assertEquals(new SmallFolderShape(42f, -1, false), settings.folderCover(-1f, 3f));
        prefs.edit().remove("desktop_folder").commit();
        assertEquals(new SmallFolderShape(-1f, 32, false),
                DesktopRadiusSettings.read(prefs, true).folderCover(-1f, 3f));
        prefs.edit().putBoolean(DesktopRadiusSettings.ENABLED, true)
                .putFloat(DesktopRadiusSettings.RADIUS_DP, 6.5f).commit();
        assertEquals(new SmallFolderShape(19.5f, -1, false),
                DesktopRadiusSettings.read(prefs, true).folderCover(-1f, 3f));
        assertEquals(SmallFolderShape.STOCK,
                DesktopRadiusSettings.read(prefs, false).folderCover(-1f, 3f));
    }
}
