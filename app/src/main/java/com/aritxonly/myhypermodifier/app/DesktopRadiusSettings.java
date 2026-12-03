package com.aritxonly.myhypermodifier;

import android.content.SharedPreferences;

/** Effective configuration of the selected MoodCube preset. The two icon units stay distinct. */
record DesktopRadiusSettings(float unifiedDp, int iconPercent, int folderDp, int widgetDp,
                             int searchDp, int menuDp) {
    static final String ENABLED = "desktop_unified_enabled";
    static final String RADIUS_DP = "desktop_unified_radius_dp";
    private static final String LEGACY_FRACTION = "desktop_unified_fraction";
    static final float MAX_DP = 32f;
    // Version 0.3.20 used half the stock 28dp workspace search bar as its maximum.
    private static final float DEFAULT_DP = 14f;
    static final DesktopRadiusSettings STOCK = new DesktopRadiusSettings(-1f, -1, -1, -1, -1, -1);

    static float readDp(SharedPreferences prefs) {
        if (prefs == null) return DEFAULT_DP;
        if (prefs.contains(RADIUS_DP)) {
            float dp = prefs.getFloat(RADIUS_DP, DEFAULT_DP);
            return Float.isFinite(dp) ? Math.max(0f, Math.min(dp, MAX_DP)) : DEFAULT_DP;
        }
        float legacy = prefs.getFloat(LEGACY_FRACTION, 1f);
        return Float.isFinite(legacy) ? Math.max(0f, Math.min(legacy, 1f)) * DEFAULT_DP : DEFAULT_DP;
    }

    static DesktopRadiusSettings read(SharedPreferences prefs, boolean presetActive) {
        if (!presetActive) return STOCK;
        if (!prefs.getBoolean(ENABLED, false)) return independent(prefs);
        return new DesktopRadiusSettings(readDp(prefs), -1, prefs.getInt("desktop_folder", -1),
                -1, -1, prefs.getInt("desktop_menu", -1));
    }

    static DesktopRadiusSettings independent(SharedPreferences prefs) {
        return new DesktopRadiusSettings(-1f, prefs.getInt("desktop_icon", -1),
                prefs.getInt("desktop_folder", -1), prefs.getInt("desktop_widget", -1),
                prefs.getInt("desktop_search", -1), prefs.getInt("desktop_menu", -1));
    }

    static float fitRadius(float px, float width, float height) {
        return Math.min(px, Math.max(0f, Math.min(width, height)) * .5f);
    }

    float radiusPx(float density) {
        if (unifiedDp < 0 || !Float.isFinite(density) || density <= 0f) return -1f;
        return unifiedDp * density;
    }

    boolean iconChangedFrom(DesktopRadiusSettings previous) {
        return unifiedDp != previous.unifiedDp || iconPercent != previous.iconPercent;
    }
}
