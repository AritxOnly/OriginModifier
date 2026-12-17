package com.aritxonly.myhypermodifier;

import android.graphics.Bitmap;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.BitmapShader;
import android.graphics.Shader;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.Log;
import android.util.LruCache;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.AbstractMap;
import java.util.Map;
import java.util.Set;
import io.github.libxposed.api.XposedModule;

/** PD2419 Launcher composes an app's pixels and mask before binding the resulting drawable. */
final class DesktopIconMasks {
    private static final String TAG = "OriginModifier";
    private volatile Masks active;
    private final XposedModule module;
    private final ClassLoader loader;
    final LauncherSymbols symbols;
    private boolean installed;
    private volatile boolean openScalingChecked;
    private Method smoothCorners;
    private float expansion = Float.NaN;
    private Method globalCompose;
    private boolean templateScalingChecked;
    private boolean scaledTemplatesInstalled;
    private final ThreadLocal<TemplateScale> scaling = new ThreadLocal<>();
    private record Composition(Masks masks, boolean open) {}
    private final ThreadLocal<Composition> composing = new ThreadLocal<>();

    DesktopIconMasks(XposedModule module, ClassLoader loader, LauncherSymbols symbols) {
        this.module = module;
        this.loader = loader;
        this.symbols = symbols;
    }

    void setPercent(int percent) {
        percent = Math.min(50, percent);
        if (percent < 0) {
            active = null;
            return;
        }
        ensureInstalled();
        if (smoothCorners != null && (active == null || active.percent != percent)) {
            active = new Masks(percent, smoothCorners);
        }
    }

    void setRadiusPx(float geometricPx) {
        if (!(geometricPx >= 0) || !Float.isFinite(geometricPx)) {
            active = null;
            return;
        }
        ensureInstalled();
        if (!Float.isFinite(expansion)) {
            active = null;
        } else if (active == null || active.absolutePx != geometricPx) {
            if (globalCompose != null && !templateScalingChecked) {
                templateScalingChecked = true;
                installTemplateScaling(globalCompose);
            }
            active = new Masks(geometricPx, expansion, smoothCorners);
        }
    }

    boolean unifiedAvailable() {
        ensureInstalled();
        return smoothCorners != null && Float.isFinite(expansion);
    }

    Path unifiedPath(float left, float top, float right, float bottom) {
        Masks masks = activeMasks();
        return masks == null || !masks.absolute() ? null : masks.launcherPath(left, top, right, bottom);
    }

    float launcherCurveRadius(float geometricPx) {
        return Float.isFinite(expansion) ? geometricPx / expansion : geometricPx;
    }

    private void ensureInstalled() {
        if (installed) return;
        installed = true;
        try {
            Class<?> curves = loader.loadClass("com.bbk.launcher2.launcherCommon.util.v1");
            smoothCorners = findSmoothCorners(curves);
            try {
                float factor = curves.getField("a").getFloat(null);
                if (Float.isFinite(factor) && factor > 0f) expansion = factor;
            } catch (ReflectiveOperationException e) { HookReport.warn("Launcher corner expansion unavailable", e); }
            install();
        } catch (ReflectiveOperationException | LinkageError ex) {
            HookReport.failed("桌面图标合成", ex);
            HookReport.warn("Launcher smooth icon contour unavailable", ex);
        }
    }

    static Method findSmoothCorners(Class<?> type) throws NoSuchMethodException {
        Method method = type.getMethod("b", float.class, float.class, float.class,
                float.class, float.class, Path.class);
        if (!Modifier.isStatic(method.getModifiers()) || method.getReturnType() != Path.class) {
            throw new NoSuchMethodException(type.getName() + ".b does not create a smooth icon path");
        }
        return method;
    }

    private Masks activeMasks() {
        Masks masks = active;
        return masks != null && !masks.failed ? masks : null;
    }

