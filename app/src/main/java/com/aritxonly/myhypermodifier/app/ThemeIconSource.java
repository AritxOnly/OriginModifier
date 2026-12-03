package com.aritxonly.myhypermodifier;

import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.util.DisplayMetrics;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.util.Log;
import java.lang.ref.WeakReference;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.function.Supplier;
import io.github.libxposed.api.XposedModule;

/** The theme engine can apply a mask before the launcher receives the icon bitmap. */
final class ThemeIconSource {
    private static final String MODE = "com.bbk.launcher2.launcherCommon.mode.";
    private final Supplier<DesktopIconMasks.Masks> active;
    private final Class<?> appInfo;
    private final ClassLoader loader;
    private volatile ScreenIconSide screen;
    private volatile boolean screenUnavailable;
    private final Method container, spanX, spanY;
    private final ThreadLocal<DesktopIconMasks.Masks> request = new ThreadLocal<>();

    private ThemeIconSource(Supplier<DesktopIconMasks.Masks> active, ClassLoader loader)
            throws ReflectiveOperationException {
        this.active = active;
        this.loader = loader;
        appInfo = loader.loadClass("w3.c");
        Class<?> info = loader.loadClass(MODE + "f");
        container = info.getMethod("a");
        spanX = info.getMethod("w9");
        spanY = info.getMethod("l9");
    }

    static ThemeIconSource install(XposedModule module, ClassLoader loader, Supplier<DesktopIconMasks.Masks> active) {
        ThemeIconSource source;
        try {
            source = new ThemeIconSource(active, loader);
        } catch (ReflectiveOperationException e) {
            Log.w("OriginModifier", "Launcher desktop item fields unavailable", e);
            return null;
        }
        try {
            Class<?> item = loader.loadClass(MODE + "e");
            Class<?> engine = loader.loadClass("com.vivo.content.IconRedrawManger");
            Class<?> type = loader.loadClass(engine.getName() + "$IconTemplate");
            Templates templates = new Templates(engine, type);
            Method themed = engine.getDeclaredMethod("createThemePackageIconsBitmap", Bitmap.class,
                    type, boolean.class);
            Method cache = loader.loadClass("v3.f").getDeclaredMethod("c0", Intent.class,
                    loader.loadClass("com.bbk.launcher2.launcherCommon.environment.compat.usercompat.UserHandleCompat"),
                    item, loader.loadClass(MODE + "a"), String.class);
            Method morph = loader.loadClass("com.bbk.launcher2.icon.data.iconcache.IconManager")
                    .getDeclaredMethod("getMorphItemBitmap", Context.class, item, String.class,
                            String.class, Drawable.class, int.class);
            source.bind(module, cache, 2);
            source.bind(module, morph, 1);
            module.hook(themed).intercept(chain -> {
                DesktopIconMasks.Masks masks = active.get();
                if (masks == null || source.request.get() != masks) return chain.proceed();
                Object stock = chain.getArg(1);
                if (stock == null) return chain.proceed();
                Bitmap original = (Bitmap) templates.mask.get(stock);
                if (original == null) return chain.proceed();
                int side = masks.absolute() ? source.screenSide(original) : 0;
                if (masks.absolute() && side <= 0) return chain.proceed();
                Object replacement = templates.replace(chain.getThisObject(), stock, masks, side, original);
                if (replacement == stock) return chain.proceed();
                return chain.proceed(new Object[]{chain.getArg(0), replacement, chain.getArg(2)});
            });
        } catch (ReflectiveOperationException e) {
            Log.w("OriginModifier", "Launcher framework theme icon template unavailable", e);
        }
        return source;
    }

    // IconClipUtils.c uses u8.d.h(layout, desktopMode, sizePreset, metrics) for the
    // destination width of regular 1x1 icons. A framework template still has theme pixels.
    private int screenSide(Bitmap bitmap) {
        if (screenUnavailable) return 0;
        ScreenIconSide sizes = screen;
        if (sizes == null) {
            try {
                screen = sizes = new ScreenIconSide(loader);
            } catch (ReflectiveOperationException | LinkageError e) {
                screenUnavailable = true;
                Log.w("OriginModifier", "Launcher icon display size unavailable", e);
                return 0;
            }
        }
        try {
            return sizes.read(bitmap);
        } catch (LinkageError error) {
            screenUnavailable = true;
            Log.w("OriginModifier", "Launcher icon size access unavailable", error);
            return 0;
        } catch (Error error) {
            throw error;
        } catch (Throwable unavailable) {
            // The environment can still be initializing. A later request can obtain the size.
            return 0;
        }
    }

    private static final class ScreenIconSide {
        final Method app, provider, cellAdapter, width;
        final MethodHandle currentLayout, sizePreset, environment, desktopMode, themeManager, thirdTheme;
        private volatile Resources resources;
        private volatile Frame last;

        private record Frame(WeakReference<Bitmap> template, int generation, int layout, int preset,
                             boolean desktopMode, boolean thirdTheme, int width, int height,
                             int density, int widthDp, int heightDp, int side) {}

