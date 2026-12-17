package com.aritxonly.myhypermodifier;

import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.res.Configuration;
import android.util.Log;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONObject;
import org.json.JSONException;
import io.github.libxposed.api.XposedModule;

/** OS7's process and activity resolvers both finish resource sizing through this overload. */
final class AppDensity {
    static final String KEY = "app_density_percentages";
    static final String LEGACY = "density_trial_bdfun";
    static final int MIN = 80, MAX = 120;
    static final String PRESET = "density_preset_96";
    static final String PRESET_RULES = "density_preset_overrides";
    private record Policy(boolean preset, Map<String, Integer> rules) {
        int percent(String pkg) {
            Integer explicit = rules.get(pkg);
            return explicit != null ? explicit : defaultPercent(preset, pkg);
        }
    }
    static int defaultPercent(boolean preset, String pkg) {
        if (!preset || "com.tencent.mobileqq".equals(pkg) || "com.tencent.mm".equals(pkg)) return 100;
        for (int i = 0; i <= pkg.length() - 4; i++) {
            if (pkg.regionMatches(true, i, "vivo", 0, 4)) return 100;
        }
        return 96;
    }
    static boolean relevant(String key) {
        return KEY.equals(key) || LEGACY.equals(key) || PRESET.equals(key) || PRESET_RULES.equals(key);
    }
    private volatile Policy policy = new Policy(false, Collections.emptyMap());

    static int effective(SharedPreferences prefs, String pkg) {
        return load(prefs).percent(pkg);
    }
    private static Policy load(SharedPreferences prefs) {
        boolean preset = prefs.getBoolean(PRESET, false);
        return new Policy(preset, read(prefs, preset));
    }

    static Map<String, Integer> read(SharedPreferences prefs) {
        return read(prefs, prefs.getBoolean(PRESET, false));
    }

    private static Map<String, Integer> read(SharedPreferences prefs, boolean preset) {
        String raw = prefs.getString(preset ? PRESET_RULES : KEY, null);
        if (raw == null && preset) return Collections.emptyMap();
        if (raw == null) return prefs.getBoolean(LEGACY, false)
                ? Collections.singletonMap("com.aritxonly.bdfun", 95) : Collections.emptyMap();
        Map<String, Integer> result = new HashMap<>();
        try {
            JSONObject json = new JSONObject(raw);
            for (var names = json.keys(); names.hasNext();) {
                String name = names.next();
                int percent = json.optInt(name, -1);
                if (percent >= MIN && percent <= MAX) result.put(name, percent);
            }
        } catch (JSONException e) { Log.w("OriginModifier", "Invalid app density settings", e); }
        return Collections.unmodifiableMap(result);
    }

    static synchronized Map<String, Integer> save(SharedPreferences prefs, String pkg, int percent) {
        Map<String, Integer> next = new HashMap<>(read(prefs));
        if (percent == 0) next.remove(pkg);
        else if (percent >= MIN && percent <= MAX) next.put(pkg, percent);
        else throw new IllegalArgumentException("Invalid density percentage");
        var edit = prefs.edit();
        if (prefs.getBoolean(PRESET, false)) edit.putString(PRESET_RULES, new JSONObject(next).toString());
        else edit.putString(KEY, new JSONObject(next).toString()).remove(LEGACY);
        edit.apply();
        return next;
    }

    static boolean eligible(ApplicationInfo info) {
        return info != null && (info.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) == 0
                && !"com.android.systemui".equals(info.packageName) && !"com.bbk.launcher2".equals(info.packageName);
    }

    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (prefs, key) -> {
        if (key == null || relevant(key)) policy = load(prefs);
    };

    static void install(XposedModule module, ClassLoader loader) {
        String wm = "com.android.server.wm.";
        try {
            var resolve = loader.loadClass(wm + "ConfigurationContainer").getDeclaredMethod(
                    "applySizeOverrideIfNeeded", loader.loadClass(wm + "DisplayContent"),
                    ApplicationInfo.class, Configuration.class, Configuration.class,
                    boolean.class, boolean.class, boolean.class, loader.loadClass(wm + "Task"), boolean.class);
            var trial = new AppDensity();
            var prefs = module.getRemotePreferences("origin");
            prefs.registerOnSharedPreferenceChangeListener(trial.listener);
            trial.policy = load(prefs);
            module.hook(resolve).intercept(chain -> {
                Object result = chain.proceed();
                HookReport.hit("应用缩放配置回调");
                var policy = trial.policy;
                if (!policy.preset && policy.rules.isEmpty()) return result;
                ApplicationInfo info = (ApplicationInfo) chain.getArg(1);
                if (!eligible(info)) return result;
                int percent = policy.percent(info.packageName);
                if (percent != 100 && apply((Configuration) chain.getArg(2), (Configuration) chain.getArg(3), percent))
                    HookReport.hit("写入应用缩放 DPI");
                return result;
            });
            HookReport.installed("应用缩放配置回调");
            HookReport.installed("写入应用缩放 DPI");
            Log.i("OriginModifier", "Installed per-app density in system_server");
        } catch (ReflectiveOperationException | RuntimeException e) {
            HookReport.failed("应用缩放配置回调", e);
            Log.w("OriginModifier", "OS7 density hook unavailable", e);
        }
    }

    static boolean apply(Configuration parent, Configuration override, int percent) {
        if (parent == null || override == null || parent == override) return false;
        int base = override.densityDpi > 0 ? override.densityDpi : parent.densityDpi;
        if (base <= 0 || base >= 0xfffe) return false;
        int target = Math.round(base * (percent / 100f));
        if (base == target) return false;
        float ratio = (float) base / target;
        override.screenWidthDp = scaled(override.screenWidthDp, parent.screenWidthDp, ratio);
        override.screenHeightDp = scaled(override.screenHeightDp, parent.screenHeightDp, ratio);
        override.smallestScreenWidthDp = scaled(override.smallestScreenWidthDp, parent.smallestScreenWidthDp, ratio);
        override.densityDpi = target;
        return true;
    }

    private static int scaled(int override, int inherited, float ratio) {
        return Math.round((override > 0 ? override : inherited) * ratio);
    }
}