    private void install() {
        ThemeIconSource desktopItems = ThemeIconSource.install(module, loader, this::activeMasks);
        try {
            // Keep the original adapter for stock dimensions, morph animations and Launcher
            // versions that expose this entry point without the PD2419 mask compositor.
            Method ratio = loader.loadClass(symbols.name("o3.b0", "n3.b0")).getDeclaredMethod("c",
                    int.class, int.class, boolean.class, int.class, int.class);
            module.hook(ratio).intercept(chain -> {
                Masks masks = activeMasks();
                if (masks == null || masks.absolute() || (boolean) chain.getArg(2)
                        || (int) chain.getArg(3) != 1 || (int) chain.getArg(4) != 1) return chain.proceed();
                return masks.percent / 100f;
            });
        } catch (ReflectiveOperationException ex) { HookReport.warn("Launcher icon ratio unavailable", ex); }

        // The compositor is also called for folder previews and rectangular morph states.
        // Its recursive calls may target a different item on the same worker.
        try {
            Class<?> appInfo = loader.loadClass(symbols.name("w3.c", "v3.c"));
            Class<?> item = loader.loadClass("com.bbk.launcher2.launcherCommon.mode.e");
            Method compose = loader.loadClass(symbols.name("y3.b", "x3.b")).getDeclaredMethod("r", Bitmap.class, int.class,
                    int.class, boolean.class, boolean.class, boolean.class, int.class, int.class, int.class,
                    String.class, String.class, boolean.class, boolean.class, int.class, item,
                    boolean.class, boolean.class, boolean.class, boolean.class, int.class);
            module.hook(compose).intercept(chain -> {
                Masks masks = activeMasks();
                if (masks == null) return chain.proceed();
                HookReport.hit("桌面图标合成");
                Composition previous = composing.get();
                // MorphState 3 is 1x1. Layout 6 is Simple Launcher.
                Object info = chain.getArg(14);
                Composition next = null;
                if ((int) chain.getArg(1) == 3 && (int) chain.getArg(6) != 6 && appInfo.isInstance(info)) {
                    int style = (int) chain.getArg(8);
                    // v9.h.n0(int) identifies the four presets that draw the scaled artwork directly.
                    boolean open = style == 3 || style == 4 || style == 6 || style == 8;
                    if (masks.absolute()) {
                        if (desktopItems != null && desktopItems.applies(info)) {
                            next = open && !masks.isSquare() ? masks.open : masks.standard;
                        }
                    } else {
                        next = open && !masks.isSquare() && desktopItems != null && desktopItems.applies(info)
                                ? masks.open : masks.standard;
                    }
                    // Standard presets never need to deoptimize the large app-icon compositor.
                    if (next != null && next.open && !openScalingChecked) installOpenScaling(compose);
                }
                if (previous == next) return chain.proceed();
                composing.set(next);
                try { return chain.proceed(); }
                finally {
                    if (previous == null) composing.remove();
                    else composing.set(previous);
                }
            });
            HookReport.installed("桌面图标合成");
        } catch (ReflectiveOperationException | RuntimeException ex) {
            HookReport.failed("桌面图标合成", ex);
            HookReport.warn("Launcher app icon compositor unavailable", ex);
            return;
        }
        try {
            // IconClipUtils has already measured/cropped the source. Override only the destination path.
            Method clip = loader.loadClass("com.bbk.launcher2.util.l").getDeclaredMethod("b",
                    Bitmap.class, int.class, int.class, int.class, Path.class);
            module.hook(clip).intercept(chain -> {
                Masks masks = activeMasks();
                if (!composing(masks)) return chain.proceed();
                int size = (int) chain.getArg(3);
                if (size <= 0) return chain.proceed();
                Path path = masks.launcherPath(0, 0, size, size);
                if (path == null) return chain.proceed();
                return chain.proceed(new Object[]{chain.getArg(0), chain.getArg(1), chain.getArg(2),
                        size, path});
            });
        } catch (ReflectiveOperationException ex) { HookReport.warn("Launcher fill-cell mask unavailable", ex); }
        try {
            // Serialized theme paths include asymmetric padding for labels. Cell layouts may return
            // a shared, cached circle here even when the radius adapter returned a different ratio.
            Method vectorMask = loader.loadClass(symbols.name("y3.c", "x3.c")).getDeclaredMethod("p1", loader.loadClass(symbols.name("t8.a", "s8.a")));
            module.hook(vectorMask).intercept(chain -> {
                Path stock = (Path) chain.proceed();
                Masks masks = activeMasks();
                if (!composing(masks) || stock == null || stock.isEmpty()) return stock;
                RectF bounds = new RectF();
                stock.computeBounds(bounds, true);
                if (bounds.isEmpty()) return stock;
                Path path = masks.launcherPath(bounds.left, bounds.top, bounds.right, bounds.bottom);
                return path == null ? stock : path;
            });
        } catch (ReflectiveOperationException ex) { HookReport.warn("Launcher vector mask unavailable", ex); }
        try {
            // createGlobalThemeScaleBitmap reads the alpha template and a separate colored
            // backdrop. It draws the latter behind SRC_IN artwork, so both contours matter.
            Method caller = loader.loadClass(symbols.name("y3.b", "x3.b")).getDeclaredMethod("k", int.class, int.class, int.class,
                    int.class, int.class, boolean.class, Bitmap.class, Bitmap.class,
                    int.class, int.class, int.class, int.class, int.class);
            Class<?> sources = loader.loadClass(symbols.name("y3.c", "x3.c"));
            Method themedMasks = sources.getDeclaredMethod("a0");
            Method themedBackdrops = sources.getDeclaredMethod("p");
            globalCompose = caller;
            wrapTemplates(module, themedMasks, false);
            wrapTemplates(module, themedBackdrops, true);
            // Both getters are single field reads. Deoptimize only their one AOT caller.
            if (!module.deoptimize(caller)) Log.w(TAG, "Launcher PNG mask lookup may be inlined");
        } catch (ReflectiveOperationException ex) { HookReport.warn("Launcher theme PNG masks unavailable", ex); }
    }

