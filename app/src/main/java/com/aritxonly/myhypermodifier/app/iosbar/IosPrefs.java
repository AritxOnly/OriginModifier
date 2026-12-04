package com.aritxonly.myhypermodifier.app.iosbar;

/**
 * 状态栏设置的读取入口。
 *
 * 使用工程现有的偏好文件 origin_ui；值兼容 Boolean / String("1") / Integer。
 */
public final class IosPrefs {
    private static android.content.SharedPreferences sPrefs;

    private IosPrefs() {}

    public static void bind(android.content.SharedPreferences prefs) {
        sPrefs = prefs;
    }

    private static android.content.SharedPreferences p() {
        if (sPrefs == null) {
            try {
                Object app = Class.forName("android.app.ActivityThread")
                        .getMethod("currentApplication").invoke(null);
                if (app instanceof android.content.Context) {
                    sPrefs = ((android.content.Context) app).getSharedPreferences(
                            "origin_ui", android.content.Context.MODE_PRIVATE);
                }
            } catch (Throwable ignored) {
            }
        }
        return sPrefs;
    }

    public static boolean flag(String key, boolean def) {
        try {
            if (p() == null) return def;
            Object v = p().getAll().get(key);
            if (v instanceof Boolean) return (Boolean) v;
            if (v instanceof String) {
                String t = ((String) v).trim();
                return "1".equals(t) || "true".equalsIgnoreCase(t);
            }
            if (v instanceof Integer) return ((Integer) v) != 0;
            return def;
        } catch (Throwable t) {
            return def;
        }
    }

    public static String get(String key, String def) {
        try {
            return p() == null ? def : p().getString(key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    public static int number(String key, int def, int min, int max) {
        try {
            if (p() == null) return def;
            Object o = p().getAll().get(key);
            int v = o instanceof Integer ? (Integer) o
                    : o instanceof String ? Integer.parseInt(((String) o).trim()) : def;
            return Math.max(min, Math.min(max, v));
        } catch (Throwable t) {
            return def;
        }
    }

    public static void put(String key, String value) {
        try {
            if (p() != null) p().edit().putString(key, value).apply();
        } catch (Throwable ignored) {
        }
    }
}
