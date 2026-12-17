package com.aritxonly.myhypermodifier;

import io.github.libxposed.api.XposedModule;

public final class OriginHooks extends XposedModule {
    private OriginAppHooks appHooks;

    @Override public void onSystemServerStarting(SystemServerStartingParam param) {
        HookReport.listen(this, "system_server");
        AppDensity.install(this, param.getClassLoader());
    }

    private boolean iconHooksInstalled;

    @Override public void onPackageReady(PackageReadyParam param) {
        // Launcher owns the original composition pipeline and supplies the finished 1x1 artwork.
        if (!iconHooksInstalled && !"com.bbk.launcher2".equals(param.getPackageName())
                && !"android".equals(param.getPackageName()) && param.isFirstPackage()) {
            var prefs = getRemotePreferences("origin");
            if (prefs.getBoolean(PackageIconShape.ENABLED, false)) {
                iconHooksInstalled = true;
                new PackageIconShape().install(this, param.getClassLoader(), prefs);
            }
        }
        switch (param.getPackageName()) {
            case GeminiAssistant.HOST -> {
                if (GeminiAssistant.HOST.equals(android.app.Application.getProcessName())) {
                    HookReport.listen(this, GeminiAssistant.HOST);
                    new GeminiAssistant().install(this, param.getClassLoader());
                }
            }
            case "com.android.systemui", "com.vivo.systemuiplugin", "com.vivo.moodcube", "com.bbk.launcher2" -> {
                if (param.getPackageName().equals(android.app.Application.getProcessName()))
                    HookReport.listen(this, param.getPackageName());
                if (appHooks == null) appHooks = new OriginAppHooks(this);
                appHooks.onPackageReady(param);
            }
        }
    }
}