    private boolean composing(Masks masks) {
        if (masks == null) return false;
        Composition scope = composing.get();
        return scope != null && scope.masks == masks;
    }

    private synchronized void installOpenScaling(Method compose) {
        if (openScalingChecked) return;
        try {
            Method scale = compose.getDeclaringClass().getDeclaredMethod("y", Bitmap.class, float.class);
            module.hook(scale).intercept(chain -> {
                Bitmap scaled = (Bitmap) chain.proceed();
                Masks masks = activeMasks();
                if (masks == null || masks.isSquare()) return scaled;
                Composition scope = composing.get();
                if (scope == null || !scope.open || scope.masks != masks) return scaled;
                return masks.clipOpenArtwork((Bitmap) chain.getArg(0), scaled);
            });
            // y delegates to one static scaler. Its other caller k only runs for morphState != 3.
            if (!module.deoptimize(compose)) Log.w(TAG, "Launcher open icon scaling may be inlined");
        } catch (ReflectiveOperationException ex) { HookReport.warn("Launcher open icon scaling unavailable", ex); }
        finally { openScalingChecked = true; }
    }

    private static final class TemplateScale {
        Bitmap mask, backdrop;
    }

    private void installTemplateScaling(Method globalCompose) {
        try {
            Method scale = loader.loadClass(symbols.name("g4.l", "f4.l")).getDeclaredMethod("c", Bitmap.class, int.class, int.class);
            module.hook(globalCompose).intercept(chain -> {
                Masks masks = activeMasks();
                if (masks == null || !masks.absolute() || !composing(masks)) return chain.proceed();
                TemplateScale outer = scaling.get();
                scaling.set(new TemplateScale());
                try { return chain.proceed(); }
                finally { if (outer == null) scaling.remove(); else scaling.set(outer); }
            });
            module.hook(scale).intercept(chain -> {
                Masks masks = activeMasks();
                if (masks == null || !masks.absolute()) return chain.proceed();
                TemplateScale targets = scaling.get();
                if (targets == null) return chain.proceed();
                Bitmap raw = (Bitmap) chain.getArg(0);
                if (raw == null || (raw != targets.mask && raw != targets.backdrop)) return chain.proceed();
                int width = (int) chain.getArg(1), height = (int) chain.getArg(2);
                if (width <= 0 || height <= 0) return chain.proceed();
                boolean backdrop = raw != targets.mask;
                if (backdrop) targets.backdrop = null; else targets.mask = null;
                Bitmap custom = masks.themeMask(raw, backdrop, Math.min(width, height), true);
                if (custom == raw) return chain.proceed();
                return chain.proceed(new Object[]{custom, width, height});
            });
            scaledTemplatesInstalled = true;
        } catch (ReflectiveOperationException e) { HookReport.warn("Launcher template scaler unavailable", e); }
    }

