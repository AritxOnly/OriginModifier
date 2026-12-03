package com.aritxonly.myhypermodifier;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.Log;
import android.view.View;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/** PD2419's folder plate rasterizer, cover material and widget/quick-card clipping stages. */
final class LauncherSurfaceCorners {
    private static final String LAUNCHER = "com.bbk.launcher2.";
    private final XposedModule module;
    private final ClassLoader loader;
    private final DesktopIconMasks masks;
    private volatile float radius = -1;
    // Configuration and outline callbacks belong to the UI thread. Values must not own their keys.
    private final WeakHashMap<View, OutlineState> outlines = new WeakHashMap<>();
    private final WidgetLayouts widgets = new WidgetLayouts();
    private final WeakHashMap<View, Drawable> shades = new WeakHashMap<>();
    private final WeakHashMap<View, Boolean> suggestions = new WeakHashMap<>();
    private final WeakHashMap<View, Rect> blurRects = new WeakHashMap<>();
    private final ThreadLocal<Boolean> folderRaster = new ThreadLocal<>();
    private Method suggestRefresh, blurApply, publishWidgetRadii;
    private boolean replaying, plateInstalled, widgetLayoutReady, publishAfterFirstLayout;

    LauncherSurfaceCorners(XposedModule module, ClassLoader loader, DesktopIconMasks masks) {
        this.module = module;
        this.loader = loader;
        this.masks = masks;
    }

    void install() {
        setup("folder shade", this::folderShade);
        setup("folder blur", this::folderBlur);
        setup("widget geometry", this::widgetGeometry);
        setup("widget layout", () -> watchWidgetLayout(type("widget.LauncherAppWidgetViewMain"), true));
        setup("quick card layout", () -> watchWidgetLayout(type("widget.quickcard.LauncherQuickCardContainerView"), false));
        setup("suggested widget", this::suggested);
    }

    private interface Setup { void run() throws ReflectiveOperationException; }
    private void setup(String name, Setup action) {
        try { action.run(); }
        catch (ReflectiveOperationException | LinkageError e) { Log.w("OriginModifier", "Launcher " + name, e); }
    }
    private Class<?> type(String suffix) throws ClassNotFoundException { return loader.loadClass(LAUNCHER + suffix); }

    // The host rebuilds folder raster data when DesktopCorners issues its icon-style notification.
    void update(float px) {
        if (radius == px) return;
        if (px >= 0 && !plateInstalled) {
            plateInstalled = true;
            setup("folder plate", this::folderPlate);
            setup("compiled widget radius readers", this::widgetRadiusReaders);
        }
        radius = px;
        widgets.refresh();
        if (widgetLayoutReady) publishRadii();
        else publishAfterFirstLayout = true;
        outlines.forEach((v, state) -> { state.path = null; v.invalidateOutline(); });
        shades.forEach((v, stock) -> applyShade(v, stock));
        replaying = true;
        try {
            if (suggestRefresh != null) suggestions.forEach((v, seen) -> {
                if (v.isAttachedToWindow()) try {
                    suggestRefresh.invoke(null, v, true);
                    v.invalidateOutline();
                }
                catch (ReflectiveOperationException e) { Log.w("OriginModifier", "Refresh suggested widget", e); }
            });
            if (blurApply != null) blurRects.forEach((v, rect) -> {
                if (v.isAttachedToWindow()) try { blurApply.invoke(v, rect); }
                catch (ReflectiveOperationException e) { Log.w("OriginModifier", "Refresh folder blur", e); }
            });
        } finally { replaying = false; }
    }

