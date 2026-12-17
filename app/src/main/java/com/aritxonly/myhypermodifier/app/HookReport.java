package com.aritxonly.myhypermodifier;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.Log;
import java.util.concurrent.ConcurrentHashMap;
import io.github.libxposed.api.XposedModule;

/** Process-local evidence. IPC happens only when the settings page requests a snapshot. */
final class HookReport {
    static final String PREFS = "hook_diagnostics", REQUEST = "request";
    static final String ACTION = BuildConfig.APPLICATION_ID + ".HOOK_REPORT";
    private static final ConcurrentHashMap<String, String> states = new ConcurrentHashMap<>();
    private static final String HIT = "已命中";
    private static SharedPreferences.OnSharedPreferenceChangeListener listener;
    private static SharedPreferences requests;

    static void installed(String point) { states.putIfAbsent(point, "已安装，等待首次命中"); }
    static void hit(String point) {
        if (!HIT.equals(states.get(point))) states.put(point, HIT);
    }
    static void hit(String point, String detail) { states.put(point, HIT + " · " + detail); }
    static void warn(String point, Throwable error) {
        Log.w("OriginModifier", point, error);
        failed(point, error);
    }
    static void failed(String point, Throwable error) {
        states.put(point, "失败 · " + error);
    }

    static synchronized void listen(XposedModule module, String host) {
        if (listener != null) return;
        try {
            requests = module.getRemotePreferences(PREFS);
            listener = (prefs, key) -> {
                if (!REQUEST.equals(key)) return;
                try {
                    Class<?> thread = Class.forName("android.app.ActivityThread");
                    Context context = (Context) thread.getMethod("currentApplication").invoke(null);
                    if (context == null) {
                        Object current = thread.getMethod("currentActivityThread").invoke(null);
                        context = (Context) thread.getMethod("getSystemContext").invoke(current);
                    }
                    Bundle points = new Bundle();
                    states.forEach(points::putString);
                    context.sendBroadcast(new Intent(ACTION).setPackage(BuildConfig.APPLICATION_ID)
                            .putExtra(REQUEST, prefs.getString(REQUEST, ""))
                            .putExtra("host", host).putExtra("points", points));
                } catch (ReflectiveOperationException | RuntimeException error) {
                    Log.w("OriginModifier", "诊断回报失败", error);
                }
            };
            requests.registerOnSharedPreferenceChangeListener(listener);
        } catch (RuntimeException e) { Log.w("OriginModifier", "诊断监听失败", e); }
    }
}
