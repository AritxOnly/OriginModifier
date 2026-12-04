package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.WeakHashMap;
import io.github.libxposed.api.XposedModule;

/** All View state and replay run on the SystemUI main looper. */
final class OriginAppHooks {
    private final XposedModule module;
    OriginAppHooks(XposedModule module) { this.module = module; }
    static final String STOCK_BATTERY_CORNERS = "stock_battery_corners";
    static final int DEFAULT_STOCK_BATTERY_CORNERS = 50;
    private static final String TAG = "OriginModifier";
    private final Map<View, float[]> notifications = new WeakHashMap<>();
    private final Map<View, Float> tiles = new WeakHashMap<>();
    private final MoodPreset preset = new MoodPreset();
    private final StatusEdges edges = new StatusEdges();
    private final NetworkIndicators indicators = new NetworkIndicators();
    private final MaterialBattery materialBattery = new MaterialBattery();
    private final MaterialStatusIcons icons = new MaterialStatusIcons();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Method setRadius, setTileCorner;
    private int notification = -1;
    
    private final WidgetCorners iotCorners = new WidgetCorners(ControlCorner.IOT);
    private final SliderShape sliderShape = new SliderShape();
    private final ControlCorner.Settings corners = new ControlCorner.Settings();
    private boolean replaying;
    private final WeakHashMap<Object, java.lang.ref.WeakReference<View>> effectHelpers = new WeakHashMap<>();
    private Method updateEffect, focusSize, reloadDetailBar;
    private final WeakHashMap<View, ControlCorner> detailBars = new WeakHashMap<>();
    private final WeakHashMap<View, FocusBounds> focusBounds = new WeakHashMap<>();
    private static final class FocusBounds {
        float left, top, right, bottom;
        int stock;
    }
    private volatile GlobalFontScale fontScale;
    private SharedLauncherIcons sharedIcons;
    private final Runnable syncSharedIcons = this::refreshSharedIcons;
    private void refreshSharedIcons() {
        if (sharedIcons == null) return;
        SharedLauncherIcons.Style next = SharedLauncherIcons.Style.OFF;
        if (preset.active(preferences)) {
            if (preferences.getBoolean(DesktopRadiusSettings.ENABLED, false)) {
                next = new SharedLauncherIcons.Style(DesktopRadiusSettings.readDp(preferences), -1);
            } else {
                int percent = preferences.getInt("desktop_icon", -1);
                if (percent >= 0) next = new SharedLauncherIcons.Style(-1f, percent);
            }
        }
        sharedIcons.update(next);
    }
    private StatusBarScale statusScale;
    private StatusIconGeometry iconGeometry;
    private java.util.EnumMap<StatusIconConfig.Kind, Runnable> geometryChanges;
    private boolean pluginOnly;
    private SharedPreferences preferences;
    private final Runnable syncStatusScale = () -> statusScale.read(preferences);
    private final Runnable syncEdges = () -> edges.update(preferences.getInt("left_edge", -1), preferences.getInt("right_edge", -1));
    private final Runnable syncStatusStyle = this::refreshStatusStyle;
    private final Runnable syncStockHeight = this::refreshStockHeight;
    private final Runnable syncStockCorners = this::refreshStockCorners;
    private final Runnable sync = this::refresh;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (prefs, key) -> {
        if (key != null && (key.equals("desktop_icon") || key.equals(DesktopRadiusSettings.ENABLED)
                || key.equals(DesktopRadiusSettings.RADIUS_DP) || key.equals("desktop_unified_fraction"))) {
            if (sharedIcons != null) schedule(syncSharedIcons);
            return;
        }
        if (sharedIcons != null && (key == null || "bound_level".equals(key))) schedule(syncSharedIcons);
        if (AppDensity.relevant(key) || (key != null && key.startsWith("desktop_"))) return;
        if (key == null) {
            if (statusScale != null) {
                schedule(syncStatusScale);
                schedule(syncEdges);
                schedule(syncStatusStyle);
                schedule(syncStockHeight);
                schedule(syncStockCorners);
                for (Runnable change : geometryChanges.values()) schedule(change);
            }
        } else {
            StatusIconConfig.Kind kind = StatusIconConfig.ownerOf(key);
            if (kind != null) {
                if (iconGeometry != null) schedule(kind.style.equals(key) ? syncStatusStyle : geometryChanges.get(kind));
                return;
            }
            switch (key) {
                case StatusBarScale.LEGACY, StatusBarScale.CLOCK, StatusBarScale.ICONS -> {
                    if (statusScale != null) schedule(syncStatusScale);
                    return;
                }
                case "left_edge", "right_edge" -> {
                    if (statusScale != null) schedule(syncEdges);
                    return;
                }
                case "stock_battery_height" -> {
                    if (statusScale != null) schedule(syncStockHeight);
                    return;
                }
                case STOCK_BATTERY_CORNERS -> {
                    if (statusScale != null) schedule(syncStockCorners);
                    return;
                }
                case "material_icons", "stock_battery", "battery" -> {
                    if (iconGeometry != null) {
                        schedule(syncStatusStyle);
                        schedule(geometryChanges.get(StatusIconConfig.Kind.BATTERY));
                    }
                    return;
                }
                case "hide_network_arrows", "compact_status_icons" -> {
                    if (statusScale != null) schedule(syncStatusStyle);
                    return;
                }
            }
        }
        if (GlobalFontScale.KEY.equals(key) || key == null) {
            GlobalFontScale font = fontScale;
            if (font != null) font.schedule();
            if (key != null) return;
        }
        schedule(sync);
    };