    private void folderPlate() throws ReflectiveOperationException {
        Class<?> builder = loader.loadClass("g4.i");
        Class<?> folder = type("folder.OriginFolderIcon");
        Method make = builder.getDeclaredMethod("h0", folder, loader.loadClass("g4.z"), int.class,
                int.class, int.class, int.class, int.class, boolean.class, boolean.class);
        Class<?> plate = type("launcherCommon.util.o0");
        Method foreground = plate.getMethod("p", Drawable.class);
        var ctor = plate.getDeclaredConstructor(Context.class, float.class, int.class, int.class,
                int.class, boolean.class);
        module.hook(make).intercept(chain -> {
            if (radius < 0 || folderRaster.get() != null) return chain.proceed();
            folderRaster.set(Boolean.TRUE);
            try { return chain.proceed(); } finally { folderRaster.remove(); }
        });
        // g4.c.a normally colors y3.c.q1's alpha bitmap with SRC_IN; the special 1x1
        // branch and g4.i.A draw the solid o0 plate instead. Both work in cell pixel coordinates.
        Method vector = loader.loadClass("y3.c").getDeclaredMethod("p1", loader.loadClass("t8.a"));
        module.hook(vector).intercept(chain -> {
            Path stock = (Path) chain.proceed();
            if (radius < 0 || folderRaster.get() == null || stock == null || stock.isEmpty()) return stock;
            RectF box = new RectF();
            stock.computeBounds(box, true);
            Path custom = masks.unifiedPath(box.left, box.top, box.right, box.bottom);
            return custom != null ? custom : stock;
        });
        module.hook(ctor).intercept(chain -> {
            float px = radius;
            if (px < 0 || folderRaster.get() == null || (int) chain.getArg(3) != 0
                    || (int) chain.getArg(4) != 0) return chain.proceed();
            int color = (int) chain.getArg(2);
            float original = (float) chain.getArg(1);
            Object result = chain.proceed(new Object[]{chain.getArg(0), 0f, 0, 0, 0, chain.getArg(5)});
            // o0 is a private, solid plate just created by g4.c.a/g4.i.A. Its native
            // container still performs the same compositing, shadow, texture and badge passes.
            foreground.invoke(chain.getThisObject(), new Plate(color, original));
            return result;
        });
        // o0's short constructor can be inlined into either folder bitmap producer.
        // These build cached plates, not animation frames. Do this only on first activation.
        Class<?> span = loader.loadClass("g4.z");
        Method classicPlate = builder.getDeclaredMethod("A", span, int.class, int.class, int.class,
                int.class, int.class, String.class, long.class, boolean.class, boolean.class,
                boolean.class, boolean.class, boolean.class);
        Method cellPlate = loader.loadClass("g4.c").getDeclaredMethod("a", folder, span, int.class,
                int.class, int.class, int.class, int.class, boolean.class, boolean.class,
                boolean.class, boolean.class);
        if (!module.deoptimize(classicPlate)) Log.w("OriginModifier", "Classic folder plate may be inlined");
        if (!module.deoptimize(cellPlate)) Log.w("OriginModifier", "Cell folder plate may be inlined");
        // Some device profiles create an extra border from the same freshly painted bitmap.
        Method border = loader.loadClass("ud.a").getDeclaredMethod("a", Bitmap.class, float.class);
        module.hook(border).intercept(chain -> {
            float px = radius;
            if (px < 0 || folderRaster.get() == null || !(chain.getArg(0) instanceof Bitmap bitmap)
                    || bitmap.isRecycled()) return chain.proceed();
            return chain.proceed(new Object[]{bitmap, DesktopRadiusSettings.fitRadius(px, bitmap.getWidth(), bitmap.getHeight())});
        });
    }

    private final class Plate extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float original;
        private Path path;
        private float sampled = Float.NaN;
        Plate(int color, float original) { paint.setColor(color); this.original = original; }
        @Override protected void onBoundsChange(Rect bounds) { sampled = Float.NaN; }
        @Override public void draw(Canvas canvas) {
            Rect b = getBounds();
            float px = radius;
            if (px != sampled) {
                path = px >= 0 ? masks.unifiedPath(b.left, b.top, b.right, b.bottom) : null;
                sampled = px;
            }
            if (path != null) canvas.drawPath(path, paint);
            else canvas.drawRoundRect(b.left, b.top, b.right, b.bottom, original, original, paint);
        }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private Method shadeColors;
    private void folderShade() throws ReflectiveOperationException {
        Class<?> cls = type("folder.OriginFolderIcon");
        Field layer = cls.getField("n");
        shadeColors = loader.loadClass("com.originui.core.utils.b0").getMethod("e");
        module.hook(cls.getDeclaredMethod("setDarkenViewBackground", loader.loadClass("g4.z"))).intercept(chain -> {
            Object result = chain.proceed();
            View view = (View) layer.get(chain.getThisObject());
            if (view != null && !(view.getBackground() instanceof Plate)) {
                Drawable stock = view.getBackground();
                // Save the native shade only while its callback has been detached.
                if (stock instanceof GradientDrawable || shadeColors.getDeclaringClass().isInstance(stock)) {
                    shades.put(view, null);
                    if (radius >= 0) { shades.put(view, stock); applyShade(view, stock); }
                }
            }
            return result;
        });
    }
    private void applyShade(View v, Drawable remembered) {
        Drawable visible = v.getBackground();
        if (radius < 0) {
            if (visible instanceof Plate && remembered != null) v.setBackground(remembered);
            shades.put(v, null);
            return;
        }
        Drawable stock = visible instanceof Plate ? remembered : visible;
        if (stock == null) return;
        if (visible instanceof Plate) { v.invalidate(); return; }
        try {
            ColorStateList colors = stock instanceof GradientDrawable g ? g.getColor()
                    : shadeColors.getDeclaringClass().isInstance(stock) ? (ColorStateList) shadeColors.invoke(stock) : null;
            if (colors != null && !colors.isStateful()) {
                shades.put(v, stock);
                v.setBackground(new Plate(colors.getDefaultColor(), 0f));
            }
        } catch (ReflectiveOperationException e) { Log.w("OriginModifier", "Folder shade color", e); }
    }

