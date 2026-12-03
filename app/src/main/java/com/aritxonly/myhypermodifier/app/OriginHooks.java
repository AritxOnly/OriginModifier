package com.aritxonly.myhypermodifier;

import io.github.libxposed.api.XposedModule;

public final class OriginHooks extends XposedModule {
    private OriginAppHooks appHooks;

    @Override public void onSystemServerStarting(SystemServerStartingParam param) {
        AppDensity.install(this, param.getClassLoader());
    }

    @Override public void onPackageReady(PackageReadyParam param) {
        switch (param.getPackageName()) {
            case "com.android.systemui", "com.vivo.systemuiplugin", "com.vivo.moodcube", "com.bbk.launcher2" -> {
                if (appHooks == null) appHooks = new OriginAppHooks(this);
                appHooks.onPackageReady(param);
            }
        }
    }
}
