package com.aritxonly.myhypermodifier;

import android.content.SharedPreferences;
import java.util.List;

/** Settings shared by the visual editor and the SystemUI process. All dimensions are logical dp. */
final class StatusIconConfig {
    static final String PREFIX = "status_slot_";

    enum Kind {
        BATTERY("battery"), WIFI("wifi"), MOBILE("mobile"), OTHER("other");

        final String style, width, size, height, start, end;

        Kind(String name) {
            String prefix = PREFIX + name + "_";
            style = prefix + "style";
            width = prefix + "width";
            size = prefix + "size";
            height = prefix + "height";
            start = prefix + "start";
            end = prefix + "end";
        }
    }

    private static final Kind[] KINDS = Kind.values();

    enum Style {
        SYSTEM("system"), COLOR_OS("color_os"), ANDROID("android"), VIVO_REDRAW("vivo_redraw"), COLOR_REDRAW("color_redraw");
        final String value;
        Style(String value) { this.value = value; }

        boolean prefersCompactSpacing() { return this == COLOR_OS || this == COLOR_REDRAW || this == ANDROID; }
    }

    private static final List<Style> STANDARD_STYLES = List.of(Style.SYSTEM, Style.COLOR_OS, Style.ANDROID);
    private static final List<Style> MOBILE_STYLES = List.of(Style.SYSTEM, Style.VIVO_REDRAW, Style.COLOR_OS, Style.ANDROID);

    private static final List<Style> WIFI_STYLES = List.of(Style.SYSTEM, Style.COLOR_OS, Style.COLOR_REDRAW, Style.ANDROID);

    static List<Style> stylesFor(Kind kind) {
        return switch (kind) {
            case MOBILE -> MOBILE_STYLES;
            case WIFI -> WIFI_STYLES;
            default -> STANDARD_STYLES;
        };
    }

    record Geometry(int slotWidthDp, int sizePercent, int heightPercent, int startMarginDp, int endMarginDp) {
        Geometry {
            slotWidthDp = slotWidthDp < 0 ? -1 : clamp(slotWidthDp, 1, 64);
            sizePercent = clamp(sizePercent, 50, 150);
            heightPercent = clamp(heightPercent, 50, 150);
            startMarginDp = clamp(startMarginDp, -1, 24);
            endMarginDp = clamp(endMarginDp, -1, 24);
        }
    }

    static Geometry spacedGeometry(Geometry raw, boolean redrawMobile) {
        if (!redrawMobile || raw.startMarginDp() >= 0 && raw.endMarginDp() >= 0) return raw;
        return new Geometry(raw.slotWidthDp(), raw.sizePercent(), raw.heightPercent(),
                raw.startMarginDp() < 0 ? 0 : raw.startMarginDp(), raw.endMarginDp() < 0 ? 1 : raw.endMarginDp());
    }

    static final Geometry DEFAULT_GEOMETRY = new Geometry(-1, 100, 100, -1, -1);

    private static int clamp(int n, int min, int max) { return Math.max(min, Math.min(max, n)); }

    private static Style legacyStyle(SharedPreferences prefs, Kind kind) {
        if (prefs == null) return Style.ANDROID;
        if (!prefs.getBoolean("material_icons", true)) return Style.SYSTEM;
        if (kind == Kind.BATTERY && prefs.getBoolean("stock_battery", false)) return Style.SYSTEM;
        return Style.ANDROID;
    }

    static Style style(SharedPreferences prefs, Kind kind) {
        String raw = prefs == null ? null : prefs.getString(kind.style, null);
        if (kind == Kind.WIFI && Style.VIVO_REDRAW.value.equals(raw)) return Style.COLOR_OS;
        for (Style style : stylesFor(kind)) {
            if (style.value.equals(raw)) return style;
        }
        return legacyStyle(prefs, kind);
    }

    // A 0.4.1 Wi-Fi redraw used the system gap by default. Updating its image must
    // not implicitly tighten every slot in an otherwise stock status bar.
    static boolean wifiPrefersCompactSpacing(SharedPreferences prefs, Style wifi) {
        if (wifi == Style.COLOR_OS && prefs != null
                && Style.VIVO_REDRAW.value.equals(prefs.getString(Kind.WIFI.style, null))) return false;
        return wifi.prefersCompactSpacing();
    }

    static Geometry geometry(SharedPreferences prefs, Kind kind) {
        if (prefs == null) return DEFAULT_GEOMETRY;
        int size = prefs.getInt(kind.size, -1);
        if (size < 0 && kind == Kind.BATTERY && legacyStyle(prefs, kind) == Style.ANDROID) {
            size = prefs.getInt("battery", -1);
        }
        return new Geometry(prefs.getInt(kind.width, -1), size <= 0 ? 100 : size,
                prefs.getInt(kind.height, 100), prefs.getInt(kind.start, -1), prefs.getInt(kind.end, -1));
    }

    static void setStyle(SharedPreferences prefs, Kind kind, Style style) {
        if (stylesFor(kind).contains(style)) prefs.edit().putString(kind.style, style.value).apply();
    }

    static void setGeometry(SharedPreferences prefs, Kind kind, Geometry value) {
        SharedPreferences.Editor editor = prefs.edit();
        writeGeometry(editor, kind, value);
        editor.apply();
    }

    private static void writeGeometry(SharedPreferences.Editor editor, Kind kind, Geometry value) {
        editor.putInt(kind.width, value.slotWidthDp()).putInt(kind.size, value.sizePercent())
                .putInt(kind.height, value.heightPercent()).putInt(kind.start, value.startMarginDp())
                .putInt(kind.end, value.endMarginDp());
    }

    static void reset(SharedPreferences prefs, Kind kind) {
        // Explicit neutral values override legacy per-battery scaling on upgraded installations.
        SharedPreferences.Editor editor = prefs.edit().putString(kind.style, Style.SYSTEM.value);
        writeGeometry(editor, kind, DEFAULT_GEOMETRY);
        editor.apply();
    }

    static Kind ownerOf(String key) {
        if (key == null || !key.startsWith(PREFIX)) return null;
        for (Kind kind : KINDS) {
            if (key.equals(kind.style) || key.equals(kind.width) || key.equals(kind.size) ||
                    key.equals(kind.height) || key.equals(kind.start) || key.equals(kind.end)) return kind;
        }
        return null;
    }
}
