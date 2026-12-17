package com.aritxonly.myhypermodifier;

import android.app.Application;
import android.content.ComponentCallbacks;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.SparseIntArray;
import android.view.View;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import io.github.libxposed.api.XposedModule;

/** Hooks only the launcher main process. The entries are from PD2419's installed launcher. */
final class DesktopCorners {
    private static final int FOLDER = 1, WIDGET = 2, SEARCH = 3, MENU = 4, COVER = 5;
    private final XposedModule module;
    private final ClassLoader loader;
    private final LauncherSymbols symbols;
    private final SharedPreferences prefs;
    private final MoodPreset preset = new MoodPreset();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SparseIntArray dimensions = new SparseIntArray();
    private volatile DesktopRadiusSettings values = DesktopRadiusSettings.STOCK;
    private volatile float unifiedPx = -1f;
    private volatile Resources launcherResources;
    private volatile boolean overrideDimensions;
    final SharedLauncherIcons sharedIcons;
    private final DesktopIconMasks iconMasks;
    private final LauncherSearchCorners search;
    private final LauncherSurfaceCorners surfaces;
    private final LauncherDockGeometry dockGeometry;
    private final DockIconRenderer dockIcons;
    private final FolderPreviewIcons folderPreviews;
    private float dockRadiusPx = -1f;
    private SmallFolderShape folderCover = SmallFolderShape.STOCK;
    private boolean iconRenderersInstalled;
    private Field managerInstance;
    private Method notifyIcons, currentStyle, changeIconStyle;
    private final Runnable update = this::refresh;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (p, key) -> {
        if (key == null || key.startsWith("desktop_") || key.equals("bound_level")) {
            scheduleRefresh();
        }
    };

    DesktopCorners(XposedModule module, ClassLoader loader, SharedPreferences prefs) {
        this.module = module; this.loader = loader;
        this.symbols = LauncherSymbols.resolve(loader);
        this.prefs = prefs;
        sharedIcons = new SharedLauncherIcons(module, loader);
        iconMasks = new DesktopIconMasks(module, loader, symbols);
        search = new LauncherSearchCorners(module, loader, iconMasks);
        surfaces = new LauncherSurfaceCorners(module, loader, iconMasks);
        dockGeometry = new LauncherDockGeometry(module, loader, this::updateDockRadius);
        folderPreviews = new FolderPreviewIcons(module, loader);
        dockIcons = new DockIconRenderer(module, loader, dockGeometry, folderPreviews);
    }
    void install() {
        try {
            Class<?> type = loader.loadClass(symbols.name("v9.h", "u9.h"));
            // z1() constructs the singleton. Read its published instance only after Launcher owns it.
            managerInstance = type.getDeclaredField(symbols.name("d0", "m0"));
            managerInstance.setAccessible(true);
            notifyIcons = type.getDeclaredMethod(symbols.name("t0", "L0"), int.class);
            notifyIcons.setAccessible(true);
            // MoodCube's corner notification also invalidates cached app artwork on the
            // launcher's icon worker before rebinding the workspace.
            currentStyle = type.getDeclaredMethod(symbols.name("w1", "O1"));
            changeIconStyle = type.getDeclaredMethod(symbols.name("X1", "p2"), int.class, currentStyle.getReturnType(),
                    int.class, String.class);
        } catch (ReflectiveOperationException e) { HookReport.warn("Launcher refresh", e); }
        radius("folder.OriginFolderIconBlurView","getIconRadius",FOLDER);
        radius("widget.LauncherAppWidgetViewMain","getRadius",WIDGET);
        radius("widget.quickcard.LauncherQuickCardContainerView","getRadius",WIDGET);
        radius("widget.suggestwidget.view.SuggestWidgetView","getContentRadius",WIDGET);
        for (String method : new String[]{"getDimension","getDimensionPixelSize","getDimensionPixelOffset"}) {
            try {
                module.hook(Resources.class.getDeclaredMethod(method,int.class)).intercept(chain -> {
                    if (!overrideDimensions || chain.getThisObject() != launcherResources) return chain.proceed();
                    int group = dimensions.get((int)chain.getArg(0),-1);
                    if (group < 0) return chain.proceed();
                    int dp = legacyDp(group);
                    if (dp < 0) return chain.proceed();
                    float px = dp * launcherResources.getDisplayMetrics().density;
                    if (method.equals("getDimension")) return px;
                    return Math.round(px);
                });
            } catch (ReflectiveOperationException e) { Log.w("OriginModifier",method,e); }
        }
        surfaces.install();
        search.install();
        dockGeometry.install();
        prefs.registerOnSharedPreferenceChangeListener(listener);
        preset.observe(module, main, update, this::init);
        refresh();
    }

    private int legacyDp(int group) {
        DesktopRadiusSettings current = values;
        return switch (group) {
            case FOLDER -> current.folderDp();
            case COVER -> current.unifiedDp() >= 0f ? -1 : current.folderDp();
            case WIDGET -> current.widgetDp();
            case SEARCH -> current.searchDp();
            case MENU -> current.menuDp();
            default -> -1;
        };
    }

    private void scheduleRefresh() {
        main.removeCallbacks(update);
        main.post(update);
    }

