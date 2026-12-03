package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.app.Instrumentation;
import android.database.ContentObserver;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.provider.Settings;
import android.util.Log;
import io.github.libxposed.api.XposedModule;

/** Observe only the stock selector. Changing a module preference never changes the user's active preset. */
final class MoodPreset {
    static final String LEVEL = "theme_custom_fillet_level";
    private int level = -1;
    private boolean attached;
    boolean active(SharedPreferences prefs) {
        int selected = prefs.getInt("bound_level", -1);
        return selected == -1 || selected == level;
    }
    void observe(XposedModule module, Handler main, Runnable update) {
        observe(module, main, update, null);
    }
    void observe(XposedModule module, Handler main, Runnable update, java.util.function.Consumer<Application> onAttach) {
        try {
            module.hook(Instrumentation.class.getDeclaredMethod("callApplicationOnCreate", Application.class))
                    .intercept(chain -> {
                        attach((Application) chain.getArg(0), main, update, onAttach);
                        return chain.proceed();
                    });
            Application app = (Application) Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication").invoke(null);
            if (app != null) attach(app, main, update, onAttach);
        } catch (ReflectiveOperationException ex) { Log.w("OriginModifier", "MoodCube selector unavailable", ex); }
    }
    private void attach(Application app, Handler main, Runnable update, java.util.function.Consumer<Application> onAttach) {
        if (attached) return;
        attached = true;
        var resolver = app.getContentResolver();
        Runnable read = () -> {
            int next = Settings.System.getInt(resolver, LEVEL, 1);
            if (next != level) { level = next; update.run(); }
        };
        resolver.registerContentObserver(Settings.System.getUriFor(LEVEL), false, new ContentObserver(main) {
            @Override public void onChange(boolean self) { read.run(); }
        });
        read.run();
        if (onAttach != null) onAttach.accept(app);
    }

    static void installWriter(XposedModule module, ClassLoader loader, SharedPreferences prefs) {
        try {
            var setter = loader.loadClass("com.vivo.framework.themeicon.ThemeIconManager")
                    .getDeclaredMethod("setFilletForSystem", int.class, int.class);
            module.hook(setter).intercept(chain -> {
                int level = (int) chain.getArg(0);
                int dp = prefs.getInt("system_corner_dp", -1);
                if (dp < 0 || level != prefs.getInt("bound_level", -1)) return chain.proceed();
                int px = Math.round(dp * android.content.res.Resources.getSystem().getDisplayMetrics().density);
                return chain.proceed(new Object[]{level, px});
            });
        } catch (ReflectiveOperationException ex) { Log.w("OriginModifier", "System fillet writer unavailable", ex); }
    }
}
