package com.aritxonly.myhypermodifier;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.view.View;
import android.view.ViewGroup;
import android.view.inspector.WindowInspector;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/** App artwork on the face of a multi-cell workspace folder. */
final class FolderPreviewIcons {
    static final String POINT = "大文件夹预览图标";
    private static final String CLASSIC = "经典大文件夹预览合成";
    private static final String PREFIX = "com.bbk.launcher2.";
    private final XposedModule module;
    private final ClassLoader loader;
    private final LauncherIconSize sizes;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final WeakHashMap<View, Boolean> clicks = new WeakHashMap<>();
    private final WeakHashMap<View, Boolean> classicHosts = new WeakHashMap<>();
    private final Map<Drawable, Boolean> painted = Collections.synchronizedMap(new WeakHashMap<>());
    private final ThreadLocal<ClassicFrame> composing = new ThreadLocal<>();
    private record Style(float dock, float desktop, int percent) {
        boolean active() { return dock >= 0 || desktop >= 0 || percent >= 0; }
    }
    private record ClassicFrame(View host, Drawable preview, long folderId, Style style) {}
    private volatile Style style = new Style(-1, -1, -1);
    private Class<?> click, clickContainer, classicHostType, appInfo;
    private Method viewInfo, folderOfClick, container, spanX, spanY, id, folderInfo;
    private Method classicPreview, leftPreview, refreshPreview, name, owner, userHandle;
    private Method classicFolder, classicView, itemView;
    private Field previewModel;

    FolderPreviewIcons(XposedModule module, ClassLoader loader) {
        this.module = module;
        this.loader = loader;
        sizes = new LauncherIconSize(loader);
    }

    void install() {
        LauncherSymbols symbols = LauncherSymbols.resolve(loader);
        try {
            Class<?> item = loader.loadClass(PREFIX + "launcherCommon.mode.f");
            appInfo = loader.loadClass(symbols.name("w3.c", "v3.c"));
            viewInfo = loader.loadClass(PREFIX + "icon.ItemIcon").getMethod("getInfo");
            itemView = item.getMethod("getItemIcon");
            id = item.getMethod("getId");
            container = item.getMethod(symbols.name("a", "b"));
            spanX = item.getMethod(symbols.name("w9", "A9"));
            spanY = item.getMethod(symbols.name("l9", "p9"));
            name = item.getMethod(symbols.name("N2", "O2"));
            owner = item.getMethod(symbols.name("M2", "N2"));
            userHandle = owner.getReturnType().getMethod("b");
        } catch (ReflectiveOperationException | LinkageError error) {
            HookReport.warn(POINT, error);
            HookReport.warn(CLASSIC, error);
            return;
        }
        try {
            Class<?> type = loader.loadClass(PREFIX + "folder.OriginFolderClickIcon");
            clickContainer = loader.loadClass(PREFIX + "folder.ContainerForIconInFolder");
            folderOfClick = type.getMethod("getOriginFolderIcon");
            folderInfo = folderOfClick.getReturnType().getMethod("getInfo");
            track(type, clicks);
            click = type;
            HookReport.installed(POINT);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            HookReport.warn(POINT, error);
        }
        try {
            installClassic(symbols);
            HookReport.installed(CLASSIC);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            HookReport.warn(CLASSIC, error);
        }
    }

    private void track(Class<?> type, WeakHashMap<View, Boolean> views) throws ReflectiveOperationException {
        module.hook(type.getDeclaredMethod("onAttachedToWindow")).intercept(chain -> {
            Object result = chain.proceed();
            View view = (View) chain.getThisObject();
            views.put(view, Boolean.TRUE);
            if (views == classicHosts) main.post(() -> refreshClassic(view));
            return result;
        });
        module.hook(type.getDeclaredMethod("onDetachedFromWindow")).intercept(chain -> {
            views.remove((View) chain.getThisObject());
            return chain.proceed();
        });
    }

    boolean contains(View view) {
        if (click == null || !click.isInstance(view) || !clickContainer.isInstance(view.getParent())) return false;
        try {
            Object folder = folderOfClick.invoke(view);
            if (folder == null) return false;
            Object model = folderInfo.invoke(folder);
            Object child = viewInfo.invoke(view);
            return largeDesktopFolder(model) && appInfo.isInstance(child)
                    && (long) container.invoke(child) == (long) id.invoke(model);
        } catch (ReflectiveOperationException | RuntimeException error) {
            HookReport.warn(POINT, error);
            return false;
        }
    }

    private boolean largeDesktopFolder(Object model) throws ReflectiveOperationException {
        return model != null && (long) container.invoke(model) == -100L
                && ((int) spanX.invoke(model) > 1 || (int) spanY.invoke(model) > 1);
    }

