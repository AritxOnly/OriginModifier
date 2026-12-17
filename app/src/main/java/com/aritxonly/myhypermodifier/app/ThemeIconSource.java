package com.aritxonly.myhypermodifier;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import java.lang.ref.WeakReference;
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
    private final LauncherIconSize iconSize;
    private final LauncherSymbols symbols;
    private final Method container, spanX, spanY;
    private final ThreadLocal<DesktopIconMasks.Masks> request = new ThreadLocal<>();

    private ThemeIconSource(Supplier<DesktopIconMasks.Masks> active, ClassLoader loader)
            throws ReflectiveOperationException {
        this.active = active;
        this.iconSize = new LauncherIconSize(loader);
        this.symbols = LauncherSymbols.resolve(loader);
        appInfo = loader.loadClass(symbols.name("w3.c", "v3.c"));
        Class<?> info = loader.loadClass(MODE + "f");
        container = info.getMethod(symbols.name("a", "b"));
        spanX = info.getMethod(symbols.name("w9", "A9"));
        spanY = info.getMethod(symbols.name("l9", "p9"));
    }

    static ThemeIconSource install(XposedModule module, ClassLoader loader, Supplier<DesktopIconMasks.Masks> active) {
        ThemeIconSource source;
        try {
            source = new ThemeIconSource(active, loader);
        } catch (ReflectiveOperationException e) {
            HookReport.warn("Launcher desktop item fields unavailable", e);
            return null;
        }
        try {
            Class<?> item = loader.loadClass(MODE + "e");
            Class<?> engine = loader.loadClass("com.vivo.content.IconRedrawManger");
            Class<?> type = loader.loadClass(engine.getName() + "$IconTemplate");
            Templates templates = new Templates(engine, type);
            Method themed = engine.getDeclaredMethod("createThemePackageIconsBitmap", Bitmap.class,
                    type, boolean.class);
            Method cache = loader.loadClass(source.symbols.name("v3.f", "u3.f")).getDeclaredMethod("c0", Intent.class,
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
                int side = masks.absolute() ? source.iconSize.read(original) : 0;
                if (masks.absolute() && side <= 0) return chain.proceed();
                Object replacement = templates.replace(chain.getThisObject(), stock, masks, side, original);
                if (replacement == stock) return chain.proceed();
                return chain.proceed(new Object[]{chain.getArg(0), replacement, chain.getArg(2)});
            });
        } catch (ReflectiveOperationException e) {
            HookReport.warn("Launcher framework theme icon template unavailable", e);
        }
        return source;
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