    private void schedule(Runnable work) {
        main.removeCallbacks(work);
        main.post(work);
    }

    void onPackageReady(io.github.libxposed.api.XposedModuleInterface.PackageReadyParam param) {
        String pkg = param.getPackageName();
        if ((pkg.equals("com.vivo.moodcube") || pkg.equals("com.bbk.launcher2")) && pkg.equals(Application.getProcessName())) {
            var prefs = module.getRemotePreferences("origin");
            MoodPreset.installWriter(module, param.getClassLoader(), prefs);
            if (pkg.equals("com.bbk.launcher2")) new DesktopCorners(module, param.getClassLoader(), prefs).install();
            return;
        }
        pluginOnly = "com.vivo.systemuiplugin".equals(param.getPackageName()) && param.getPackageName().equals(Application.getProcessName());
        if (!pluginOnly && (!"com.android.systemui".equals(param.getPackageName())
                || !param.getPackageName().equals(Application.getProcessName()))) return;
        Log.i(TAG, "SystemUI module entry " + Application.getProcessName());
        preferences = module.getRemotePreferences("origin");
        if (!pluginOnly) {
            sharedIcons = new SharedLauncherIcons(module, param.getClassLoader());
            statusScale = new StatusBarScale();
            iconGeometry = new StatusIconGeometry();
            geometryChanges = new java.util.EnumMap<>(StatusIconConfig.Kind.class);
            for (StatusIconConfig.Kind kind : StatusIconConfig.Kind.values()) {
                geometryChanges.put(kind, () -> {
                    var geometry = StatusIconConfig.geometry(preferences, kind);
                    if (kind == StatusIconConfig.Kind.OTHER) icons.setOtherGeometry(geometry);
                    else iconGeometry.update(kind, geometry);
                });
            }
        }
        preferences.registerOnSharedPreferenceChangeListener(listener);
        preset.observe(module, main, () -> { refreshSharedIcons(); refresh(); }, app -> {
            if (!pluginOnly) {
                sharedIcons.notifications(app);
                refreshSharedIcons();
                fontScale = new GlobalFontScale(app, preferences);
                fontScale.schedule();
            }
        });
        refresh();
        ClassLoader loader = param.getClassLoader();
        if (pluginOnly) { installTile(loader); return; }
        syncStatusScale.run();
        syncEdges.run();
        syncStatusStyle.run();
        for (Runnable change : geometryChanges.values()) change.run();
        statusScale.install(module, loader);
        iconGeometry.install(module, loader, icons);
        // The music plugin owns its content. Round its host only after inflation.
        iotCorners.install(module, loader);
        try { materialBattery.install(module, loader); } catch (ReflectiveOperationException ex) { Log.w(TAG, "Battery drawing unavailable", ex); }
        edges.install(module, loader);
        indicators.install(module, loader);
        installPluginDiscovery(loader);
        try { icons.install(module, loader); } catch (ReflectiveOperationException ex) { Log.w(TAG, "Material status icons unavailable", ex); }
            // iOS 风格状态栏：默认关闭，开启时接管整条状态栏并与图标重绘互斥
            try {
                if (IosPrefs.flag("ios_status_bar", false)) {
                    new com.aritxonly.myhypermodifier.app.iosbar.IosStatusBar().install(loader);
                }
            } catch (Throwable t) {
                Log.w(TAG, "iOS status bar unavailable", t);
            }
        try {
            Class<?> row = loader.loadClass("com.android.systemui.statusbar.notification.row.NotificationBackgroundView");
            setRadius = row.getDeclaredMethod("setRadius", float.class, float.class);
            module.hook(setRadius).intercept(chain -> {
                View view = (View) chain.getThisObject();
                if (notifications.isEmpty()) Log.i(TAG, "First notification radius callback");
                float top = (Float) chain.getArg(0), bottom = (Float) chain.getArg(1);
                if (!replaying) rememberPair(notifications, view, top, bottom);
                if (notification < 0) return chain.proceed();
                float px = notification * view.getResources().getDisplayMetrics().density;
                return chain.proceed(new Object[]{top == 0 ? 0f : px, bottom == 0 ? 0f : px});
            });
        } catch (ReflectiveOperationException e) { Log.w(TAG, "通知背景入口不可用", e); }
        try {
            Class<?> tile = loader.loadClass("com.android.systemui.plugins.qs.QSTileView");
            for (var constructor : tile.getDeclaredConstructors()) module.hook(constructor).intercept(chain -> {
                Object result = chain.proceed();
                View view = (View) chain.getThisObject();
                ClassLoader child = view.getClass().getClassLoader();
                if (setTileCorner == null && view.getClass().getName().startsWith("com.vivo.systemuiplugin."))
                    installTile(child);
                return result;
            });
        } catch (ReflectiveOperationException e) { Log.w(TAG, "控制中心入口不可用", e); }
    }

