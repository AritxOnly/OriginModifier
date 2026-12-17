package com.aritxonly.myhypermodifier;

import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.PackageItemInfo;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Field;

/** Public app-identity icon paths in processes selected by the user in LSPosed. */
final class PackageIconShape {
    static final String ENABLED = "desktop_system_icon_shape";
    private record Size(int width, int height, float radius, int percent) {}
    private final LruCache<Size, Path> paths = new LruCache<>(32);
    private final MoodPreset preset = new MoodPreset();
    private volatile DesktopRadiusSettings style = DesktopRadiusSettings.STOCK;
    // RemotePreferences holds its listeners weakly.
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (prefs, key) -> refresh(prefs);

    void install(XposedModule module, ClassLoader loader, SharedPreferences prefs) {
        Handler main = new Handler(Looper.getMainLooper());
        preset.observe(module, main, () -> refresh(prefs));
        prefs.registerOnSharedPreferenceChangeListener(listener);
        refresh(prefs);
        try {
            // Keep AdaptiveIconDrawable and its foreground, background and monochrome layers intact.
            // LSPosed host hook. The catch below isolates ROMs that hide or remove this field.
            @android.annotation.SuppressLint("BlockedPrivateApi")
            Field local = AdaptiveIconDrawable.class.getDeclaredField("mMaskScaleOnly");
            Field placed = AdaptiveIconDrawable.class.getDeclaredField("mMask");
            local.setAccessible(true);
            placed.setAccessible(true);
            module.hook(AdaptiveIconDrawable.class.getDeclaredMethod("updateMaskBoundsInternal", Rect.class))
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        Rect b = (Rect) chain.getArg(0);
                        Path mask = path(b);
                        if (mask != null) {
                            ((Path) local.get(chain.getThisObject())).set(mask);
                            mask.offset(b.left, b.top, (Path) placed.get(chain.getThisObject()));
                        }
                        return result;
                    });
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.w("OriginModifier", "Adaptive icon mask unavailable", e);
        }
        try {
            Class<?> pm = loader.loadClass("android.app.ApplicationPackageManager");
            module.hook(pm.getDeclaredMethod("loadUnbadgedItemIcon", PackageItemInfo.class, ApplicationInfo.class))
                    .intercept(chain -> {
                        Drawable stock = (Drawable) chain.proceed();
                        Object item = chain.getArg(0);
                        return item instanceof ApplicationInfo || item instanceof ActivityInfo ? legacy(stock) : stock;
                    });
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.w("OriginModifier", "PackageManager icon hook unavailable", e);
        }
        try {
            module.hook(LauncherActivityInfo.class.getDeclaredMethod("getIcon", int.class))
                    .intercept(chain -> legacy((Drawable) chain.proceed()));
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.w("OriginModifier", "LauncherApps icon hook unavailable", e);
        }
    }

    private void refresh(SharedPreferences prefs) {
        style = DesktopRadiusSettings.read(prefs, prefs.getBoolean(ENABLED, false) && preset.active(prefs));
    }

    private Drawable legacy(Drawable original) {
        if (original == null || original instanceof AdaptiveIconDrawable || original instanceof LegacyIcon
                || !active(style)) return original;
        Drawable.ConstantState state = original.getConstantState();
        return new LegacyIcon(state == null ? original : state.newDrawable().mutate());
    }

    private static boolean active(DesktopRadiusSettings value) {
        return value.unifiedDp() >= 0 || value.iconPercent() >= 0;
    }

    private Path path(Rect bounds) {
        DesktopRadiusSettings value = style;
        int w = bounds.width(), h = bounds.height();
        if (!active(value) || w <= 0 || h <= 0) return null;
        Size key = new Size(w, h, value.radiusPx(Resources.getSystem().getDisplayMetrics().density),
                value.iconPercent());
        Path result = paths.get(key);
        if (result == null) {
            result = contour(w, h, key.radius, key.percent);
            paths.put(key, result);
        }
        return result;
    }

    // BBKLauncher2 17.0 uses a superellipse at each corner (v1.b). Only cache misses build a path.
    static float cornerExponent(float extent, float half) {
        return Math.max(2.1f, 3f - (int)(Math.max(0f, extent / half - 1f) * 100) * 0.025f);
    }

    static Path contour(int w, int h, float radius, int percent) {
        float half = Math.min(w, h) / 2f;
        Path path = new Path();
        if (percent == 50) {
            path.addCircle(w / 2f, h / 2f, half, Path.Direction.CW);
            return path;
        }
        float extent = radius >= 0 ? Math.min(half, radius)
                : Math.min(50, percent) / 100f * (2 * half) * 1.4f;
        if (extent <= 0) {
            path.addRect(0, 0, w, h, Path.Direction.CW);
            return path;
        }
        float exponent = cornerExponent(extent, half);
        float r = Math.min(extent, half);
        path.moveTo(0, r);
        for (int corner = 0; corner < 4; corner++) {
            boolean right = corner == 1 || corner == 2;
            boolean bottom = corner >= 2;
            float cx = right ? w - r : r, cy = bottom ? h - r : r;
            for (int step = 0; step <= 90; step += 3) {
                double angle = Math.toRadians((corner & 1) == 0 ? step : 90 - step);
                float dx = r * (float) Math.pow(Math.cos(angle), 2 / exponent);
                float dy = r * (float) Math.pow(Math.sin(angle), 2 / exponent);
                path.lineTo(cx + (right ? dx : -dx), cy + (bottom ? dy : -dy));
            }
        }
        path.close();
        return path;
    }

    private final class LegacyIcon extends DrawableWrapper {
        private final Path positioned = new Path();
        LegacyIcon(Drawable original) { super(original); }

        @Override public void draw(Canvas canvas) {
            Rect b = getBounds();
            Path mask = path(b);
            if (mask == null) {
                super.draw(canvas);
                return;
            }
            mask.offset(b.left, b.top, positioned);
            int save = canvas.save();
            canvas.clipPath(positioned);
            try { super.draw(canvas); } finally { canvas.restoreToCount(save); }
        }

        @Override public ConstantState getConstantState() {
            ConstantState child = getDrawable().getConstantState();
            if (child == null) return null;
            return new ConstantState() {
                @Override public Drawable newDrawable() { return new LegacyIcon(child.newDrawable()); }
                @Override public Drawable newDrawable(Resources res) { return new LegacyIcon(child.newDrawable(res)); }
                @Override public int getChangingConfigurations() { return child.getChangingConfigurations(); }
            };
        }
    }
}