    private void wrapTemplates(XposedModule module, Method getter, boolean backdrop) {
        module.hook(getter).intercept(chain -> {
            Object stock = chain.proceed();
            Masks masks = activeMasks();
            if (!composing(masks) || !(stock instanceof Map<?, ?> map)) return stock;
            if (masks.absolute()) {
                TemplateScale targets = scaling.get();
                return scaledTemplatesInstalled && targets != null ? masks.forTheme(map, backdrop, targets) : stock;
            }
            return masks.forTheme(map, backdrop);
        });
    }

    static final class Masks {
        final int percent;
        final float absolutePx;
        final float expansion;
        boolean absolute() { return percent < 0; }
        boolean isSquare() { return absolute() ? absolutePx == 0 : percent == 0; }
        private final Composition standard = new Composition(this, false);
        private final Composition open = new Composition(this, true);
        private final Method smoothCorners;
        private volatile boolean failed;
        private record Contour(float left, float top, float right, float bottom, float radius, Path path) {}
        private volatile Contour[] contours = {};
        private static final class OpenClip {
            static final Paint INTERSECT = new Paint(0);
            static { INTERSECT.setBlendMode(BlendMode.DST_IN); }
            final Path contour;
            final Bitmap coverage;

            OpenClip(Path contour, int size) {
                this.contour = contour;
                // Skia treats an ALPHA_8 bitmap as paint coverage, which leaves zero-alpha
                // samples untouched. DST_IN needs the stored alpha as an image source.
                coverage = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                coverage.setDensity(Bitmap.DENSITY_NONE);
                new Canvas(coverage).drawPath(contour, new Paint(Paint.ANTI_ALIAS_FLAG));
            }
        }
        private volatile OpenClip lastOpenClip;
        // One bounded cache per active percentage. Theme and density changes provide new source bitmaps.
        private record CachedMask(int generation, Bitmap bitmap, int bytes, boolean backdrop, float displayedSide, boolean canvasSide) {}
        private final LruCache<Bitmap, CachedMask> pngs = new LruCache<>(2 * 1024 * 1024) {
            @Override protected int sizeOf(Bitmap source, CachedMask mask) {
                return mask.bytes;
            }
        };

        Masks(int percent, Method smoothCorners) {
            this.percent = percent;
            this.absolutePx = -1f;
            this.expansion = 1f;
            this.smoothCorners = smoothCorners;
        }

        Masks(float absolutePx, float expansion, Method smoothCorners) {
            this.percent = -1;
            this.absolutePx = absolutePx;
            this.expansion = expansion;
            this.smoothCorners = smoothCorners;
        }

        Path launcherPath(float left, float top, float right, float bottom) {
            Path path = contour(left, top, right, bottom);
            // The launcher can offset, reset or otherwise edit the result.
            return path == null ? null : new Path(path);
        }