    private void installPluginDiscovery(ClassLoader loader) {
        try {
            Class<?> factory = loader.loadClass("com.android.systemui.shared.plugins.PluginInstance$Factory");
            for (Method method : factory.getDeclaredMethods()) {
                Class<?>[] args = method.getParameterTypes();
                if (method.getReturnType() != ClassLoader.class || args.length == 0 ||
                    args[args.length - 1] != android.content.pm.ApplicationInfo.class) continue;
                module.hook(method).intercept(chain -> {
                    Object result = chain.proceed();
                    android.content.pm.ApplicationInfo info = (android.content.pm.ApplicationInfo) chain.getArg(args.length - 1);
                    if (result instanceof ClassLoader && "com.vivo.systemuiplugin".equals(info.packageName))
                        installTile((ClassLoader) result);
                    return result;
                });
            }
        } catch (ReflectiveOperationException ex) { Log.w(TAG, "Plugin factory unavailable", ex); }
    }

    private ClassLoader attempted;
    private synchronized void installTile(ClassLoader loader) {
        if (attempted == loader) return;
        attempted = loader;
        installDetailCorners(loader);
        try {
            Class<?> helper = loader.loadClass("com.vivo.systemuiplugin.systemui.qs.utils.VivoEffectHelper");
            var circle = helper.getDeclaredField("isCircle");
            var owner = helper.getDeclaredField("mView");
            circle.setAccessible(true);
            owner.setAccessible(true);
            updateEffect = helper.getDeclaredMethod("updateFilletClipPath");
            updateEffect.setAccessible(true);
            Method path = helper.getDeclaredMethod("resizePath", float.class, float.class, float.class,
                    float.class, float.class, float.class);
            module.hook(path).intercept(chain -> {
                Object instance = chain.getThisObject();
                if (circle.getBoolean(instance)) return chain.proceed();
                var ref = effectHelpers.get(instance);
                View view = ref == null ? (View) owner.get(instance) : ref.get();
                if (view == null) return chain.proceed();
                if (ref == null) effectHelpers.put(instance, new java.lang.ref.WeakReference<>(view));
                int qs = corners.radius(view);
                if (qs < 0) return chain.proceed();
                float radius = sliderShape.pixels(view, qs);
                float limit = Math.min((float) chain.getArg(2), (float) chain.getArg(3)) * .5f;
                float px = Math.min(radius, Math.max(0, limit));
                return chain.proceed(new Object[]{chain.getArg(0), chain.getArg(1), chain.getArg(2),
                    chain.getArg(3), px, px});
            });
            Log.i(TAG, "Installed MoodCube fillet consumer in " + Application.getProcessName());
        } catch (ReflectiveOperationException ex) { Log.w(TAG, "Effect fillet path unavailable", ex); }
        try {
            Method method = loader.loadClass("com.vivo.systemuiplugin.systemui.qs.tileimpl.os7.QsExtKt")
                    .getDeclaredMethod("setViewG2Corner$default", View.class, float.class);
            module.hook(method).intercept(chain -> {
                View view = (View) chain.getArg(0);
                if (!replaying) tiles.put(view, (Float) chain.getArg(1));
                int qs = corners.radius(view);
                if (qs < 0) return chain.proceed();
                return chain.proceed(new Object[]{view, qs * view.getResources().getDisplayMetrics().density});
            });
            setTileCorner = method;
            Log.i(TAG, "Installed OS7 G2 tile corner hook");
        } catch (ReflectiveOperationException e) { Log.w(TAG, "G2 圆角入口不可用", e); }
    }

