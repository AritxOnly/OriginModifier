package com.aritxonly.myhypermodifier;

import android.graphics.Bitmap;

/** Select a complete launcher mapping by its compositor signature. OTA builds reuse short names. */
record LauncherSymbols(boolean updated) {
    static LauncherSymbols resolve(ClassLoader loader) {
        try {
            var method = loader.loadClass("x3.b").getDeclaredMethod("k", int.class, int.class,
                    int.class, int.class, int.class, boolean.class, Bitmap.class, Bitmap.class,
                    int.class, int.class, int.class, int.class, int.class);
            return new LauncherSymbols(method.getReturnType() == Bitmap.class);
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return new LauncherSymbols(false);
        }
    }

    String name(String original, String newer) { return updated ? newer : original; }
}
