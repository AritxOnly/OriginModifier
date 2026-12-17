package com.aritxonly.myhypermodifier;

import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.function.Consumer;
import io.github.libxposed.api.XposedModule;

/** Measures the OEM Dock plate and its 1x1 app artwork in the plate's coordinate space. */
final class LauncherDockGeometry {
    private static final String POINT = "Dock 图标圆角测量";
    private final XposedModule module;
    private final ClassLoader loader;
    private final Consumer<Float> onChanged;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable measure = this::measure;
    private final ViewTreeObserver.OnGlobalLayoutListener layout = this::schedule;
    private WeakReference<View> dock = new WeakReference<>(null);
    private WeakReference<View> plate = new WeakReference<>(null);
    private WeakReference<ViewGroup> icons = new WeakReference<>(null);
    private Class<?> launcher, item, appInfo;
    private Method background, content, items, getRadius, info, container, spanX, spanY;
    private Method currentFolder, folderOpen;
    private boolean enabled;
    private int lastOuter = -1;
    private int reportedOuter = -1;
    private int reportedInner = -1;
    private int published = -1;
    private int candidate = -1;
    private int candidateOuter = -1;

    LauncherDockGeometry(XposedModule module, ClassLoader loader, Consumer<Float> onChanged) {
        this.module = module;
        this.loader = loader;
        this.onChanged = onChanged;
    }

    void install() {
        String prefix = "com.bbk.launcher2.";
        try {
            Class<?> host = loader.loadClass(prefix + "ui.hotseat.Hotseat");
            launcher = loader.loadClass(prefix + "LauncherMain");
            try {
                Method folder = launcher.getMethod("Q");
                folderOpen = folder.getReturnType().getMethod("isOpen");
                currentFolder = folder;
            } catch (ReflectiveOperationException ignored) {
                // Some launcher versions keep the Dock visible while a folder is open.
            }
            background = host.getMethod("getCellContentBackground");
            content = host.getMethod("getContent");
            items = loader.loadClass(prefix + "ui.CellLayout").getMethod("getShortcutAndWidgetContainer");
            Class<?> surface = background.getReturnType();
            getRadius = surface.getMethod("getRadius");
            Method resolved = surface.getDeclaredMethod("getHotSeatBGCornerRadius");
            var symbols = LauncherSymbols.resolve(loader);
            item = loader.loadClass(prefix + "icon.ItemIcon");
            info = item.getMethod("getInfo");
            appInfo = loader.loadClass(symbols.name("w3.c", "v3.c"));
            Class<?> model = loader.loadClass(prefix + "launcherCommon.mode.f");
            container = model.getMethod(symbols.name("a", "b"));
            spanX = model.getMethod(symbols.name("w9", "A9"));
            spanY = model.getMethod(symbols.name("l9", "p9"));

            module.hook(host.getDeclaredMethod("onAttachedToWindow")).intercept(chain -> {
                Object result = chain.proceed();
                View view = (View) chain.getThisObject();
                if (launcherContext(view.getContext()) != null) select(view);
                return result;
            });
            module.hook(host.getDeclaredMethod("onDetachedFromWindow")).intercept(chain -> {
                if (chain.getThisObject() == dock.get()) select(null);
                return chain.proceed();
            });
            // Radius can change on a style redraw that never requests layout.
            module.hook(resolved).intercept(chain -> {
                Object result = chain.proceed();
                if (enabled && chain.getThisObject() == plate.get() && (int) result != lastOuter) {
                    lastOuter = (int) result;
                    schedule();
                }
                return result;
            });
            HookReport.installed(POINT);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            HookReport.warn(POINT, e);
        }
    }

    private Context launcherContext(Context context) {
        while (context instanceof ContextWrapper wrapper) {
            if (launcher.isInstance(context)) return context;
            context = wrapper.getBaseContext();
        }
        return null;
    }

    private boolean folderCoversDock(View view) {
        if (published < 0 || currentFolder == null) return false;
        try {
            Object owner = launcherContext(view.getContext());
            Object folder = owner == null ? null : currentFolder.invoke(owner);
            return folder != null && (boolean) folderOpen.invoke(folder);
        } catch (ReflectiveOperationException | RuntimeException e) {
            HookReport.warn("展开时保留 Dock 圆角", e);
            currentFolder = null;
            return false;
        }
    }

    void setEnabled(boolean next) {
        if (enabled == next) return;
        enabled = next;
        View view = dock.get();
        if (view != null) observe(view, next);
        main.removeCallbacks(measure);
        lastOuter = -1;
        candidate = -1;
        if (next) schedule();
        else publish(-1);
    }

    boolean contains(View view) {
        ViewGroup group = icons.get();
        if (!enabled || group == null || view == null || view.getParent() != group) return false;
        try {
            return isDockApp(view);
        } catch (ReflectiveOperationException | RuntimeException e) {
            HookReport.warn(POINT, e);
            return false;
        }
    }