    private void installDetailCorners(ClassLoader loader) {
        String pkg = "com.vivo.systemuiplugin.systemui.";
        try {
            sliderShape.install(loader);
            Class<?> bar = loader.loadClass(pkg + "qs.ui.VivoQsSeekBar");
            reloadDetailBar = bar.getDeclaredMethod("onSystemFilletChanged", int.class, int.class);
            installDetailBar(loader.loadClass(pkg + "qs.ui.VivoQsBrightnessDetailSeekBar"), ControlCorner.BRIGHTNESS);
            installDetailBar(loader.loadClass(pkg + "qs.volume.seekbar.VivoQsVolumeDetailSeekBar"), ControlCorner.VOLUME);
        } catch (ReflectiveOperationException e) { Log.w(TAG, "Detail slider radius", e); }
        try {
            Class<?> applier = loader.loadClass(pkg + "qs.utils.effect.BlurEffectApplier");
            Method blur = applier.getDeclaredMethod("applyBlurBg", View.class,
                    loader.loadClass(pkg + "qs.utils.effect.state.EffectSystemStateManager"),
                    boolean.class, boolean.class, loader.loadClass(pkg + "qs.ui.VivoThreeLayerMaterialParams"), float.class);
            module.hook(blur).intercept(chain -> {
                View view = (View) chain.getArg(0);
                if (!(boolean) chain.getArg(3)) return chain.proceed();
                int radius = corners.detailRadius(view);
                if (radius < 0) return chain.proceed();
                return chain.proceed(new Object[]{view, chain.getArg(1), chain.getArg(2), chain.getArg(3),
                        chain.getArg(4), sliderShape.pixels(view, radius)});
            });
        } catch (ReflectiveOperationException e) { Log.w(TAG, "Detail material radius", e); }
        try {
            Class<?> focus = loader.loadClass(pkg + "vivoqscenter.view.VivoFocusDetailItemView");
            focusSize = focus.getDeclaredMethod("updateSize", float.class, float.class, float.class, float.class, int.class);
            focusSize.setAccessible(true);
            module.hook(focusSize).intercept(chain -> {
                View view = (View) chain.getThisObject();
                FocusBounds bounds = focusBounds.get(view);
                if (bounds == null) {
                    bounds = new FocusBounds();
                    focusBounds.put(view, bounds);
                }
                bounds.left = (float) chain.getArg(0);
                bounds.top = (float) chain.getArg(1);
                bounds.right = (float) chain.getArg(2);
                bounds.bottom = (float) chain.getArg(3);
                bounds.stock = (int) chain.getArg(4);
                int radius = corners.effective(ControlCorner.TILE);
                if (radius < 0) return chain.proceed();
                return chain.proceed(new Object[]{bounds.left, bounds.top, bounds.right, bounds.bottom,
                        Math.round(radius * view.getResources().getDisplayMetrics().density)});
            });
            Method outline = loader.loadClass(focus.getName() + "$11").getDeclaredMethod("getOutline",
                    View.class, android.graphics.Outline.class);
            module.hook(outline).intercept(chain -> {
                Object result = chain.proceed();
                int radius = corners.effective(ControlCorner.TILE);
                if (radius >= 0) {
                    View view = (View) chain.getArg(0);
                    ((android.graphics.Outline) chain.getArg(1)).setRoundRect(0, 0, view.getWidth(), view.getHeight(),
                            radius * view.getResources().getDisplayMetrics().density);
                }
                return result;
            });
        } catch (ReflectiveOperationException e) { Log.w(TAG, "Focus selection radius", e); }
    }

    private void installDetailBar(Class<?> type, ControlCorner group) throws ReflectiveOperationException {
        module.hook(type.getDeclaredMethod("loadRealRadius")).intercept(chain -> {
            View bar = (View) chain.getThisObject();
            if (!detailBars.containsKey(bar)) detailBars.put(bar, group);
            int radius = corners.effective(group);
            if (radius < 0) return chain.proceed();
            return Math.round(sliderShape.pixels(bar, radius));
        });
    }

