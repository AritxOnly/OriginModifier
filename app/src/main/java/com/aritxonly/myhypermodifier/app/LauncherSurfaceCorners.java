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
import android.view.ViewParent;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/** PD2419's folder plate rasterizer, cover material and widget/quick-card clipping stages. */
final class LauncherSurfaceCorners {
    static final String COVER_CLIP = "小文件夹与 2×1 外层裁切";
    private static final String LAUNCHER = "com.bbk.launcher2.";
    private final XposedModule module;
    private final ClassLoader loader;
    private final DesktopIconMasks masks;
    private volatile float radius = -1;
    private volatile SmallFolderShape smallShape = SmallFolderShape.STOCK;
    // Configuration and outline callbacks belong to the UI thread. Values must not own their keys.
    private final WeakHashMap<View, OutlineState> outlines = new WeakHashMap<>();
    private final WidgetLayouts widgets = new WidgetLayouts();
    private final WeakHashMap<View, Drawable> shades = new WeakHashMap<>();
    private final WeakHashMap<View, Boolean> smallShades = new WeakHashMap<>();
    private final WeakHashMap<View, Boolean> suggestions = new WeakHashMap<>();
    private final WeakHashMap<View, Rect> blurRects = new WeakHashMap<>();
    private record FolderRaster(boolean small, float displaySide) {
        static final FolderRaster ORIGIN = new FolderRaster(false, 0f);
        static final FolderRaster COMPACT = new FolderRaster(true, 0f);
    }
    private final ThreadLocal<FolderRaster> folderRaster = new ThreadLocal<>();
    private final ThreadLocal<Boolean> smallGradientPending = new ThreadLocal<>();
    private final ThreadLocal<Rect> smallShadeBounds = new ThreadLocal<>();
    private Method suggestRefresh, blurApply, publishWidgetRadii, folderCell, classicCell;
    private Method resizedCell;
    private Field columns, rows, iconContainer, resizedWidth, resizedHeight;
    private Field blurColumns, blurRows;
    private Class<?> originFolder, classicFolder;
    private boolean replaying, plateInstalled, widgetReadersInstalled, widgetLayoutReady, publishAfterFirstLayout;

    LauncherSurfaceCorners(XposedModule module, ClassLoader loader, DesktopIconMasks masks) {
        this.module = module;
        this.loader = loader;
        this.masks = masks;
    }

    void install() {
        setup("folder span", () -> {
            Class<?> span = loader.loadClass(masks.symbols.name("g4.z", "f4.z"));
            columns = span.getField("c");
            rows = span.getField("d");
            originFolder = type("folder.OriginFolderIcon");
            classicFolder = type("folder.FolderIcon");
            folderCell = originFolder.getMethod("getCellAndSpan");
            classicCell = classicFolder.getMethod("getCellAndSpan");
            if (masks.symbols.updated()) {
                iconContainer = originFolder.getField("k");
                resizedCell = loader.loadClass("vd.t").getDeclaredMethod("a", int.class, int.class);
                resizedWidth = resizedCell.getReturnType().getField("e");
                resizedHeight = resizedCell.getReturnType().getField("f");
            }
        });
        setup("folder shade", this::folderShade);
        setup("folder blur", this::folderBlur);
        if (masks.symbols.updated()) setup(COVER_CLIP, this::coverClip);
        setup("widget geometry", this::widgetGeometry);
        setup("widget layout", () -> watchWidgetLayout(type("widget.LauncherAppWidgetViewMain"), true));
        setup("quick card layout", () -> watchWidgetLayout(type("widget.quickcard.LauncherQuickCardContainerView"), false));
        setup("suggested widget", this::suggested);
    }

    private interface Setup { void run() throws ReflectiveOperationException; }
    private void setup(String name, Setup action) {
        try { action.run(); }
        catch (ReflectiveOperationException | LinkageError e) { HookReport.warn("Launcher " + name, e); }
    }
    private Class<?> type(String suffix) throws ClassNotFoundException { return loader.loadClass(LAUNCHER + suffix); }

