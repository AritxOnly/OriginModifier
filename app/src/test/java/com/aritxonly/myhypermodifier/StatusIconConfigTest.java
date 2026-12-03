package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static com.aritxonly.myhypermodifier.StatusIconConfig.*;
import static com.aritxonly.myhypermodifier.StatusIconConfig.Kind.*;
import static com.aritxonly.myhypermodifier.StatusIconConfig.Style.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class StatusIconConfigTest {
    private final SharedPreferences prefs = RuntimeEnvironment.getApplication()
            .getSharedPreferences("status_slot_test", Context.MODE_PRIVATE);

    @Test public void upgradesMixedLegacyStylesAndScalesWithoutEnablingHiddenSettings() {
        prefs.edit().putBoolean("material_icons", true).putBoolean("stock_battery", true)
                .putInt("battery", 125).apply();
        assertEquals(SYSTEM, style(prefs, BATTERY));
        assertEquals(ANDROID, style(prefs, WIFI));
        assertEquals(100, geometry(prefs, BATTERY).sizePercent());
        prefs.edit().putBoolean("stock_battery", false).apply();
        assertEquals(125, geometry(prefs, BATTERY).sizePercent());
        prefs.edit().putBoolean("material_icons", false).apply();
        for (Kind kind : Kind.values()) assertEquals(SYSTEM, style(prefs, kind));
        assertEquals(100, geometry(prefs, BATTERY).sizePercent());
    }

    @Test public void durableIndependentStylesAndDimensionsAndSingleSlotReset() {
        prefs.edit().putInt("battery", 124).apply();
        Geometry wifi = new Geometry(25, 83, 91, 3, 8);
        setStyle(prefs, WIFI, COLOR_OS);
        setGeometry(prefs, WIFI, wifi);
        setStyle(prefs, MOBILE, SYSTEM);
        assertEquals(COLOR_OS, style(prefs, WIFI));
        assertEquals(SYSTEM, style(prefs, MOBILE));
        assertEquals(ANDROID, style(prefs, BATTERY));
        assertEquals(DEFAULT_GEOMETRY, geometry(prefs, MOBILE));
        reset(prefs, BATTERY);
        assertEquals(SYSTEM, style(prefs, BATTERY));
        assertEquals(DEFAULT_GEOMETRY, geometry(prefs, BATTERY));
        assertEquals(wifi, geometry(prefs, WIFI));
        assertEquals(COLOR_OS, style(prefs, WIFI));
        for (String key : prefs.getAll().keySet()) {
            if (key.startsWith(PREFIX)) assertNotNull(ownerOf(key));
        }
        assertNull(ownerOf("desktop_widget"));
    }

    @Test public void dimensionsKeepAutomaticAndZeroMarginDistinctAndClampInvalidValues() {
        Geometry constrained = new Geometry(200, 700, 10, -8, 1000);
        setGeometry(prefs, MOBILE, constrained);
        assertEquals(new Geometry(64, 150, 50, -1, 24), geometry(prefs, MOBILE));
        setGeometry(prefs, MOBILE, new Geometry(-1, 100, 100, 0, -1));
        assertEquals(0, geometry(prefs, MOBILE).startMarginDp());
        assertEquals(-1, geometry(prefs, MOBILE).endMarginDp());
    }

    @Test public void vivoRedrawIsIndependentAndAvailableOnlyForMobile() {
        Geometry mobileLayout = new Geometry(21, 105, 92, 1, 0);
        setGeometry(prefs, MOBILE, mobileLayout);
        setStyle(prefs, WIFI, COLOR_OS);
        setStyle(prefs, MOBILE, VIVO_REDRAW);
        assertEquals(VIVO_REDRAW, style(prefs, MOBILE));
        assertEquals(COLOR_OS, style(prefs, WIFI));
        reset(prefs, WIFI);
        assertEquals(VIVO_REDRAW, style(prefs, MOBILE));
        assertEquals(mobileLayout, geometry(prefs, MOBILE));
        assertFalse(stylesFor(WIFI).contains(VIVO_REDRAW));
        assertTrue(stylesFor(MOBILE).contains(VIVO_REDRAW));
        for (Kind kind : new Kind[]{BATTERY, OTHER}) {
            assertFalse(stylesFor(kind).contains(VIVO_REDRAW));
            setStyle(prefs, kind, SYSTEM);
            setStyle(prefs, kind, VIVO_REDRAW);
            assertEquals(SYSTEM, style(prefs, kind));
            prefs.edit().putString(kind.style, "vivo_redraw").apply();
            assertEquals(ANDROID, style(prefs, kind));
        }
    }

    @Test public void oldWifiRedrawUsesColorOsArtWithExistingLayoutAndSpacing() {
        Geometry layout = new Geometry(23, 94, 104, 1, 3);
        setGeometry(prefs, WIFI, layout);
        prefs.edit().putString(WIFI.style, "vivo_redraw").apply();
        setStyle(prefs, MOBILE, VIVO_REDRAW);
        assertEquals(COLOR_OS, style(prefs, WIFI));
        assertFalse(wifiPrefersCompactSpacing(prefs, style(prefs, WIFI)));
        assertEquals(layout, geometry(prefs, WIFI));
        assertEquals(VIVO_REDRAW, style(prefs, MOBILE));

        setStyle(prefs, WIFI, SYSTEM);
        assertEquals(SYSTEM, style(prefs, WIFI));
        setStyle(prefs, WIFI, COLOR_OS);
        assertTrue(wifiPrefersCompactSpacing(prefs, style(prefs, WIFI)));
        assertEquals(layout, geometry(prefs, WIFI));
    }
    @Test public void colorRedrawIsIndependentOfOriginalColorOsAndMobile() {
        prefs.edit().putString(WIFI.style, "vivo_redraw").apply();
        assertEquals(COLOR_OS, style(prefs, WIFI));
        setStyle(prefs, MOBILE, VIVO_REDRAW);
        setStyle(prefs, WIFI, COLOR_REDRAW);
        assertEquals(COLOR_REDRAW, style(prefs, WIFI));
        assertEquals(VIVO_REDRAW, style(prefs, MOBILE));
        for (Kind kind : Kind.values()) assertEquals(kind == WIFI, stylesFor(kind).contains(COLOR_REDRAW));
        setStyle(prefs, WIFI, COLOR_OS);
        assertEquals(COLOR_OS, style(prefs, WIFI));
    }

}
