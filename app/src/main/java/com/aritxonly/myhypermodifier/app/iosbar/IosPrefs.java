package com.aritxonly.myhypermodifier.app.iosbar;

/**
 * 状态栏设置的读取入口。
 *
 * TODO(PR): 接到 OriginModifier 现有的 SharedPreferences 上。当前实现只是为了
 * 让移植代码能独立编译；合并前应改成与工程一致的偏好文件，键名统一加
 * ios_status_ 前缀。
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
                            "ios_status_bar", android.content.Context.MODE_PRIVATE);
                }
            } catch (Throwable ignored) {
            }
        }
        return sPrefs;
    }

    public static boolean flag(String key, boolean def) {
        try {
            return p() == null ? def : p().getBoolean(key, def);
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
            int v = p() == null ? def : p().getInt(key, def);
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