    // The host rebuilds folder raster data when DesktopCorners issues its icon-style notification.
    void update(float px) {
        if (radius == px) return;
        if (px >= 0) installPlates();
        if (px >= 0 && !widgetReadersInstalled) {
            widgetReadersInstalled = true;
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
                catch (ReflectiveOperationException e) { HookReport.warn("Refresh suggested widget", e); }
            });
            if (blurApply != null) blurRects.forEach((v, rect) -> {
                if (v.isAttachedToWindow()) try { blurApply.invoke(v, rect); }
                catch (ReflectiveOperationException e) { HookReport.warn("Refresh folder blur", e); }
            });
        } finally { replaying = false; }
    }

    private void installPlates() {
        if (plateInstalled) return;
        plateInstalled = true;
        setup("folder plate", this::folderPlate);
        if (masks.symbols.updated()) {
            setup("小文件夹底板", this::smallFolderPlate);
            setup("小文件夹暗色底板", this::smallFolderShade);
            setup("小文件夹边缘材质", this::smallFolderEdges);
        }
    }

    void updateSmallFolder(SmallFolderShape next) {
        if (next.equals(smallShape)) return;
        if (next.active()) installPlates();
        smallShape = next;
        smallShades.forEach((v, small) -> { if (small) applyShade(v, shades.get(v)); });
        outlines.forEach((v, state) -> { state.path = null; v.invalidateOutline(); });
        if (blurApply != null) blurRects.forEach((v, rect) -> {
            if (v.isAttachedToWindow() && smallFolder(v)) try { blurApply.invoke(v, rect); }
            catch (ReflectiveOperationException e) { HookReport.warn("Refresh small folder blur", e); }
        });
    }

    private boolean compact(Object cell) throws IllegalAccessException {
        return columns != null && rows != null && cell != null && columns.getDeclaringClass().isInstance(cell)
                && SmallFolderShape.matches(columns.getInt(cell), rows.getInt(cell));
    }

    private boolean smallFolder(View view) {
        while (view != null) {
            try {
                // The blur provider can clip a sibling view. Its stored dimensions describe
                // the actual folder even while the material is detached from its parent.
                if (blurRows != null && blurRows.getDeclaringClass().isInstance(view)) {
                    int x = blurColumns.getInt(view), y = blurRows.getInt(view);
                    if (x > 0 && y > 0) return SmallFolderShape.matches(x, y);
                }
                if (folderCell != null && originFolder.isInstance(view)) return compact(folderCell.invoke(view));
                if (classicCell != null && classicFolder.isInstance(view)) return compact(classicCell.invoke(view));
            } catch (ReflectiveOperationException e) { return false; }
            ViewParent parent = view.getParent();
            view = parent instanceof View v ? v : null;
        }
        return false;
    }

    private FolderRaster originRaster(Object folder, Object cell) throws IllegalAccessException {
        if (!smallShape.active() || !compact(cell)) return radius >= 0 ? FolderRaster.ORIGIN : null;
        if (iconContainer != null && folder != null && iconContainer.get(folder) instanceof View v)
            return new FolderRaster(true, Math.min(v.getWidth(), v.getHeight()));
        return FolderRaster.COMPACT;
    }

    private Path rasterPath(FolderRaster scope, float l, float t, float r, float b) {
        return scope.small ? smallShape.path(l, t, r, b, scope.displaySide) : masks.unifiedPath(l, t, r, b);
    }

    private void folderPlate() throws ReflectiveOperationException {
        Class<?> builder = loader.loadClass(masks.symbols.name("g4.i", "f4.i"));
        Class<?> folder = type("folder.OriginFolderIcon");
        Method make = builder.getDeclaredMethod("h0", folder, loader.loadClass(masks.symbols.name("g4.z", "f4.z")), int.class,
                int.class, int.class, int.class, int.class, boolean.class, boolean.class);
        Class<?> plate = type("launcherCommon.util.o0");
        Method foreground = plate.getMethod("p", Drawable.class);
        var ctor = plate.getDeclaredConstructor(Context.class, float.class, int.class, int.class,
                int.class, boolean.class);
        module.hook(make).intercept(chain -> {
            if (folderRaster.get() != null) return chain.proceed();
            FolderRaster scope = originRaster(chain.getArg(0), chain.getArg(1));
            if (scope == null) return chain.proceed();
            folderRaster.set(scope);
            try { return chain.proceed(); } finally { folderRaster.remove(); }
        });
        // g4.c.a normally colors y3.c.q1's alpha bitmap with SRC_IN; the special 1x1
        // branch and g4.i.A draw the solid o0 plate instead. Both work in cell pixel coordinates.
        Method vector = loader.loadClass(masks.symbols.name("y3.c", "x3.c")).getDeclaredMethod("p1", loader.loadClass(masks.symbols.name("t8.a", "s8.a")));
        module.hook(vector).intercept(chain -> {
            Path stock = (Path) chain.proceed();
            FolderRaster scope = folderRaster.get();
            if (scope == null || stock == null || stock.isEmpty()) return stock;
            RectF box = new RectF();
            stock.computeBounds(box, true);
            Path custom = rasterPath(scope, box.left, box.top, box.right, box.bottom);
            if (custom != null && scope.small) HookReport.hit("小文件夹底板");
            return custom != null ? custom : stock;
        });
        module.hook(ctor).intercept(chain -> {
            FolderRaster scope = folderRaster.get();
            if (scope == null || (int) chain.getArg(3) != 0
                    || (int) chain.getArg(4) != 0) return chain.proceed();
            int color = (int) chain.getArg(2);
            float original = (float) chain.getArg(1);
            Object result = chain.proceed(new Object[]{chain.getArg(0), 0f, 0, 0, 0, chain.getArg(5)});
            // o0 is a private, solid plate just created by g4.c.a/g4.i.A. Its native
            // container still performs the same compositing, shadow, texture and badge passes.
            foreground.invoke(chain.getThisObject(), new Plate(color, original, scope));
            if (scope.small) HookReport.hit("小文件夹底板");
            return result;
        });
        // o0's short constructor can be inlined into either folder bitmap producer.
        // These build cached plates, not animation frames. Do this only on first activation.
        Class<?> span = loader.loadClass(masks.symbols.name("g4.z", "f4.z"));
        // The template painter calls p1 directly and ART can inline it.
        if (masks.symbols.updated()) setup("文件夹蒙版", () -> module.deoptimize(
                vector.getDeclaringClass().getDeclaredMethod("q1", loader.loadClass("x3.d"))));
        Method classicPlate = builder.getDeclaredMethod("A", span, int.class, int.class, int.class,
                int.class, int.class, String.class, long.class, boolean.class, boolean.class,
                boolean.class, boolean.class, boolean.class);
        Method cellPlate = loader.loadClass(masks.symbols.name("g4.c", "f4.c")).getDeclaredMethod("a", folder, span, int.class,
                int.class, int.class, int.class, int.class, boolean.class, boolean.class,
                boolean.class, boolean.class);
        // Some callers bypass h0 and enter these producers directly.
        module.hook(cellPlate).intercept(chain -> {
            if (folderRaster.get() != null) return chain.proceed();
            FolderRaster scope = originRaster(chain.getArg(0), chain.getArg(1));
            if (scope == null || !scope.small) return chain.proceed();
            // f4.c.b passes a null view. In its resized form a() crops away padding and
            // scales to vd.t.a(spanX, spanY). Use those final pixels for the target radius.
            if (chain.getArg(0) == null && (boolean) chain.getArg(10) && resizedHeight != null) {
                Object cell = chain.getArg(1);
                Object size = resizedCell.invoke(null, columns.getInt(cell), rows.getInt(cell));
                if (size != null) scope = new FolderRaster(true,
                        Math.min(resizedWidth.getInt(size), resizedHeight.getInt(size)));
            }
            folderRaster.set(scope);
            try { return chain.proceed(); } finally { folderRaster.remove(); }
        });
        module.hook(classicPlate).intercept(chain -> {
            if (folderRaster.get() != null || !smallShape.active() || !compact(chain.getArg(0)))
                return chain.proceed();
            folderRaster.set(FolderRaster.COMPACT);
            try { return chain.proceed(); } finally { folderRaster.remove(); }
        });
        if (!module.deoptimize(classicPlate)) Log.w("OriginModifier", "Classic folder plate may be inlined");
        if (!module.deoptimize(cellPlate)) Log.w("OriginModifier", "Cell folder plate may be inlined");
        // Some device profiles create an extra border from the same freshly painted bitmap.
        Method border = loader.loadClass(masks.symbols.name("ud.a", "td.a")).getDeclaredMethod("a", Bitmap.class, float.class);
        module.hook(border).intercept(chain -> {
            FolderRaster scope = folderRaster.get();
            if (scope == null || !(chain.getArg(0) instanceof Bitmap bitmap)
                    || bitmap.isRecycled()) return chain.proceed();
            float r = scope.small ? smallShape.rasterRadius(bitmap.getWidth(), bitmap.getHeight(), scope.displaySide)
                    : DesktopRadiusSettings.fitRadius(radius, bitmap.getWidth(), bitmap.getHeight());
            return chain.proceed(new Object[]{bitmap, r});
        });
    }

    private void smallFolderPlate() throws ReflectiveOperationException {
        Class<?> builder = loader.loadClass("f4.i");
        Class<?> span = loader.loadClass("f4.z");
        // OriginFolderIcon.f8 also installs a separate preview plate from l0 -> u/p0.
        // It bakes a fresh system radius into the PNG alpha before setBackgroundPreviewDrawable.
        // Hook both painters directly. l0 just selects between them and can be AOT-inlined.
        Method domestic = builder.getDeclaredMethod("u", span, int.class, int.class, int.class, int.class, boolean.class);
        Method overseas = builder.getDeclaredMethod("p0", span, int.class, int.class, int.class, int.class, boolean.class);
        Method plain = builder.getDeclaredMethod("D", type("folder.FolderIcon"), span,
                int.class, int.class, int.class, int.class, int.class, String.class,
                long.class, boolean.class, boolean.class);
        Method classic = builder.getDeclaredMethod("B", span, int.class, int.class, int.class, int.class, boolean.class);
        Method colored = builder.getDeclaredMethod("C", span, int.class, int.class, int.class, int.class,
                String.class, int.class, int.class, long.class);
        for (Method producer : new Method[]{plain, domestic, overseas, classic, colored}) module.hook(producer).intercept(chain -> {
            if (!smallShape.active() || !compact(chain.getArg(producer == plain ? 1 : 0))) return chain.proceed();
            Boolean previous = smallGradientPending.get();
            smallGradientPending.set(Boolean.TRUE);
            try { return chain.proceed(); }
            finally { if (previous == null) smallGradientPending.remove(); else smallGradientPending.set(previous); }
        });
        module.hook(GradientDrawable.class.getDeclaredMethod("draw", Canvas.class)).intercept(chain -> {
            if (!smallShape.active()) return chain.proceed();
            Rect shade = smallShadeBounds.get();
            if (smallGradientPending.get() == null && shade == null) return chain.proceed();
            // D paints one solid rectangle across its bitmap, then draws the title.
            // Consume this draw only. The caller composites the miniatures afterwards.
            GradientDrawable stock = (GradientDrawable) chain.getThisObject();
            Canvas canvas = (Canvas) chain.getArg(0);
            Rect b = stock.getBounds();
            if (stock.getShape() != GradientDrawable.RECTANGLE) return chain.proceed();
            if (shade != null) {
                if (!shade.equals(b)) return chain.proceed();
                smallShadeBounds.remove();
            } else {
                if (b.left != 0 || b.top != 0 || b.right != canvas.getWidth() || b.bottom != canvas.getHeight())
                    return chain.proceed();
                smallGradientPending.remove();
            }
            Path contour = smallShape.path(b.left, b.top, b.right, b.bottom, 0);
            if (!drawSmallFolderPlate(stock, canvas, contour)) return chain.proceed();
            HookReport.hit(shade != null ? "小文件夹暗色底板" : "小文件夹底板");
            return null;
        });
        HookReport.installed("小文件夹底板");
    }

    private void smallFolderShade() throws ReflectiveOperationException {
        Class<?> folder = type("folder.FolderIcon");
        Method cellAndSpan = folder.getMethod("getCellAndSpan");
        Field region = folder.getField("d4");
        Class<?> smooth = loader.loadClass("com.originui.core.utils.b0");
        Method colors = smooth.getMethod("e");
        // Ja rasterizes the small folder's shade using either a GradientDrawable or a G2 drawable.
        // Both use d4 as their local bounds. The latter expands its own radius by up to 1.3x.
        Method raster = folder.getDeclaredMethod("Ja", folder, boolean.class);
        module.hook(raster).intercept(chain -> {
            if (!smallShape.active()) return chain.proceed();
            Object owner = chain.getArg(0), cell = cellAndSpan.invoke(owner);
            if (!compact(cell))
                return chain.proceed();
            Rect previous = smallShadeBounds.get();
            smallShadeBounds.set(new Rect((Rect) region.get(owner)));
            try { return chain.proceed(); }
            finally { if (previous == null) smallShadeBounds.remove(); else smallShadeBounds.set(previous); }
        });
        module.hook(smooth.getDeclaredMethod("draw", Canvas.class)).intercept(chain -> {
            if (!smallShape.active()) return chain.proceed();
            Rect b = smallShadeBounds.get();
            Drawable stock = (Drawable) chain.getThisObject();
            if (b == null || !b.equals(stock.getBounds())) return chain.proceed();
            smallShadeBounds.remove();
            Path contour = smallShape.path(b.left, b.top, b.right, b.bottom, 0);
            if (!drawSmallFolderPlate(stock, (ColorStateList) colors.invoke(stock),
                    (Canvas) chain.getArg(0), contour)) return chain.proceed();
            HookReport.hit("小文件夹暗色底板");
            return null;
        });
        HookReport.installed("小文件夹暗色底板");
    }

    private void smallFolderEdges() throws ReflectiveOperationException {
        Class<?> container = type("folder.ContainerForIconInFolder");
        Method owner = container.getMethod("getOriginFolderIcon");
        Method bind = container.getDeclaredMethod("setBackgroundIconDrawable", Drawable.class);
        module.hook(bind).intercept(chain -> {
            View view = (View) chain.getThisObject();
            if (!smallShape.active() || !(owner.invoke(view) instanceof View host) || !smallFolder(host))
                return chain.proceed();
            FolderRaster previous = folderRaster.get();
            folderRaster.set(new FolderRaster(true, Math.min(view.getWidth(), view.getHeight())));
            try { return chain.proceed(); }
            finally { if (previous == null) folderRaster.remove(); else folderRaster.set(previous); }
        });
        // td.a.b calls the existing td.a.a bitmap edge pass. td.b.e uses a separate compositor.
        // Its RectF contains the source bitmap's four padding insets.
        Class<?> borders = loader.loadClass("td.b");
        Method compose = borders.getDeclaredMethod("r", RectF.class, float.class, Bitmap.class, loader.loadClass("td.f$a"));
        module.hook(compose).intercept(chain -> {
            FolderRaster scope = folderRaster.get();
            if (scope == null || !scope.small || !smallShape.active()
                    || !(chain.getArg(0) instanceof RectF p) || !(chain.getArg(2) instanceof Bitmap bmp))
                return chain.proceed();
            float w = bmp.getWidth() - p.left - p.right, h = bmp.getHeight() - p.top - p.bottom;
            float display = scope.displaySide * Math.min(w, h) / Math.min(bmp.getWidth(), bmp.getHeight());
            float r = smallShape.rasterRadius(w, h, display);
            HookReport.hit("小文件夹边缘材质");
            return chain.proceed(new Object[]{p, r, bmp, chain.getArg(3)});
        });
        HookReport.installed("小文件夹边缘材质");
    }

    static boolean drawSmallFolderPlate(GradientDrawable stock, Canvas canvas, Path contour) {
        return drawSmallFolderPlate(stock, stock.getColor(), canvas, contour);
    }

    private static boolean drawSmallFolderPlate(Drawable stock, ColorStateList fill, Canvas canvas, Path contour) {
        if (fill == null || contour == null || contour.isEmpty()) return false;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(fill.getColorForState(stock.getState(), fill.getDefaultColor()));
        paint.setAlpha(Math.round(paint.getAlpha() * stock.getAlpha() / 255f));
        paint.setColorFilter(stock.getColorFilter());
        canvas.drawPath(contour, paint);
        return true;
    }

    private final class Plate extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float original;
        private final FolderRaster scope;
        private Path path;
        private float sampled = Float.NaN;
        private SmallFolderShape sampledShape;
        Plate(int color, float original, FolderRaster scope) {
            paint.setColor(color);
            this.original = original;
            this.scope = scope;
        }
        @Override protected void onBoundsChange(Rect bounds) { sampled = Float.NaN; }
        @Override public void draw(Canvas canvas) {
            Rect b = getBounds();
            float px = radius;
            if (px != sampled || sampledShape != smallShape) {
                path = scope.small || px >= 0 ? rasterPath(scope, b.left, b.top, b.right, b.bottom) : null;
                sampled = px;
                sampledShape = smallShape;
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
        module.hook(cls.getDeclaredMethod("setDarkenViewBackground", loader.loadClass(masks.symbols.name("g4.z", "f4.z")))).intercept(chain -> {
            Object result = chain.proceed();
            View view = (View) layer.get(chain.getThisObject());
            if (view != null && !(view.getBackground() instanceof Plate)) {
                Drawable stock = view.getBackground();
                boolean small = compact(chain.getArg(0));
                smallShades.put(view, small);
                // Save the native shade only while its callback has been detached.
                if (stock instanceof GradientDrawable || shadeColors.getDeclaringClass().isInstance(stock)) {
                    shades.put(view, null);
                    if (small ? smallShape.active() : radius >= 0) { shades.put(view, stock); applyShade(view, stock); }
                }
            }
            return result;
        });
    }
    private void applyShade(View v, Drawable remembered) {
        Drawable visible = v.getBackground();
        boolean small = Boolean.TRUE.equals(smallShades.get(v));
        if (small ? !smallShape.active() : radius < 0) {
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
                v.setBackground(new Plate(colors.getDefaultColor(), 0f, small ? FolderRaster.COMPACT : FolderRaster.ORIGIN));
            }
        } catch (ReflectiveOperationException e) { HookReport.warn("Folder shade color", e); }
    }

    private static float viewRadius(View view, float px) {
        int width = view.getWidth(), height = view.getHeight();
        if (width <= 0) width = view.getMeasuredWidth();
        if (height <= 0) height = view.getMeasuredHeight();
        return width > 0 && height > 0 ? DesktopRadiusSettings.fitRadius(px, width, height) : px;
    }

    float blurRadius(View view, float px) {
        Rect rect = blurRects.get(view);
        if (smallShape.active() && smallFolder(view)) return rect != null && !rect.isEmpty()
                ? smallShape.materialRadius(rect.width(), rect.height())
                : smallShape.materialRadius(view.getWidth(), view.getHeight());
        return rect != null && !rect.isEmpty() ? DesktopRadiusSettings.fitRadius(px, rect.width(), rect.height()) : viewRadius(view, px);
    }

    // .423 clips the preview container independently of the blur view, after composition.
    private void coverClip() throws ReflectiveOperationException {
        Class<?> container = type("folder.ContainerForIconInFolder");
        Class<?> provider = type("folder.ContainerForIconInFolder$b");
        Method folder = container.getMethod("getOriginFolderIcon");
        Method resizing = folder.getReturnType().getMethod("t3");
        outline(provider, provider.getField("a"), container.getField("y"), folder, resizing);
        HookReport.installed(COVER_CLIP);
    }

    private void folderBlur() throws ReflectiveOperationException {
        Class<?> blur = type("folder.OriginFolderIconBlurView");
        Class<?> provider = type("folder.OriginFolderIconBlurView$a");
        Field owner = provider.getField("a"), bounds = blur.getField("d");
        if (masks.symbols.updated()) {
            blurColumns = blur.getField("i");
            blurRows = blur.getField("j");
        }
        outline(provider, owner, bounds, null, null);
        blurApply = blur.getMethod("setRoundRect", Rect.class);
        if (masks.symbols.updated()) module.deoptimize(blurApply);
        module.hook(blurApply).intercept(chain -> {
            // setRoundRect calls getIconRadius before returning.
            if (!replaying && chain.getArg(0) instanceof Rect rect)
                blurRects.put((View) chain.getThisObject(), rect);
            return chain.proceed();
        });
        Method material = loader.loadClass(masks.symbols.name("d9.c", "c9.d")).getMethod("D", View.class, float.class, RectF.class);
        Class<?> folder = type("folder.FolderIcon");
        module.hook(material).intercept(chain -> {
            View view = (View) chain.getArg(0);
            // FolderIconMorphAnimView interpolates its own material radius every frame.
            if (!blur.isInstance(view) && !folder.isInstance(view)) return chain.proceed();
            RectF rect = (RectF) chain.getArg(2);
            // D's null region configures the material for the whole view.
            boolean small = smallShape.active() && smallFolder(view);
            if (!small && radius < 0) return chain.proceed();
            float w = rect != null && !rect.isEmpty() ? rect.width() : view.getWidth();
            float h = rect != null && !rect.isEmpty() ? rect.height() : view.getHeight();
            float px = small ? smallShape.materialRadius(w, h) : rect != null && !rect.isEmpty()
                    ? DesktopRadiusSettings.fitRadius(radius, w, h) : viewRadius(view, radius);
            return chain.proceed(new Object[]{view, px, rect});
        });
        Method backboard = folder.getMethod(masks.symbols.name("Vb", "ac"), RectF.class, float.class, int.class, int.class);
        module.hook(backboard).intercept(chain -> {
            RectF rect = (RectF) chain.getArg(0);
            if (rect == null) return chain.proceed();
            boolean small = smallShape.active() && smallFolder((View) chain.getThisObject());
            if (!small && radius < 0) return chain.proceed();
            float px = small ? smallShape.materialRadius(rect.width(), rect.height())
                    : DesktopRadiusSettings.fitRadius(radius, rect.width(), rect.height());
            return chain.proceed(new Object[]{rect, px,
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
        Class<?> cell = loader.loadClass(masks.symbols.name("y3.f", "x3.f"));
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
        Class<?> util = loader.loadClass(masks.symbols.name("g4.t", "f4.t")), model = loader.loadClass(masks.symbols.name("w3.l", "v3.l"));
        // f0 also supplies launcher_widget_radius and launcher_widget_radius_nx1.
        // g0 feeds both the outline builder and getViewAttribute() before OEM scaling.
        overrideWidgetRadius(util.getDeclaredMethod("f0", int.class, int.class, model));
        overrideWidgetRadius(util.getDeclaredMethod("g0", int.class, int.class, model, int.class));
        overrideWidgetRadius(util.getDeclaredMethod("e0", int.class, int.class, int.class));
        publishWidgetRadii = loader.loadClass(masks.symbols.name("j4.e", "i4.e")).getDeclaredMethod("j");
        overrideWidgetRadius(loader.loadClass(masks.symbols.name("td.m", "sd.m")).getDeclaredMethod("a", int.class, int.class, model, int.class));
    }

    private void widgetRadiusReaders() throws ReflectiveOperationException {
        // Even a precompiled launcher must use the hooked radius in the provider bundle
        // and in the settings read by independently rendered glass widget backgrounds.
        module.deoptimize(type("widget.LauncherAppWidgetViewMain").getDeclaredMethod("getViewAttribute"));
        module.deoptimize(loader.loadClass(masks.symbols.name("j4.e", "i4.e")).getDeclaredMethod("d"));
        Class<?> suggestion = type("widget.suggestwidget.view.SuggestWidgetView");
        module.deoptimize(suggestion.getDeclaredMethod("e", suggestion, boolean.class));
        module.deoptimize(type("widget.suggestwidget.view.SuggestWidgetView$b")
                .getDeclaredMethod("getOutline", View.class, Outline.class));
    }

    private void publishRadii() {
        // j() schedules both Settings writes on the launcher worker. Its Application and
        // environment singletons must already be initialized when the worker runs.
        if (publishWidgetRadii != null) try { publishWidgetRadii.invoke(null); }
        catch (ReflectiveOperationException e) { HookReport.warn("Publish widget radii", e); }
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

    private static final class OutlineState {
        final Rect rect = new Rect(), last = new Rect();
        Path path;
        boolean small;
    }
    private void outline(Class<?> provider, Field owner, Field bounds, Method folder, Method resizing)
            throws ReflectiveOperationException {
        module.hook(provider.getDeclaredMethod("getOutline", View.class, Outline.class)).intercept(chain -> {
            Object result = chain.proceed(); // preserves OEM flags, including folder animation state
            View view = (View) chain.getArg(0);
            OutlineState state = outlines.get(view);
            if (state == null) { state = new OutlineState(); outlines.put(view, state); }
            View material = (View) owner.get(chain.getThisObject());
            View host = material;
            if (folder != null) {
                if (!smallShape.active() || !(folder.invoke(material) instanceof View icon)
                        || (boolean) resizing.invoke(icon)) return result;
                host = icon;
            }
            boolean small = smallShape.active() && smallFolder(host);
            if (folder != null && !small) return result;
            if (!small && radius < 0) return result;
            android.graphics.Outline o = (android.graphics.Outline) chain.getArg(1);
            Rect r = state.rect;
            if (o.isEmpty()) return result;
            if (!o.getRect(r)) {
                Rect region = (Rect) bounds.get(material);
                if (region == null) return result;
                r.set(region);
            }
            if (r.isEmpty()) return result;
            if (state.path == null || state.small != small || !state.last.equals(r)) {
                state.path = small ? smallShape.path(r.left, r.top, r.right, r.bottom, 0)
                        : masks.unifiedPath(r.left,r.top,r.right,r.bottom);
                state.last.set(r);
                state.small = small;
            }
            if (state.path != null) {
                o.setPath(state.path);
                if (folder != null) HookReport.hit(COVER_CLIP);
            }
            return result;
        });
    }

}