        Bitmap clipOpenArtwork(Bitmap input, Bitmap scaled) {
            // g4.l.w normally returns a disposable, scaled ARGB image. Its error path can
            // return the input. Leave that and alternate scaler results owned by other callers alone.
            if (isSquare() || scaled == null || scaled == input || scaled.isRecycled()
                    || !scaled.isMutable() || scaled.getConfig() != Bitmap.Config.ARGB_8888
                    || scaled.getWidth() != scaled.getHeight()) return scaled;
            Path path = contour(0, 0, scaled.getWidth(), scaled.getHeight());
            if (path == null) return scaled;
            OpenClip clip = lastOpenClip;
            if (clip == null || clip.contour != path) {
                clip = new OpenClip(path, scaled.getWidth());
                if (clip.coverage.getAllocationByteCount() <= 1024 * 1024) lastOpenClip = clip;
            }
            // Keep artwork placement, interior alpha and original padding in bitmap coordinates.
            // Launcher draws badges/labels after placing this bitmap and owns its recycling.
            if (!scaled.hasAlpha()) scaled.setHasAlpha(true);
            new Canvas(scaled).drawBitmap(clip.coverage, 0f, 0f, OpenClip.INTERSECT);
            return scaled;
        }

        private Path contour(float left, float top, float right, float bottom) {
            return contour(left, top, right, bottom, absolutePx);
        }

        private Path contour(float left, float top, float right, float bottom, float geometricPx) {
            if (failed || !(right > left && bottom > top)
                    || !Float.isFinite(right - left) || !Float.isFinite(bottom - top)) return null;
            float side = Math.min(right - left, bottom - top);
            float radius = absolute() ? Math.min(geometricPx, side / 2f) / expansion : side * percent / 100f;
            if (!(radius >= 0) || !Float.isFinite(radius)) return null;
            Path cached = lookup(left, top, right, bottom, radius);
            return cached != null ? cached : createContour(left, top, right, bottom, radius);
        }

        private Path lookup(float left, float top, float right, float bottom, float radius) {
            for (Contour entry : contours) {
                if (entry.left == left && entry.top == top && entry.right == right && entry.bottom == bottom
                        && entry.radius == radius) return entry.path;
            }
            return null;
        }

        // Only misses allocate and lock. The launcher may request one source with different on-screen sizes.
        private synchronized Path createContour(float left, float top, float right, float bottom, float radius) {
            Path cached = lookup(left, top, right, bottom, radius);
            if (cached != null) return cached;
            Path path;
            if (radius == 0) {
                path = new Path();
                path.addRect(left, top, right, bottom, Path.Direction.CW);
            } else if (percent == 50) {
                path = new Path();
                path.addCircle(left + (right - left) / 2f, top + (bottom - top) / 2f, radius, Path.Direction.CW);
            } else {
                if (smoothCorners == null || failed) return null;
                try {
                    // Launcher supplies null for a new private path in IconClipUtils.
                    path = (Path) smoothCorners.invoke(null, left, top, right, bottom, radius, null);
                } catch (ReflectiveOperationException | LinkageError ex) {
                    if (ex instanceof InvocationTargetException wrapper && wrapper.getCause() instanceof Error error
                            && !(error instanceof LinkageError)) throw error;
                    failed = true;
                    HookReport.failed("桌面图标合成", ex);
                    HookReport.warn("Launcher smooth icon contour failed", ex);
                    return null;
                }
                if (path == null || path.isEmpty()) {
                    failed = true;
                    return null;
                }
            }
            Contour[] previous = contours;
            Contour[] next = new Contour[Math.min(12, previous.length + 1)];
            System.arraycopy(previous, 0, next, 1, next.length - 1);
            next[0] = new Contour(left, top, right, bottom, radius, path);
            contours = next;
            return path;
        }

