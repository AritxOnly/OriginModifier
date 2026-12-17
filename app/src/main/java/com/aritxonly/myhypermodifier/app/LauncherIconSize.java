package com.aritxonly.myhypermodifier;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.util.DisplayMetrics;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;

/** Display size of a regular launcher icon before a folder scales it into a preview slot. */
final class LauncherIconSize {
    private final ClassLoader loader;
    private volatile ScreenIconSide screen;
    private volatile boolean screenUnavailable;

    LauncherIconSize(ClassLoader loader) { this.loader = loader; }

    // IconClipUtils.c uses u8.d.h(layout, desktopMode, sizePreset, metrics) for the
    // destination width of regular 1x1 icons. A framework template still has theme pixels.
    int read(Bitmap bitmap) {
        if (screenUnavailable) return 0;
        ScreenIconSide sizes = screen;
        if (sizes == null) {
            try {
                screen = sizes = new ScreenIconSide(loader);
            } catch (ReflectiveOperationException | LinkageError e) {
                screenUnavailable = true;
                HookReport.warn("Launcher icon display size unavailable", e);
                return 0;
            }
        }
        try {
            return sizes.read(bitmap);
        } catch (LinkageError error) {
            screenUnavailable = true;
            HookReport.warn("Launcher icon size access unavailable", error);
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
            var symbols = LauncherSymbols.resolve(loader);
            app = loader.loadClass("com.bbk.launcher2.launcherCommon.BaseApplication").getMethod("d");
            currentLayout = handle(loader.loadClass(symbols.name("g4.o", "f4.o")), "c", int.class);
            sizePreset = handle(loader.loadClass(symbols.name("g4.p", "f4.p")), "b", int.class);
            Class<?> services = loader.loadClass(symbols.name("g4.d", "f4.d"));
            provider = services.getMethod("a");
            cellAdapter = loader.loadClass(symbols.name("q7.a", "p7.a")).getMethod("q");
            environment = handle(services, "r", Object.class);
            desktopMode = handle(loader.loadClass("com.bbk.launcher2.launcherCommon.environment.IEnvironmentMain"),
                    symbols.name("P0", "Q0"), boolean.class, Object.class);
            Class<?> themes = loader.loadClass(symbols.name("j5.b", "i5.b"));
            themeManager = handle(themes, symbols.name("W", "X"), Object.class);
            thirdTheme = handle(themes, symbols.name("y0", "z0"), boolean.class, Object.class);
            width = loader.loadClass(symbols.name("u8.d", "t8.d")).getMethod("h", int.class, Boolean.class, int.class, DisplayMetrics.class);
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
}
