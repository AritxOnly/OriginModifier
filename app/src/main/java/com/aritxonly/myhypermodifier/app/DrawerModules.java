package com.aritxonly.myhypermodifier;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.inspector.WindowInspector;
import android.widget.FrameLayout;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import io.github.libxposed.api.XposedModule;

/** Adds a sibling to the atomic widgets page in the launcher's own horizontal pager. */
final class DrawerModules {
    static final String ENABLED = "desktop_module_drawer";
    static final String POINT = "桌面抽屉模块标签";
    static final String LIST_POINT = "LSPosed 模块列表";
    static final String TITLE = "LSPosed 模块";
    private static final String PREFIX = "com.bbk.launcher2.ui.allapps.";
    private final SharedLauncherIcons icons;
    private final SharedPreferences preferences;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<View> drawers = Collections.newSetFromMap(new WeakHashMap<>());
    private final Runnable refresh = this::refresh;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (prefs, key) -> {
        if (key == null || ENABLED.equals(key)) {
            main.removeCallbacks(refresh);
            main.post(refresh);
        }
    };
    private Class<?> drawerType, launcherDrawerType, adapterType;
    private Field pagesField, labelsField, holderView, tabView, configDrawer, callbackDrawer;
    private Method getPager, getAdapter, getWidget, getCurrent, setCurrent, getTabs, styleTab;
    private Method inserted, removed, computingLayout, scrollWidgetToTop;

    DrawerModules(SharedLauncherIcons icons, SharedPreferences preferences) {
        this.icons = icons;
        this.preferences = preferences;
    }

    void install(XposedModule module, ClassLoader loader) {
        try {
            drawerType = loader.loadClass(PREFIX + "DrawerContainerViewMain");
            launcherDrawerType = loader.loadClass(PREFIX + "DrawerContainerView");
            adapterType = loader.loadClass(PREFIX + "DrawerViewPagerAdapter");
            getPager = drawerType.getMethod("getContentView");
            getWidget = drawerType.getMethod("getWidgetContainerView");
            getTabs = drawerType.getMethod("getTabLayout");
            Class<?> pager = getPager.getReturnType();
            getAdapter = pager.getMethod("getAdapter");
            getCurrent = pager.getMethod("getCurrentItem");
            setCurrent = pager.getMethod("setCurrentItem", int.class, boolean.class);
            inserted = adapterType.getMethod("notifyItemInserted", int.class);
            removed = adapterType.getMethod("notifyItemRemoved", int.class);
            computingLayout = loader.loadClass("androidx.recyclerview.widget.RecyclerView").getMethod("isComputingLayout");
            pagesField = adapterType.getField("a");
            labelsField = adapterType.getField("b");
            Class<?> holder = loader.loadClass(adapterType.getName() + "$a");
            holderView = holder.getField("itemView");
            Method bind = adapterType.getDeclaredMethod("a", holder, int.class);
            Method count = adapterType.getDeclaredMethod("getItemCount");
            // The previous layout used w1 for the pager. On 17.0.0.423 w1 is the scroll parent.
            boolean oldLayout = drawerType.getField("w1").getType() == pager;
            Method link = drawerType.getDeclaredMethod(oldLayout ? "C9" : "D9");
            if (link.getReturnType() != void.class) throw new NoSuchMethodException("linkTabLayoutAndViewPager");

            Class<?> tab = loader.loadClass("com.originui.widget.tabs.internal.VTabLayoutInternal$r");
            // These are anonymous classes. The OTA dex has no MemberClasses list on the drawer.
            Class<?> config = loader.loadClass(drawerType.getName() + "$k0");
            Class<?> change = loader.loadClass(drawerType.getName() + "$h0");
            Method configure = config.getDeclaredMethod("a", tab, int.class);
            Method selected = change.getDeclaredMethod("onPageSelected", int.class);
            Method scrolled = change.getDeclaredMethod("onPageScrolled", int.class, float.class, int.class);
            configDrawer = enclosingDrawer(config);
            callbackDrawer = enclosingDrawer(change);
            for (Method m : getTabs.getReturnType().getDeclaredMethods()) {
                Class<?>[] args = m.getParameterTypes();
                if (args.length == 3 && args[0] == tab && args[1] == CharSequence.class
                        && args[2] == boolean.class && m.getReturnType() == void.class) styleTab = m;
            }
            if (styleTab == null) throw new NoSuchMethodException("native tab title");
            tabView = tab.getField("i");
            try { scrollWidgetToTop = getWidget.getReturnType().getMethod("I6"); }
            catch (NoSuchMethodException ignored) { /* Optional native reselect gesture. */ }

            module.hook(count).intercept(chain -> {
                List<View> pages = pages(chain.getThisObject());
                return moduleTab(pages) == null ? chain.proceed() : pages.size();
            });
            module.hook(bind).intercept(chain -> {
                List<View> pages = pages(chain.getThisObject());
                if (moduleTab(pages) != null) {
                    FrameLayout holderRoot = (FrameLayout) holderView.get(chain.getArg(0));
                    DrawerModulePages.clearStaleChildren(holderRoot, pages.get((int) chain.getArg(1)));
                }
                return chain.proceed();
            });
            module.hook(configure).intercept(chain -> {
                View drawer = (View) configDrawer.get(chain.getThisObject());
                Object adapter = adapter(drawer);
                if (adapter != null) {
                    List<View> pages = pages(adapter);
                    int position = (int) chain.getArg(1);
                    if (moduleTab(pages) != null && (position == pages.size() - 1 || (pages.size() == 2 && position == 0))) {
                        configureTab(drawer, adapter, chain.getArg(0), position);
                        return null;
                    }
                }
                return chain.proceed();
            });
            module.hook(selected).intercept(chain -> {
                View drawer = (View) callbackDrawer.get(chain.getThisObject());
                Object adapter = adapter(drawer);
                if (adapter != null) {
                    List<View> pages = pages(adapter);
                    ModulePage.Tab tabPage = moduleTab(pages);
                    if (tabPage != null) {
                        boolean onModule = (int) chain.getArg(0) == pages.size() - 1;
                        tabPage.setSelectedPage(onModule);
                        // Only skip the launcher's business callback. Its tab mediator must still
                        // receive the real page index for swipes, selection and the indicator.
                        if (onModule) return null;
                    }
                }
                return chain.proceed();
            });
            module.hook(scrolled).intercept(chain -> {
                View drawer = (View) callbackDrawer.get(chain.getThisObject());
                Object adapter = adapter(drawer);
                if (adapter != null) {
                    List<View> pages = pages(adapter);
                    int position = (int) chain.getArg(0);
                    if (moduleTab(pages) != null && (position == pages.size() - 1
                            || (position == pages.size() - 2 && (float) chain.getArg(1) > 0f))) return null;
                }
                return chain.proceed();
            });
            module.hook(link).intercept(chain -> {
                View drawer = (View) chain.getThisObject();
                // GlobalWidgets uses a subclass with a deliberately hidden tab strip.
                if (drawer.getClass() == launcherDrawerType) {
                    drawers.add(drawer);
                    sync(drawer);
                }
                return chain.proceed();
            });
            preferences.registerOnSharedPreferenceChangeListener(listener);
            main.post(refresh);
            HookReport.installed(POINT);
            HookReport.installed(LIST_POINT);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            HookReport.warn(POINT, error);
        }
    }