    private static float viewRadius(View view, float px) {
        int width = view.getWidth(), height = view.getHeight();
        if (width <= 0) width = view.getMeasuredWidth();
        if (height <= 0) height = view.getMeasuredHeight();
        return width > 0 && height > 0 ? DesktopRadiusSettings.fitRadius(px, width, height) : px;
    }

    float blurRadius(View view, float px) {
        Rect rect = blurRects.get(view);
        return rect != null && !rect.isEmpty() ? DesktopRadiusSettings.fitRadius(px, rect.width(), rect.height()) : viewRadius(view, px);
    }

    private void folderBlur() throws ReflectiveOperationException {
        Class<?> blur = type("folder.OriginFolderIconBlurView");
        Class<?> provider = type("folder.OriginFolderIconBlurView$a");
        Field owner = provider.getField("a"), bounds = blur.getField("d");
        outline(provider, (p, v, out) -> {
            Rect b = (Rect) bounds.get(owner.get(p));
            if (b == null) return false;
            out.set(b); return true;
        });
        blurApply = blur.getMethod("setRoundRect", Rect.class);
        module.hook(blurApply).intercept(chain -> {
            // setRoundRect calls getIconRadius before returning.
            if (!replaying && chain.getArg(0) instanceof Rect rect)
                blurRects.put((View) chain.getThisObject(), rect);
            return chain.proceed();
        });
        Method material = loader.loadClass("d9.c").getMethod("D", View.class, float.class, RectF.class);
        Class<?> folder = type("folder.FolderIcon");
        module.hook(material).intercept(chain -> {
            float px = radius;
            if (px < 0) return chain.proceed();
            View view = (View) chain.getArg(0);
            // FolderIconMorphAnimView interpolates its own material radius every frame.
            if (!blur.isInstance(view) && !folder.isInstance(view)) return chain.proceed();
            RectF rect = (RectF) chain.getArg(2);
            // D's null region configures the material for the whole view.
            px = rect != null && !rect.isEmpty() ? DesktopRadiusSettings.fitRadius(px, rect.width(), rect.height()) : viewRadius(view, px);
            return chain.proceed(new Object[]{view, px, rect});
        });
        Method backboard = folder.getMethod("Vb", RectF.class, float.class, int.class, int.class);
        module.hook(backboard).intercept(chain -> {
            float px = radius;
            if (px < 0) return chain.proceed();
            RectF rect = (RectF) chain.getArg(0);
            if (rect == null) return chain.proceed();
            return chain.proceed(new Object[]{rect, DesktopRadiusSettings.fitRadius(px, rect.width(), rect.height()),
                    chain.getArg(2), chain.getArg(3)});
        });
    }

    private void suggested() throws ReflectiveOperationException {
        Class<?> cls = type("widget.suggestwidget.view.SuggestWidgetView");
        Method contentRadius = cls.getDeclaredMethod("o");
        module.hook(contentRadius).intercept(chain -> {
            float px = radius;
            return px >= 0f ? viewRadius((View) chain.getThisObject(), px) : chain.proceed();
        });
        suggestRefresh = cls.getDeclaredMethod("e", cls, boolean.class);
        module.hook(suggestRefresh).intercept(chain -> {
            View v = (View) chain.getArg(0);
            if (!replaying && !suggestions.containsKey(v)) suggestions.put(v, Boolean.TRUE);
            return chain.proceed();
        });
        Class<?> cell = loader.loadClass("y3.f");
        Field width = cell.getField("h"), height = cell.getField("i"), insetX = cell.getField("j");
        Field insetTop = cell.getField("k"), insetBottom = cell.getField("l");
        Method suggestApply = cls.getMethod("H", cell, float.class);
        module.hook(suggestApply).intercept(chain -> {
            View view = (View) chain.getThisObject();
            float px = radius;
            if (px < 0) return chain.proceed();
            Object spec = chain.getArg(0);
            // H sets both the blur and material region to this inset cell rectangle.
            if (spec != null) {
                int innerWidth = width.getInt(spec) - 2 * insetX.getInt(spec);
                int innerHeight = height.getInt(spec) - insetTop.getInt(spec) - insetBottom.getInt(spec);
                px = DesktopRadiusSettings.fitRadius(px, innerWidth, innerHeight);
            } else {
                px = viewRadius(view, px);
            }
            return chain.proceed(new Object[]{spec, px});
        });
    }