        ScreenIconSide(ClassLoader loader) throws ReflectiveOperationException {
            app = loader.loadClass("com.bbk.launcher2.launcherCommon.BaseApplication").getMethod("d");
            currentLayout = handle(loader.loadClass("g4.o"), "c", int.class);
            sizePreset = handle(loader.loadClass("g4.p"), "b", int.class);
            Class<?> services = loader.loadClass("g4.d");
            provider = services.getMethod("a");
            cellAdapter = loader.loadClass("q7.a").getMethod("q");
            environment = handle(services, "r", Object.class);
            desktopMode = handle(loader.loadClass("com.bbk.launcher2.launcherCommon.environment.IEnvironmentMain"),
                    "P0", boolean.class, Object.class);
            Class<?> themes = loader.loadClass("j5.b");
            themeManager = handle(themes, "W", Object.class);
            thirdTheme = handle(themes, "y0", boolean.class, Object.class);
            width = loader.loadClass("u8.d").getMethod("h", int.class, Boolean.class, int.class, DisplayMetrics.class);
        }

        private static MethodHandle handle(Class<?> owner, String name, Class<?> result, Class<?>... args)
                throws ReflectiveOperationException {
            return MethodHandles.publicLookup().unreflect(owner.getMethod(name)).asType(MethodType.methodType(result, args));
        }

        int read(Bitmap template) throws Throwable {
            Resources res = resources;
            if (res == null) {
                Context context = (Context) app.invoke(null);
                if (context == null) return 0;
                resources = res = context.getResources();
            }
            Object env = (Object) environment.invokeExact();
            Object themes = (Object) themeManager.invokeExact();
            if (env == null || themes == null) return 0;
            int layout = (int) currentLayout.invokeExact();
            if (layout == 6) return 0;
            int preset = (int) sizePreset.invokeExact();
            boolean mode = (boolean) desktopMode.invokeExact(env);
            boolean third = (boolean) thirdTheme.invokeExact(themes);
            DisplayMetrics dm = res.getDisplayMetrics();
            var config = res.getConfiguration();
            int generation = template.getGenerationId();
            Frame previous = last;
            if (previous != null && previous.template.get() == template && previous.generation == generation
                    && previous.layout == layout && previous.preset == preset && previous.desktopMode == mode
                    && previous.thirdTheme == third && previous.width == dm.widthPixels && previous.height == dm.heightPixels
                    && previous.density == dm.densityDpi && previous.widthDp == config.screenWidthDp
                    && previous.heightDp == config.screenHeightDp) return previous.side;

            Object host = provider.invoke(null);
            if (host == null) return 0;
            Object adapter = cellAdapter.invoke(host);
            if (adapter == null) return 0;
            int side = (int) width.invoke(adapter, layout, mode, preset, dm);
            if (side > 0) last = new Frame(new WeakReference<>(template), generation, layout, preset, mode,
                    third, dm.widthPixels, dm.heightPixels, dm.densityDpi, config.screenWidthDp, config.screenHeightDp, side);
            return side;
        }
    }

    private void bind(XposedModule module, Method method, int itemIndex) {
        module.hook(method).intercept(chain -> {
            DesktopIconMasks.Masks masks = active.get();
            if (masks == null) return chain.proceed();
            Object item = chain.getArg(itemIndex);
            DesktopIconMasks.Masks previous = request.get();
            DesktopIconMasks.Masks next = applies(item) ? masks : null;
            if (next == previous) return chain.proceed();
            request.set(next);
            try { return chain.proceed(); }
            finally {
                if (previous == null) request.remove();
                else request.set(previous);
            }
        });
    }

    boolean applies(Object item) throws ReflectiveOperationException {
        if (!appInfo.isInstance(item)) return false;
        long parent = (long) container.invoke(item);
        return (parent == -100 || parent == -101)
                && (int) spanX.invoke(item) == 1 && (int) spanY.invoke(item) == 1;
    }

    /** This engine method reads only mask and radius. Its radius selects the stock edge filter. */
    static final class Templates {
        private final Constructor<?> constructor;
        private final Field mask, radius;
        // IconTemplate is an inner class referencing its engine. Do not extend its owner lifetime.
        private volatile WeakReference<Object> last = new WeakReference<>(null);

        Templates(Class<?> engine, Class<?> type) throws ReflectiveOperationException {
            constructor = type.getDeclaredConstructor(engine);
            constructor.setAccessible(true);
            mask = type.getDeclaredField("mMaskBitmap");
            mask.setAccessible(true);
            radius = type.getDeclaredField("radius");
            radius.setAccessible(true);
        }

        Object replace(Object owner, Object stock, DesktopIconMasks.Masks masks) throws ReflectiveOperationException {
            return replace(owner, stock, masks, 0);
        }

        Object replace(Object owner, Object stock, DesktopIconMasks.Masks masks, int side)
                throws ReflectiveOperationException {
            if (stock == null) return null;
            return replace(owner, stock, masks, side, (Bitmap) mask.get(stock));
        }

        private Object replace(Object owner, Object stock, DesktopIconMasks.Masks masks, int side, Bitmap original)
                throws ReflectiveOperationException {
            if (original == null || (masks.absolute() && side <= 0)) return stock;
            Bitmap custom = masks.themeMask(original, false, side, false);
            if (custom == original) return stock;
            int stockRadius = radius.getInt(stock);
            Object cached = last.get();
            if (cached != null && mask.get(cached) == custom && radius.getInt(cached) == stockRadius) return cached;
            Object copy = constructor.newInstance(owner);
            mask.set(copy, custom);
            radius.setInt(copy, stockRadius);
            last = new WeakReference<>(copy);
            return copy;
        }
    }
}