    private Field enclosingDrawer(Class<?> inner) throws NoSuchFieldException {
        for (Field field : inner.getDeclaredFields()) {
            if (field.getType() == drawerType) {
                field.setAccessible(true);
                return field;
            }
        }
        throw new NoSuchFieldException(inner.getName() + " owner");
    }

    private Object adapter(View drawer) throws ReflectiveOperationException {
        Object pager = getPager.invoke(drawer);
        Object adapter = pager == null ? null : getAdapter.invoke(pager);
        return adapterType.isInstance(adapter) ? adapter : null;
    }

    @SuppressWarnings("unchecked")
    private List<View> pages(Object adapter) throws IllegalAccessException {
        return (List<View>) pagesField.get(adapter);
    }

    @SuppressWarnings("unchecked")
    private List<String> labels(Object adapter) throws IllegalAccessException {
        return (List<String>) labelsField.get(adapter);
    }

    private static ModulePage.Tab moduleTab(List<View> pages) {
        return !pages.isEmpty() && pages.get(pages.size() - 1) instanceof ModulePage.Tab tab ? tab : null;
    }

    private void configureTab(View drawer, Object adapter, Object tab, int position) throws ReflectiveOperationException {
        styleTab.invoke(getTabs.invoke(drawer), tab, labels(adapter).get(position), false);
        View button = (View) tabView.get(tab);
        if (button == null) return;
        button.setOnClickListener(v -> {
            try {
                if (adapter(drawer) != adapter) return;
                Object pager = getPager.invoke(drawer);
                if (position != (int) getCurrent.invoke(pager)) setCurrent.invoke(pager, position, true);
                else if (position == 0 && scrollWidgetToTop != null) scrollWidgetToTop.invoke(getWidget.invoke(drawer));
            } catch (ReflectiveOperationException | RuntimeException error) { HookReport.warn(POINT, error); }
        });
        if (position == pages(adapter).size() - 1) HookReport.hit(POINT);
    }

    private void refresh() {
        if (preferences.getBoolean(ENABLED, false)) {
            for (View root : WindowInspector.getGlobalWindowViews()) discover(root);
        }
        for (View drawer : drawers.toArray(new View[0])) sync(drawer);
    }

    private void discover(View view) {
        if (view.getClass() == launcherDrawerType) drawers.add(view);
        else if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) discover(group.getChildAt(i));
        }
    }

    private void sync(View drawer) {
        try {
            Object adapter = adapter(drawer);
            if (adapter == null) return;
            List<View> pages = pages(adapter);
            List<String> labels = labels(adapter);
            ModulePage.Tab tab = moduleTab(pages);
            boolean enabled = preferences.getBoolean(ENABLED, false);
            if (tab == null && (!enabled || pages.size() != labels.size()
                    || DrawerModulePages.widgetIndex(pages, getWidget.invoke(drawer)) < 0)) return;
            ViewGroup pager = (ViewGroup) getPager.invoke(drawer);
            boolean installed = tab != null;
            if (enabled != installed && (boolean) computingLayout.invoke(pager.getChildAt(0))) {
                main.removeCallbacks(refresh);
                main.post(refresh);
                return;
            }
            if (enabled) {
                if (tab == null) {
                    tab = new ModulePage.Tab(drawer.getContext(), icons);
                    DrawerModulePages.insert(pages, labels, tab);
                    if (moduleTab(pages) != tab) return;
                    inserted.invoke(adapter, pages.size() - 1);
                }
                tab.setSelectedPage((int) getCurrent.invoke(pager) == pages.size() - 1);
            } else if (tab != null) {
                int index = pages.size() - 1;
                if ((int) getCurrent.invoke(pager) == index) setCurrent.invoke(pager, index - 1, false);
                tab.setSelectedPage(false);
                DrawerModulePages.remove(pages, labels, tab);
                if (pages.size() != index) return;
                if (tab.getParent() instanceof ViewGroup holder) holder.removeView(tab);
                removed.invoke(adapter, index);
            }
        } catch (ReflectiveOperationException | RuntimeException error) { HookReport.warn(POINT, error); }
    }
}