    private void widgetGeometry() throws ReflectiveOperationException {
        Class<?> util = loader.loadClass("g4.t"), model = loader.loadClass("w3.l");
        // f0 also supplies launcher_widget_radius and launcher_widget_radius_nx1.
        // g0 feeds both the outline builder and getViewAttribute() before OEM scaling.
        overrideWidgetRadius(util.getDeclaredMethod("f0", int.class, int.class, model));
        overrideWidgetRadius(util.getDeclaredMethod("g0", int.class, int.class, model, int.class));
        overrideWidgetRadius(util.getDeclaredMethod("e0", int.class, int.class, int.class));
        publishWidgetRadii = loader.loadClass("j4.e").getDeclaredMethod("j");
        overrideWidgetRadius(loader.loadClass("td.m").getDeclaredMethod("a", int.class, int.class, model, int.class));
    }

    private void widgetRadiusReaders() throws ReflectiveOperationException {
        // Even a precompiled launcher must use the hooked radius in the provider bundle
        // and in the settings read by independently rendered glass widget backgrounds.
        module.deoptimize(type("widget.LauncherAppWidgetViewMain").getDeclaredMethod("getViewAttribute"));
        module.deoptimize(loader.loadClass("j4.e").getDeclaredMethod("d"));
        Class<?> suggestion = type("widget.suggestwidget.view.SuggestWidgetView");
        module.deoptimize(suggestion.getDeclaredMethod("e", suggestion, boolean.class));
        module.deoptimize(type("widget.suggestwidget.view.SuggestWidgetView$b")
                .getDeclaredMethod("getOutline", View.class, Outline.class));
    }

    private void publishRadii() {
        // j() schedules both Settings writes on the launcher worker. Its Application and
        // environment singletons must already be initialized when the worker runs.
        if (publishWidgetRadii != null) try { publishWidgetRadii.invoke(null); }
        catch (ReflectiveOperationException e) { Log.w("OriginModifier", "Publish widget radii", e); }
    }

    private void overrideWidgetRadius(Method method) {
        module.hook(method).intercept(chain -> {
            float px = radius;
            return px >= 0f ? px : chain.proceed();
        });
    }

    // Keep the host's normal G2/round-rect selection, scale, reset branches, and clip bounds.
    // An attached host needs its material attributes republished after its next layout.
    private void watchWidgetLayout(Class<?> cls, boolean sendsAttributes) throws ReflectiveOperationException {
        Method send = sendsAttributes ? cls.getDeclaredMethod("z") : null;
        Method layout = cls.getDeclaredMethod("onLayout", boolean.class, int.class, int.class, int.class, int.class);
        module.hook(layout).intercept(chain -> {
            Object result = chain.proceed();
            View v = (View) chain.getThisObject();
            widgetLayoutReady = true;
            if (publishAfterFirstLayout) {
                publishAfterFirstLayout = false;
                publishRadii();
            }
            if (widgets.didLayout(v) && send != null) send.invoke(v);
            return result;
        });
    }

    static final class WidgetLayouts {
        private final WeakHashMap<View, Boolean> pending = new WeakHashMap<>();
        boolean didLayout(View v) {
            Boolean previous = pending.get(v);
            if (previous != Boolean.FALSE) pending.put(v, Boolean.FALSE);
            return previous == Boolean.TRUE;
        }
        void refresh() {
            pending.replaceAll((v, dirty) -> {
                if (!dirty) v.requestLayout();
                return Boolean.TRUE;
            });
        }
    }

    private interface Bounds { boolean read(Object provider, View view, Rect out) throws ReflectiveOperationException; }
    private static final class OutlineState {
        final Rect rect = new Rect(), last = new Rect();
        Path path;
    }
    private void outline(Class<?> provider, Bounds bounds) throws ReflectiveOperationException {
        module.hook(provider.getDeclaredMethod("getOutline", View.class, Outline.class)).intercept(chain -> {
            Object result = chain.proceed(); // preserves OEM flags, including folder animation state
            View view = (View) chain.getArg(0);
            OutlineState state = outlines.get(view);
            if (state == null) { state = new OutlineState(); outlines.put(view, state); }
            if (radius < 0) return result;
            android.graphics.Outline o = (android.graphics.Outline) chain.getArg(1);
            Rect r = state.rect;
            if (o.isEmpty() || (!o.getRect(r) && (bounds == null || !bounds.read(chain.getThisObject(),view,r))) || r.isEmpty()) return result;
            if (state.path == null || !state.last.equals(r)) {
                state.path = masks.unifiedPath(r.left,r.top,r.right,r.bottom);
                state.last.set(r);
            }
            if (state.path != null) o.setPath(state.path);
            return result;
        });
    }

}