        Map<?, ?> forTheme(Map<?, ?> stock, boolean backdrop) {
            return forTheme(stock, backdrop, null);
        }
        private Map<?, ?> forTheme(Map<?, ?> stock, boolean backdrop, TemplateScale targets) {
            // Leave the Launcher's shared map intact for concurrent widget and multi-cell generation.
            return new AbstractMap<Object, Object>() {
                @Override public Object get(Object key) {
                    Object value = stock.get(key);
                    if (!(value instanceof Bitmap bitmap)) return value;
                    if (targets == null) return themeMask(bitmap, backdrop);
                    if (backdrop) targets.backdrop = bitmap; else targets.mask = bitmap;
                    return bitmap;
                }

                @SuppressWarnings({"unchecked", "rawtypes"})
                @Override public Set<Entry<Object, Object>> entrySet() { return (Set) stock.entrySet(); }
            };
        }

        Bitmap themeMask(Bitmap source, boolean backdrop) {
            return themeMask(source, backdrop, 0f, false);
        }

        // Engine templates map their visible alpha frame to the on-screen icon. k() scales the
        // complete padded PNG canvas, with separate destinations for mask and backdrop.
        Bitmap themeMask(Bitmap source, boolean backdrop, float displayedSide, boolean canvasSide) {
            if (failed || (percent != 0 && percent != 50 && smoothCorners == null)
                    || source.isRecycled() || source.getConfig() == Bitmap.Config.HARDWARE) return source;
            int generation = source.getGenerationId();
            CachedMask cached = pngs.get(source);
            if (cached != null && cached.generation == generation && cached.backdrop == backdrop && cached.displayedSide == displayedSide && cached.canvasSide == canvasSide && !cached.bitmap.isRecycled()) return cached.bitmap;
            // Scan the small theme template only on cache miss. Themed artwork itself is never scanned.
            int width = source.getWidth(), height = source.getHeight();
            int left = width, top = height, right = 0, bottom = 0;
            int solid = backdrop ? source.getPixel(width / 2, height / 2) : 0;
            boolean uniform = (solid >>> 24) == 255;
            int[] row = new int[width];
            for (int y = 0; y < height; y++) {
                source.getPixels(row, 0, width, 0, y, width, 1);
                int previousAlpha = 0;
                boolean falling = false;
                for (int x = 0; x < width; x++) {
                    int pixel = row[x];
                    int alpha = pixel >>> 24;
                    if (uniform) {
                        // A solid rounded plate has one continuous alpha span in each row.
                        // Keep transparent details and multiple colored regions in textured plates.
                        if (alpha < previousAlpha) falling = true;
                        if ((falling && alpha > previousAlpha)
                                || (alpha > 0 && pixel != solid && !matchesSolidEdge(pixel, alpha, solid))) {
                            uniform = false;
                        }
                        previousAlpha = alpha;
                    }
                    if (alpha == 0) continue;
                    left = Math.min(left, x);
                    right = Math.max(right, x + 1);
                    top = Math.min(top, y);
                    bottom = y + 1;
                }
            }
            if (right <= left || bottom <= top) return source;
            float sourceRadius = absolutePx;
            if (absolute() && displayedSide > 0f) {
                float sourceSide = canvasSide ? Math.min(width, height) : Math.min(right - left, bottom - top);
                sourceRadius = absolutePx * sourceSide / displayedSide;
            }
            Path path = contour(left, top, right, bottom, sourceRadius);
            if (path == null) return source;
            Bitmap mask = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            mask.setDensity(source.getDensity());
            Canvas canvas = new Canvas(mask);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            if (uniform) paint.setColor(solid);
            else if (backdrop) paint.setShader(new BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            canvas.drawPath(path, paint);
            pngs.put(source, new CachedMask(generation, mask, source.getAllocationByteCount() + mask.getAllocationByteCount(), backdrop, displayedSide, canvasSide));
            return mask;
        }

        private static boolean matchesSolidEdge(int pixel, int alpha, int solid) {
            // PNG edge pixels can differ by a couple of levels after premultiplied-alpha rounding.
            if (alpha == 255) return false;
            for (int shift = 0; shift <= 16; shift += 8) {
                int difference = ((pixel >> shift) & 255) - ((solid >> shift) & 255);
                if (Math.abs(difference) * alpha > 2 * 255) return false;
            }
            return true;
        }
    }
}