    private static void rememberPair(Map<View,float[]> map, View view, float x, float y) {
        float[] pair = map.get(view);
        if (pair == null) map.put(view, new float[]{x, y});
        else { pair[0] = x; pair[1] = y; }
    }
    private StatusIconConfig.Style batteryStyle;

    private void refreshStockHeight() {
        int height = batteryStyle == StatusIconConfig.Style.SYSTEM ? preferences.getInt("stock_battery_height", 95) : 100;
        materialBattery.setStockHeightPercent(height);
    }

    private void refreshStockCorners() {
        int percent = batteryStyle == StatusIconConfig.Style.SYSTEM ? preferences.getInt(STOCK_BATTERY_CORNERS, DEFAULT_STOCK_BATTERY_CORNERS) : 0;
        materialBattery.setStockCornerPercent(percent);
    }

    private void refreshStatusStyle() {
        StatusIconConfig.Style wifi = StatusIconConfig.style(preferences, StatusIconConfig.Kind.WIFI);
        StatusIconConfig.Style mobile = StatusIconConfig.style(preferences, StatusIconConfig.Kind.MOBILE);
        StatusIconConfig.Style other = StatusIconConfig.style(preferences, StatusIconConfig.Kind.OTHER);
        icons.setStyles(wifi, mobile, other);
        iconGeometry.setWifiRedraw(wifi == StatusIconConfig.Style.COLOR_REDRAW);
        iconGeometry.setMobileRedraw(mobile == StatusIconConfig.Style.VIVO_REDRAW);
        StatusIconConfig.Style nextBattery = StatusIconConfig.style(preferences, StatusIconConfig.Kind.BATTERY);
        if (batteryStyle != nextBattery) {
            batteryStyle = nextBattery;
            materialBattery.setStyle(nextBattery);
            refreshStockHeight();
            refreshStockCorners();
        }
        boolean themed = wifi != StatusIconConfig.Style.SYSTEM || mobile != StatusIconConfig.Style.SYSTEM
                || other != StatusIconConfig.Style.SYSTEM || nextBattery != StatusIconConfig.Style.SYSTEM;
        boolean defaultCompact = mobile.prefersCompactSpacing() || other.prefersCompactSpacing()
                || nextBattery.prefersCompactSpacing() || StatusIconConfig.wifiPrefersCompactSpacing(preferences, wifi);
        indicators.update(preferences.getBoolean("hide_network_arrows", false),
                themed && preferences.getBoolean("compact_status_icons", defaultCompact), mobile == StatusIconConfig.Style.VIVO_REDRAW);
    }

    private void refresh() {
        boolean active = preset.active(preferences);
        int changedCorners = corners.read(preferences, active);
        if (!pluginOnly && changedCorners != 0) {
            
            iotCorners.update(corners.effective(ControlCorner.IOT));
        }
        int nextRow = active ? preferences.getInt("notification", -1) : -1;
        replaying = true;
        try {
            if (nextRow != notification) {
                notification = nextRow;
                for (var entry : notifications.entrySet())
                    setRadius.invoke(entry.getKey(), entry.getValue()[0], entry.getValue()[1]);
            }
            if (changedCorners != 0) {
                for (var entry : detailBars.entrySet()) {
                    if (corners.changed(entry.getValue(), changedCorners))
                        reloadDetailBar.invoke(entry.getKey(), 0, 0);
                }
                for (var entry : focusBounds.entrySet()) {
                    View view = entry.getKey();
                    if (!corners.changed(view, changedCorners)) continue;
                    FocusBounds b = entry.getValue();
                    focusSize.invoke(view, b.left, b.top, b.right, b.bottom, b.stock);
                }
                for (var entry : effectHelpers.entrySet()) {
                    View view = entry.getValue().get();
                    if (view != null && corners.changed(view, changedCorners)) {
                        updateEffect.invoke(entry.getKey());
                        view.invalidateOutline();
                    }
                }
                for (var entry : tiles.entrySet()) {
                    if (corners.changed(entry.getKey(), changedCorners)) setTileCorner.invoke(null, entry.getKey(), entry.getValue());
                }
            }
        } catch (ReflectiveOperationException e) { Log.w(TAG, "设置刷新失败", e); }
        finally { replaying = false; }
    }
}
