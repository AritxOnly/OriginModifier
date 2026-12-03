package com.aritxonly.myhypermodifier;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.os.AsyncTask;
import android.provider.Settings;
import android.util.Log;
import java.util.concurrent.atomic.AtomicBoolean;

/** Reconcile changes on the shared serial executor, keeping provider and disk I/O off the UI thread. */
final class GlobalFontScale {
    static final String KEY = "global_font_percent";
    private static final String ORIGINAL = "original";
    private final Context context;
    private final SharedPreferences preferences;
    private final AtomicBoolean queued = new AtomicBoolean();
    private final ContentObserver observer = new ContentObserver(null) {
        @Override public void onChange(boolean selfChange) { schedule(); }
    };
    private boolean observing;

    GlobalFontScale(Context context, SharedPreferences preferences) {
        this.context = context.createDeviceProtectedStorageContext();
        this.preferences = preferences;
    }

    void schedule() {
        if (!queued.compareAndSet(false, true)) return;
        AsyncTask.SERIAL_EXECUTOR.execute(() -> {
            queued.set(false);
            try { reconcile(); }
            catch (RuntimeException ex) { Log.w("OriginModifier", "Global font scale", ex); }
        });
    }

    private void reconcile() {
        int percent = preferences.getInt(KEY, -1);
        var resolver = context.getContentResolver();
        var state = context.getSharedPreferences("originmodifier_font_restore", Context.MODE_PRIVATE);
        if (percent <= 0) {
            if (observing) {
                resolver.unregisterContentObserver(observer);
                observing = false;
            }
            if (!state.contains(ORIGINAL)) return;
            float original = state.getFloat(ORIGINAL, 1f);
            if (apply(original)) state.edit().remove(ORIGINAL).commit();
            return;
        }
        if (!observing) {
            resolver.registerContentObserver(Settings.System.getUriFor(Settings.System.FONT_SCALE), false, observer);
            observing = true;
        }
        if (!state.contains(ORIGINAL)) {
            float original = Settings.System.getFloat(resolver, Settings.System.FONT_SCALE, 1f);
            if (!state.edit().putFloat(ORIGINAL, original).commit()) return;
        }
        apply(percent / 100f);
    }

    private boolean apply(float value) {
        var resolver = context.getContentResolver();
        return Settings.System.getFloat(resolver, Settings.System.FONT_SCALE, 1f) == value
                || Settings.System.putFloat(resolver, Settings.System.FONT_SCALE, value);
    }
}
