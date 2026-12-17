package com.aritxonly.myhypermodifier;

import android.content.res.Resources;
import android.util.Log;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import io.github.libxposed.api.XposedModule;

/** Reuse the original manager's radius dispatch, including any deferred plugin binding. */
final class WidgetCorners {
    private final WeakHashMap<Object, Map<Object,Integer>> original = new WeakHashMap<>();
    private final ControlCorner kind;
    private Method dispatch;
    private int radius = -1;
    WidgetCorners(ControlCorner kind) { this.kind = kind; }
    void install(XposedModule module, ClassLoader loader) {
        boolean music = kind == ControlCorner.MUSIC;
        String name = music ? "VivoMixMusicPluginManager" : "VivoIotPluginManager";
        try {
            Class<?> type = loader.loadClass("com.vivo.systemui.plugin." + name);
            dispatch = music ? type.getDeclaredMethod("notifySystemFilletChanged",
                    loader.loadClass("com.android.systemui.plugins.VivoMixWidgetPlugin$Module"), int.class)
                    : type.getDeclaredMethod("notifySystemFilletChanged", int.class);
            module.hook(dispatch).intercept(chain -> {
                Object target = chain.getThisObject();
                Object area = music ? chain.getArg(0) : null;
                if (music && (!(area instanceof Enum<?> zone) ||
                        !(zone.name().startsWith("QS_") || zone.name().equals("NOTIFICATION"))))
                    return chain.proceed();
                if (music) HookReport.hit("音乐卡圆角");
                int stock = (Integer) chain.getArg(music ? 1 : 0);
                original.computeIfAbsent(target, unused -> new HashMap<>()).put(area, stock);
                if (radius < 0) return chain.proceed();
                int px = Math.round(radius * Resources.getSystem().getDisplayMetrics().density);
                return chain.proceed(music ? new Object[]{area, px} : new Object[]{px});
            });
            if (music) HookReport.installed("音乐卡圆角");
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (music) HookReport.failed("音乐卡圆角", e);
            Log.w("OriginModifier", name, e);
        }
    }
    void update(int dp) {
        if (radius == dp) return;
        radius = dp;
        original.forEach((target, areas) -> areas.forEach((area, stock) -> {
            try {
                if (area == null) dispatch.invoke(target, stock);
                else dispatch.invoke(target, area, stock);
            } catch (ReflectiveOperationException e) { Log.w("OriginModifier", kind.key, e); }
        }));
    }
}