    private void radius(String type,String method,int group) {
        try {
            module.hook(loader.loadClass("com.bbk.launcher2."+type).getDeclaredMethod(method)).intercept(chain -> {
                float px = unifiedPx;
                // Widget getters already contain the launcher's scale-adjusted local radius.
                if (px >= 0f && group == WIDGET) return chain.proceed();
                if (group == FOLDER) {
                    float cover = surfaces.blurRadius((View) chain.getThisObject(), px);
                    if (cover >= 0) return cover;
                }
                int dp = legacyDp(group);
                Resources resources = launcherResources;
                if (dp < 0 || resources == null) return chain.proceed();
                return dp * resources.getDisplayMetrics().density;
            });
        } catch (ReflectiveOperationException e) { Log.w("OriginModifier",type,e); }
    }
    private void init(Application app) {
        if (launcherResources != null || !app.getPackageName().equals("com.bbk.launcher2")) return;
        sharedIcons.launcher(app);
        Resources resources = app.getResources();
        names(resources, FOLDER,"folder_bg_round_rect_radius","folder_edit_round_rect_radius");
        names(resources, COVER,"folder_icon_backboard_corner","folder_icon_enter_backboard_corner");
        names(resources, WIDGET,"all_widget_default_radius","widget_preview_corner_radius","stack_widgets_menu_container_radius");
        names(resources, MENU,"round_radius_menu","originui_vmenupopupwindow_corner_radius_rom17_0","vigour_menu_list_radius");
        for (String level : new String[]{"default","level_2","level_3","small"}) {
            names(resources, SEARCH,"originui_search2_content_corner_radius_"+level+"_rom16_0",
                    "originui_search2_content_corner_radius_"+level+"_rom13_0");
        }
        for (int level=0;level<4;level++) names(resources, MENU,"originui_vlistpopupwindow_corner_radius_leve"+level+"_rom13_5",
                "originui_vlinearmenu_corner_radius_leve"+level+"_rom13_5");
        launcherResources = resources; // Publish the completed ID table to resource readers.
        app.registerComponentCallbacks(new ComponentCallbacks() {
            @Override public void onConfigurationChanged(Configuration configuration) {
                scheduleRefresh();
            }
            @Override public void onLowMemory() {}
        });
        scheduleRefresh();
    }
    private void names(Resources resources, int group,String... names) {
        for (String name:names) {
            int id=resources.getIdentifier(name,"dimen","com.bbk.launcher2");
            if (id!=0) dimensions.put(id,group);
        }
    }
    private void refresh() {
        DesktopRadiusSettings previous = values;
        boolean active = preset.active(prefs);
        DesktopRadiusSettings next = DesktopRadiusSettings.read(prefs, active);
        Resources resources = launcherResources;
        if (next.unifiedDp() >= 0f && resources != null && !iconMasks.unifiedAvailable()) {
            next = DesktopRadiusSettings.independent(prefs);
        }
        float px = next.unifiedDp() >= 0f && resources != null
                ? next.radiusPx(resources.getDisplayMetrics().density) : -1f;
        boolean geometryChanged = px != unifiedPx;
        boolean followDock = active && prefs.getBoolean(DesktopRadiusSettings.DOCK_ICONS, false);
        if (!iconRenderersInstalled && (followDock || px >= 0 || next.iconPercent() >= 0)) {
            iconRenderersInstalled = true;
            dockIcons.install();
            folderPreviews.install();
        }
        // Disabling measurement can synchronously publish -1. Apply that transition once below.
        if (!followDock) dockRadiusPx = -1f;
        dockGeometry.setEnabled(followDock);
        boolean iconChanged = geometryChanged || next.iconChangedFrom(previous);
        boolean repaint = iconChanged || next.folderDp() != previous.folderDp()
                || next.widgetDp() != previous.widgetDp();
        if (iconChanged) {
            if (px >= 0f) iconMasks.setRadiusPx(px);
            else iconMasks.setPercent(next.iconPercent());
        }
        if (iconChanged) sharedIcons.update(SharedLauncherIcons.Style.from(next));
        values = next;
        unifiedPx = px;
        overrideDimensions = next.folderDp() >= 0 || next.widgetDp() >= 0
                || next.searchDp() >= 0 || next.menuDp() >= 0;
        boolean coverChanged = updateFolderAndDockIcons();
        if (geometryChanged) {
            surfaces.update(px);
            search.update(px);
        }
        if (repaint || coverChanged) refreshLauncherIcons(iconChanged);
    }

    private void refreshLauncherIcons(boolean iconChanged) {
        if (launcherResources == null || managerInstance == null || notifyIcons == null) return;
        try {
            Object target = managerInstance.get(null);
            if (target == null) return;
            if (iconChanged && changeIconStyle != null) {
                changeIconStyle.invoke(target, 3, currentStyle.invoke(target), 0, "OriginModifier-iconCornerChanged");
            } else {
                notifyIcons.invoke(target, 0);
            }
        } catch (ReflectiveOperationException e) { HookReport.warn("Refreshing desktop corners", e); }
    }

    private void updateDockRadius(float px) {
        if (dockRadiusPx == px) return;
        dockRadiusPx = px;
        if (updateFolderAndDockIcons()) refreshLauncherIcons(false);
    }

    private boolean updateFolderAndDockIcons() {
        if (iconRenderersInstalled) {
            dockIcons.update(dockRadiusPx, unifiedPx, values.iconPercent());
            folderPreviews.update(dockRadiusPx, unifiedPx, values.iconPercent());
        }
        Resources resources = launcherResources;
        float density = resources == null ? 0f : resources.getDisplayMetrics().density;
        var next = values.folderCover(dockRadiusPx, density);
        if (next.equals(folderCover)) return false;
        folderCover = next;
        surfaces.updateSmallFolder(next);
        return true;
    }
}
