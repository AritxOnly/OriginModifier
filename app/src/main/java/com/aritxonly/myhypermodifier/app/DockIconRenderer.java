package com.aritxonly.myhypermodifier;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;
import io.github.libxposed.api.XposedModule;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.WeakHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Draws private app artwork in the Dock and in an open desktop folder. */
final class DockIconRenderer {
    private static final String POINT = "Dock 图标绘制";
    private final XposedModule module;
    private final ClassLoader loader;
    private final LauncherDockGeometry geometry;
    private final FolderPreviewIcons previews;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(0, 1, 15,
            TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    private final WeakHashMap<View, Entry> entries = new WeakHashMap<>();
    private final View.OnAttachStateChangeListener reparent = new View.OnAttachStateChangeListener() {
        @Override public void onViewDetachedFromWindow(View view) { view.invalidate(); }
        @Override public void onViewAttachedToWindow(View view) {
            // The launcher can move the very same view from the Dock to a workspace cell.
            view.removeOnAttachStateChangeListener(this);
            entries.remove(view);
            view.invalidate();
        }
    };
    private final ThreadLocal<Frame> drawing = new ThreadLocal<>();
    private Method info, component, owner, handle;
    private ExpandedFolderIcons folders;
    private Method isDark, bypassDark;
    private ColorFilter darken;
    private Style style = new Style(-1f, -1f, -1);

    private enum Surface {
        DOCK(POINT), FOLDER(ExpandedFolderIcons.POINT), PREVIEW(FolderPreviewIcons.POINT);
        final String point;
        Surface(String point) { this.point = point; }
    }
    private record Style(float target, float desktop, int percent) {}
    private record Key(Bitmap source, int generation, int width, int height, int density,
                       ComponentName component, UserHandle user, Style style, Surface surface) {}
    private static final class Entry {
        final Key key;
        final Paint paint = new Paint();
        Bitmap artwork;
        Runnable pending;
        int retries;
        Entry(Key key) { this.key = key; }
    }
    private static final class Frame {
        final View view;
        final BitmapDrawable stock;
        final Canvas canvas;
        final Entry entry;
        boolean drawingVendorContent;
        Frame(View view, BitmapDrawable stock, Canvas canvas, Entry entry) {
            this.view = view;
            this.stock = stock;
            this.canvas = canvas;
            this.entry = entry;
        }
    }

    DockIconRenderer(XposedModule module, ClassLoader loader, LauncherDockGeometry geometry, FolderPreviewIcons previews) {
        this.module = module;
        this.loader = loader;
        this.geometry = geometry;
        this.previews = previews;
    }

    void install() {
        String prefix = "com.bbk.launcher2.";
        try {
            LauncherSymbols symbols = LauncherSymbols.resolve(loader);
            Class<?> item = loader.loadClass(prefix + "icon.ItemIcon");
            Class<?> model = loader.loadClass(prefix + "launcherCommon.mode.f");
            info = item.getMethod("getInfo");
            try {
                folders = ExpandedFolderIcons.resolve(loader, symbols, info, model);
            } catch (ReflectiveOperationException | LinkageError error) {
                HookReport.warn(ExpandedFolderIcons.POINT, error);
            }
            component = model.getMethod(symbols.name("N2", "O2"));
            owner = model.getMethod(symbols.name("M2", "N2"));
            handle = owner.getReturnType().getMethod("b");
            // q0 can share artwork across views while keeping each callback's animation node.
            Class<?> q0 = loader.loadClass(prefix + "launcherCommon.util.q0");
            Class<?> dark = loader.loadClass(prefix + "launcherCommon.util.h0");
            isDark = dark.getMethod("b");
            bypassDark = dark.getMethod("d");
            darken = (ColorFilter) dark.getField("T").get(null);
            interceptDrawable(q0.getDeclaredMethod("draw", Canvas.class), true);
            interceptDrawable(BitmapDrawable.class.getDeclaredMethod("draw", Canvas.class), false);
            module.hook(item.getDeclaredMethod("onDraw", Canvas.class)).intercept(chain -> {
                if ((style.target < 0 && style.desktop < 0 && style.percent < 0)
                        || Looper.myLooper() != Looper.getMainLooper()) return chain.proceed();
                Frame prior = drawing.get();
                if (prior != null) drawing.remove();
                try {
                    TextView view = (TextView) chain.getThisObject();
                    Surface surface = null;
                    try {
                        if (style.target >= 0 && geometry.contains(view)) surface = Surface.DOCK;
                        else if (folders != null && folders.contains(view)) surface = Surface.FOLDER;
                        else if (previews.contains(view)) surface = Surface.PREVIEW;
                        if (surface != null) {
                            Frame frame = frame(view, (Canvas) chain.getArg(0), surface);
                            if (frame != null) drawing.set(frame);
                        }
                    } catch (ReflectiveOperationException | RuntimeException e) {
                        HookReport.warn(surface == null ? ExpandedFolderIcons.POINT : surface.point, e);
                    }
                    return chain.proceed();
                } finally {
                    if (prior == null) drawing.remove(); else drawing.set(prior);
                }
            });
            HookReport.installed(POINT);
            if (folders != null) HookReport.installed(ExpandedFolderIcons.POINT);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            HookReport.warn(POINT, e);
            HookReport.warn(ExpandedFolderIcons.POINT, e);
            HookReport.warn(FolderPreviewIcons.POINT, e);
        }
    }

    private void interceptDrawable(Method method, boolean vendor) {
        module.hook(method).intercept(chain -> {
            Frame frame = drawing.get();
            if (frame == null || frame.stock != chain.getThisObject())
                return chain.proceed();
            BitmapDrawable stock = frame.stock;
            Canvas canvas = (Canvas) chain.getArg(0);
            if (canvas != frame.canvas && (vendor || !frame.drawingVendorContent)) return chain.proceed();
            if (vendor && stock.getCallback() == frame.view) {
                // p0.c records into the RenderNode keyed by this callback. Keep the node,
                // its native press/launch animations, alpha and shader. The only replaced
                // operation is BitmapDrawable.draw as q0 records this particular view.
                frame.drawingVendorContent = true;
                try { return chain.proceed(); } finally { frame.drawingVendorContent = false; }
            }
            Paint paint = frame.entry.paint;
            paint.set(stock.getPaint());
            if (vendor) {
                // A borrowed drawable can still have another view's (or the global) node.
                // Draw privately on this canvas, leaving that node with its original artwork.
                paint.setAlpha(stock.getAlpha());
                try {
                    if (!(boolean) bypassDark.invoke(stock))
                        paint.setColorFilter((boolean) isDark.invoke(stock) ? darken : null);
                } catch (ReflectiveOperationException e) {
                    HookReport.warn(frame.entry.key.surface.point, e);
                    return chain.proceed();
                }
            }
            canvas.drawBitmap(frame.entry.artwork, null, stock.getBounds(), paint);
            HookReport.hit(frame.entry.key.surface.point);
            return null;
        });
    }

    private Frame frame(TextView view, Canvas canvas, Surface surface) throws ReflectiveOperationException {
        // setCompoundDrawablesFromCache can replace the top without changing getIcon().
        Drawable top = view.getCompoundDrawables()[1];
        if (!(top instanceof BitmapDrawable stock) || stock.getGravity() != Gravity.FILL) return null;
        Bitmap source = stock.getBitmap();
        Rect bounds = stock.getBounds();
        if (source == null || source.isRecycled() || bounds.isEmpty()) return null;
        Object model = info.invoke(view);
        if (model == null) return null;
        Object user = owner.invoke(model);
        UserHandle profile = user == null ? null : (UserHandle) handle.invoke(user);
        ComponentName name = (ComponentName) component.invoke(model);
        if (profile == null || name == null) return null;
        Key key = new Key(source, source.getGenerationId(), bounds.width(), bounds.height(),
                view.getResources().getDisplayMetrics().densityDpi, name, profile, style, surface);
        Entry old = entries.get(view);
        if (old != null && old.key.equals(key))
            return old.artwork == null ? null : new Frame(view, stock, canvas, old);
        Entry entry = new Entry(key);
        if (old == null) view.addOnAttachStateChangeListener(reparent);
        else if (old.pending != null) worker.remove(old.pending);
        entries.put(view, entry);
        WeakReference<View> target = new WeakReference<>(view);
        Context context = view.getContext().getApplicationContext();
        entry.pending = () -> render(context, entry, target);
        worker.execute(entry.pending);
        return null;
    }

    private void render(Context context, Entry entry, WeakReference<View> target) {
        Key key = entry.key;
        if (target.get() == null || key.source.isRecycled()) return;
        Bitmap result;
        try {
            AdaptiveIconDrawable adaptive = null;
            if (key.width == key.height && key.source.getWidth() == key.source.getHeight()) {
                adaptive = adaptiveIcon(context, key.component, key.user, key.density);
            }
            Bitmap source = key.source;
            if (source.getConfig() == Bitmap.Config.HARDWARE)
                source = source.copy(Bitmap.Config.ARGB_8888, false);
            if (key.surface == Surface.PREVIEW) {
                result = previews.renderPreview(source, key.width, key.height, key.style.target,
                        key.style.desktop, key.style.percent, adaptive);
            } else if (key.surface == Surface.FOLDER && key.style.target < 0) {
                result = DockIconArtwork.renderDesktop(source, key.width, key.height, key.style.desktop,
                        key.style.percent, adaptive);
            } else {
                result = DockIconArtwork.render(source, key.width, key.height, key.style.target,
                        key.surface == Surface.FOLDER ? -1f : key.style.desktop,
                        key.surface == Surface.FOLDER ? -1 : key.style.percent, adaptive);
            }
        } catch (RuntimeException e) {
            HookReport.warn(key.surface.point, e);
            return;
        }
        main.post(() -> {
            View view = target.get();
            if (view == null || entries.get(view) != entry) return;
            entry.pending = null;
            if (result == null) {
                // The preview can be bound before the launcher's reference icon size is ready.
                if (key.surface == Surface.PREVIEW && entry.retries < 3) {
                    main.postDelayed(() -> {
                        View current = target.get();
                        if (current == null || !current.isAttachedToWindow() || entries.get(current) != entry) return;
                        entry.pending = () -> render(context, entry, target);
                        worker.execute(entry.pending);
                    }, 750L * ++entry.retries);
                }
                return;
            }
            if (!key.source.isRecycled() && key.generation == key.source.getGenerationId())
                entry.artwork = result;
            view.invalidate();
        });
    }

    static AdaptiveIconDrawable adaptiveIcon(Context context, ComponentName component, UserHandle user, int density) {
        try {
            LauncherApps apps = context.getSystemService(LauncherApps.class);
            Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(component);
            LauncherActivityInfo app = apps == null ? null : apps.resolveActivity(intent, user);
            if (app == null || !user.equals(app.getUser()) || !component.equals(app.getComponentName()))
                return null;
            Drawable icon = app.getIcon(density);
            return icon instanceof AdaptiveIconDrawable adaptive ? adaptive : null;
        } catch (RuntimeException inaccessible) {
            // A locked profile or a removed app can still have cached themed artwork.
            return null;
        }
    }

    void update(float targetRadiusPx, float desktopRadiusPx, int desktopPercent) {
        Style next = new Style(targetRadiusPx, desktopRadiusPx, desktopPercent);
        if (next.equals(style)) return;
        style = next;
        worker.getQueue().clear();
        entries.forEach((view, entry) -> {
            view.removeOnAttachStateChangeListener(reparent);
            view.invalidate();
        });
        entries.clear();
        geometry.invalidateIcons();
        if (folders != null) folders.invalidateVisibleIcons();
    }
}