    void invalidateIcons() {
        ViewGroup group = icons.get();
        if (group == null) return;
        // Invalidate all direct icon views, including ones rebound as another type since drawing.
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (item.isInstance(child)) child.invalidate();
        }
    }

    private boolean isDockApp(View view) throws ReflectiveOperationException {
        if (!item.isInstance(view)) return false;
        Object model = info.invoke(view);
        return appInfo.isInstance(model) && (long) container.invoke(model) == -101L
                && (int) spanX.invoke(model) == 1 && (int) spanY.invoke(model) == 1;
    }

    private void select(View next) {
        View previous = dock.get();
        if (previous == next) return;
        if (previous != null && enabled) {
            observe(previous, false);
            invalidateIcons();
        }
        dock = new WeakReference<>(next);
        plate.clear();
        icons.clear();
        lastOuter = -1;
        candidate = -1;
        if (next != null && enabled) observe(next, true);
        schedule();
    }

    private void observe(View view, boolean attach) {
        ViewTreeObserver tree = view.getViewTreeObserver();
        if (!tree.isAlive()) return;
        if (attach) tree.addOnGlobalLayoutListener(layout);
        else tree.removeOnGlobalLayoutListener(layout);
    }

    private void schedule() {
        if (enabled && !main.hasCallbacks(measure)) main.postDelayed(measure, 80);
    }

    private void measure() {
        if (!enabled) return;
        int next = -1;
        int visibleOuter = -1;
        View view = dock.get();
        try {
            if (view != null && view.isAttachedToWindow()) {
                // Keep the last stable geometry while a different activity covers the launcher.
                if (view.getWindowVisibility() != View.VISIBLE || folderCoversDock(view)) return;
                View bg = (View) background.invoke(view);
                if (bg != plate.get()) plate = new WeakReference<>(bg);
                Object cells = content.invoke(view);
                if (bg != null && bg.isShown() && bg.getWidth() > 0 && bg.getHeight() > 0 && cells != null
                        && items.invoke(cells) instanceof ViewGroup children) {
                    if (children != icons.get()) {
                        invalidateIcons();
                        icons = new WeakReference<>(children);
                        if (published >= 0) invalidateIcons();
                    }
                    int radius = (int) getRadius.invoke(bg);
                    visibleOuter = Math.round(DesktopRadiusSettings.fitRadius(radius, bg.getWidth(), bg.getHeight()));
                    next = measuredRadius(bg, children, radius);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            reportedOuter = -1;
            HookReport.warn(POINT, e);
        }
        // Re-layout/rebinding may temporarily expose empty or scaled cells. Publish stable pixels.
        if (candidate != next || candidateOuter != visibleOuter) {
            candidate = next;
            candidateOuter = visibleOuter;
            schedule();
        } else {
            if (next >= 0 && (visibleOuter != reportedOuter || next != reportedInner)) {
                reportedOuter = visibleOuter;
                reportedInner = next;
                HookReport.hit(POINT, "Dock 外框 " + visibleOuter + " px，图标目标 " + next + " px");
            }
            publish(next);
        }
    }

    private int measuredRadius(View bg, ViewGroup children, int radius) throws ReflectiveOperationException {
        Matrix global = new Matrix();
        bg.transformMatrixToGlobal(global);
        Matrix toPlate = new Matrix();
        if (!global.invert(toPlate)) return -1;
        int[] values = new int[children.getChildCount()];
        int count = 0;
        for (int i = 0; i < children.getChildCount(); i++) {
            View child = children.getChildAt(i);
            if (!child.isShown() || child.getWidth() <= 0 || !isDockApp(child)) continue;
            Drawable art = ((TextView) child).getCompoundDrawables()[1];
            if (art == null || art.getBounds().isEmpty()) continue;
            // ItemIcon draws the top compound drawable centered horizontally at paddingTop.
            RectF rect = new RectF(art.getBounds());
            float localSide = Math.min(rect.width(), rect.height());
            rect.offset((child.getWidth() - art.getIntrinsicWidth()) / 2, child.getPaddingTop());
            Matrix transform = new Matrix();
            child.transformMatrixToGlobal(transform);
            transform.postConcat(toPlate);
            if (!transform.mapRect(rect)) continue;
            int value = innerRadius(bg.getWidth(), bg.getHeight(), radius, rect, localSide);
            if (value >= 0) values[count++] = value;
        }
        if (count == 0) return -1;
        Arrays.sort(values, 0, count);
        return values[count / 2];
    }

    static int innerRadius(int width, int height, int outer, RectF art, float localSide) {
        if (width <= 0 || height <= 0 || outer < 0 || !Float.isFinite(localSide) || localSide <= 0
                || art.isEmpty() || !(art.left >= -1f && art.top >= -1f
                && art.right <= width + 1f && art.bottom <= height + 1f)) return -1;
        float gap = width >= height ? (art.top + height - art.bottom) * .5f
                : (art.left + width - art.right) * .5f;
        float side = Math.min(art.width(), art.height());
        float visible = DesktopRadiusSettings.fitRadius(outer, width, height);
        float inner = Math.max(0, Math.min(side * .5f, visible - Math.max(0, gap)));
        return Math.round(inner * localSide / side);
    }

    private void publish(int next) {
        if (next == published) return;
        published = next;
        onChanged.accept((float) next);
    }
}