    void update(float dockPx, float desktopPx, int percent) {
        Style next = new Style(dockPx, desktopPx, percent);
        if (next.equals(style)) return;
        style = next;
        // Hooks may be installed after the workspace is laid out, including the first time
        // the user enables the feature. Those views never emitted an attach callback to us.
        ArrayDeque<View> queue = new ArrayDeque<>(WindowInspector.getGlobalWindowViews());
        while (!queue.isEmpty()) {
            View view = queue.removeFirst();
            if (click != null && click.isInstance(view)) clicks.put(view, Boolean.TRUE);
            if (classicHostType != null && classicHostType.isInstance(view)) classicHosts.put(view, Boolean.TRUE);
            if (view instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) queue.addLast(group.getChildAt(i));
            }
        }
        invalidateVisibleIcons();
        for (View host : classicHosts.keySet().toArray(new View[0])) refreshClassic(host);
    }

    void invalidateVisibleIcons() {
        for (View view : clicks.keySet()) view.invalidate();
    }

    Bitmap renderPreview(Bitmap source, int width, int height, float dockPx, float desktopPx,
                         int percent, AdaptiveIconDrawable adaptive) {
        int reference = dockPx >= 0 || desktopPx >= 0 ? sizes.read(source) : 0;
        return render(source, width, height, dockPx, desktopPx, percent, adaptive, reference);
    }

    static Bitmap render(Bitmap source, int width, int height, float dockPx, float desktopPx,
                         int percent, AdaptiveIconDrawable adaptive, int reference) {
        if (source == null || source.isRecycled() || width <= 0 || height <= 0
                || (dockPx < 0 && desktopPx < 0 && percent < 0)
                || ((dockPx >= 0 || desktopPx >= 0) && reference <= 0)) return null;
        if (source.getConfig() == Bitmap.Config.HARDWARE) source = source.copy(Bitmap.Config.ARGB_8888, false);
        if (source == null) return null;
        Rect bounds = paddedArt(source);
        int bw = source.getWidth(), bh = source.getHeight();
        int visibleWidth = Math.max(1, Math.round((float) width * bounds.width() / bw));
        int visibleHeight = Math.max(1, Math.round((float) height * bounds.height() / bh));
        float scale = reference > 0 ? (float) Math.min(visibleWidth, visibleHeight) / reference : 1;
        boolean padded = bounds.width() != bw || bounds.height() != bh;
        Bitmap art = padded ? Bitmap.createBitmap(source, bounds.left, bounds.top, bounds.width(), bounds.height()) : source;
        Bitmap result = dockPx >= 0
                ? DockIconArtwork.render(art, visibleWidth, visibleHeight, dockPx * scale, -1, -1, adaptive)
                : DockIconArtwork.renderDesktop(art, visibleWidth, visibleHeight, desktopPx * scale, percent, adaptive);
        if (!padded || result == null) return result;
        Bitmap paddedResult = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        paddedResult.setDensity(source.getDensity());
        new Canvas(paddedResult).drawBitmap(result, null, bounds, null);
        return paddedResult;
    }

    // Xa() places a centered icon in a larger transparent bitmap before scaling it to its slot.
    private static Rect paddedArt(Bitmap source) {
        int w = source.getWidth(), h = source.getHeight();
        Rect full = new Rect(0, 0, w, h);
        if (!source.hasAlpha() || w != h) return full;
        int[] row = new int[w];
        int l = w, t = h, r = 0, b = 0;
        for (int y = 0; y < h; y++) {
            source.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) {
                if ((row[x] >>> 24) == 0) continue;
                l = Math.min(l, x);
                r = Math.max(r, x + 1);
                t = Math.min(t, y);
                b = y + 1;
            }
        }
        if (r <= l || b <= t || l == 0 || t == 0 || Math.abs(l - t) > 1
                || Math.abs(l - (w - r)) > 1 || Math.abs(t - (h - b)) > 1
                || Math.abs((r - l) - (b - t)) > 1) return full;
        return new Rect(l, t, r, b);
    }

    private void installClassic(LauncherSymbols symbols) throws ReflectiveOperationException {
        Class<?> folder = loader.loadClass(PREFIX + "folder.FolderIcon");
        classicPreview = folder.getMethod("getPreviewIcon");
        leftPreview = folder.getMethod("getLeftFolderIconDrawable");
        Class<?> preview = classicPreview.getReturnType();
        previewModel = preview.getField("i");
        classicFolder = previewModel.getType().getMethod("getFolder");
        classicView = classicFolder.getReturnType().getMethod("getFolderIcon");
        refreshPreview = preview.getMethod("S", boolean.class, boolean.class, boolean.class, boolean.class,
                loader.loadClass(symbols.name("w3.l", "v3.l")), String.class);
        Method compose = preview.getDeclaredMethod("W", boolean.class, boolean.class, int.class,
                int.class, int.class, int.class, boolean.class, String.class);
        Method load = loader.loadClass(symbols.name("g4.i", "f4.i")).getDeclaredMethod("M",
                loader.loadClass(PREFIX + "launcherCommon.mode.e"), int.class, int.class, int.class,
                int.class, boolean.class, boolean.class, String.class);
        module.hook(compose).intercept(chain -> {
            Style current = style;
            ClassicFrame prior = composing.get();
            if (prior != null) composing.remove();
            try {
                if (current.active()) {
                    try {
                        Drawable drawable = (Drawable) chain.getThisObject();
                        Object model = previewModel.get(drawable);
                        if (largeDesktopFolder(model)) {
                            Object host = itemView.invoke(model);
                            if (!folder.isInstance(host)) {
                                Object ownerFolder = classicFolder.invoke(model);
                                host = ownerFolder == null ? null : classicView.invoke(ownerFolder);
                            }
                            if (folder.isInstance(host) && (classicPreview.invoke(host) == drawable
                                    || leftPreview.invoke(host) == drawable)) {
                                composing.set(new ClassicFrame((View) host, drawable, (long) id.invoke(model), current));
                            }
                        }
                    } catch (ReflectiveOperationException | RuntimeException error) { HookReport.warn(CLASSIC, error); }
                }
                return chain.proceed();
            } finally {
                ClassicFrame finished = composing.get();
                if (prior == null) composing.remove(); else composing.set(prior);
                // The launcher's icon worker can finish an earlier preview after a settings change.
                if (finished != null && finished.style != style) {
                    painted.put(finished.preview, Boolean.TRUE);
                    main.post(() -> refreshClassic(finished.host));
                }
            }
        });
        // W obtains the final bitmap for each child through M, then constructs and positions q0.
        module.hook(load).intercept(chain -> {
            Object stock = chain.proceed();
            ClassicFrame frame = composing.get();
            Object child = chain.getArg(0);
            if (frame == null || frame.style != style || !(stock instanceof Bitmap bitmap) || !appInfo.isInstance(child)
                    || !"Launcher.FolderIconDrawable".equals(chain.getArg(7))) return stock;
            try {
                if ((long) container.invoke(child) != frame.folderId) return stock;
                Context context = frame.host.getContext();
                ComponentName component = (ComponentName) name.invoke(child);
                Object profile = owner.invoke(child);
                AdaptiveIconDrawable adaptive = component == null || profile == null ? null
                        : DockIconRenderer.adaptiveIcon(context, component, (UserHandle) userHandle.invoke(profile),
                                context.getResources().getDisplayMetrics().densityDpi);
                Bitmap rendered = renderPreview(bitmap, bitmap.getWidth(), bitmap.getHeight(), frame.style.dock,
                        frame.style.desktop, frame.style.percent, adaptive);
                if (rendered != null && frame.style == style) {
                    painted.put(frame.preview, Boolean.TRUE);
                    HookReport.hit(CLASSIC);
                    return rendered;
                }
            } catch (ReflectiveOperationException | RuntimeException error) { HookReport.warn(CLASSIC, error); }
            return stock;
        });
        track(folder, classicHosts);
        classicHostType = folder;
    }

    private void refreshClassic(View host) {
        if (host == null || !host.isAttachedToWindow()) return;
        try {
            Object model = viewInfo.invoke(host);
            if (!largeDesktopFolder(model)) return;
            Drawable preview = (Drawable) classicPreview.invoke(host);
            Drawable left = (Drawable) leftPreview.invoke(host);
            refreshClassicDrawable(preview, model);
            if (left != preview) refreshClassicDrawable(left, model);
        } catch (ReflectiveOperationException | RuntimeException error) { HookReport.warn(CLASSIC, error); }
    }

    private void refreshClassicDrawable(Drawable drawable, Object model) throws ReflectiveOperationException {
        if (drawable == null || (!style.active() && !painted.containsKey(drawable))) return;
        // S(false,true,false,false,...) -> g(true,false,false,...) -> W(true,false,...).
        // W bypasses the per-item drawable cache, then V recomposites the visible preview.
        refreshPreview.invoke(drawable, false, true, false, false, model, "OriginModifier");
        if (!style.active()) painted.remove(drawable);
    }
}
